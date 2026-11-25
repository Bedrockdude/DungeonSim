package dungeonsim

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Practice toggles, saved to config/dungeonsim/options.json and changed with /dungeonsim options.
 * They apply immediately; mob spawning only affects rooms that haven't spawned yet.
 */
object SimOptions {
    enum class Option(val key: String, val label: String) {
        MOB_SPAWNS("mob_spawns", "Enemy Spawns"),
        INFINITE_HEALTH("infinite_health", "Infinite Health"),
        INFINITE_MANA("infinite_mana", "Infinite Mana"),
        INFINITE_CHARGES("infinite_charges", "Infinite Dungeonbreaker Charges"),
        DOOR_TEST("door_test", "Door Test"),
    }

    private val defaults = mapOf(Option.MOB_SPAWNS to true, Option.INFINITE_HEALTH to false, Option.INFINITE_MANA to false, Option.INFINITE_CHARGES to false, Option.DOOR_TEST to false)
    private val values = HashMap(defaults)
    private var loaded = false

    private val file get() = FabricLoader.getInstance().configDir.resolve("dungeonsim").resolve("options.json")

    operator fun get(o: Option): Boolean {
        if (!loaded) load()
        return values.getValue(o)
    }

    operator fun set(o: Option, v: Boolean) {
        if (!loaded) load()
        values[o] = v
        save()
    }

    val mobSpawns get() = this[Option.MOB_SPAWNS]
    val infiniteHealth get() = this[Option.INFINITE_HEALTH]
    val infiniteMana get() = this[Option.INFINITE_MANA]
    val infiniteCharges get() = this[Option.INFINITE_CHARGES]
    /** No keys drop; wither/blood doors open after [Door.TEST_CLICKS] clicks instead. */
    val doorTest get() = this[Option.DOOR_TEST]

    private fun load() {
        loaded = true
        try {
            if (!file.exists()) return save()
            val json = JsonParser.parseString(file.readText()).asJsonObject
            Option.entries.forEach { o -> json[o.key]?.let { values[o] = it.asBoolean } }
        } catch (e: Exception) {
            DungeonSim.LOGGER.warn("Couldn't read {}, using default options", file, e)
        }
    }

    private fun save() {
        try {
            Files.createDirectories(file.parent)
            val json = JsonObject()
            Option.entries.forEach { o -> json.addProperty(o.key, values.getValue(o)) }
            file.writeText(GsonBuilder().setPrettyPrinting().create().toJson(json))
        } catch (e: Exception) {
            DungeonSim.LOGGER.warn("Couldn't write {}", file, e)
        }
    }
}
