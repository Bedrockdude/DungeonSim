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
 * The boss fight isn't implemented yet. Hook it up in [onEnter]: that's the only place
 * that needs to change to send players to a boss arena.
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

    /** Boss fight entry point. Currently does nothing but tell the player. */
    fun onEnter(dungeon: Dungeon, player: ServerPlayer) {
        if (notified.add(player.uuid)) {
            player.sendSystemMessage(Component.literal("§5The portal hums... §7(the boss fight isn't implemented yet)"))
        }
    }

    fun reset() {
        portal = null
        notified.clear()
    }
}
