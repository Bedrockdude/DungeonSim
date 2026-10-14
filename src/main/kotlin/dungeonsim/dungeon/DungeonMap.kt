package dungeonsim.dungeon

import dungeonsim.data.RoomShape
import dungeonsim.data.RoomType
import dungeonsim.layout.DoorType
import dungeonsim.layout.GRID
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.saveddata.maps.MapId
import net.minecraft.world.level.saveddata.maps.MapItemSavedData

/** The Magical Map. Port of RustClear's map.rs onto a vanilla locked map. */
class DungeonMap(private val dungeon: Dungeon) {
    lateinit var id: MapId
        private set
    private var data: MapItemSavedData? = null
    private var offsetX = 0
    private var offsetY = 0

    // The exact map color bytes Hypixel uses. SkyBlock mods read rooms, doors and checkmarks off these values.
    private val BROWN: Byte = 63
    private val PURPLE: Byte = 66
    private val ORANGE: Byte = 62
    private val PINK: Byte = 82
    private val GREEN: Byte = 30
    private val RED: Byte = 18
    private val YELLOW: Byte = 74
    private val GRAY: Byte = 85
    private val BLACK: Byte = 119
    private val WHITE: Byte = 34

    fun drawAll() {
        val level = dungeon.level
        id = level.freeMapId
        val d = MapItemSavedData.createFresh(0.0, 0.0, 0, false, false, level.dimension()).locked()
        level.setMapData(id, d)
        data = d
        val maxX = dungeon.rooms.maxOf { r -> r.cells.maxOf { it % GRID } }
        val maxZ = dungeon.rooms.maxOf { r -> r.cells.maxOf { it / GRID } }
        offsetX = (128 - (maxX + 1) * 20) / 2
        offsetY = (128 - (maxZ + 1) * 20) / 2
        dungeon.entrance.let { drawRoom(it) }
    }

    /**
     * Player markers. Hypixel's map has no vanilla position tracking (it isn't scale-aligned), so it sends a green
     * arrow per player itself; SkyBlock map mods read player positions off those. We do the same.
     */
    fun flush() {
        val d = data ?: return
        if (dungeon.ticks % 2 != 0) return
        val acc = d as dungeonsim.mixin.MapDataAccessor
        val decos = acc.`dungeonsim$decorations`()
        decos.keys.removeIf { it.startsWith(PLAYER_KEY) }
        for (p in dungeon.players()) {
            // World block -> map pixel: each 32-block cell is 20 pixels. Decoration coords are pixel * 2 - 128.
            val mx = offsetX + (p.x - Dungeon.ORIGIN_X) / 32.0 * 20
            val my = offsetY + (p.z - Dungeon.ORIGIN_Z) / 32.0 * 20
            val bx = (mx * 2 - 128).toInt().coerceIn(-128, 127).toByte()
            val by = (my * 2 - 128).toInt().coerceIn(-128, 127).toByte()
            val rot = (Math.floorMod(Math.round(p.yRot * 16 / 360.0).toInt(), 16)).toByte()
            decos[PLAYER_KEY + p.scoreboardName] = net.minecraft.world.level.saveddata.maps.MapDecoration(
                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME, bx, by, rot, java.util.Optional.empty(),
            )
        }
        acc.`dungeonsim$setDecorationsDirty`()
    }

    private fun px(x: Int, y: Int, color: Byte) {
        val d = data ?: return
        val fx = x + offsetX
        val fy = y + offsetY
        if (fx in 0..127 && fy in 0..127) d.updateColor(fx, fy, color)
    }

    private fun fill(x: Int, y: Int, w: Int, h: Int, color: Byte) {
        for (i in x until x + w) for (j in y until y + h) px(i, j, color)
    }

    private fun roomColor(type: RoomType) = when (type) {
        RoomType.NORMAL, RoomType.RARE -> BROWN
        RoomType.PUZZLE -> PURPLE
        RoomType.TRAP -> ORANGE
        RoomType.FAIRY -> PINK
        RoomType.ENTRANCE -> GREEN
        RoomType.BLOOD -> RED
        RoomType.YELLOW -> YELLOW
    }

