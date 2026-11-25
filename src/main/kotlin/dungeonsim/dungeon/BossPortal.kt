package dungeonsim.dungeon

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

/**
 * The portal that appears in the Blood room after The Watcher is defeated.
 *
 * Stepping in starts the boss fight ([dungeonsim.boss.BossFight]) from its first phase.
 */
object BossPortal {
    private var portal: Pair<Dungeon, BlockPos>? = null
    private val notified = HashSet<java.util.UUID>()

    fun spawn(dungeon: Dungeon, blood: Room) {
        val base = blood.findFloor(dungeon.level, blood.centerOf(blood.cells.first()).x, blood.centerOf(blood.cells.first()).z)
            ?: blood.worldPos(15, 69, 15)
        val level = dungeon.level
        // Purple frame with a "portal" of purple glass inside. Deliberately not a vanilla portal block.
        for (dx in -2..2) for (dy in 0..4) {
            val edge = dx == -2 || dx == 2 || dy == 0 || dy == 4
            val pos = base.offset(dx, dy, 0)
            level.setBlock(pos, if (edge) Blocks.OBSIDIAN.defaultBlockState() else Blocks.PURPLE_STAINED_GLASS_PANE.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
        portal = dungeon to base
        notified.clear()
        dungeon.broadcast("§5A portal has opened in the Blood Room...")
    }

    fun tick(dungeon: Dungeon) {
        val (d, base) = portal ?: return
        if (d !== dungeon) return
        if (dungeon.ticks % 5 == 0) {
            dungeon.level.sendParticles(ParticleTypes.PORTAL, base.x + 0.5, base.y + 2.0, base.z + 0.5, 20, 1.0, 1.0, 0.3, 0.2)
        }
        for (p in dungeon.players()) {
            val inside = Math.abs(p.x - (base.x + 0.5)) < 1.6 && p.y >= base.y && p.y < base.y + 4 && Math.abs(p.z - (base.z + 0.5)) < 1.2
            if (inside) onEnter(dungeon, p) else notified.remove(p.uuid)
        }
    }

    /** Boss fight entry point: the first player through starts the fight and takes everyone along. */
    fun onEnter(dungeon: Dungeon, player: ServerPlayer) {
        if (!notified.add(player.uuid) || dungeonsim.boss.BossFight.active) return
        if (dungeonsim.boss.BossFight.enter(dungeon, dungeon.players())) {
            val first = dungeonsim.boss.BossFight.PHASES.first().first.uppercase()
            dungeon.broadcast("§5${player.name.string} entered the boss room. §7(The fight starts at $first: earlier phases aren't made yet.)")
        }
    }

    fun reset() {
        portal = null
        notified.clear()
    }
}
