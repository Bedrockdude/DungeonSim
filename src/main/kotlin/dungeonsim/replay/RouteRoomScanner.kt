package dungeonsim.replay

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.ChunkAccess
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Identifies the dungeon room the player stands in, plus its corner and rotation, from the blocks
 * under each room's centre (room "core" hash, matched against rooms.json). Adapted from Cgc's scanner.
 */
object RouteRoomScanner {
	private val gson = Gson()
	private val roomsByCore by lazy { loadRooms().flatMap { room -> room.cores.orEmpty().map { it to room } }.toMap() }
	private val roomsByCenter = ConcurrentHashMap<Pair<Int, Int>, DungeonRoom>()
	private var lastScanAt = 0L

	fun reset() {
		roomsByCenter.clear()
		lastScanAt = 0L
	}

	/** The room containing the player, or null outside the clear grid. Call once per tick. */
	fun currentRoom(mc: Minecraft): DungeonRoom? {
		val player = mc.player ?: return null
		if (System.currentTimeMillis() - lastScanAt >= SCAN_INTERVAL_MS) scanLoadedRooms(mc)
		val center = roomCenter(player.blockX, player.blockZ) ?: return null
		val cached = roomsByCenter[center]
		if (cached != null && cached.isKnown && cached.canTransform) return cached

		val tile = scanRoomTile(mc, center.first, center.second) ?: return cached
		val room = buildRooms(mc, listOf(tile)).firstOrNull()?.toRoom() ?: return cached
		val resolved = chooseBetterRoom(room, cached)
		roomsByCenter[center] = resolved
		return resolved
	}

	private fun scanLoadedRooms(mc: Minecraft) {
		val level = mc.level ?: return
		val tiles = arrayListOf<RoomTile>()
		for (arrayX in 0..10 step 2) for (arrayZ in 0..10 step 2) {
			val x = START_X + arrayX * HALF_ROOM_SIZE
			val z = START_Z + arrayZ * HALF_ROOM_SIZE
			if (!level.isLoaded(BlockPos(x, SCAN_Y, z))) continue
			scanRoomTile(mc, x, z)?.let(tiles::add)
		}

		val previous = roomsByCenter.toMap()
		val scanned = hashMapOf<Pair<Int, Int>, DungeonRoom>()
		for (room in buildRooms(mc, tiles)) {
			val resolved = room.tiles.mapNotNull { previous[it.centerX to it.centerZ] }
				.fold(room.toRoom()) { acc, prev -> chooseBetterRoom(acc, prev) }
			for (tile in room.tiles) scanned[tile.centerX to tile.centerZ] = resolved
		}
		val replacements = scanned.mapNotNull { (center, room) -> previous[center]?.signature?.let { it to room } }.toMap()
		roomsByCenter.clear()
		roomsByCenter.putAll(previous.mapValues { (_, room) -> replacements[room.signature] ?: room } + scanned)
		lastScanAt = System.currentTimeMillis()
	}

	private fun scanRoomTile(mc: Minecraft, x: Int, z: Int): RoomTile? {
		val level = mc.level ?: return null
		val loadedPos = BlockPos(x, SCAN_Y, z)
		if (!level.isLoaded(loadedPos)) return null
		val chunk = level.getChunk(loadedPos)
		val roof = roofHeight(x, z, chunk)
		if (roof <= 0) return null
		val core = roomCore(x, z, roof, chunk)
		return RoomTile(x, z, roof, core, roomsByCore[core])
	}

	private fun buildRooms(mc: Minecraft, tiles: List<RoomTile>): List<InternalRoom> =
		tiles.groupBy { it.groupKey }.map { (_, group) ->
			val first = group.first()
			val result = findMainAndRotation(mc, group)
			InternalRoom(
				name = first.data?.displayName ?: "Unknown ${first.core}",
				type = first.data?.roomType ?: "UNKNOWN",
				shape = first.data?.roomShape ?: "Unknown",
				core = first.core,
				main = result.main ?: first,
				rotation = result.rotation,
				tiles = group
			)
		}

