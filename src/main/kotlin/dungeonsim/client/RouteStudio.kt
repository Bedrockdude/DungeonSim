package dungeonsim.client

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import dungeonsim.DungeonSim
import dungeonsim.data.RoomInfo
import dungeonsim.layout.DungeonLayout
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.network.chat.Component
import java.nio.file.Files

/**
 * Route Studio: one room at a time with a room through every door it can have and all of them open, no mobs and
 * free mana, for making Auto Door's door routes (cgc's /cgc dr). /studio <room>, /studio next and /studio prev
 * rebuild the world around the next room; the room you were on is remembered for next time.
 */
object RouteStudio {
    /** A studio layout to load as soon as the game is back on the title screen. */
    private var pending: DungeonLayout? = null
    private var wait = 0

    private val lastFile get() = FabricLoader.getInstance().configDir.resolve("dungeonsim").resolve("studio_room.txt")

    fun register() {
        // -Ddungeonsim.studio=<room or "first">: open the studio there once the title screen is up (unattended runs).
        System.getProperty("dungeonsim.studio")?.let { name ->
            val rooms = DungeonLayout.studioRooms()
            (rooms.firstOrNull { it.name.equals(name, true) } ?: rooms.firstOrNull())?.let { pending = DungeonLayout.studio(it) }
        }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                LiteralArgumentBuilder.literal<FabricClientCommandSource>("studio")
                    .then(LiteralArgumentBuilder.literal<FabricClientCommandSource>("next").executes { step(1); 1 })
                    .then(LiteralArgumentBuilder.literal<FabricClientCommandSource>("prev").executes { step(-1); 1 })
                    .then(LiteralArgumentBuilder.literal<FabricClientCommandSource>("list").executes { list(); 1 })
                    .then(
                        RequiredArgumentBuilder.argument<FabricClientCommandSource, String>("room", StringArgumentType.greedyString())
                            .suggests { _, builder -> SharedSuggestionProvider.suggest(DungeonLayout.studioRooms().map { it.name }, builder) }
                            .executes { ctx -> open(StringArgumentType.getString(ctx, "room")); 1 }
                    )
                    .executes { usage(); 1 }
            )
        }
    }

    /** The room the studio is on now (or was last on). */
    fun current(): RoomInfo? {
        val rooms = DungeonLayout.studioRooms()
        val name = DungeonSim.dungeon?.layout?.studio ?: runCatching { Files.readString(lastFile).trim() }.getOrNull()
        return rooms.firstOrNull { it.name == name }
    }

    /** Builds the studio for [room] (from a menu or in game). */
    fun start(room: RoomInfo) {
        runCatching {
            Files.createDirectories(lastFile.parent)
            Files.writeString(lastFile, room.name)
        }
        val layout = DungeonLayout.studio(room)
        layout.validate()?.let { return say("§cCan't build a studio for ${room.name}: $it") }
        val mc = Minecraft.getInstance()
        pending = layout
        wait = 0
        if (mc.level != null) mc.level?.disconnect(Component.literal("Route Studio: ${room.name}"))
    }

    private fun step(by: Int) {
        val rooms = DungeonLayout.studioRooms()
        if (rooms.isEmpty()) return
        val at = current()?.let(rooms::indexOf) ?: -1
        val next = rooms[Math.floorMod(at + by, rooms.size)]
        say("§bRoute Studio: §fbuilding ${next.name} §7(${rooms.indexOf(next) + 1}/${rooms.size})...")
        start(next)
    }

    private fun open(name: String) {
        val rooms = DungeonLayout.studioRooms()
        val room = rooms.firstOrNull { it.name.equals(name, true) } ?: rooms.firstOrNull { it.name.contains(name, true) }
            ?: return say("§cNo room called '$name' that runs pass through (two doors or more). /studio list shows them.")
        say("§bRoute Studio: §fbuilding ${room.name}...")
        start(room)
    }

    private fun list() {
        val rooms = DungeonLayout.studioRooms()
        say("§b${rooms.size} rooms: §7" + rooms.joinToString(", ") { "${it.name} (${it.shape.label})" })
    }

    private fun usage() {
        val now = current()
        say("§bRoute Studio${now?.let { " §7on §f${it.name}" } ?: ""}§7: §f/studio <room>§7, §f/studio next§7, §f/studio prev§7, §f/studio list")
    }

    private fun tick(mc: Minecraft) {
        val layout = pending ?: return
        if (mc.screen is DisconnectedScreen) mc.setScreen(TitleScreen())
        if (mc.level != null || mc.screen !is TitleScreen || mc.overlay != null) {
            wait = 0
            return
        }
        // Let the old world finish closing (or the game finish loading) before making the next.
        if (wait++ < 40) return
        pending = null
        DungeonSimClient.play(mc, layout, mc.screen!!)
    }

    private fun say(text: String) {
        Minecraft.getInstance().player?.sendSystemMessage(dungeonsim.dungeon.LegacyText.of(text))
    }
}
