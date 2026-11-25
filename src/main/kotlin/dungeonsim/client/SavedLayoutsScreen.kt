package dungeonsim.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Save the dungeon being edited under a name, or load / play / delete one saved earlier.
 * Loading replaces the editor's layout; Play starts it straight away.
 */
class SavedLayoutsScreen(private val parent: DungeonEditorScreen) : Screen(Component.literal("Saved Dungeons")) {
    private lateinit var nameBox: EditBox
    private var entries = SavedLayouts.list()
    private var scroll = 0
    private var confirmDelete: SavedLayouts.Entry? = null
    private var status = Component.literal("")
    private var statusColor = 0xFF9A9A9A.toInt()
    private val rowH = 24
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm")

    private val listTop get() = 64
    private val visibleRows get() = maxOf(1, (height - listTop - 40) / rowH)
    private val rowW get() = minOf(420, width - 32)
    private val rowX get() = (width - rowW) / 2

    override fun init() {
        val name = if (::nameBox.isInitialized) nameBox.value else ""
        nameBox = EditBox(font, rowX, 30, rowW - 84, 20, Component.literal("Name"))
        nameBox.setHint(Component.literal("Name this dungeon"))
        nameBox.setMaxLength(48)
        nameBox.value = name
        addRenderableWidget(nameBox)
        addRenderableWidget(Button.builder(Component.literal("Save")) { save() }.bounds(rowX + rowW - 80, 30, 80, 20).build())

        scroll = scroll.coerceIn(0, maxOf(0, entries.size - visibleRows))
        entries.drop(scroll).take(visibleRows).forEachIndexed { i, e ->
            val y = listTop + i * rowH
            var x = rowX + rowW
            fun button(label: String, w: Int, action: () -> Unit) {
                x -= w
                addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(x, y, w, 20).build())
                x -= 4
            }
            if (confirmDelete === e) {
                button("Cancel", 50) { confirmDelete = null; rebuildWidgets() }
                button("§cDelete!", 56) { SavedLayouts.delete(e); confirmDelete = null; refresh("Deleted ${e.name}.") }
            } else {
                button("Delete", 50) { confirmDelete = e; rebuildWidgets() }
                button("Play", 40) { play(e) }
                button("Load", 40) { load(e) }
            }
        }
        addRenderableWidget(Button.builder(Component.literal("Back")) { onClose() }.bounds(width / 2 - 50, height - 28, 100, 20).build())
    }

    private fun setStatus(text: String, error: Boolean = false) {
        status = Component.literal(text)
        statusColor = if (error) 0xFFFF6B6B.toInt() else 0xFF9A9A9A.toInt()
    }

    private fun refresh(message: String) {
        entries = SavedLayouts.list()
        setStatus(message)
        rebuildWidgets()
    }

    private fun save() {
        val name = SavedLayouts.clean(nameBox.value)
        if (name.isEmpty()) return setStatus("Type a name first.", true)
        if (DungeonSimClient.layout.rooms.isEmpty()) return setStatus("The grid is empty, there's nothing to save.", true)
        val replaced = SavedLayouts.exists(name)
        runCatching { SavedLayouts.save(name, DungeonSimClient.layout) }
            .onSuccess { refresh(if (replaced) "Overwrote $name." else "Saved $name.") }
            .onFailure { setStatus("Couldn't save: ${it.message}", true) }
    }

    private fun load(e: SavedLayouts.Entry): Boolean {
        val layout = runCatching { SavedLayouts.load(e) }.getOrElse { setStatus("Couldn't load ${e.name}: ${it.message}", true); return false }
        DungeonSimClient.layout = layout
        nameBox.value = e.name
        setStatus("Loaded ${e.name} (${layout.rooms.size} rooms).")
        return true
    }

    private fun play(e: SavedLayouts.Entry) {
        if (!load(e)) return
        DungeonSimClient.layout.validate()?.let { return setStatus(it, true) }
        DungeonSimClient.play(minecraft, DungeonSimClient.layout.copy(), parent)
    }

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        val max = maxOf(0, entries.size - visibleRows)
        val next = (scroll - scrollY.toInt()).coerceIn(0, max)
        if (next != scroll) { scroll = next; rebuildWidgets() }
        return true
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.fill(0, 0, width, height, 0xFF141517.toInt())
        graphics.fillGradient(0, 0, width, height / 2, 0xFF1D1F22.toInt(), 0xFF141517.toInt())
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.centeredText(font, title, width / 2, 10, 0xFFFFFFFF.toInt())
        if (entries.isEmpty()) graphics.centeredText(font, Component.literal("No saved dungeons yet."), width / 2, listTop + 6, 0xFF9A9A9A.toInt())
        entries.drop(scroll).take(visibleRows).forEachIndexed { i, e ->
            val y = listTop + i * rowH
            graphics.fill(rowX - 4, y - 2, rowX + rowW + 4, y + rowH - 2, if (i % 2 == 0) 0x40FFFFFF else 0x20FFFFFF)
            graphics.text(font, Component.literal(e.name), rowX, y + 2, 0xFFFFFFFF.toInt(), false)
            graphics.text(font, Component.literal(dateFormat.format(Date(e.modified))), rowX, y + 12, 0xFF7A7A7A.toInt(), false)
        }
        graphics.text(font, status, rowX, 54, statusColor, false)
        super.extractRenderState(graphics, mouseX, mouseY, a)
    }

    override fun onClose() {
        minecraft.setScreen(parent)
    }

    override fun isPauseScreen() = false
}
