package dungeonsim.client

import dungeonsim.data.RoomInfo
import dungeonsim.data.RoomRegistry
import dungeonsim.data.RoomType
import dungeonsim.layout.DoorSlot
import dungeonsim.layout.DoorType
import dungeonsim.layout.DungeonLayout
import dungeonsim.layout.GRID
import dungeonsim.layout.PlacedRoom
import dungeonsim.layout.cellIndex
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/**
 * The "Dungeon Maker" screen: a 6x6 grid on the left, a searchable room list on the right,
 * drag rooms from the list onto the grid, click the gaps between rooms to set doors.
 */
class DungeonEditorScreen(private val parent: Screen) : Screen(Component.literal("Dungeon Maker")) {
    private val layout get() = DungeonSimClient.layout

    // Layout (computed in init)
    private var gridX = 0
    private var gridY = 0
    private var cell = 40
    private var listX = 0
    private var listY = 0
    private var listW = 0
    private var listH = 0
    private val rowH = 26

    private lateinit var search: EditBox
    private lateinit var filterButton: Button
    private var filter: RoomType? = null
    private var scroll = 0.0
    private var status = Component.literal("Drag rooms from the list onto the grid, or press Generate.")
    private var statusColor = 0xFF9A9A9A.toInt()

    private var filtered: List<RoomInfo> = emptyList()

    /** Room currently held by the mouse. Offsets are relative to the grabbed cell. */
    private class Drag(val info: RoomInfo, var offsets: List<Pair<Int, Int>>, val original: PlacedRoom?)
    private var drag: Drag? = null

