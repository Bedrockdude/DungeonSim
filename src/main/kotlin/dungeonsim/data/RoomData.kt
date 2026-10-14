package dungeonsim.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dungeonsim.DungeonSim
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readText

enum class RoomShape(val id: String, val label: String) {
    ONE_BY_ONE("1x1", "1x1"),
    ONE_BY_ONE_END("1x1_E", "1x1 End"),
    ONE_BY_ONE_CROSS("1x1_X", "1x1 Cross"),
    ONE_BY_ONE_STRAIGHT("1x1_I", "1x1 Straight"),
    ONE_BY_ONE_BEND("1x1_L", "1x1 Bend"),
    ONE_BY_ONE_TRIPLE("1x1_3", "1x1 Triple"),
    ONE_BY_TWO("1x2", "1x2"),
    ONE_BY_THREE("1x3", "1x3"),
    ONE_BY_FOUR("1x4", "1x4"),
    TWO_BY_TWO("2x2", "2x2"),
    L("L", "L");

    val isOneByOne get() = id.startsWith("1x1")

    /** Cells (x,z) this shape occupies in its default (unrotated) orientation. */
    val cells: List<Pair<Int, Int>>
        get() = when (this) {
            ONE_BY_TWO -> listOf(0 to 0, 1 to 0)
            ONE_BY_THREE -> listOf(0 to 0, 1 to 0, 2 to 0)
            ONE_BY_FOUR -> listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0)
            TWO_BY_TWO -> listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)
            L -> listOf(0 to 0, 1 to 0, 0 to 1)
            else -> listOf(0 to 0)
        }

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: ONE_BY_ONE

        /** Works out the shape of a group of grid segments plus the door bitmask (N,E,S,W) for 1x1 rooms. */
        fun fromSegments(segments: List<Pair<Int, Int>>, doorMask: Int = 0): RoomShape {
            val notLong = segments.map { it.first }.toSet().size > 1 && segments.map { it.second }.toSet().size > 1
            return when (segments.size) {
                1 -> when (doorMask) {
                    0b1111 -> ONE_BY_ONE_CROSS
                    0b1000, 0b0100, 0b0010, 0b0001 -> ONE_BY_ONE_END
                    0b0101, 0b1010 -> ONE_BY_ONE_STRAIGHT
                    0b0011, 0b1001, 0b1100, 0b0110 -> ONE_BY_ONE_BEND
                    0b1011, 0b1101, 0b1110, 0b0111 -> ONE_BY_ONE_TRIPLE
                    else -> ONE_BY_ONE
                }
                2 -> ONE_BY_TWO
                3 -> if (notLong) L else ONE_BY_THREE
                4 -> if (notLong) TWO_BY_TWO else ONE_BY_FOUR
                else -> ONE_BY_ONE
            }
        }
    }
}

enum class RoomType(val id: String, val color: Int) {
    NORMAL("normal", 0xFF6B4A2B.toInt()),
    PUZZLE("puzzle", 0xFF75267F.toInt()),
    TRAP("trap", 0xFFD9861C.toInt()),
    FAIRY("fairy", 0xFFE070C0.toInt()),
    ENTRANCE("entrance", 0xFF1F9A2A.toInt()),
    BLOOD("blood", 0xFFB01E1E.toInt()),
    YELLOW("yellow", 0xFFD8C81E.toInt()),
    RARE("rare", 0xFF6B4A2B.toInt());

    val label get() = id.replaceFirstChar { it.uppercase() }

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

/** Lightweight info about a room, cheap enough to hold for every room (used by the editor). */
data class RoomInfo(
    val name: String,
    val id: String,
    val shape: RoomShape,
    val type: RoomType,
    val file: Path,
    /** Number of chests in the room; every chest is a secret. */
    val secrets: Int,
)

/** Full room data including block palette. Loaded on demand. */
class RoomData(
    val info: RoomInfo,
    val bottom: Int,
    val width: Int,
    val length: Int,
    val height: Int,
    /** Legacy 1.8 block states, (id shl 4) or meta, x fastest, then z, then y. */
    val blocks: ShortArray,
    val json: JsonObject,
) {
    val name get() = info.name
    val type get() = info.type
    val shape get() = info.shape
}

object RoomRegistry {
    private const val ROOT = "data/dungeonsim/dungeondata"

    val rooms: List<RoomInfo> by lazy { loadIndex() }
    private val cache = HashMap<String, RoomData>()

    val layouts: List<String> by lazy {
        readText("dungeon_layouts.txt").lines().map { it.trim() }.filter { it.length >= 132 }
    }

    /** Door templates: 0 = blood, 1 = entrance, 1..7 = normal. 5x5 footprint, rows of 25. */
    val doorTemplates: List<ShortArray> by lazy {
        readText("door_data/doors.txt").lines().map { it.trim() }.filter { it.isNotEmpty() }.map(::parseHex)
    }

    fun byName(name: String) = rooms.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun load(info: RoomInfo): RoomData = synchronized(cache) {
        cache.getOrPut(info.name) {
            val json = JsonParser.parseString(info.file.readText()).asJsonObject
            RoomData(
                info,
                json["bottom"].asInt,
                json["width"].asInt,
                json["length"].asInt,
                json["height"].asInt,
                parseHex(json["block_data"].asString),
                json,
            )
        }
    }

    private fun root(): Path {
        val container = FabricLoader.getInstance().getModContainer(DungeonSim.MOD_ID).orElseThrow()
        return container.findPath(ROOT).orElseThrow { IllegalStateException("Dungeon data missing from mod jar") }
    }

    private fun readText(relative: String) = root().resolve(relative).readText()

    private fun loadIndex(): List<RoomInfo> {
        val dir = root().resolve("room_data")
        return Files.list(dir).use { stream ->
            stream.filter { it.extension == "json" }.map { file ->
                // Only parse the header, block_data is huge.
                val text = file.readText()
                val head = text.take(4096)
                val dataStart = text.indexOf("\"block_data\"").let { if (it < 0) -1 else text.indexOf('"', text.indexOf(':', it) + 1) + 1 }
                var chests = 0
                if (dataStart > 0) {
                    val end = text.indexOf('"', dataStart)
                    var i = dataStart
                    while (i + 4 <= end) {
                        val c0 = text[i]; val c1 = text[i + 1]; val c2 = text[i + 2]
                        // chest (54 -> 0x36x) or trapped chest (146 -> 0x92x)
                        if ((c0 == '0' && c1 == '3' && c2 == '6') || (c0 == '0' && c1 == '9' && c2 == '2')) chests++
                        i += 4
                    }
                }
                fun field(key: String) = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(head)?.groupValues?.get(1) ?: ""
                RoomInfo(
                    name = field("name").ifEmpty { file.name.substringBefore(',') },
                    id = field("id"),
                    shape = RoomShape.fromId(field("shape")),
                    type = RoomType.fromId(field("type")),
                    file = file,
                    secrets = chests,
                )
            }.toList()
        }.sortedBy { it.name }
    }

    private fun parseHex(hex: String): ShortArray {
        val out = ShortArray(hex.length / 4)
        for (i in out.indices) {
            out[i] = hex.substring(i * 4, i * 4 + 4).toInt(16).toShort()
        }
        return out
    }
}
