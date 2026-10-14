package dungeonsim.dungeon

import dungeonsim.DungeonSim
import dungeonsim.layout.GRID
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks

/**
 * Dev check: the "core" hash SkyBlock mods (Odin, cgc...) use to identify rooms — the blocks of the column at a cell's
 * centre from the roof down to y 12. If ours differ from Hypixel's, those mods can't tell which room you're in.
 */
object RoomCores {
    private val IGNORED = setOf(Blocks.OAK_PLANKS, Blocks.TRAPPED_CHEST, Blocks.CHEST)

    fun dump(dungeon: Dungeon) {
        for (room in dungeon.rooms) for (cell in room.cells) {
            val x = Dungeon.ORIGIN_X + (cell % GRID) * 32 + 15
            val z = Dungeon.ORIGIN_Z + (cell / GRID) * 32 + 15
            val roof = roof(dungeon, x, z)
            DungeonSim.LOGGER.info("[cores] {}|{}|{}|{}", room.name, cell, roof, core(dungeon, x, z, roof))
        }
    }

    private fun roof(dungeon: Dungeon, x: Int, z: Int): Int {
        for (y in 160 downTo 12) {
            val b = dungeon.level.getBlockState(BlockPos(x, y, z)).block
            if (b != Blocks.AIR) return if (b == Blocks.GOLD_BLOCK) y - 1 else y
        }
        return -1
    }

    private fun core(dungeon: Dungeon, x: Int, z: Int, roof: Int): Int {
        val h = roof.coerceIn(11, 140)
        val sb = StringBuilder("0".repeat(140 - h))
        var bedrock = 0
        for (y in h downTo 12) {
            val b = dungeon.level.getBlockState(BlockPos(x, y, z)).block
            if (b == Blocks.AIR && bedrock >= 2 && y < 69) {
                sb.append("0".repeat(y - 12 + 1)); break
            }
            if (b == Blocks.BEDROCK) bedrock++ else {
                bedrock = 0
                if (b in IGNORED) continue
            }
            sb.append(b)
        }
        return sb.toString().hashCode()
    }
}
