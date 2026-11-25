package dungeonsim.client

import dungeonsim.DungeonSim
import dungeonsim.layout.DungeonLayout
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.world.Difficulty
import net.minecraft.world.level.GameType
import net.minecraft.world.level.LevelSettings
import net.minecraft.world.level.WorldDataConfiguration
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.levelgen.FlatLevelSource
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings
import net.minecraft.world.level.levelgen.presets.WorldPresets
import java.util.Optional

object DungeonSimClient : ClientModInitializer {
    /** The layout being edited, kept between visits to the editor. */
    var layout = DungeonLayout()

    override fun onInitializeClient() {
        DevAutoTest.register()
        DevBench.register()
        RouteStudio.register()
        dungeonsim.replay.RouteCommands.register()
        ScreenEvents.AFTER_INIT.register { client, screen, width, height ->
            if (screen is TitleScreen) addTitleButton(client, screen, height)
        }
    }

    private fun addTitleButton(client: Minecraft, screen: TitleScreen, height: Int) {
        val buttons = Screens.getWidgets(screen)
        val singleplayer = buttons.firstOrNull {
            (it.message.contents as? TranslatableContents)?.key == "menu.singleplayer"
        } ?: return
        val button = Button.builder(Component.literal("Dungeon Sim")) { client.setScreen(DungeonEditorScreen(screen)) }
            .bounds(singleplayer.x, singleplayer.y - 24, singleplayer.width, 20)
            .build()
        buttons += button
        placeClear(button, singleplayer, buttons, screen.width, height)
        // Vanilla or other mods can move the menu after init (resizes, re-layouts, Mod Menu, ...), so keep
        // checking and move our button whenever it ends up on top of something.
        ScreenEvents.afterTick(screen).register {
            if (buttons.any { it !== button && it.visible && overlaps(button, it) }) placeClear(button, singleplayer, buttons, screen.width, height)
        }
    }

    private fun overlaps(a: AbstractWidget, b: AbstractWidget) =
        a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

    /**
     * Never moves vanilla buttons; instead puts ours in the first free slot: above Singleplayer, then below the
     * menu column, then beside Singleplayer, then the top-left corner as a last resort.
     */
    private fun placeClear(button: Button, anchor: AbstractWidget, widgets: List<AbstractWidget>, width: Int, height: Int) {
        val others = widgets.filter { it !== button && it.visible }
        val column = others.filter { it.x < anchor.x + anchor.width && anchor.x < it.x + it.width }
        val belowColumn = (column.maxOfOrNull { it.y + it.height } ?: anchor.y) + 4
        val candidates = listOf(
            anchor.x to anchor.y - 24,
            anchor.x to belowColumn,
            anchor.x - anchor.width - 4 to anchor.y,
            anchor.x + anchor.width + 4 to anchor.y,
            4 to 4,
        )
        for ((x, y) in candidates) {
            if (x < 0 || y < 0 || x + button.width > width || y + button.height > height) continue
            button.x = x
            button.y = y
            if (others.none { overlaps(button, it) }) return
        }
        button.x = 4
        button.y = 4
    }

    /** Creates (or recreates) the void "Dungeon Sim" world and loads into it with [layout]. */
    fun play(client: Minecraft, layout: DungeonLayout, parent: Screen) {
        DungeonSim.pendingLayout = layout.serialize()
        // Boss practice is a way of playing a layout, not part of it: "last played" stays a normal dungeon.
        runCatching { SavedLayouts.save(SavedLayouts.LAST_PLAYED, layout.copy().also { it.boss = null }) }.onFailure { DungeonSim.LOGGER.warn("Could not save last played layout", it) }
        val source = client.levelSource
        // Delete every previous dungeon world. If one can't be deleted (still locked), never reuse its folder:
        // building on top of old region files is what made worlds overlap.
        val base = source.baseDir
        java.nio.file.Files.list(base).use { it.toList() }.map { it.fileName.toString() }.filter { it.startsWith("DungeonSim") }.forEach { name ->
            try {
                source.validateAndCreateAccess(name).use { it.deleteLevel() }
            } catch (e: Exception) {
                DungeonSim.LOGGER.warn("Could not delete old dungeon world {}", name, e)
            }
        }
        var folder = "DungeonSim"
        var n = 1
        while (java.nio.file.Files.exists(base.resolve(folder))) folder = "DungeonSim_" + n++
        val settings = LevelSettings(
            "Dungeon Sim", GameType.ADVENTURE,
            LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
            true, WorldDataConfiguration.DEFAULT,
        )
        client.createWorldOpenFlows().createFreshLevel(folder, settings, WorldOptions(0L, false, false), { registries ->
            val biomes = registries.lookupOrThrow(Registries.BIOME)
            val flat = FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biomes.getOrThrow(Biomes.THE_VOID), listOf())
            flat.updateLayers()
            WorldPresets.createNormalWorldDimensions(registries).replaceOverworldGenerator(registries, FlatLevelSource(flat))
        }, parent)
    }
}