    private fun doorColor(room: Room, other: Room): Byte {
        val special = setOf(RoomType.PUZZLE, RoomType.TRAP, RoomType.BLOOD, RoomType.YELLOW)
        if (room.type in special || room.type == RoomType.FAIRY) return roomColor(room.type)
        if (other.type in special) return roomColor(other.type)
        return BROWN
    }

    fun drawRoom(room: Room) {
        if (data == null || room.status == RoomStatus.UNDISCOVERED) return
        val color = roomColor(room.type)
        for (cell in room.cells) {
            val sx = cell % GRID
            val sz = cell / GRID
            val x = sx * 20
            val y = sz * 20
            fill(x, y, 16, 16, color)
            if ((cell + 1) in room.cells && sx + 1 < GRID) fill(x + 16, y, 4, 16, color)
            if ((cell + GRID) in room.cells) fill(x, y + 16, 16, 4, color)
        }
        if (room.cells.size == 4 && room.shape == RoomShape.TWO_BY_TWO) {
            val first = room.cells.min()
            fill((first % GRID) * 20 + 16, (first / GRID) * 20 + 16, 4, 4, color)
        }
        for (n in room.neighbours) {
            val door = n.door
            val myCell = if (door.slot.a in room.cells) door.slot.a else door.slot.b
            val otherCell = if (myCell == door.slot.a) door.slot.b else door.slot.a
            val sx = myCell % GRID
            val sz = myCell / GRID
            var x = sx * 20 + 6
            var y = sz * 20 + 6
            val dx = otherCell % GRID - sx
            val dz = otherCell / GRID - sz
            x += dx * 10
            y += dz * 10
            val (w, h) = if (door.horizontal) 4 to 5 else 5 to 4
            if (n.room.status != RoomStatus.UNDISCOVERED) {
                fill(x, y, w, h, doorColor(room, n.room))
            } else {
                fill(x, y, w, h, when (door.type) {
                    DoorType.WITHER -> BLACK
                    DoorType.BLOOD -> RED
                    else -> GRAY
                })
                val ox = (otherCell % GRID) * 20
                val oy = (otherCell / GRID) * 20
                fill(ox, oy, 16, 16, GRAY)
                for ((qx, qy) in QUESTION) px(ox + qx + 5, oy + qy + 5, BLACK)
            }
        }
        drawCheck(room)
    }

    private fun drawCheck(room: Room) {
        val color = when (room.status) {
            RoomStatus.COMPLETE -> if (room.type == RoomType.ENTRANCE) WHITE else GREEN
            RoomStatus.FAILED -> RED
            else -> return
        }
        val first = room.cells.min()
        val x = (first % GRID) * 20 + 4
        val y = (first / GRID) * 20 + 4
        if (room.status == RoomStatus.COMPLETE && room.type == RoomType.ENTRANCE) return
        // White check = cleared, green = cleared with every secret found (like Hypixel).
        val allSecrets = room.secretCount > 0 && room.secretsFound >= room.secretCount
        val c = if (room.type == RoomType.NORMAL && room.status == RoomStatus.COMPLETE && !allSecrets) WHITE else color
        for ((cx, cy) in CHECK) px(x + cx, y + cy, c)
    }

    companion object {
        private const val PLAYER_KEY = "ds_player_"
        val QUESTION = listOf(0 to 1, 1 to 0, 2 to 0, 3 to 0, 4 to 1, 4 to 2, 3 to 3, 2 to 4, 2 to 5, 2 to 7, 2 to 8)
        val CHECK = listOf(
            7 to 0, 8 to 0, 6 to 1, 7 to 1, 8 to 1, 5 to 2, 6 to 2, 7 to 2, 4 to 3, 5 to 3,
            6 to 3, 0 to 4, 1 to 4, 3 to 4, 4 to 4, 5 to 4, 0 to 5, 1 to 5, 2 to 5, 3 to 5,
            4 to 5, 0 to 6, 1 to 6, 2 to 6, 3 to 6, 1 to 7, 2 to 7, 3 to 7, 1 to 8, 2 to 8,
        )
    }
}