	private fun findMainAndRotation(mc: Minecraft, tiles: List<RoomTile>): RotationResult {
		val first = tiles.firstOrNull() ?: return RotationResult(null, RoomRotation.UNKNOWN)
		val level = mc.level ?: return RotationResult(null, RoomRotation.UNKNOWN)
		if (first.data?.roomType == "FAIRY") return RotationResult(first, RoomRotation.TOPLEFT)
		if (first.data?.roomType == "ENTRANCE" && first.data.displayName != "Entrance 2") {
			findEntranceRotation(mc, tiles)?.let { return it }
		}

		val expected = expectedTileCount(first.data?.roomShape)
		if (expected > 0 && tiles.size < expected) return RotationResult(null, RoomRotation.UNKNOWN)

		for (tile in tiles) {
			for (index in CORNER_OFFSETS.indices) {
				val offset = CORNER_OFFSETS[index]
				val pos = BlockPos(tile.centerX + offset.first, tile.roofHeight, tile.centerZ + offset.second)
				if (!level.isLoaded(pos)) return RotationResult(null, RoomRotation.UNKNOWN)
				if (level.getBlockState(pos).block == Blocks.BLUE_TERRACOTTA && isCorner(mc, pos)) {
					return RotationResult(tile, RoomRotation.byCornerIndex(index))
				}
			}
		}

		if (first.data?.roomShape != "L") findBoundingCornerRotation(mc, tiles)?.let { return it }

		return if (first.data?.roomType == "ENTRANCE") {
			findEntranceRotation(mc, tiles) ?: RotationResult(null, RoomRotation.UNKNOWN)
		} else RotationResult(null, RoomRotation.UNKNOWN)
	}

	private fun findBoundingCornerRotation(mc: Minecraft, tiles: List<RoomTile>): RotationResult? {
		if (tiles.isEmpty()) return null
		val level = mc.level ?: return null
		val minX = tiles.minOf { it.centerX }
		val maxX = tiles.maxOf { it.centerX }
		val minZ = tiles.minOf { it.centerZ }
		val maxZ = tiles.maxOf { it.centerZ }
		val corners = listOf(
			minX - ROOM_CORNER_OFFSET to minZ - ROOM_CORNER_OFFSET,
			maxX + ROOM_CORNER_OFFSET to minZ - ROOM_CORNER_OFFSET,
			maxX + ROOM_CORNER_OFFSET to maxZ + ROOM_CORNER_OFFSET,
			minX - ROOM_CORNER_OFFSET to maxZ + ROOM_CORNER_OFFSET
		)
		for (height in tiles.map { it.roofHeight }.distinct()) {
			val positions = corners.map { BlockPos(it.first, height, it.second) }
			if (positions.any { !level.isLoaded(it) }) return RotationResult(null, RoomRotation.UNKNOWN)
			for (index in positions.indices) {
				if (level.getBlockState(positions[index]).block == Blocks.BLUE_TERRACOTTA) {
					val (cx, cz) = corners[index]
					val main = tiles.minByOrNull { t ->
						val dx = t.centerX - (if (cx < minX) minX else maxX)
						val dz = t.centerZ - (if (cz < minZ) minZ else maxZ)
						dx * dx + dz * dz
					} ?: tiles.first()
					return RotationResult(main, RoomRotation.byCornerIndex(index))
				}
			}
		}
		return null
	}

	private fun findEntranceRotation(mc: Minecraft, tiles: List<RoomTile>): RotationResult? {
		val level = mc.level ?: return null
		for (tile in tiles) {
			for (index in ENTRANCE_OFFSETS.indices) {
				val offset = ENTRANCE_OFFSETS[index]
				val pos = BlockPos(tile.centerX + offset.first, tile.roofHeight, tile.centerZ + offset.second)
				if (!level.isLoaded(pos)) return RotationResult(null, RoomRotation.UNKNOWN)
				if (level.getBlockState(pos).block == Blocks.BLUE_TERRACOTTA) {
					return RotationResult(tile, RoomRotation.byCornerIndex(index % 4))
				}
			}
		}
		return null
	}

	private fun isCorner(mc: Minecraft, pos: BlockPos): Boolean {
		val level = mc.level ?: return false
		return ADJACENT_OFFSETS.count { level.getBlockState(BlockPos(pos.x + it.first, pos.y, pos.z + it.second)).block != Blocks.AIR } <= 2
	}

	fun roomCenter(x: Int, z: Int): Pair<Int, Int>? {
		if (x !in DUNGEON_MIN_COORD..DUNGEON_MAX_COORD || z !in DUNGEON_MIN_COORD..DUNGEON_MAX_COORD) return null
		val cx = ((x - START_X) / ROOM_SIZE.toFloat()).roundToInt() * ROOM_SIZE + START_X
		val cz = ((z - START_Z) / ROOM_SIZE.toFloat()).roundToInt() * ROOM_SIZE + START_Z
		if (cx !in START_X..LAST_ROOM_CENTER || cz !in START_Z..LAST_ROOM_CENTER) return null
		return cx to cz
	}

	private fun roofHeight(x: Int, z: Int, chunk: ChunkAccess): Int {
		val mutable = BlockPos.MutableBlockPos(x, SCAN_Y, z)
		for (y in MAX_SCAN_Y downTo MIN_SCAN_Y) {
			mutable.set(x, y, z)
			val block = chunk.getBlockState(mutable).block
			if (block != Blocks.AIR) return if (block == Blocks.GOLD_BLOCK) y - 1 else y
		}
		return -1
	}

