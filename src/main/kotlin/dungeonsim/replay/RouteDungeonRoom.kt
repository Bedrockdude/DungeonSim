package dungeonsim.replay

/**
 * A scanned room. "Relative" coordinates are measured from the room's main tile centre (mainX, mainZ)
 * and un-rotated so the room always faces the same way: the same spot in the same room gives the same
 * relative coordinates in every run. Same convention as Cgc's ScannedDungeonRoom (toRelative / toWorld).
 */
data class DungeonRoom(
	val name: String,
	val type: String,
	val shape: String,
	val core: Int,
	val mainX: Int,
	val mainZ: Int,
	val roofY: Int,
	val rotation: RoomRotation
) {
	val isKnown get() = type != "UNKNOWN"
	val canTransform get() = rotation != RoomRotation.UNKNOWN
	val signature get() = "$name:$mainX:$mainZ"

	/** Continuous position (player position, hit location). */
	fun toRelative(x: Double, y: Double, z: Double): Vec = rotation.rotateRelative(Vec(x - mainX, y, z - mainZ)).norm()
	fun toWorld(rel: Vec): Vec = rotation.rotateReal(rel).let { Vec(it.x + mainX, it.y, it.z + mainZ).norm() }

	/** Block coordinates (integer corner of the block). */
	fun toRelativeBlock(x: Int, y: Int, z: Int): Vec = rotation.rotateRelativeFixed(Vec((x - mainX).toDouble(), y.toDouble(), (z - mainZ).toDouble())).norm()
	fun toWorldBlock(rel: Vec): Vec = rotation.rotateRealFixed(rel).let { Vec(it.x + mainX, it.y, it.z + mainZ).norm() }

	fun toRelativeYaw(yaw: Float): Float = wrapDegrees(yaw - rotation.yawOffset)
	fun toWorldYaw(yaw: Float): Float = wrapDegrees(yaw + rotation.yawOffset)
}

data class Vec(val x: Double, val y: Double, val z: Double) {
	/** Turns -0.0 into 0.0 so equal points compare and print equal. */
	fun norm() = Vec(x + 0.0, y + 0.0, z + 0.0)
}

fun wrapDegrees(deg: Float): Float {
	var d = deg % 360f
	if (d >= 180f) d -= 360f
	if (d < -180f) d += 360f
	return d
}

enum class RoomRotation(val yawOffset: Float) {
	TOPLEFT(0f), TOPRIGHT(90f), BOTRIGHT(180f), BOTLEFT(270f), UNKNOWN(0f);

	fun rotateRealFixed(p: Vec): Vec = when (this) {
		TOPRIGHT -> Vec(-p.z, p.y, p.x)
		BOTRIGHT -> Vec(-p.x, p.y, -p.z)
		BOTLEFT -> Vec(p.z, p.y, -p.x)
		TOPLEFT, UNKNOWN -> p
	}

	fun rotateRelativeFixed(p: Vec): Vec = when (this) {
		TOPRIGHT -> Vec(p.z, p.y, -p.x)
		BOTRIGHT -> Vec(-p.x, p.y, -p.z)
		BOTLEFT -> Vec(-p.z, p.y, p.x)
		TOPLEFT, UNKNOWN -> p
	}

	/** Continuous coordinates rotate around the block centre (+0.5), matching block rotation. */
	fun rotateReal(p: Vec): Vec = rotateRealFixed(Vec(p.x - 0.5, p.y, p.z - 0.5)).let { Vec(it.x + 0.5, it.y, it.z + 0.5) }
	fun rotateRelative(p: Vec): Vec = rotateRelativeFixed(Vec(p.x - 0.5, p.y, p.z - 0.5)).let { Vec(it.x + 0.5, it.y, it.z + 0.5) }

	companion object {
		fun byCornerIndex(index: Int) = when (index) {
			0 -> TOPLEFT
			1 -> TOPRIGHT
			2 -> BOTRIGHT
			3 -> BOTLEFT
			else -> UNKNOWN
		}
	}
}
