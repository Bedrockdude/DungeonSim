package dungeonsim.dungeon

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.numbers.BlankFormat
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.scores.DisplaySlot
import net.minecraft.world.scores.Objective
import net.minecraft.world.scores.ScoreHolder
import net.minecraft.world.scores.criteria.ObjectiveCriteria
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Hypixel-style sidebar showing keys, time and clear progress. */
class DungeonSidebar(private val dungeon: Dungeon) {
    private var objective: Objective? = null
    private var lineCount = 0

    private fun objective(): Objective {
        objective?.let { return it }
        val board = dungeon.level.server.scoreboard
        board.getObjective(NAME)?.let { board.removeObjective(it) }
        val obj = board.addObjective(
            NAME, ObjectiveCriteria.DUMMY, Component.literal("§e§lSKYBLOCK"),
            ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE,
        )
        board.setDisplayObjective(DisplaySlot.SIDEBAR, obj)
        objective = obj
        return obj
    }

    fun show(@Suppress("UNUSED_PARAMETER") player: ServerPlayer) {
        objective()
        update()
    }

    fun update() {
        val lines = mutableListOf<String>()
        val now = LocalDateTime.now()
        lines += "§7${now.format(DateTimeFormatter.ofPattern("MM/dd/yy"))} §8dsim"
        lines += ""
        // Mods only notice the dungeon when this line's team packet arrives, and forget it on world change, so
        // (like Hypixel) keep resending it: the invisible trailing §r flips every 2 seconds.
        lines += " §7⏣ §cThe Catacombs §7(F7)" + if ((dungeon.ticks / 40) % 2 == 0) "" else "§r"
        lines += " "
        when (dungeon.state) {
            DungeonState.NOT_STARTED, DungeonState.STARTING -> {
                dungeon.players().forEach { lines += "§a[M] §7${it.name.string}" }
                lines += "  "
                lines += "§7Talk to §6Mort §7to start!"
            }
            else -> {
                val blood = if (dungeon.bloodKeys > 0) "§a✓" else "§c✖"
                lines += "Keys: §c■ $blood §8■ §a${dungeon.witherKeys}x"
                lines += "Time Elapsed: §a${dungeon.elapsedText(padded = true)}"
                lines += "Cleared: §c${dungeon.clearedPercent}% §8(${dungeon.score})"
                lines += "Secrets: §b${dungeon.secretsFound}§7/§b${dungeon.totalSecrets}"
                lines += "   "
                lines += if (dungeon.players().size == 1) "§3§lSolo" else "§e${dungeon.players().size} players"
            }
        }
        lines += "    "
        lines += "§edungeonsim"

        // Like Hypixel, each line's text lives in a team prefix and the score holder is an invisible colour code.
        // Mods read the sidebar from these team packets.
        val board = dungeon.level.server.scoreboard
        val obj = objective()
        for (i in lines.size until lineCount) board.resetSinglePlayerScore(ScoreHolder.forNameOnly(holder(i)), obj)
        lines.forEachIndexed { i, text ->
            val team = board.getPlayerTeam("team_${i + 1}") ?: board.addPlayerTeam("team_${i + 1}")
            if (team.playerPrefix.string != text) team.setPlayerPrefix(Component.literal(text))
            if (holder(i) !in team.players) board.addPlayerToTeam(holder(i), team)
            board.getOrCreatePlayerScore(ScoreHolder.forNameOnly(holder(i)), obj).set(lines.size - i)
        }
        lineCount = lines.size
    }

    companion object {
        /** Odin only treats you as in SkyBlock when the sidebar objective has Hypixel's name. */
        const val NAME = "SBScoreboard"

        private fun holder(i: Int) = "§${"0123456789abcdef"[i % 16]}§${"0123456789abcdef"[i / 16]}§r"
    }
}
