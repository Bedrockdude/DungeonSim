package dungeonsim.dungeon

import com.mojang.authlib.GameProfile
import dungeonsim.data.RoomType
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameType
import java.util.EnumSet
import java.util.UUID

/**
 * Hypixel's dungeon tab list. Hypixel fills the tab list with fake player entries whose display names carry the
 * party, puzzles and run stats; SkyBlock mods (Odin, NoammAddons, ...) parse those lines with exact regexes,
 * so the text here (after colour codes are stripped) must match Hypixel's.
 */
class DungeonTabList(private val dungeon: Dungeon) {
    private val ids = List(SLOTS) { UUID.nameUUIDFromBytes("dungeonsim-tab-$it".toByteArray()) }
    private val sentTo = HashSet<UUID>()

    private fun lines(): List<String> {
        val d = dungeon
        val out = mutableListOf<String>()
        val players = d.players()
        out += "§3§lParty §r§f(${players.size})"
        for (p in players) {
            val dead = p.isSpectator || p.isDeadOrDying
            out += "§8[§r§a50§8] §b${p.name.string} §r§f(${if (dead) "§cDEAD" else "§dMage L"}§r§f)"
        }
        out += ""
        out += "§b§lDungeon: §r§7Catacombs"
        out += "§aPlayer Stats"
        out += " §7Secrets Found: §r§b${d.secretsFound}"
        out += ""
        val puzzles = d.rooms.filter { it.type == RoomType.PUZZLE }
        out += "§d§lPuzzles: §r§7(${puzzles.size})"
        for (r in puzzles) {
            val name = if (r.status == RoomStatus.UNDISCOVERED) "???" else puzzleName(r.name)
            val status = when (r.status) {
                RoomStatus.COMPLETE -> "§a✔"
                RoomStatus.FAILED -> "§c✖"
                else -> "§6✦"
            }
            out += " §7$name: §r§8[$status§8]"
        }
        out += ""
        out += "§e§lDungeon Stats"
        out += "§7Team Deaths: §r§c${d.deaths}"
        val pct = if (d.totalSecrets == 0) 0.0 else d.secretsFound * 100.0 / d.totalSecrets
        out += " §7Secrets Found: §r§6${"%.1f".format(pct)}%"
        out += " §7Crypts: §r§6${d.crypts}"
        out += " §7Completed Rooms: §r§d${d.rooms.count { it.status == RoomStatus.COMPLETE || it.status == RoomStatus.FAILED }}"
        out += " §7Opened Rooms: §r§d${d.rooms.count { it.status != RoomStatus.UNDISCOVERED }}"
        out += " §7Time: §r§6${d.elapsedText()}"
        return out.take(SLOTS)
    }

    fun update() {
        val text = lines()
        val entries = ids.mapIndexed { i, id ->
            // Hypixel's fake entries are named so they sort in slot order.
            val profile = GameProfile(id, "!${('A' + i / 26)}-${('a' + i % 26)}")
            ClientboundPlayerInfoUpdatePacket.Entry(
                id, profile, true, 0, GameType.SURVIVAL, Component.literal(text.getOrElse(i) { "" }), false, -i, null,
            )
        }
        for (p in dungeon.players()) {
            val actions = if (sentTo.add(p.uuid)) EnumSet.of(Action.ADD_PLAYER, Action.UPDATE_LISTED, Action.UPDATE_DISPLAY_NAME, Action.UPDATE_LIST_ORDER)
                else EnumSet.of(Action.UPDATE_DISPLAY_NAME)
            p.connection.send(packet(actions, entries))
        }
        sentTo.retainAll(dungeon.players().map { it.uuid }.toSet())
    }

    /** Forget a player so they get the full list again (they rejoined or respawned). */
    fun reset(player: ServerPlayer) {
        sentTo -= player.uuid
    }

    fun clear(player: ServerPlayer) {
        player.connection.send(ClientboundPlayerInfoRemovePacket(ids))
        sentTo -= player.uuid
    }

    companion object {
        const val SLOTS = 40

        private val entriesField = ClientboundPlayerInfoUpdatePacket::class.java.getDeclaredField("entries").apply { isAccessible = true }

        /** The packet's entry-list constructor is private; build an empty packet and fill in our fake entries. */
        private fun packet(actions: EnumSet<Action>, entries: List<ClientboundPlayerInfoUpdatePacket.Entry>) =
            ClientboundPlayerInfoUpdatePacket(actions, emptyList()).also { entriesField.set(it, entries) }

        /** Odin's names for each puzzle. */
        fun puzzleName(room: String) = when (room.lowercase()) {
            "blaze lower", "blaze upper" -> "Higher Or Lower"
            "tic-tac-toe", "tic tac toe" -> "Tic Tac Toe"
            "beams" -> "Creeper Beams"
            "water board" -> "Water Board"
            else -> room
        }
    }
}
