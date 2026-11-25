package dungeonsim.items

import net.fabricmc.loader.api.FabricLoader
import net.minecraft.world.entity.EquipmentSlot
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Which dungeon item goes in hotbar slots 1-8 (slot 9 is always the SkyBlock Menu / Magical Map, where Hypixel and
 * map mods expect it) and which armour is worn. Set up from the main menu; client and integrated server share it since
 * they run in one JVM.
 */
object Loadout {
    const val SLOTS = 8

    /** Armour slots in [armor] order: helmet, chestplate, leggings, boots. */
    val ARMOR_SLOTS = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)

    val DEFAULT: List<DungeonItem?> = listOf(
        DungeonItem.HYPERION, DungeonItem.ASPECT_OF_THE_VOID, DungeonItem.ENDER_PEARL, DungeonItem.SUPERBOOM_TNT,
        DungeonItem.SPIRIT_SCEPTRE, DungeonItem.TACTICAL_INSERTION, DungeonItem.TERMINATOR, DungeonItem.DUNGEONBREAKER,
    )

    /** No armour by default: the stat profile already stands in for a full build. */
    val DEFAULT_ARMOR: List<DungeonItem?> = listOf(null, null, null, null)

    /**
     * Items that can go in the hotbar (the menu/map are handled separately). Armour is allowed too: a piece carried
     * there can be swapped on with /stats.
     */
    val CHOICES = DungeonItem.entries.filter { it != DungeonItem.SKYBLOCK_MENU && it != DungeonItem.MAGICAL_MAP }

    val ARMOR_CHOICES = DungeonItem.entries.filter { it.armorSlot != null }

    private val file get() = FabricLoader.getInstance().configDir.resolve("dungeonsim_loadout.txt")

    val slots: MutableList<DungeonItem?>
    val armor: MutableList<DungeonItem?>

    init {
        // "hotbar,csv|armour,csv"; files from before armour existed have no '|'.
        val text = runCatching { if (file.exists()) file.readText().trim() else null }.getOrNull()
        val parts = text?.split('|')
        slots = parts?.get(0)?.let { parse(it, CHOICES, SLOTS) } ?: DEFAULT.toMutableList()
        armor = parts?.getOrNull(1)?.let { parse(it, ARMOR_CHOICES, 4) } ?: DEFAULT_ARMOR.toMutableList()
        for (i in armor.indices) if (armor[i]?.armorSlot != ARMOR_SLOTS[i]) armor[i] = null
    }

    private fun parse(csv: String, choices: List<DungeonItem>, size: Int): MutableList<DungeonItem?> {
        val l = csv.split(',').map { n -> choices.firstOrNull { it.name == n.trim() } }
        return MutableList(size) { l.getOrNull(it) }
    }

    fun save() {
        runCatching { file.writeText(slots.joinToString(",") { it?.name ?: "EMPTY" } + "|" + armor.joinToString(",") { it?.name ?: "EMPTY" }) }
    }

    fun reset() {
        for (i in 0 until SLOTS) slots[i] = DEFAULT[i]
        for (i in armor.indices) armor[i] = DEFAULT_ARMOR[i]
        save()
    }

    fun slotOf(item: DungeonItem) = slots.indexOf(item).takeIf { it >= 0 }

    /** Puts on (or, if already worn, takes off) an armour piece. */
    fun toggleArmor(item: DungeonItem) {
        val i = ARMOR_SLOTS.indexOf(item.armorSlot ?: return)
        armor[i] = if (armor[i] == item) null else item
        save()
    }
}
