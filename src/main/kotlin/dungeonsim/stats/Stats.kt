package dungeonsim.stats

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dungeonsim.DungeonSim
import dungeonsim.items.DungeonItem
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** SkyBlock stats, with the symbol and colour Hypixel uses for each. */
enum class Stat(val label: String, val symbol: String, val color: String, val key: String) {
    HEALTH("Health", "❤", "§c", "health"),
    DEFENSE("Defense", "❈", "§a", "defense"),
    TRUE_DEFENSE("True Defense", "❂", "§f", "true_defense"),
    STRENGTH("Strength", "❁", "§c", "strength"),
    CRIT_CHANCE("Crit Chance", "☣", "§9", "crit_chance"),
    CRIT_DAMAGE("Crit Damage", "☠", "§9", "crit_damage"),
    INTELLIGENCE("Intelligence", "✎", "§b", "intelligence"),
    SPEED("Speed", "✦", "§f", "speed"),
    ATTACK_SPEED("Bonus Attack Speed", "⚔", "§e", "attack_speed"),
    FEROCITY("Ferocity", "⫽", "§c", "ferocity"),
    ABILITY_DAMAGE("Ability Damage", "๑", "§c", "ability_damage"),
    HEALTH_REGEN("Health Regen", "❣", "§c", "health_regen"),
    DAMAGE("Damage", "❁", "§c", "damage"); // weapon damage, only on items

    fun format(v: Double) = "%,.0f".format(v) + if (this == CRIT_CHANCE || this == CRIT_DAMAGE || this == ATTACK_SPEED || this == ABILITY_DAMAGE) "%" else ""
}

typealias StatMap = Map<Stat, Double>

/** Stats on each dungeon item (Hypixel base values). Like on Hypixel, a weapon's stats only count while it's held. */
object ItemStats {
    val ITEMS: Map<DungeonItem, StatMap> = mapOf(
        DungeonItem.HYPERION to mapOf(Stat.DAMAGE to 260.0, Stat.STRENGTH to 150.0, Stat.INTELLIGENCE to 350.0, Stat.FEROCITY to 30.0),
        DungeonItem.TERMINATOR to mapOf(Stat.DAMAGE to 310.0, Stat.STRENGTH to 50.0, Stat.CRIT_DAMAGE to 250.0, Stat.ATTACK_SPEED to 40.0),
        DungeonItem.LAST_BREATH to mapOf(Stat.DAMAGE to 180.0, Stat.STRENGTH to 80.0, Stat.CRIT_DAMAGE to 60.0),
        DungeonItem.ICE_SPRAY_WAND to mapOf(Stat.DAMAGE to 120.0, Stat.INTELLIGENCE to 345.0),
        DungeonItem.ASPECT_OF_THE_VOID to mapOf(Stat.DAMAGE to 120.0, Stat.STRENGTH to 100.0),
        DungeonItem.SPIRIT_SCEPTRE to mapOf(Stat.DAMAGE to 180.0, Stat.INTELLIGENCE to 300.0),
        DungeonItem.GYROKINETIC_WAND to mapOf(Stat.DAMAGE to 50.0, Stat.INTELLIGENCE to 1200.0),
        DungeonItem.BONZO_STAFF to mapOf(Stat.DAMAGE to 160.0, Stat.INTELLIGENCE to 250.0),
        // Armour counts while worn.
        DungeonItem.DIAMOND_NECRON_HEAD to mapOf(Stat.HEALTH to 180.0, Stat.DEFENSE to 90.0, Stat.STRENGTH to 50.0, Stat.CRIT_DAMAGE to 50.0, Stat.INTELLIGENCE to 30.0),
        DungeonItem.SPIRIT_MASK to mapOf(Stat.HEALTH to 70.0, Stat.DEFENSE to 30.0, Stat.INTELLIGENCE to 30.0),
        DungeonItem.SKELETON_MASTER_CHESTPLATE to mapOf(Stat.HEALTH to 100.0, Stat.DEFENSE to 125.0, Stat.STRENGTH to 30.0),
        DungeonItem.NECRON_LEGGINGS to mapOf(Stat.HEALTH to 230.0, Stat.DEFENSE to 105.0, Stat.STRENGTH to 40.0, Stat.CRIT_DAMAGE to 30.0, Stat.INTELLIGENCE to 10.0),
        DungeonItem.MAXOR_BOOTS to mapOf(Stat.HEALTH to 90.0, Stat.DEFENSE to 55.0, Stat.STRENGTH to 20.0, Stat.CRIT_DAMAGE to 15.0, Stat.SPEED to 30.0, Stat.INTELLIGENCE to 10.0),
    )

