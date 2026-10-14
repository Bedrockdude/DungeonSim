package dungeonsim.client

import dungeonsim.DungeonSim
import dungeonsim.layout.DungeonLayout
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.screens.TitleScreen

/**
 * Development helper, only active with -Ddungeonsim.autotest=true.
 * Opens the editor, generates a dungeon, plays it, starts the run and takes screenshots.
 */
object DevAutoTest {
    private var step = 0
    private var wait = 0

    fun register() {
        if (System.getProperty("dungeonsim.autotest") != "true") return
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
    }

    private fun shot(mc: Minecraft, name: String) {
        Screenshot.grab(mc.gameDirectory, "$name.png", mc.mainRenderTarget, 1) { DungeonSim.LOGGER.info("[autotest] screenshot {}", name) }
    }

    private fun tick(mc: Minecraft) {
        if (wait > 0) { wait--; return }
        when (step) {
            0 -> if (mc.screen is TitleScreen && mc.overlay == null) { wait = 60; step++ }
            1 -> { shot(mc, "ds_title"); val t = mc.screen!!; mc.setScreen(DungeonEditorScreen(t)); wait = 20; step++ }
            2 -> { DungeonSimClient.layout = DungeonLayout.generate(); wait = 20; step++ }
            3 -> { shot(mc, "ds_editor"); wait = 10; step++ }
            4 -> { if (DungeonSimClient.layout.validate() != null) DungeonSimClient.layout = DungeonLayout.generate(); DungeonSimClient.play(mc, DungeonSimClient.layout.copy(), mc.screen!!); step++ }
            5 -> if (mc.player != null && mc.screen == null) { wait = 100; step++ }
            6 -> { shot(mc, "ds_spawn"); System.getProperty("dungeonsim.autotest.cmd")?.let { mc.player?.connection?.sendCommand(it) }; mc.player?.connection?.sendCommand("dungeonsim start"); wait = 160; step++ }
            7 -> { shot(mc, "ds_started"); mc.player?.connection?.sendCommand("dungeonsim tprnext"); wait = 60; step = 100 }
            in 100..111 -> {
                shot(mc, "ds_room${step - 100}")
                // Swing the Dungeonbreaker at the floor (exercises Dungeon Recorder's breaker test).
                // Alternate Dungeonbreaker (slot 7) and Superboom (slot 3) to exercise Dungeon Recorder's testers.
                mc.player?.let { p -> p.inventory.selectedSlot = if (step % 2 == 0) 7 else 3; mc.gameMode?.startDestroyBlock(p.blockPosition().below(), net.minecraft.core.Direction.UP) }
                mc.player?.connection?.sendCommand("dungeonsim tprnext"); wait = 60; step++
            }
            112 -> { mc.player?.connection?.sendCommand("dungeonsim tpr trap"); wait = 50; step++ }
            113 -> { shot(mc, "ds_trap"); mc.player?.connection?.sendCommand("dungeonsim tpr blood"); wait = 80; step = 8 }
            8 -> { shot(mc, "ds_blood"); mc.player?.inventory?.selectedSlot = 8; wait = 40; step++ }
            9 -> { shot(mc, "ds_map"); step++ }
        }
    }
}
