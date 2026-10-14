package dungeonsim.world

import com.mojang.serialization.Dynamic
import net.minecraft.SharedConstants
import net.minecraft.core.HolderGetter
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.Tag
import net.minecraft.util.datafix.DataFixers
import net.minecraft.util.datafix.fixes.BlockStateData
import net.minecraft.util.datafix.fixes.References
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.state.BlockState

/**
 * Converts 1.8 block states ((id shl 4) or meta) into modern block states using Minecraft's own
 * flattening table, then runs them through the data fixer to bring 1.13 names up to date.
 */
object LegacyBlocks {
    private const val FLATTENING_VERSION = 1451 // 17w47a, the first post-flattening data version
    private val cache = arrayOfNulls<BlockState>(4096 * 16)

    fun get(legacy: Int): BlockState {
        val id = legacy and 0xFFFF
        if (id == 0) return Blocks.AIR.defaultBlockState()
        cache[id]?.let { return it }
        var state = convert(id)
        // Hypixel leaves never decay.
        if (state.hasProperty(LeavesBlock.PERSISTENT)) state = state.setValue(LeavesBlock.PERSISTENT, true)
        cache[id] = state
        return state
    }

    @Suppress("UNCHECKED_CAST")
    private fun convert(id: Int): BlockState {
        return try {
            val flattened = BlockStateData.getTag(id) as Dynamic<Any>
            val nbt = flattened.convert(NbtOps.INSTANCE) as Dynamic<Tag>
            val current = SharedConstants.getCurrentVersion().dataVersion().version
            val fixed = DataFixers.getDataFixer().update(References.BLOCK_STATE, nbt, FLATTENING_VERSION, current)
            val tag = fixed.value as? CompoundTag ?: return Blocks.AIR.defaultBlockState()
            NbtUtils.readBlockState(blockGetter, tag)
        } catch (e: Exception) {
            Blocks.STONE.defaultBlockState()
        }
    }

    private val blockGetter: HolderGetter<Block> get() = BuiltInRegistries.BLOCK
}
