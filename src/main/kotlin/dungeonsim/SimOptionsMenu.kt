package dungeonsim

import dungeonsim.dungeon.MobHealth
import dungeonsim.dungeon.LegacyText
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemLore

/** /dungeonsim options: a chest of clickable toggles for [SimOptions]. */
object SimOptionsMenu {
    private val optionSlots = mapOf(
        SimOptions.Option.MOB_SPAWNS to 10,
        SimOptions.Option.INFINITE_HEALTH to 12,
        SimOptions.Option.INFINITE_MANA to 14,
        SimOptions.Option.INFINITE_CHARGES to 16,
        SimOptions.Option.DOOR_TEST to 22,
    )
    private val icons = mapOf(
        SimOptions.Option.MOB_SPAWNS to Items.ZOMBIE_HEAD,
        SimOptions.Option.INFINITE_HEALTH to Items.GOLDEN_APPLE,
        SimOptions.Option.INFINITE_MANA to Items.LAPIS_LAZULI,
        SimOptions.Option.INFINITE_CHARGES to Items.DIAMOND_PICKAXE,
        SimOptions.Option.DOOR_TEST to Items.IRON_DOOR,
    )

    /** Flips an option and applies side effects (turning spawns off clears mobs already in the dungeon). */
    fun toggle(o: SimOptions.Option) {
        SimOptions[o] = !SimOptions[o]
        if (o == SimOptions.Option.MOB_SPAWNS && !SimOptions.mobSpawns) {
            val d = DungeonSim.dungeon ?: return
            for (e in d.level.allEntities.toList()) {
                if (e is LivingEntity && d.tagged(e) && MobHealth.isTracked(e)) e.discard()
            }
        }
    }

    private fun icon(o: SimOptions.Option): ItemStack {
        val on = SimOptions[o]
        val st = ItemStack(icons.getValue(o))
        st.set(DataComponents.CUSTOM_NAME, LegacyText.of("${if (on) "§a" else "§c"}${o.label}"))
        st.set(DataComponents.LORE, ItemLore(listOf(
            LegacyText.of("§7Currently: ${if (on) "§aON" else "§cOFF"}"),
            LegacyText.of("§eClick to toggle!"),
        )))
        if (on) st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        return st
    }

    private fun fill(c: SimpleContainer) {
        for (i in 0 until c.containerSize) c.setItem(i, ItemStack(Items.GRAY_STAINED_GLASS_PANE).apply { set(DataComponents.CUSTOM_NAME, Component.literal(" ")) })
        optionSlots.forEach { (o, slot) -> c.setItem(slot, icon(o)) }
    }

    fun open(player: ServerPlayer) {
        val container = SimpleContainer(27)
        fill(container)
        player.openMenu(SimpleMenuProvider({ id, inv, _ ->
            object : ChestMenu(MenuType.GENERIC_9x3, id, inv, container, 3) {
                override fun clicked(slot: Int, button: Int, type: ContainerInput, p: Player) {
                    optionSlots.entries.firstOrNull { it.value == slot }?.let { toggle(it.key); fill(container) }
                    broadcastFullState()
                }
                override fun quickMoveStack(p: Player, index: Int) = ItemStack.EMPTY
            }
        }, Component.literal("DungeonSim Options")))
    }
}
