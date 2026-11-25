package dungeonsim.dungeon

import dungeonsim.SimOptions
import com.mojang.math.Transformation
import dungeonsim.data.RoomRegistry
import dungeonsim.layout.DoorSlot
import dungeonsim.layout.DoorType
import dungeonsim.world.LegacyBlocks
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.random.Random

class Door(val slot: DoorSlot, val type: DoorType) {
    val horizontal = slot.horizontal // true = rooms side by side along x (axis X)
    val x: Int = Dungeon.ORIGIN_X + slot.ax * 32 + if (horizontal) 31 else 15
    val z: Int = Dungeon.ORIGIN_Z + slot.az * 32 + if (horizontal) 15 else 31

    var isOpen = type == DoorType.NORMAL
        private set
    /** Clicks so far while [SimOptions.doorTest] is on. */
    var testClicks = 0

    lateinit var roomA: Room
    lateinit var roomB: Room

    fun other(room: Room) = if (room === roomA) roomB else roomA

    private val doorBlock: BlockState
        get() = when (type) {
            DoorType.NORMAL -> Blocks.AIR.defaultBlockState()
            DoorType.ENTRANCE -> Blocks.INFESTED_CHISELED_STONE_BRICKS.defaultBlockState()
            DoorType.WITHER -> Blocks.COAL_BLOCK.defaultBlockState()
            DoorType.BLOOD -> Blocks.RED_TERRACOTTA.defaultBlockState()
        }

    fun contains(pos: BlockPos) = pos.x in x - 1..x + 1 && pos.y in 69..72 && pos.z in z - 1..z + 1

    fun build(level: ServerLevel, random: Random) {
        val dx = if (horizontal) 3 else 2
        val dz = if (horizontal) 2 else 3
        fill(level, Blocks.BEDROCK.defaultBlockState(), x - dx, 66, z - dz, x + dx, 67, z + dz)
        fill(level, Blocks.STONE.defaultBlockState(), x - (dz - 2) * 2, 68, z - (dx - 2) * 2, x + (dz - 2) * 2, 68, z + (dx - 2) * 2)
        fill(level, Blocks.AIR.defaultBlockState(), x - dx, 69, z - dz, x + dx, 73, z + dz)

        val templates = RoomRegistry.doorTemplates
        val template = when (type) {
            DoorType.BLOOD -> templates.getOrNull(0)
            DoorType.ENTRANCE -> templates.getOrNull(1)
            else -> templates.subList(1, templates.size).randomOrNull(random)
        }
        val rot = if (horizontal) Rot.EAST else Rot.NORTH
        template?.forEachIndexed { index, legacy ->
            val bx = index % 5 - 2
            val by = index / 25
            val bz = (index / 5) % 5 - 2
            val state = LegacyBlocks.get(legacy.toInt()).rotate(rot.mc)
            level.setBlock(BlockPos(x + rot.rx(bx, bz), 69 + by, z + rot.rz(bx, bz)), state, FLAGS)
        }
        fill(level, if (isOpen) Blocks.AIR.defaultBlockState() else doorBlock, x - 1, 69, z - 1, x + 1, 72, z + 1)
    }

    fun canOpen(dungeon: Dungeon) = !isOpen && (SimOptions.doorTest || when (type) {
        DoorType.WITHER -> dungeon.witherKeys > 0
        DoorType.BLOOD -> dungeon.bloodKeys > 0
        else -> true
    })

    /** Opens the door with the sinking-block animation from Hypixel. */
    fun open(dungeon: Dungeon) {
        if (isOpen) return
        if (!SimOptions.doorTest) when (type) {
            DoorType.WITHER -> dungeon.witherKeys--
            DoorType.BLOOD -> dungeon.bloodKeys--
            else -> {}
        }
        isOpen = true
        val level = dungeon.level
        val state = doorBlock
        val displays = mutableListOf<Display.BlockDisplay>()
        for (bx in x - 1..x + 1) for (by in 69..72) for (bz in z - 1..z + 1) {
            val pos = BlockPos(bx, by, bz)
            level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_CLIENTS)
            val display = EntityType.BLOCK_DISPLAY.create(level, EntitySpawnReason.TRIGGERED) ?: continue
            display.snapTo(bx.toDouble(), by.toDouble(), bz.toDouble(), 0f, 0f)
            display.setBlockState(state)
            display.addTag(Dungeon.ENTITY_TAG)
            level.addFreshEntity(display)
            displays += display
        }
        level.playSound(null, BlockPos(x, 70, z), when (type) {
            DoorType.WITHER -> SoundEvents.WITHER_SHOOT
            DoorType.BLOOD -> SoundEvents.GHAST_SCREAM
            else -> SoundEvents.IRON_DOOR_OPEN
        }, SoundSource.BLOCKS, 1f, 1f)
        // Start the slide on the next tick so clients receive the initial state first.
        dungeon.schedule(2) {
            displays.forEach {
                it.setTransformationInterpolationDelay(0)
                it.setTransformationInterpolationDuration(18)
                it.setTransformation(Transformation(Vector3f(0f, -5f, 0f), Quaternionf(), Vector3f(1f, 1f, 1f), Quaternionf()))
            }
        }
        dungeon.schedule(20) {
            fill(level, Blocks.AIR.defaultBlockState(), x - 1, 69, z - 1, x + 1, 72, z + 1)
            displays.forEach { it.discard() }
        }
    }

    companion object {
        const val TEST_CLICKS = 5
        const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SKIP_ON_PLACE

        fun fill(level: ServerLevel, state: BlockState, x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) {
            for (x in minOf(x0, x1)..maxOf(x0, x1)) for (y in minOf(y0, y1)..maxOf(y0, y1)) for (z in minOf(z0, z1)..maxOf(z0, z1)) {
                level.setBlock(BlockPos(x, y, z), state, FLAGS)
            }
        }
    }
}
