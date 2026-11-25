package dungeonsim.layout

import dungeonsim.data.RoomInfo
import dungeonsim.data.RoomRegistry
import dungeonsim.data.RoomShape
import dungeonsim.data.RoomType
import kotlin.random.Random

const val GRID = 6

enum class DoorType { NORMAL, WITHER, BLOOD, ENTRANCE }

fun cellIndex(x: Int, z: Int) = x + z * GRID

/** A door slot between two orthogonally adjacent cells. [a] is always the smaller cell index. */
data class DoorSlot(val a: Int, val b: Int) {
    val ax get() = a % GRID
    val az get() = a / GRID
    val horizontal get() = b - a == 1 // neighbours along x

    companion object {
        fun of(c1: Int, c2: Int) = DoorSlot(minOf(c1, c2), maxOf(c1, c2))

        /** All 60 slots, in the same order as the door section of dungeon_layouts.txt. */
        val ALL: List<DoorSlot> = buildList {
            for (z in 0 until GRID) {
                for (x in 0 until GRID - 1) add(of(cellIndex(x, z), cellIndex(x + 1, z)))
                if (z < GRID - 1) for (x in 0 until GRID) add(of(cellIndex(x, z), cellIndex(x, z + 1)))
            }
        }
    }
}

class PlacedRoom(var info: RoomInfo, val cells: MutableList<Int>) {
    val type get() = info.type
}

/** Editable dungeon layout shared by the editor screen and the server-side builder. */
class DungeonLayout {
    val rooms = mutableListOf<PlacedRoom>()
    val doors = linkedMapOf<DoorSlot, DoorType>()
    var autoStart = true
    /** Route Studio: the room this layout shows off (all its doors open, no mobs, the player starts inside it). */
    var studio: String? = null
    /** Boss practice: the boss phase players are sent straight into ("p5", or "p5:dragons" for one of its shortcuts). */
    var boss: String? = null

    fun roomAt(cell: Int) = rooms.firstOrNull { cell in it.cells }

    fun clear() {
        rooms.clear(); doors.clear()
    }

    fun copy(): DungeonLayout = DungeonLayout().also { c ->
        rooms.forEach { c.rooms += PlacedRoom(it.info, it.cells.toMutableList()) }
        c.doors.putAll(doors)
        c.autoStart = autoStart
        c.studio = studio
        c.boss = boss
    }

    fun canPlace(cells: List<Int>, ignore: PlacedRoom? = null) =
        cells.all { c -> roomAt(c).let { it == null || it === ignore } }

    fun place(info: RoomInfo, cells: List<Int>): PlacedRoom {
        val room = PlacedRoom(info, cells.toMutableList())
        rooms += room
        autoConnect(room)
        return room
    }

    fun remove(room: PlacedRoom) {
        rooms.remove(room)
        doors.keys.removeIf { roomAt(it.a) == null || roomAt(it.b) == null }
    }

    /** Doors between different rooms only. Removes doors that ended up inside a single room. */
    fun sanitize() {
        doors.keys.removeIf { slot ->
            val ra = roomAt(slot.a)
            val rb = roomAt(slot.b)
            ra == null || rb == null || ra === rb
        }
    }

    /** When a room is dropped next to others with no door to any of them, give it one door so it is reachable. */
    private fun autoConnect(room: PlacedRoom) {
        val all = neighbourSlots(room)
        if (all.any { it in doors }) return
        val neighbours = all.filter { doorAllowed(it) }
        if (neighbours.isEmpty()) return
        // Prefer connecting towards the entrance / an already connected room.
        val best = neighbours.firstOrNull { slot ->
            val other = if (slot.a in room.cells) slot.b else slot.a
            val r = roomAt(other)!!
            r.type == RoomType.ENTRANCE || doors.keys.any { other == it.a || other == it.b }
        } ?: neighbours.first()
        doors[best] = DoorType.NORMAL
    }

    fun neighbourSlots(room: PlacedRoom): List<DoorSlot> = DoorSlot.ALL.filter { slot ->
        (slot.a in room.cells) != (slot.b in room.cells) && roomAt(if (slot.a in room.cells) slot.b else slot.a) != null
    }

