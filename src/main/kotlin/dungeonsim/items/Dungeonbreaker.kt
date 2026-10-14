package dungeonsim.items

import dungeonsim.data.RoomType
import dungeonsim.dungeon.Dungeon
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

/**
 * Dungeonbreaker (Hypixel): breaks blocks instantly inside a dungeon room for 1 charge each.
 * 20 charges, regenerating at 2 per second. Breaking a 21st block restores the oldest broken block.
 * Not usable in puzzle rooms, on doors, or on blocks outside the room you're standing in.
 */
object Dungeonbreaker {
    const val MAX_CHARGES = 20
    private const val MAX_BROKEN = 20

    private val charges = HashMap<UUID, Int>()
    private val broken = HashMap<UUID, ArrayDeque<Pair<BlockPos, BlockState>>>()

    fun mine(player: ServerPlayer, dungeon: Dungeon, pos: BlockPos) {
        val level = dungeon.level
        val state = level.getBlockState(pos)
        if (state.isAir || unbreakable(state)) return
        if (dungeon.doors.any { it.contains(pos) }) {
            player.sendOverlayMessage(Component.literal("§cYou can't break doors!")); return
        }
        val here = dungeon.roomAt(player.x, player.z)
        val target = dungeon.roomAt(pos.x + 0.5, pos.z + 0.5)
        if (here == null || target !== here) {
            player.sendOverlayMessage(Component.literal("§cYou can only break blocks in the room you're in!")); return
        }
        if (here.type == RoomType.PUZZLE) {
            player.sendOverlayMessage(Component.literal("§cThe Dungeonbreaker doesn't work in puzzle rooms!")); return
        }
        val c = charges.getOrPut(player.uuid) { MAX_CHARGES }
        if (c <= 0) {
            player.sendOverlayMessage(Component.literal("§cNo charges left!")); return
        }
        charges[player.uuid] = c - 1
        val queue = broken.getOrPut(player.uuid) { ArrayDeque() }
        queue.addLast(pos.immutable() to state)
        if (queue.size > MAX_BROKEN) {
            val (oldPos, oldState) = queue.removeFirst()
            if (level.getBlockState(oldPos).isAir) level.setBlock(oldPos, oldState, Block.UPDATE_CLIENTS)
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
        level.playSound(null, pos, state.soundType.breakSound, SoundSource.BLOCKS, 1f, 1f)
        level.levelEvent(2001, pos, Block.getId(state))
        showCharges(player)
    }

    /**
     * Blocks the Dungeonbreaker won't touch: anything secrets, puzzles or room structure depend on, plus the
     * "decorative" non-full blocks Hypixel protects (walls, bars, fences, panes, heads, redstone parts, fluids).
     */
    private fun unbreakable(state: BlockState): Boolean {
        val b = state.block
        return !state.fluidState.isEmpty || b is net.minecraft.world.level.block.WallBlock ||
            b is net.minecraft.world.level.block.CrossCollisionBlock || b is net.minecraft.world.level.block.FenceGateBlock ||
            b is net.minecraft.world.level.block.AbstractSkullBlock || b is net.minecraft.world.level.block.LeverBlock ||
            b is net.minecraft.world.level.block.ButtonBlock || b is net.minecraft.world.level.block.BasePressurePlateBlock ||
            b is net.minecraft.world.level.block.ChestBlock || b is net.minecraft.world.level.block.HopperBlock ||
            b is net.minecraft.world.level.block.piston.PistonBaseBlock || b is net.minecraft.world.level.block.piston.PistonHeadBlock ||
            b is net.minecraft.world.level.block.RedStoneWireBlock || b is net.minecraft.world.level.block.DiodeBlock ||
            b is net.minecraft.world.level.block.RedstoneTorchBlock || b is net.minecraft.world.level.block.RedstoneLampBlock ||
            b is net.minecraft.world.level.block.DoorBlock || b is net.minecraft.world.level.block.TrapDoorBlock ||
            b is net.minecraft.world.level.block.LadderBlock || b is net.minecraft.world.level.block.SignBlock ||
            b is net.minecraft.world.level.block.BarrierBlock || state.`is`(Blocks.BEDROCK) || state.`is`(Blocks.COAL_BLOCK) ||
            state.`is`(Blocks.EMERALD_BLOCK) || state.`is`(Blocks.REDSTONE_BLOCK) || state.`is`(Blocks.SPAWNER)
    }

    private fun showCharges(player: ServerPlayer) {
        val c = charges[player.uuid] ?: MAX_CHARGES
        player.sendOverlayMessage(Component.literal("§9Dungeonbreaker Charges: §e$c§7/§e$MAX_CHARGES"))
    }

    fun tick(dungeon: Dungeon) {
        if (dungeon.ticks % 10 != 0) return
        for (p in dungeon.players()) {
            val c = charges[p.uuid] ?: continue
            if (c < MAX_CHARGES) {
                charges[p.uuid] = c + 1
                if (DungeonItem.of(p.mainHandItem) == DungeonItem.DUNGEONBREAKER) showCharges(p)
            }
        }
    }

    fun reset() {
        charges.clear(); broken.clear()
    }
}
