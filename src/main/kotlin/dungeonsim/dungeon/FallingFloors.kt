package dungeonsim.dungeon

import com.google.gson.JsonParser
import dungeonsim.DungeonSim
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.level.block.Blocks
import kotlin.io.path.readText

/**
 * Trap floors that drop out from under you (e.g. New Trap's polished andesite). Rules come from
 * data/dungeonsim/falling_floors.json; matching blocks are collected per room when it's built.
 */
object FallingFloors {
    /** Ticks between stepping on a block and it falling. */
    private const val DELAY = 6

    private class Rule(val legacy: Int, val y: Int)

    private val rules: Map<String, List<Rule>> by lazy {
        val path = FabricLoader.getInstance().getModContainer(DungeonSim.MOD_ID).orElseThrow()
            .findPath("data/dungeonsim/falling_floors.json").orElse(null) ?: return@lazy emptyMap()
        JsonParser.parseString(path.readText()).asJsonObject.entrySet().filter { it.value.isJsonArray }.associate { (room, list) ->
            room.lowercase() to list.asJsonArray.map { e ->
                val o = e.asJsonObject
                val (id, meta) = o["block"].asString.split(':').map { it.toInt() }
                Rule((id shl 4) or meta, o["y"].asInt)
            }
        }
    }

    fun matches(room: String, legacy: Int, y: Int) = rules[room.lowercase()]?.any { it.legacy == legacy && it.y == y } == true

    private val pending = HashMap<BlockPos, Int>()

    fun reset() = pending.clear()

    fun tick(dungeon: Dungeon) {
        val level = dungeon.level
        for (p in dungeon.players()) {
            val room = dungeon.roomAt(p.x, p.z) ?: continue
            if (room.fallingFloor.isEmpty() || !p.onGround()) continue
            // Every block under the player's feet, not just the centre one.
            val box = p.boundingBox
            val y = Math.floor(p.y - 0.01).toInt()
            for (x in Math.floor(box.minX).toInt()..Math.floor(box.maxX - 1e-4).toInt())
                for (z in Math.floor(box.minZ).toInt()..Math.floor(box.maxZ - 1e-4).toInt()) {
                    val pos = BlockPos(x, y, z)
                    if (pos in room.fallingFloor) pending.putIfAbsent(pos, dungeon.ticks + DELAY)
                }
        }
        if (pending.isEmpty()) return
        val it = pending.iterator()
        while (it.hasNext()) {
            val (pos, at) = it.next()
            if (dungeon.ticks < at) continue
            it.remove()
            dungeon.roomAt(pos.x + 0.5, pos.z + 0.5)?.fallingFloor?.remove(pos)
            val state = level.getBlockState(pos)
            if (state.isAir) continue
            DungeonSim.LOGGER.debug("[floors] {} fell at {}", state, pos)
            val falling = FallingBlockEntity.fall(level, pos, state)
            falling.disableDrop()
            falling.addTag(Dungeon.ENTITY_TAG)
            // Hypixel's floor just disappears into the pit; don't let it rebuild itself at the bottom.
            dungeon.schedule(30) { if (!falling.isRemoved) falling.discard() }
        }
    }

    /** Only keep candidates that are one block thick with a real drop under them. */
    fun hasDrop(dungeon: Dungeon, pos: BlockPos) = (1..3).all { dungeon.level.getBlockState(pos.below(it)).let { s -> s.isAir || s.`is`(Blocks.LAVA) } }
}
