package dungeonsim.boss

import dungeonsim.DungeonSim
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files

/**
 * The F7/M7 boss arena, as region files cut from a downloaded world by tools/extract_boss_world.py.
 *
 * It sits at its Hypixel coordinates (x -8..134, z -8..147), right next to the dungeon grid (x/z -200..-9), so mods
 * that go by coordinates see what they expect. The files are dropped into a new world before any chunk is loaded.
 */
object BossWorld {
    private val REGIONS = listOf("r.-1.-1.mca", "r.-1.0.mca", "r.0.-1.mca", "r.0.0.mca")

    /** Chunks of the arena, kept loaded while a boss fight runs. */
    val CHUNKS_X = 0..8
    val CHUNKS_Z = 0..9

    var installed = false
        private set

    /** Call before the server loads its levels (SERVER_STARTING). Never overwrites a region file that already exists. */
    fun install(server: MinecraftServer) {
        installed = false
        try {
            val dir = DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve("region")
            Files.createDirectories(dir)
            for (name in REGIONS) {
                val target = dir.resolve(name)
                if (Files.exists(target)) continue
                val input = BossWorld::class.java.getResourceAsStream("/data/dungeonsim/boss/region/$name")
                    ?: return DungeonSim.LOGGER.warn("Boss arena region {} is not bundled; the boss fight is unavailable", name)
                input.use { Files.copy(it, target) }
            }
            installed = true
            DungeonSim.LOGGER.info("Boss arena installed in {}", dir)
        } catch (e: Exception) {
            DungeonSim.LOGGER.error("Could not install the boss arena", e)
        }
    }
}