    /** Door mask N,E,S,W (bit 3..0) for a single cell. */
    fun doorMask(cell: Int): Int {
        val x = cell % GRID
        val z = cell / GRID
        var mask = 0
        val dirs = listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)
        for ((dx, dz) in dirs) {
            mask = mask shl 1
            val nx = x + dx
            val nz = z + dz
            if (nx in 0 until GRID && nz in 0 until GRID && DoorSlot.of(cell, cellIndex(nx, nz)) in doors) mask = mask or 1
        }
        return mask
    }

    /**
     * 1x1 room data only has openings where its shape has doors (a dead end has one, a bend two adjacent ones...).
     * Rotation lines the openings up with the doors, so the door mask must be one the shape can be rotated onto.
     * With [partial], a mask that can still grow into a valid one (while editing) also counts.
     */
    private fun maskFits(shape: RoomShape, mask: Int, partial: Boolean): Boolean {
        val n = Integer.bitCount(mask)
        val opposite = mask == 0b1010 || mask == 0b0101
        return when (shape) {
            RoomShape.ONE_BY_ONE_END -> if (partial) n <= 1 else n == 1
            RoomShape.ONE_BY_ONE_STRAIGHT -> if (partial) n <= 1 || opposite else opposite
            RoomShape.ONE_BY_ONE_BEND -> if (partial) n <= 1 || (n == 2 && !opposite) else n == 2 && !opposite
            RoomShape.ONE_BY_ONE_TRIPLE -> if (partial) n <= 3 else n == 3
            else -> true
        }
    }

    /** Whether a door can go in [slot] without putting it on a wall of a 1x1 room that has no opening there. */
    fun doorAllowed(slot: DoorSlot): Boolean {
        if (slot in doors) return true
        for (cell in listOf(slot.a, slot.b)) {
            val room = roomAt(cell) ?: continue
            if (room.cells.size != 1) continue
            val other = if (cell == slot.a) slot.b else slot.a
            val dx = other % GRID - cell % GRID
            val dz = other / GRID - cell / GRID
            val bit = when { dz < 0 -> 0b1000; dx > 0 -> 0b0100; dz > 0 -> 0b0010; else -> 0b0001 }
            if (!maskFits(room.info.shape, doorMask(cell) or bit, partial = true)) return false
        }
        return true
    }

    fun validate(): String? {
        sanitize()
        val entrances = rooms.count { it.type == RoomType.ENTRANCE }
        if (entrances == 0) return "Your dungeon needs an Entrance room."
        if (entrances > 1) return "Your dungeon can only have one Entrance room."
        for (r in rooms) {
            if (r.cells.size != 1) continue
            if (!maskFits(r.info.shape, doorMask(r.cells[0]), partial = false))
                return "${r.info.name} is a ${r.info.shape.label} room, so its doors don't line up with its openings."
        }
        return null
    }

    // ---------------------------------------------------------------- serialisation (client -> integrated server)

    fun serialize(): String = buildString {
        append("O|autostart|").append(autoStart).append('\n')
        studio?.let { append("O|studio|").append(it).append('\n') }
        boss?.let { append("O|boss|").append(it).append('\n') }
        rooms.forEach { r -> append("R|").append(r.info.name).append('|').append(r.cells.joinToString(",")).append('\n') }
        doors.forEach { (s, t) -> append("D|").append(s.a).append('|').append(s.b).append('|').append(t.name).append('\n') }
    }

    companion object {
        fun deserialize(text: String): DungeonLayout {
            val layout = DungeonLayout()
            for (line in text.lines()) {
                val p = line.split('|')
                when (p.firstOrNull()) {
                    "R" -> {
                        val info = RoomRegistry.byName(p[1]) ?: continue
                        layout.rooms += PlacedRoom(info, p[2].split(',').map { it.toInt() }.toMutableList())
                    }
                    "D" -> layout.doors[DoorSlot.of(p[1].toInt(), p[2].toInt())] = DoorType.valueOf(p[3])
                    "O" -> when (p[1]) {
                        "autostart" -> layout.autoStart = p[2].toBoolean()
                        "studio" -> layout.studio = p[2]
                        "boss" -> layout.boss = p[2]
                    }
                }
            }
            return layout
        }

        /** Picks a real Hypixel layout from dungeon_layouts.txt and fills it with random rooms of the right shape. */
        fun generate(random: Random = Random.Default): DungeonLayout {
            val str = RoomRegistry.layouts.random(random)
            val layout = DungeonLayout()

            DoorSlot.ALL.forEachIndexed { i, slot ->
                val type = when (str[72 + i]) {
                    '0' -> DoorType.NORMAL
                    '1' -> DoorType.WITHER
                    '2' -> DoorType.BLOOD
                    '3' -> DoorType.ENTRANCE
                    else -> null
                }
                if (type != null) layout.doors[slot] = type
            }

            val groups = linkedMapOf<Int, MutableList<Int>>()
            val specials = mutableListOf<Pair<RoomType, Int>>()
            for (cell in 0 until GRID * GRID) {
                val id = str.substring(cell * 2, cell * 2 + 2).toInt()
                when (id) {
                    0 -> {}
                    1 -> specials += RoomType.ENTRANCE to cell
                    2 -> specials += RoomType.FAIRY to cell
                    3 -> specials += RoomType.BLOOD to cell
                    4 -> specials += RoomType.PUZZLE to cell
                    5 -> specials += RoomType.TRAP to cell
                    6 -> specials += RoomType.YELLOW to cell
                    else -> groups.getOrPut(id) { mutableListOf() } += cell
                }
            }

            val used = mutableSetOf<String>()
            for ((type, cell) in specials) {
                val shape = if (type == RoomType.FAIRY) RoomShape.ONE_BY_ONE else RoomShape.ONE_BY_ONE_END
                val info = pick(type, shape, used, random) ?: continue
                layout.rooms += PlacedRoom(info, mutableListOf(cell))
            }
            for (cells in groups.values) {
                val segs = cells.map { it % GRID to it / GRID }
                val shape = RoomShape.fromSegments(segs, if (cells.size == 1) layout.doorMask(cells[0]) else 0)
                val info = pick(RoomType.NORMAL, shape, used, random) ?: continue
                layout.rooms += PlacedRoom(info, cells)
            }
            layout.sanitize()
            return layout
        }

        /** Rooms a run can pass through (two doors or more), in the order the Route Studio goes through them. */
        fun studioRooms(): List<RoomInfo> = RoomRegistry.rooms
            .filter { (it.type == RoomType.NORMAL || it.type == RoomType.FAIRY || it.type == RoomType.RARE) && it.shape != RoomShape.ONE_BY_ONE_END }
            .sortedBy { it.name.lowercase() }

        /**
         * A layout with [info] in the middle and a small room on the far side of every door it can have, so every door
         * pair can be walked: the Route Studio. One of the small rooms is the entrance; all doors are plain open ones.
         */
        fun studio(info: RoomInfo): DungeonLayout {
            val layout = DungeonLayout()
            layout.studio = info.name
            layout.autoStart = true
            val shape = info.shape.cells
            val width = shape.maxOf { it.first } + 1
            val depth = shape.maxOf { it.second } + 1
            val x0 = (GRID - width) / 2
            val z0 = (GRID - depth) / 2
            val cells = shape.map { (dx, dz) -> cellIndex(x0 + dx, z0 + dz) }
            layout.rooms += PlacedRoom(info, cells.toMutableList())
            // N, E, S, W; a 1x1 only has the openings its shape has.
            val dirs = listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)
            val openings = when (info.shape) {
                RoomShape.ONE_BY_ONE_STRAIGHT -> listOf(0, 2)
                RoomShape.ONE_BY_ONE_BEND -> listOf(0, 1)
                RoomShape.ONE_BY_ONE_TRIPLE -> listOf(0, 1, 2)
                else -> listOf(0, 1, 2, 3)
            }
            val fillers = linkedMapOf<Int, Int>()
            for (cell in cells) for (d in openings) {
                val (dx, dz) = dirs[d]
                val nx = cell % GRID + dx
                val nz = cell / GRID + dz
                if (nx !in 0 until GRID || nz !in 0 until GRID) continue
                val other = cellIndex(nx, nz)
                if (other in cells) continue
                layout.doors[DoorSlot.of(cell, other)] = DoorType.NORMAL
                fillers[other] = (fillers[other] ?: 0) + 1
            }
            val used = mutableSetOf(info.name)
            var entrance = false
            for ((cell, doors) in fillers) {
                val mask = layout.doorMask(cell)
                val fillerShape = RoomShape.fromSegments(listOf(cell % GRID to cell / GRID), mask)
                val type = if (!entrance && doors == 1) RoomType.ENTRANCE else RoomType.NORMAL
                if (type == RoomType.ENTRANCE) entrance = true
                val filler = pick(type, fillerShape, used, Random(cell)) ?: continue
                layout.rooms += PlacedRoom(filler, mutableListOf(cell))
            }
            layout.sanitize()
            return layout
        }

        fun pick(type: RoomType, shape: RoomShape, used: MutableSet<String>, random: Random): RoomInfo? {
            val all = RoomRegistry.rooms
            val choice = all.filter { it.type == type && it.shape == shape && it.name !in used }.randomOrNull(random)
                ?: all.filter { it.type == type && it.shape == shape }.randomOrNull(random)
                ?: all.filter { it.type == type && it.name !in used && it.shape.isOneByOne == shape.isOneByOne }.randomOrNull(random)
                ?: all.filter { it.shape == shape }.randomOrNull(random)
            choice?.let { used += it.name }
            return choice
        }
    }
}
