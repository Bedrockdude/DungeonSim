package dungeonsim.client

import dungeonsim.SimOptions
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Practice toggles from [SimOptions], reachable from the Dungeon Sim menu. */
class OptionsScreen(private val parent: Screen) : Screen(Component.literal("Dungeon Sim Options")) {
    override fun init() {
        SimOptions.Option.entries.forEachIndexed { i, o ->
            addRenderableWidget(Button.builder(label(o)) { b -> SimOptions[o] = !SimOptions[o]; b.message = label(o) }
                .bounds(width / 2 - 110, height / 2 - 50 + i * 24, 220, 20).build())
        }
        addRenderableWidget(Button.builder(Component.literal("Done")) { onClose() }
            .bounds(width / 2 - 50, height - 30, 100, 20).build())
    }

    private fun label(o: SimOptions.Option) = Component.literal("${o.label}: ${if (SimOptions[o]) "§aON" else "§cOFF"}")

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.fill(0, 0, width, height, 0xFF141517.toInt())
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        graphics.centeredText(font, title, width / 2, 14, 0xFFFFFFFF.toInt())
        graphics.centeredText(font, Component.literal("Also available in-game with /dungeonsim options"), width / 2, 30, 0xFF8A8D93.toInt())
    }

    override fun onClose() {
        minecraft.setScreen(parent)
    }
}