	private fun roomCore(x: Int, z: Int, roomHeight: Int, chunk: ChunkAccess): Int {
		val mutable = BlockPos.MutableBlockPos()
		val clamped = roomHeight.coerceIn(MIN_CORE_SCAN_Y - 1, MAX_CORE_SCAN_Y)
		val builder = StringBuilder(150)
		builder.append("0".repeat(MAX_CORE_SCAN_Y - clamped))
		var bedrock = 0
		for (y in clamped downTo MIN_CORE_SCAN_Y) {
			mutable.set(x, y, z)
			val block = chunk.getBlockState(mutable).block
			if (block == Blocks.AIR && bedrock >= 2 && y < AIR_BREAK_Y) {
				builder.append("0".repeat(y - MIN_CORE_SCAN_Y + 1))
				break
			}
			if (block == Blocks.BEDROCK) {
				bedrock++
			} else {
				bedrock = 0
				if (block in IGNORED_CORE_BLOCKS) continue
			}
			builder.append(block)
		}
		return builder.toString().hashCode()
	}

	private fun loadRooms(): List<RouteRoomData> {
		val stream = RouteRoomScanner::class.java.getResourceAsStream("/assets/dungeonsim/route_rooms.json") ?: return emptyList()
		return InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
			gson.fromJson(reader, object : TypeToken<List<RouteRoomData>>() {}.type) ?: emptyList()
		}
	}

	private fun chooseBetterRoom(scanned: DungeonRoom, previous: DungeonRoom?): DungeonRoom = when {
		previous == null -> scanned
		!scanned.isKnown && previous.isKnown -> previous
		!scanned.canTransform && previous.canTransform && scanned.name == previous.name -> previous
		else -> scanned
	}

	private fun expectedTileCount(shape: String?): Int = when (shape) {
		"1x1" -> 1
		"1x2" -> 2
		"1x3" -> 3
		"1x4" -> 4
		"2x2" -> 4
		"L" -> 3
		else -> 0
	}

	private data class RoomTile(val centerX: Int, val centerZ: Int, val roofHeight: Int, val core: Int, val data: RouteRoomData?) {
		val groupKey: String = data?.displayName ?: "core_$core"
	}

	private data class RotationResult(val main: RoomTile?, val rotation: RoomRotation)

	private data class InternalRoom(
		val name: String, val type: String, val shape: String, val core: Int,
		val main: RoomTile, val rotation: RoomRotation, val tiles: List<RoomTile>
	) {
		fun toRoom() = DungeonRoom(name, type, shape, core, main.centerX, main.centerZ, main.roofHeight, rotation)
	}

	private const val START_X = -185
	private const val START_Z = -185
	private const val LAST_ROOM_CENTER = -25
	private const val DUNGEON_MIN_COORD = -200
	private const val DUNGEON_MAX_COORD = -10
	private const val ROOM_SIZE = 32
	private const val HALF_ROOM_SIZE = 16
	private const val ROOM_CORNER_OFFSET = 15
	private const val SCAN_Y = 67
	private const val MIN_SCAN_Y = 12
	private const val MAX_SCAN_Y = 160
	private const val MIN_CORE_SCAN_Y = 12
	private const val MAX_CORE_SCAN_Y = 140
	private const val AIR_BREAK_Y = 69
	private const val SCAN_INTERVAL_MS = 250L

	private val IGNORED_CORE_BLOCKS: Set<Block> = setOf(Blocks.OAK_PLANKS, Blocks.TRAPPED_CHEST, Blocks.CHEST)
	private val CORNER_OFFSETS = listOf(-15 to -15, 15 to -15, 15 to 15, -15 to 15)
	private val ADJACENT_OFFSETS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
	private val ENTRANCE_OFFSETS = listOf(
		-15 to -15, 15 to -15, 15 to 15, -15 to 15,
		-16 to -15, 16 to -15, 16 to 15, -16 to 15,
		-15 to -16, 15 to -16, 15 to 16, -15 to 16,
		-27 to -15, 27 to -15, 27 to 15, -27 to 15,
		-15 to -27, 15 to -27, 15 to 27, -15 to 27
	)
}

data class RouteRoomData(
	val name: String? = null,
	val type: String? = null,
	val shape: String? = null,
	val cores: List<Int>? = null
) {
	val displayName get() = name?.takeIf { it.isNotBlank() } ?: "Unknown"
	val roomType get() = type?.takeIf { it.isNotBlank() } ?: "NORMAL"
	val roomShape get() = shape?.takeIf { it.isNotBlank() } ?: "Unknown"
}