    fun of(item: DungeonItem?): StatMap = item?.let { ITEMS[it] }.orEmpty()

    /** Lore lines in Hypixel's order and style ("Damage: +260", "Strength: +150"...). */
    fun lore(item: DungeonItem): List<String> {
        val stats = ITEMS[item] ?: return emptyList()
        return Stat.entries.filter { it in stats }.map { s ->
            val red = s == Stat.DAMAGE || s == Stat.STRENGTH || s == Stat.CRIT_CHANCE || s == Stat.CRIT_DAMAGE || s == Stat.ATTACK_SPEED || s == Stat.FEROCITY
            "§7${if (s == Stat.DAMAGE) "Damage" else s.label}: ${if (red) "§c" else "§a"}+${s.format(stats.getValue(s))}"
        }
    }
}

/**
 * The player's build: everything except the held weapon (armour, pet, accessories, skills, Catacombs boost...).
 * Read from config/dungeonsim/stats.json, written with defaults on first use so it can be edited to match a real
 * profile. The multipliers stand in for the bonuses this sim doesn't model piece by piece.
 */
class StatProfile(
    val base: StatMap,
    /** Additive damage bonus in % (combat level, enchantments like Sharpness / Power...). */
    val additiveMultiplier: Double,
    /** Multiplicative bonuses on melee and arrow damage (class passives, Catacombs boost, armour set bonuses...). */
    val weaponMultiplier: Double,
    /** Multiplicative bonuses on ability damage (Mage class, Catacombs boost...). */
    val abilityMultiplier: Double,
    /** % taken off every mana cost (Ultimate Wise, Mage cooldown perks...). */
    val manaCostReduction: Double,
    /** False turns mana costs off entirely. */
    val manaCosts: Boolean,
    /** SkyBlock damage a mob deals per point of its vanilla attack damage. */
    val mobDamageScale: Double,
) {
    companion object {
        private val DEFAULT_BASE = mapOf(
            Stat.HEALTH to 2500.0, Stat.DEFENSE to 600.0, Stat.TRUE_DEFENSE to 50.0, Stat.STRENGTH to 700.0,
            Stat.CRIT_CHANCE to 80.0, Stat.CRIT_DAMAGE to 450.0, Stat.INTELLIGENCE to 2500.0, Stat.SPEED to 400.0,
            Stat.ATTACK_SPEED to 50.0, Stat.FEROCITY to 0.0, Stat.ABILITY_DAMAGE to 40.0, Stat.HEALTH_REGEN to 100.0,
        )

        private val file get() = FabricLoader.getInstance().configDir.resolve("dungeonsim").resolve("stats.json")

        private fun defaults() = JsonObject().apply {
            addProperty("_comment", "Your build without the held weapon (weapon stats are added while it's held). Edit and restart the run.")
            val stats = JsonObject()
            DEFAULT_BASE.forEach { (s, v) -> stats.addProperty(s.key, v) }
            add("stats", stats)
            addProperty("additive_damage_multiplier", 400.0)
            addProperty("weapon_multiplier", 10.0)
            addProperty("ability_multiplier", 17.0)
            addProperty("mana_cost_reduction", 50.0)
            addProperty("mana_costs", true)
            addProperty("mob_damage_scale", 1000.0)
        }

        /** Loaded fresh each time a player joins a run, so edits apply without restarting the game. */
        fun load(): StatProfile {
            val json = try {
                if (!file.exists()) {
                    Files.createDirectories(file.parent)
                    file.writeText(GsonBuilder().setPrettyPrinting().create().toJson(defaults()))
                }
                JsonParser.parseString(file.readText()).asJsonObject
            } catch (e: Exception) {
                DungeonSim.LOGGER.warn("Couldn't read {}, using default stats", file, e)
                defaults()
            }
            val d = defaults()
            fun num(key: String) = (json[key] ?: d[key]).asDouble
            val stats = json.getAsJsonObject("stats") ?: JsonObject()
            val base = Stat.entries.filter { it != Stat.DAMAGE }.associateWith { s -> stats[s.key]?.asDouble ?: DEFAULT_BASE[s] ?: 0.0 }
            return StatProfile(
                base, num("additive_damage_multiplier"), num("weapon_multiplier"), num("ability_multiplier"),
                num("mana_cost_reduction"), (json["mana_costs"] ?: d["mana_costs"]).asBoolean, num("mob_damage_scale"),
            )
        }
    }
}
