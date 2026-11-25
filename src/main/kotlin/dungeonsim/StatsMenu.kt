package dungeonsim

import dungeonsim.dungeon.LegacyText
import dungeonsim.items.DungeonItem
import dungeonsim.items.Loadout
import dungeonsim.stats.PlayerStats
import dungeonsim.stats.Stat
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemLore

/**
 * /stats: SkyBlock's equipment menu. Shows what is worn and the player's stats; clicking an armour piece in your own
 * inventory swaps it with whatever is worn in that slot, and clicking a worn piece takes it off.
 */
object StatsMenu {
    const val TITLE = "Stats and Equipment"
    private const val ROWS = 6
    private const val SIZE = ROWS * 9
    /** Where the worn helmet, chestplate, leggings and boots show, top to bottom. */
    private val ARMOR_AT = listOf(11, 20, 29, 38)
    private const val STATS_AT = 13
    private const val CLOSE_AT = 49

    private fun named(stack: ItemStack, name: String, lore: List<String> = emptyList()): ItemStack {
        stack.set(DataComponents.CUSTOM_NAME, LegacyText.of(name).withStyle { it.withItalic(false) })
        if (lore.isNotEmpty()) stack.set(DataComponents.LORE, ItemLore(lore.map { LegacyText.of(it).withStyle { s -> s.withItalic(false) } }))
        return stack
    }

    private fun fill(c: SimpleContainer, player: ServerPlayer) {
        for (i in 0 until SIZE) c.setItem(i, ItemStack(Items.BLACK_STAINED_GLASS_PANE).apply { set(DataComponents.CUSTOM_NAME, Component.literal(" ")) })
        for ((i, slot) in Loadout.ARMOR_SLOTS.withIndex()) {
            val worn = player.getItemBySlot(slot)
            c.setItem(ARMOR_AT[i], if (!worn.isEmpty) worn.copy() else named(
                ItemStack(Items.LIGHT_GRAY_STAINED_GLASS_PANE), "§7Empty ${slot.name.lowercase().replaceFirstChar { it.uppercase() }} Slot",
                listOf("§7Click an armor piece in your", "§7inventory to put it on."),
            ))
        }
        val stats = PlayerStats.stats(player)
        c.setItem(STATS_AT, named(ItemStack(Items.NETHER_STAR), "§aYour Stats", Stat.entries.mapNotNull { s ->
            stats[s]?.let { " ${s.color}${s.symbol} ${s.label} §f${s.format(it)}" }
        }))
        c.setItem(CLOSE_AT, named(ItemStack(Items.BARRIER), "§cClose"))
    }

    fun open(player: ServerPlayer) {
        val container = SimpleContainer(SIZE)
        fill(container, player)
        player.openMenu(SimpleMenuProvider({ id, inv, _ ->
            object : ChestMenu(MenuType.GENERIC_9x6, id, inv, container, ROWS) {
                override fun clicked(slot: Int, button: Int, type: ContainerInput, p: Player) {
                    val sp = p as? ServerPlayer ?: return
                    when {
                        slot == CLOSE_AT -> return sp.closeContainer()
                        // A worn piece: take it off, if there is room for it.
                        slot in ARMOR_AT -> {
                            val es = Loadout.ARMOR_SLOTS[ARMOR_AT.indexOf(slot)]
                            val worn = sp.getItemBySlot(es)
                            if (!worn.isEmpty && sp.inventory.freeSlot >= 0) {
                                sp.setItemSlot(es, ItemStack.EMPTY)
                                sp.inventory.add(worn.copy())
                            }
                        }
                        // The player's own inventory: an armour piece swaps with what is worn in its slot.
                        slot in SIZE until slots.size -> {
                            val s = slots[slot]
                            val stack = s.item
                            val es = DungeonItem.of(stack)?.armorSlot
                            if (es != null) {
                                val worn = sp.getItemBySlot(es).copy()
                                sp.setItemSlot(es, stack.copy())
                                s.set(worn)
                                sp.level().playSound(null, sp.blockPosition(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 1f, 1f)
                            }
                        }
                    }
                    fill(container, sp)
                    broadcastFullState()
                }
                override fun quickMoveStack(p: Player, index: Int) = ItemStack.EMPTY
            }
        }, Component.literal(TITLE)))
    }
}
