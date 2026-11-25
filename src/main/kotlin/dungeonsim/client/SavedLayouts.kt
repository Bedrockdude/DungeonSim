package dungeonsim.client

import dungeonsim.layout.DungeonLayout
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Dungeon layouts saved by name in config/dungeonsim/layouts, so they can be replayed later. */
object SavedLayouts {
    class Entry(val name: String, val file: Path, val modified: Long)

    /** Every played layout is also kept here, so the last run can always be replayed. */
    const val LAST_PLAYED = "Last Played"

    private val dir: Path get() = FabricLoader.getInstance().configDir.resolve("dungeonsim").resolve("layouts")

    fun list(): List<Entry> {
        if (!dir.exists()) return emptyList()
        return Files.list(dir).use { s ->
            s.filter { it.extension == "txt" }.map { Entry(it.nameWithoutExtension, it, it.getLastModifiedTime().toMillis()) }.toList()
        }.sortedByDescending { it.modified }
    }

    /** Strips characters that aren't allowed in file names. */
    fun clean(name: String) = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "").take(48)

    fun exists(name: String) = dir.resolve("${clean(name)}.txt").exists()

    fun save(name: String, layout: DungeonLayout) {
        Files.createDirectories(dir)
        dir.resolve("${clean(name)}.txt").writeText(layout.serialize())
    }

    fun load(entry: Entry): DungeonLayout = DungeonLayout.deserialize(entry.file.readText())

    fun delete(entry: Entry) = Files.deleteIfExists(entry.file)
}
