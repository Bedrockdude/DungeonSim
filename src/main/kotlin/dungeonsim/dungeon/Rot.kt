package dungeonsim.dungeon

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Rotation

/** Room rotation, matching RustClear's Direction-based rotation. */
enum class Rot(val mc: Rotation, val yaw: Float) {
    NORTH(Rotation.NONE, 0f),
    EAST(Rotation.CLOCKWISE_90, 90f),
    SOUTH(Rotation.CLOCKWISE_180, 180f),
    WEST(Rotation.COUNTERCLOCKWISE_90, 270f);

    fun rx(x: Int, z: Int) = when (this) { NORTH -> x; EAST -> -z; SOUTH -> -x; WEST -> z }
    fun rz(x: Int, z: Int) = when (this) { NORTH -> z; EAST -> x; SOUTH -> -z; WEST -> -x }
    fun rx(x: Double, z: Double) = when (this) { NORTH -> x; EAST -> -z; SOUTH -> -x; WEST -> z }
    fun rz(x: Double, z: Double) = when (this) { NORTH -> z; EAST -> x; SOUTH -> -z; WEST -> -x }

    fun rotateYaw(y: Float) = (y + yaw) % 360f

    /** Inverse: world-relative offset back to room-relative. */
    fun unrotate(x: Int, z: Int): Pair<Int, Int> = when (this) {
        NORTH -> x to z
        EAST -> z to -x
        SOUTH -> -x to -z
        WEST -> -z to x
    }
}

fun BlockPos.offsetY(dy: Int): BlockPos = BlockPos(x, y + dy, z)
