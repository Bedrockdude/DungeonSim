package dungeonsim.client

import dungeonsim.DungeonSim
import dungeonsim.layout.DungeonLayout
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.client.gui.screens.TitleScreen
import kotlin.random.Random

/**
 * Benchmark helper, only active with -Ddungeonsim.bench.layout=<saved layout name, or seed:<n> for a generated one>
 * (gradlew runClient -Pbench=...). Plays it straight from the title screen, so a mod under test can run the
 * dungeon unattended.
 */
object DevBench {
    /** -Ddungeonsim.bench.repeat=<n>: play it n times in one session, each time back on the title screen. */
    private val repeat = System.getProperty("dungeonsim.bench.repeat")?.toIntOrNull() ?: 1
    private var plays = 0
    private var wait = 0

    fun register() {
        val name = System.getProperty("dungeonsim.bench.layout") ?: return
        ClientTickEvents.END_CLIENT_TICK.register { mc -> tick(mc, name) }
    }

    private fun tick(mc: Minecraft, name: String) {
        if (plays >= repeat) return
        // Leaving a world for the next run lands on the disconnected screen: go on to the title screen.
        if (plays > 0 && mc.screen is DisconnectedScreen) mc.setScreen(TitleScreen())
        if (mc.screen !is TitleScreen || mc.overlay != null) {
            wait = 0
            return
        }
        if (wait++ < 40) return
        plays++
        val layout = if (name.startsWith("seed:")) seeded(name.removePrefix("seed:").toLong()) else {
            val entry = SavedLayouts.list().firstOrNull { it.name == name }
            if (entry == null) {
                DungeonSim.LOGGER.error("[bench] no saved layout called {}", name)
                mc.stop()
                return
            }
            SavedLayouts.load(entry)
        }
        DungeonSim.LOGGER.info("[bench] playing {}", name)
        DungeonSimClient.play(mc, layout, mc.screen!!)
    }

    /** The same random dungeon for the same seed: the first valid one generated from it, starting by itself. */
    private fun seeded(seed: Long): DungeonLayout {
        val random = Random(seed)
        var layout = DungeonLayout.generate(random)
        while (layout.validate() != null) layout = DungeonLayout.generate(random)
        layout.autoStart = true
        return layout
    }
}
