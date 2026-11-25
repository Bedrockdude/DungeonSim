package dungeonsim.dungeon

import com.google.gson.JsonParser
import dungeonsim.DungeonSim
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import kotlin.io.path.readText

/**
 * Crypts: the slab-topped stair tombs a Superboom blows up, each one adding to the tab's Crypts count.
 * Positions come from data/dungeonsim/crypts.json (room-relative x/z, absolute y), extracted from recorded runs
 * by tools/extract_mob_data.py.
 */
object Crypts {
    /** How close the blast has to be to any block of a crypt. */
    private const val RADIUS_SQ = 16

    private val byRoom: Map<String, List<List<IntArray>>> by lazy {
        val path = FabricLoader.getInstance().getModContainer(DungeonSim.MOD_ID).orElseThrow()
            .findPath("data/dungeonsim/crypts.json").orElse(null) ?: return@lazy emptyMap()
        JsonParser.parseString(path.readText()).asJsonObject.entrySet().associate { (room, list) ->
            room.lowercase() to list.asJsonArray.map { c -> c.asJsonArray.map { b -> b.asJsonArray.let { intArrayOf(it[0].asInt, it[1].asInt, it[2].asInt) } } }
        }
    }

    fun setup(room: Room) {
        room.crypts.clear()
        for (c in byRoom[room.name.lowercase()].orEmpty()) room.crypts += c.mapTo(HashSet()) { room.worldPos(it[0], it[1], it[2]) }
    }

    /** Clears every crypt near [pos] and counts it. Returns how many were blown up. */
    fun blast(dungeon: Dungeon, room: Room, pos: BlockPos): Int {
        val hit = room.crypts.filter { c -> c.any { it.distSqr(pos) <= RADIUS_SQ } }
        for (c in hit) for (p in c) dungeon.level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
        room.crypts -= hit.toSet()
        dungeon.crypts += hit.size
        return hit.size
    }
}