    override fun init() {
        val panelTop = 28
        val bottomBar = 50
        val avail = height - panelTop - bottomBar
        val gridSize = minOf(avail, (width * 0.46).toInt())
        cell = maxOf(12, gridSize / GRID)
        val total = cell * GRID
        val gap = 16
        val totalW = total + gap + maxOf(160, minOf(260, width - total - gap - 40))
        gridX = (width - totalW) / 2
        gridY = panelTop
        listX = gridX + total + gap
        listW = totalW - total - gap
        listY = gridY + 24
        listH = total - 24

        search = EditBox(font, listX, panelTop, listW - 74, 18, Component.literal("Search"))
        search.setHint(Component.literal("Search rooms, kinds or shapes"))
        search.setResponder { refilter() }
        addRenderableWidget(search)

        filterButton = Button.builder(filterLabel()) {
            val types = listOf(null) + RoomType.entries.filter { it != RoomType.RARE }
            filter = types[(types.indexOf(filter) + 1) % types.size]
            filterButton.message = filterLabel()
            refilter()
        }.bounds(listX + listW - 70, panelTop - 1, 70, 20).build()
        addRenderableWidget(filterButton)

        val by = height - 24
        val bw = 58
        val buttons = listOf(
            "Back" to { onClose() },
            "Clear" to { layout.clear(); setStatus("Cleared the grid.") },
            "Generate" to { generate() },
            "Saved..." to { minecraft.setScreen(SavedLayoutsScreen(this)) },
            "Inventory" to { minecraft.setScreen(LoadoutScreen(this)) },
            "Options" to { minecraft.setScreen(OptionsScreen(this)) },
            "Auto Start" to { layout.autoStart = !layout.autoStart; rebuildWidgets() },
            "Route Studio" to { (RouteStudio.current() ?: DungeonLayout.studioRooms().firstOrNull())?.let(RouteStudio::start) },
            "Boss: P5" to { playBoss("p5") },
            "Play" to { play() },
        )
        val startX = width / 2 - (buttons.size * (bw + 6) - 6) / 2
        buttons.forEachIndexed { i, (label, action) ->
            val text = if (label == "Auto Start") "Auto Start: ${if (layout.autoStart) "ON" else "OFF"}" else label
            addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(startX + i * (bw + 6), by, bw, 20).build())
        }
        refilter()
    }

    private fun filterLabel() = Component.literal(if (filter == null) "Filter: All" else "Filter: ${filter!!.label}")

    private fun refilter() {
        val q = if (::search.isInitialized) search.value.trim().lowercase() else ""
        filtered = RoomRegistry.rooms.filter { r ->
            (filter == null || r.type == filter) &&
                (q.isEmpty() || r.name.lowercase().contains(q) || r.type.id.contains(q) || r.shape.label.lowercase().contains(q) || r.shape.id.lowercase().contains(q))
        }
        scroll = scroll.coerceIn(0.0, maxScroll())
    }

    private fun maxScroll() = maxOf(0.0, (filtered.size * rowH - listH).toDouble())

    private fun setStatus(text: String, error: Boolean = false) {
        status = Component.literal(text)
        statusColor = if (error) 0xFFFF6B6B.toInt() else 0xFF9A9A9A.toInt()
    }

    private fun generate() {
        try {
            DungeonSimClient.layout = DungeonLayout.generate()
            setStatus("Drew a dungeon of ${layout.rooms.size} rooms.")
        } catch (e: Exception) {
            setStatus("Failed to generate: ${e.message}", true)
        }
    }

    private fun play() {
        val error = layout.validate()
        if (error != null) {
            setStatus(error, true)
            return
        }
        DungeonSimClient.play(minecraft, layout.copy(), this)
    }

    /** Boss practice: plays the layout on the grid (or a generated one if it isn't playable) and drops straight into [phase]. */
    private fun playBoss(phase: String) {
        val base = if (layout.rooms.isNotEmpty() && layout.validate() == null) layout.copy() else DungeonLayout.generate()
        base.boss = phase
        DungeonSimClient.play(minecraft, base, this)
    }

    override fun onClose() {
        minecraft.setScreen(parent)
    }

    // ------------------------------------------------------------------------------------------------ geometry

    private fun cellAt(mx: Double, my: Double): Int? {
        val cx = Math.floor((mx - gridX) / cell).toInt()
        val cz = Math.floor((my - gridY) / cell).toInt()
        return if (cx in 0 until GRID && cz in 0 until GRID) cellIndex(cx, cz) else null
    }

    /** Door slot under the mouse: the gap strip between two cells. */
    private fun slotAt(mx: Double, my: Double): DoorSlot? {
        val lx = mx - gridX
        val ly = my - gridY
        if (lx < 0 || ly < 0 || lx >= cell * GRID || ly >= cell * GRID) return null
        val cx = (lx / cell).toInt()
        val cz = (ly / cell).toInt()
        val fx = lx - cx * cell
        val fy = ly - cz * cell
        val edge = maxOf(5, cell / 6)
        return when {
            fx >= cell - edge && cx < GRID - 1 -> DoorSlot.of(cellIndex(cx, cz), cellIndex(cx + 1, cz))
            fx < edge && cx > 0 -> DoorSlot.of(cellIndex(cx, cz), cellIndex(cx - 1, cz))
            fy >= cell - edge && cz < GRID - 1 -> DoorSlot.of(cellIndex(cx, cz), cellIndex(cx, cz + 1))
            fy < edge && cz > 0 -> DoorSlot.of(cellIndex(cx, cz), cellIndex(cx, cz - 1))
            else -> null
        }
    }

    private fun dropCells(mx: Double, my: Double, d: Drag): List<Int>? {
        val base = cellAt(mx, my) ?: return null
        val bx = base % GRID
        val bz = base / GRID
        val cells = d.offsets.map { (ox, oz) -> bx + ox to bz + oz }
        if (cells.any { (x, z) -> x !in 0 until GRID || z !in 0 until GRID }) return null
        return cells.map { (x, z) -> cellIndex(x, z) }
    }

    private fun rotate(offsets: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val r = offsets.map { (x, z) -> -z to x }
        val mx = r.minOf { it.first }
        val mz = r.minOf { it.second }
        return r.map { (x, z) -> x - mx to z - mz }
    }

    // ------------------------------------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.x()
        val my = event.y()
        val button = event.button()

        if (drag != null && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            drag!!.offsets = rotate(drag!!.offsets)
            grabShift = 0 to 0
            return true
        }
        if (super.mouseClicked(event, doubleClick)) return true

        // Room list
        if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            val idx = ((my - listY + scroll) / rowH).toInt()
            val info = filtered.getOrNull(idx) ?: return true
            drag = Drag(info, info.shape.cells, null)
            return true
        }

        // Grid
        val slot = slotAt(mx, my)
        if (slot != null) {
            val ra = layout.roomAt(slot.a)
            val rb = layout.roomAt(slot.b)
            if (ra != null && rb != null && ra !== rb) {
                val order = listOf(null, DoorType.NORMAL, DoorType.WITHER, DoorType.BLOOD)
                val current = layout.doors[slot]?.let { if (it == DoorType.ENTRANCE) DoorType.NORMAL else it }
                val next = if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) null else order[(order.indexOf(current) + 1) % order.size]
                if (next != null && !layout.doorAllowed(slot)) {
                    setStatus("That room has no opening on that side.", true)
                    return true
                }
                if (next == null) layout.doors.remove(slot) else layout.doors[slot] = next
                setStatus(if (next == null) "Removed door." else "Door set to ${next.name.lowercase()}.")
                return true
            }
        }
        val c = cellAt(mx, my) ?: return false
        val room = layout.roomAt(c) ?: return false
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            layout.remove(room)
            setStatus("Removed ${room.info.name}.")
            return true
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            val gx = c % GRID
            val gz = c / GRID
            val offsets = room.cells.map { it % GRID - gx to it / GRID - gz }
            val mx0 = offsets.minOf { it.first }
            val mz0 = offsets.minOf { it.second }
            // Keep the grabbed cell under the cursor: offsets relative to the grabbed cell, then normalise below.
            drag = Drag(room.info, offsets.map { (x, z) -> x - mx0 to z - mz0 }, room)
            grabShift = -mx0 to -mz0
            layout.remove(room)
            return true
        }
        return false
    }

    /** Where in the dragged shape the cursor is, so dragging a placed room doesn't jump. */
    private var grabShift = 0 to 0

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val d = drag
        if (d != null && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            drag = null
            val cells = dropCellsShifted(event.x(), event.y(), d)
            if (cells != null && layout.canPlace(cells)) {
                layout.place(d.info, cells)
                // Restore doors the room had when it was picked up, where they still make sense.
                setStatus("Placed ${d.info.name}.")
            } else if (d.original != null) {
                if (layout.canPlace(d.original.cells)) layout.place(d.info, d.original.cells)
                setStatus("Can't place there.", true)
            } else if (cells != null) {
                setStatus("Can't place there, it overlaps another room.", true)
            }
            grabShift = 0 to 0
            return true
        }
        return super.mouseReleased(event)
    }

    private fun dropCellsShifted(mx: Double, my: Double, d: Drag): List<Int>? {
        val (sx, sz) = grabShift
        return dropCells(mx - sx * cell, my - sz * cell, d)
    }

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        if (x >= listX && x < listX + listW && y >= listY && y < listY + listH) {
            scroll = (scroll - scrollY * rowH).coerceIn(0.0, maxScroll())
            return true
        }
        return super.mouseScrolled(x, y, scrollX, scrollY)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (drag != null && event.key() == GLFW.GLFW_KEY_R) {
            drag!!.offsets = rotate(drag!!.offsets)
            grabShift = 0 to 0
            return true
        }
        return super.keyPressed(event)
    }

    // ------------------------------------------------------------------------------------------------ rendering

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.fill(0, 0, width, height, 0xFF141517.toInt())
        graphics.fillGradient(0, 0, width, height / 2, 0xFF1D1F22.toInt(), 0xFF141517.toInt())
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.centeredText(font, title, width / 2, 10, 0xFFFFFFFF.toInt())
        drawGrid(graphics, mouseX, mouseY)
        drawList(graphics, mouseX, mouseY)
        graphics.text(font, status, gridX, gridY + cell * GRID + 4, statusColor, false)
        graphics.text(font, Component.literal("Right-click/R rotates while dragging · Click gaps for doors · Right-click removes"),
            gridX, height - 36, 0xFF5E6168.toInt(), false)
        super.extractRenderState(graphics, mouseX, mouseY, a)
        drawDrag(graphics, mouseX, mouseY)
    }

    private fun cellRect(c: Int): IntArray {
        val x = gridX + (c % GRID) * cell
        val y = gridY + (c / GRID) * cell
        return intArrayOf(x, y)
    }

    private fun drawGrid(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val total = cell * GRID
        g.fill(gridX - 4, gridY - 4, gridX + total + 4, gridY + total + 4, 0xFF1B1C1F.toInt())
        val pad = maxOf(2, cell / 10)
        for (c in 0 until GRID * GRID) {
            val (x, y) = cellRect(c).let { it[0] to it[1] }
            g.fill(x + pad, y + pad, x + cell - pad, y + cell - pad, 0xFF232529.toInt())
        }
        for (room in layout.rooms) drawRoom(g, room, room.type.color, pad)

        // Doors
        val dw = maxOf(4, cell / 4)
        for ((slot, type) in layout.doors) {
            val color = when (type) {
                DoorType.NORMAL, DoorType.ENTRANCE -> 0xFF8E6A44.toInt()
                DoorType.WITHER -> 0xFF0B0B0B.toInt()
                DoorType.BLOOD -> 0xFFD12A2A.toInt()
            }
            drawDoor(g, slot, color, dw, pad)
        }

        // Hovered door slot
        if (drag == null) {
            val slot = slotAt(mouseX.toDouble(), mouseY.toDouble())
            if (slot != null) {
                val ra = layout.roomAt(slot.a)
                val rb = layout.roomAt(slot.b)
                if (ra != null && rb != null && ra !== rb) drawDoor(g, slot, 0x80FFFFFF.toInt(), dw, pad)
            }
        }

        // Labels
        for (room in layout.rooms) {
            val xs = room.cells.map { it % GRID }
            val zs = room.cells.map { it / GRID }
            var cx = gridX + (xs.min() + xs.max() + 1) * cell / 2
            var cy = gridY + (zs.min() + zs.max() + 1) * cell / 2
            if (room.cells.size == 3 && xs.toSet().size == 2 && zs.toSet().size == 2) {
                // L room: label the corner cell
                val corner = room.cells.first { a -> room.cells.all { b -> Math.abs(a % GRID - b % GRID) + Math.abs(a / GRID - b / GRID) <= 1 } }
                cx = gridX + (corner % GRID) * cell + cell / 2
                cy = gridY + (corner / GRID) * cell + cell / 2
            }
            val maxW = (xs.max() - xs.min() + 1) * cell - 6
            var name = room.info.name
            while (font.width(name) > maxW && name.length > 3) name = name.dropLast(2) + "…"
            g.centeredText(font, name, cx, cy - 4, 0xFFFFFFFF.toInt())
        }
    }

    private fun drawRoom(g: GuiGraphicsExtractor, room: PlacedRoom, color: Int, pad: Int) = drawCells(g, room.cells, color, pad)

    private fun drawCells(g: GuiGraphicsExtractor, cells: List<Int>, color: Int, pad: Int) {
        for (c in cells) {
            val x = gridX + (c % GRID) * cell
            val y = gridY + (c / GRID) * cell
            g.fill(x + pad, y + pad, x + cell - pad, y + cell - pad, color)
            if ((c % GRID) < GRID - 1 && (c + 1) in cells) g.fill(x + cell - pad, y + pad, x + cell + pad, y + cell - pad, color)
            if ((c + GRID) in cells) g.fill(x + pad, y + cell - pad, x + cell - pad, y + cell + pad, color)
            if ((c % GRID) < GRID - 1 && (c + 1) in cells && (c + GRID) in cells && (c + GRID + 1) in cells) {
                g.fill(x + cell - pad, y + cell - pad, x + cell + pad, y + cell + pad, color)
            }
        }
    }

    private fun drawDoor(g: GuiGraphicsExtractor, slot: DoorSlot, color: Int, dw: Int, pad: Int) {
        val ax = gridX + slot.ax * cell
        val ay = gridY + slot.az * cell
        if (slot.horizontal) {
            val x = ax + cell
            val y = ay + cell / 2
            g.fill(x - pad - 2, y - dw / 2, x + pad + 2, y + dw / 2, color)
        } else {
            val x = ax + cell / 2
            val y = ay + cell
            g.fill(x - dw / 2, y - pad - 2, x + dw / 2, y + pad + 2, color)
        }
    }

    private fun drawList(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        g.fill(listX - 2, listY - 2, listX + listW + 2, listY + listH + 2, 0xFF1B1C1F.toInt())
        g.enableScissor(listX, listY, listX + listW, listY + listH)
        val first = (scroll / rowH).toInt()
        val visible = listH / rowH + 2
        for (i in first until minOf(filtered.size, first + visible)) {
            val info = filtered[i]
            val y = listY + i * rowH - scroll.toInt()
            val hovered = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + rowH - 2 && mouseY >= listY && mouseY < listY + listH
            val used = layout.rooms.any { it.info.name == info.name }
            g.fill(listX, y, listX + listW - 4, y + rowH - 3, if (hovered) 0xFF34373D.toInt() else 0xFF25272B.toInt())
            g.fill(listX, y, listX + 3, y + rowH - 3, info.type.color)
            g.text(font, info.name, listX + 8, y + 4, if (used) 0xFF7FDB7F.toInt() else 0xFFFFFFFF.toInt(), false)
            g.text(font, "${info.type.label} · ${info.shape.label} · ${info.secrets} secret${if (info.secrets == 1) "" else "s"}", listX + 8, y + 14, 0xFF8A8D93.toInt(), false)
        }
        g.disableScissor()
        // Scrollbar
        val max = maxScroll()
        if (max > 0) {
            val barH = maxOf(20, (listH * listH / (filtered.size * rowH)))
            val barY = listY + ((listH - barH) * (scroll / max)).toInt()
            g.fill(listX + listW - 3, barY, listX + listW, barY + barH, 0xFF5E6168.toInt())
        }
        if (filtered.isEmpty()) g.centeredText(font, "No rooms match", listX + listW / 2, listY + 10, 0xFF8A8D93.toInt())
    }

    private fun drawDrag(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val d = drag ?: return
        val pad = maxOf(2, cell / 10)
        val cells = dropCellsShifted(mouseX.toDouble(), mouseY.toDouble(), d)
        if (cells != null) {
            val ok = layout.canPlace(cells)
            val color = if (ok) (d.info.type.color and 0x00FFFFFF) or 0xA0000000.toInt() else 0xA0C03030.toInt()
            drawCells(g, cells, color, pad)
        }
        g.text(font, d.info.name, mouseX + 8, mouseY + 4, 0xFFFFFFFF.toInt(), true)
    }

    override fun isPauseScreen() = false
}
