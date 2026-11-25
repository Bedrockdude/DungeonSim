package dungeonsim.client

import dungeonsim.items.DungeonItem
import dungeonsim.items.Loadout
import dungeonsim.dungeon.LegacyText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/**
 * Hotbar setup: click a slot to select it, then click another slot to swap or an item below to put it there.
 * Right-click a slot to empty it. Slot 9 is fixed (SkyBlock Menu, then the Magical Map once the run starts).
 */
class LoadoutScreen(private val parent: Screen) : Screen(Component.literal("Inventory Setup")) {
    private val box = 22
    private var selected: Int? = null
    private var hotbarX = 0
    private var hotbarY = 0
    private var choicesX = 0
    private var choicesY = 0
    private var armorX = 0
    private var armorY = 0
    private var armorChoicesX = 0

    override fun init() {
        hotbarX = width / 2 - (9 * box) / 2
        hotbarY = height / 2 - 40
        choicesX = width / 2 - (Loadout.CHOICES.size * box) / 2
        choicesY = hotbarY + 50
        armorX = width / 2 - ((4 + Loadout.ARMOR_CHOICES.size) * box + 16) / 2
        armorY = choicesY + 50
        armorChoicesX = armorX + 4 * box + 16
        addRenderableWidget(Button.builder(Component.literal("Reset")) { Loadout.reset(); selected = null }
            .bounds(width / 2 - 104, height - 30, 100, 20).build())
        addRenderableWidget(Button.builder(Component.literal("Done")) { onClose() }
            .bounds(width / 2 + 4, height - 30, 100, 20).build())
    }

    private fun slotAt(mx: Double, my: Double, x0: Int, y0: Int, count: Int): Int? {
        if (my < y0 || my >= y0 + box || mx < x0) return null
        val i = ((mx - x0) / box).toInt()
        return i.takeIf { it < count }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.x(); val my = event.y()
        slotAt(mx, my, hotbarX, hotbarY, Loadout.SLOTS)?.let { i ->
            if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                Loadout.slots[i] = null; Loadout.save(); selected = null
            } else {
                val s = selected
                if (s == null || s == i) selected = if (s == i) null else i
                else {
                    val tmp = Loadout.slots[s]; Loadout.slots[s] = Loadout.slots[i]; Loadout.slots[i] = tmp
                    Loadout.save(); selected = null
                }
            }
            return true
        }
        slotAt(mx, my, choicesX, choicesY, Loadout.CHOICES.size)?.let { i ->
            val target = selected ?: Loadout.slots.indexOfFirst { it == null }.takeIf { it >= 0 } ?: return true
            val item = Loadout.CHOICES[i]
            // An item lives in one slot only: moving it empties its old slot.
            Loadout.slotOf(item)?.let { Loadout.slots[it] = null }
            Loadout.slots[target] = item
            Loadout.save(); selected = null
            return true
        }
        slotAt(mx, my, armorX, armorY, 4)?.let { i ->
            Loadout.armor[i] = null; Loadout.save()
            return true
        }
        slotAt(mx, my, armorChoicesX, armorY, Loadout.ARMOR_CHOICES.size)?.let { i ->
            Loadout.toggleArmor(Loadout.ARMOR_CHOICES[i])
            return true
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.fill(0, 0, width, height, 0xFF141517.toInt())
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.centeredText(font, title, width / 2, 14, 0xFFFFFFFF.toInt())
        graphics.centeredText(font, Component.literal("Click a slot, then another slot to swap or an item below to place it · Right-click empties"),
            width / 2, 30, 0xFF8A8D93.toInt())
        graphics.text(font, Component.literal("Hotbar"), hotbarX, hotbarY - 12, 0xFFFFFFFF.toInt(), false)
        for (i in 0 until 9) {
            val x = hotbarX + i * box
            val sel = i == selected
            graphics.fill(x, hotbarY, x + box - 2, hotbarY + box - 2, if (sel) 0xFF6B8CFF.toInt() else 0xFF2A2C31.toInt())
            graphics.fill(x + 1, hotbarY + 1, x + box - 3, hotbarY + box - 3, 0xFF1B1C1F.toInt())
            val item = if (i < Loadout.SLOTS) Loadout.slots[i] else DungeonItem.MAGICAL_MAP
            item?.let { drawItem(graphics, it, x + 2, hotbarY + 2) }
            graphics.text(font, "${i + 1}", x + 1, hotbarY + box, 0xFF5E6168.toInt(), false)
        }
        graphics.text(font, Component.literal("Items"), choicesX, choicesY - 12, 0xFFFFFFFF.toInt(), false)
        Loadout.CHOICES.forEachIndexed { i, item ->
            val x = choicesX + i * box
            val used = Loadout.slotOf(item) != null
            graphics.fill(x, choicesY, x + box - 2, choicesY + box - 2, if (used) 0xFF25352A.toInt() else 0xFF2A2C31.toInt())
            drawItem(graphics, item, x + 2, choicesY + 2)
        }
        graphics.text(font, Component.literal("Armor §8(click a piece to wear or remove it)"), armorX, armorY - 12, 0xFFFFFFFF.toInt(), false)
        for (i in 0 until 4) {
            val x = armorX + i * box
            graphics.fill(x, armorY, x + box - 2, armorY + box - 2, 0xFF2A2C31.toInt())
            graphics.fill(x + 1, armorY + 1, x + box - 3, armorY + box - 3, 0xFF1B1C1F.toInt())
            Loadout.armor[i]?.let { drawItem(graphics, it, x + 2, armorY + 2) }
        }
        Loadout.ARMOR_CHOICES.forEachIndexed { i, item ->
            val x = armorChoicesX + i * box
            val worn = item in Loadout.armor
            graphics.fill(x, armorY, x + box - 2, armorY + box - 2, if (worn) 0xFF25352A.toInt() else 0xFF2A2C31.toInt())
            drawItem(graphics, item, x + 2, armorY + 2)
        }
        // Tooltips with the item's name.
        val hovered = slotAt(mouseX.toDouble(), mouseY.toDouble(), hotbarX, hotbarY, 9)?.let { if (it < Loadout.SLOTS) Loadout.slots[it] else DungeonItem.MAGICAL_MAP }
            ?: slotAt(mouseX.toDouble(), mouseY.toDouble(), choicesX, choicesY, Loadout.CHOICES.size)?.let { Loadout.CHOICES[it] }
            ?: slotAt(mouseX.toDouble(), mouseY.toDouble(), armorX, armorY, 4)?.let { Loadout.armor[it] }
            ?: slotAt(mouseX.toDouble(), mouseY.toDouble(), armorChoicesX, armorY, Loadout.ARMOR_CHOICES.size)?.let { Loadout.ARMOR_CHOICES[it] }
        hovered?.let { graphics.setTooltipForNextFrame(dungeonsim.dungeon.LegacyText.of(it.displayName), mouseX, mouseY) }
        super.extractRenderState(graphics, mouseX, mouseY, a)
    }

    /**
     * Item components are only bound once registries load (i.e. in a world), so building an ItemStack on the title
     * screen throws. Fall back to a two-letter label there.
     */
    private fun drawItem(graphics: GuiGraphicsExtractor, item: DungeonItem, x: Int, y: Int) {
        val stack = runCatching { item.stack() }.getOrNull()
        if (stack != null) graphics.item(stack, x, y)
        else graphics.centeredText(font, LegacyText.of(item.displayName.take(2) + item.displayName.drop(2).take(2)), x + 8, y + 4, 0xFFFFFFFF.toInt())
    }

    override fun onClose() {
        minecraft.setScreen(parent)
    }

    override fun isPauseScreen() = false
}
