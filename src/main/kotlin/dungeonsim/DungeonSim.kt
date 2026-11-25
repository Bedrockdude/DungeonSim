package dungeonsim

import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import dungeonsim.dungeon.BossPortal
import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.rooms.QuizPuzzle
import dungeonsim.items.DungeonItems
import dungeonsim.layout.DungeonLayout
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.AttackBlockCallback
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.gamerules.GameRules
import net.minecraft.world.level.storage.LevelResource
import org.slf4j.LoggerFactory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

object DungeonSim : ModInitializer {
    const val MOD_ID = "dungeonsim"
    val LOGGER = LoggerFactory.getLogger(MOD_ID)

    /** Set by the client right before it creates the dungeon world. */
    @Volatile
    var pendingLayout: String? = null

    private var pingId = 0

    var dungeon: Dungeon? = null
        private set

    private const val LAYOUT_FILE = "dungeonsim_layout.txt"

    override fun onInitialize() {
        // A new dungeon world gets the boss arena's region files before any of its chunks load.
        ServerLifecycleEvents.SERVER_STARTING.register { server -> if (pendingLayout != null) dungeonsim.boss.BossWorld.install(server) }
        ServerLifecycleEvents.SERVER_STARTED.register(::onServerStarted)
        ServerLifecycleEvents.SERVER_STOPPING.register {
            dungeonsim.boss.BossFight.stop()
            dungeon = null
            BossPortal.reset()
            dungeonsim.dungeon.MobHealth.reset()
            dungeonsim.stats.PlayerStats.clear()
            dungeonsim.dungeon.FallingFloors.reset()
            DungeonItems.reset()
            QuizPuzzle.active = null
        }
        ServerTickEvents.END_SERVER_TICK.register { server ->
            val d = dungeon ?: return@register
            d.tick()
            // Hypixel sends every player one ping packet per server tick, and SkyBlock mods (Odin, NoammAddons) count
            // those to keep server-tick timers: dragon spawn countdowns, puzzle timers. The id must not be 0.
            if (--pingId == 0) pingId = -1
            val ping = net.minecraft.network.protocol.common.ClientboundPingPacket(pingId)
            for (p in server.playerList.players) p.connection.send(ping)
        }

        ServerPlayConnectionEvents.JOIN.register { handler, _, server ->
            server.execute { dungeon?.onPlayerJoin(handler.player) }
        }
        ServerPlayerEvents.AFTER_RESPAWN.register { _, newPlayer, _ ->
            val d = dungeon ?: return@register
            d.deaths++
            d.broadcast("§c☠ §7${newPlayer.name.string} died and became a ghost... respawning at the Entrance.")
            d.onPlayerJoin(newPlayer)
            dungeonsim.boss.BossFight.onRespawn(newPlayer)
        }

        UseBlockCallback.EVENT.register { player, level, hand, hit ->
            val d = dungeon ?: return@register InteractionResult.PASS
            if (level.isClientSide || player !is ServerPlayer) return@register InteractionResult.PASS
            if (dungeonsim.boss.BossFight.interactBlock(player, hit.blockPos)) return@register InteractionResult.SUCCESS
            if (d.interactBlock(player, hit.blockPos)) return@register InteractionResult.SUCCESS
            val stack = player.getItemInHand(hand)
            val item = dungeonsim.items.DungeonItem.of(stack)
            // Never let dungeon items be placed as blocks; run their ability instead.
            if (item != null && item != dungeonsim.items.DungeonItem.ENDER_PEARL) {
                DungeonItems.use(player, stack, d, hit.blockPos)
                return@register InteractionResult.SUCCESS
            }
            InteractionResult.PASS
        }
        UseItemCallback.EVENT.register { player, level, hand ->
            val d = dungeon ?: return@register InteractionResult.PASS
            if (level.isClientSide || player !is ServerPlayer) return@register InteractionResult.PASS
            if (DungeonItems.use(player, player.getItemInHand(hand), d, null)) InteractionResult.SUCCESS else InteractionResult.PASS
        }
        AttackBlockCallback.EVENT.register { player, level, hand, pos, _ ->
            val d = dungeon ?: return@register InteractionResult.PASS
            if (level.isClientSide || player !is ServerPlayer) return@register InteractionResult.PASS
            if (dungeonsim.boss.BossFight.interactBlock(player, pos)) return@register InteractionResult.SUCCESS
            if (d.interactBlock(player, pos)) return@register InteractionResult.SUCCESS
            if (DungeonItems.leftClickBlock(player, player.getItemInHand(hand), d, pos)) return@register InteractionResult.SUCCESS
            InteractionResult.PASS
        }
        PlayerBlockBreakEvents.BEFORE.register { _, _, _, _, _ -> dungeon == null }
        UseEntityCallback.EVENT.register { player, level, _, entity, _ ->
            val d = dungeon ?: return@register InteractionResult.PASS
            if (level.isClientSide || player !is ServerPlayer) return@register InteractionResult.PASS
            if (dungeonsim.boss.BossFight.interactEntity(player, entity)) return@register InteractionResult.SUCCESS
            if (entity.entityTags().contains(Dungeon.MORT_TAG)) {
                d.ready(player)
                return@register InteractionResult.SUCCESS
            }
            InteractionResult.PASS
        }
        ServerLivingEntityEvents.ALLOW_DAMAGE.register { entity, source, amount ->
            val d = dungeon ?: return@register true
            if (entity is ServerPlayer) return@register dungeonsim.stats.PlayerStats.allowDamage(entity, source, amount, d)
            if (entity is Player) return@register true
            if (!d.tagged(entity)) return@register true
            if (entity.entityTags().contains(Dungeon.MORT_TAG)) return@register false
            if (dungeonsim.dungeon.MobHealth.isTracked(entity)) return@register dungeonsim.dungeon.MobHealth.allowDamage(entity, source, d)
            val room = d.roomAt(entity.x, entity.z) ?: return@register true
            room.behaviour.allowDamage(entity, source)
        }

        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(
                Commands.literal("dungeonsim")
                    .then(Commands.literal("quiz").then(Commands.argument("answer", IntegerArgumentType.integer(0, 2)).executes { ctx ->
                        val player = ctx.source.playerOrException
                        QuizPuzzle.active?.answer(player, IntegerArgumentType.getInteger(ctx, "answer"))
                        1
                    }))
                    .then(Commands.literal("tpr").then(Commands.argument("room", StringArgumentType.greedyString()).executes { ctx ->
                        val player = ctx.source.playerOrException
                        val d = dungeon ?: return@executes 0
                        val name = StringArgumentType.getString(ctx, "room").lowercase()
                        val room = d.rooms.firstOrNull { it.name.lowercase().contains(name) }
                        if (room == null) {
                            player.sendSystemMessage(Component.literal("§cNo room with a name containing '$name'"))
                            return@executes 0
                        }
                        val c = room.centerOf(room.cells.first())
                        val floor = room.findFloor(d.level, c.x, c.z) ?: c
                        player.teleportTo(d.level, floor.x + 0.5, floor.y.toDouble(), floor.z + 0.5, emptySet(), player.yRot, player.xRot, false)
                        1
                    }))
                    .then(Commands.literal("tprnext").executes { ctx ->
                        // Dev helper: teleport into the next undiscovered mob room and report what spawned.
                        val player = ctx.source.playerOrException
                        val d = dungeon ?: return@executes 0
                        val room = d.rooms.firstOrNull { it.status == dungeonsim.dungeon.RoomStatus.UNDISCOVERED && it.behaviour is dungeonsim.dungeon.rooms.MobTrackingRoom }
                            ?: return@executes 0
                        val c = room.centerOf(room.cells.first())
                        val floor = room.findFloor(d.level, c.x, c.z) ?: c
                        player.teleportTo(d.level, floor.x + 0.5, floor.y.toDouble(), floor.z + 0.5, emptySet(), player.yRot, player.xRot, false)
                        1
                    })
                    .then(Commands.literal("cores").executes { _ ->
                        dungeon?.let { dungeonsim.dungeon.RoomCores.dump(it) }
                        1
                    })
                    .then(Commands.literal("items").executes { ctx ->
                        DungeonItems.openItemsMenu(ctx.source.playerOrException, dungeon)
                        1
                    })
                    .then(Commands.literal("stats").executes { ctx ->
                        val player = ctx.source.playerOrException
                        if (dungeon == null) return@executes 0
                        val stats = dungeonsim.stats.PlayerStats.stats(player)
                        player.sendSystemMessage(dungeonsim.dungeon.LegacyText.of("§a§lYour Stats §7(config/dungeonsim/stats.json, + held item)"))
                        for (s in dungeonsim.stats.Stat.entries) {
                            val v = stats[s] ?: continue
                            player.sendSystemMessage(dungeonsim.dungeon.LegacyText.of(" ${s.color}${s.symbol} ${s.label} §f${s.format(v)}"))
                        }
                        1
                    })
                    .then(Commands.literal("options").executes { ctx ->
                        SimOptionsMenu.open(ctx.source.playerOrException)
                        1
                    }.apply {
                        for (o in SimOptions.Option.entries) then(Commands.literal(o.key)
                            .executes { ctx ->
                                SimOptionsMenu.toggle(o)
                                ctx.source.playerOrException.sendSystemMessage(dungeonsim.dungeon.LegacyText.of("§7${o.label}: ${if (SimOptions[o]) "§aON" else "§cOFF"}"))
                                1
                            }
                            .then(Commands.argument("value", BoolArgumentType.bool()).executes { ctx ->
                                if (SimOptions[o] != BoolArgumentType.getBool(ctx, "value")) SimOptionsMenu.toggle(o)
                                ctx.source.playerOrException.sendSystemMessage(dungeonsim.dungeon.LegacyText.of("§7${o.label}: ${if (SimOptions[o]) "§aON" else "§cOFF"}"))
                                1
                            }))
                    })
                    // boss <phase> [shortcut]: (re)starts one phase of the boss fight, e.g. "boss p5" or "boss p5 dragons".
                    .then(Commands.literal("boss").apply {
                        for ((phase, _) in dungeonsim.boss.BossFight.PHASES) {
                            then(Commands.literal(phase).executes { ctx -> startBoss(ctx.source.playerOrException, phase, null) }.apply {
                                for (v in dungeonsim.boss.BossFight.VARIANTS[phase].orEmpty()) then(Commands.literal(v).executes { ctx -> startBoss(ctx.source.playerOrException, phase, v) })
                            })
                        }
                        then(Commands.literal("stop").executes { _ -> dungeonsim.boss.BossFight.stop(); 1 })
                    })
                    .then(Commands.literal("start").executes { ctx ->
                        dungeon?.ready(ctx.source.playerOrException)
                        1
                    })
            )
            // /stats: the equipment menu, for swapping armour (not to be confused with "/dungeonsim stats", which lists stats in chat).
            dispatcher.register(Commands.literal("stats").executes { ctx ->
                if (dungeon == null) return@executes 0
                StatsMenu.open(ctx.source.playerOrException)
                1
            })
            dispatcher.register(Commands.literal("items").executes { ctx ->
                DungeonItems.openItemsMenu(ctx.source.playerOrException, dungeon)
                1
            })
        }
    }

    private fun startBoss(player: ServerPlayer, phase: String, variant: String?): Int {
        val d = dungeon ?: return 0
        return if (dungeonsim.boss.BossFight.start(d, phase, d.players().ifEmpty { listOf(player) }, variant)) 1 else 0
    }

    fun onSwing(player: ServerPlayer) {
        val d = dungeon ?: return
        DungeonItems.onSwing(player, d)
    }

    private fun onServerStarted(server: MinecraftServer) {
        val file = server.getWorldPath(LevelResource.ROOT).resolve(LAYOUT_FILE)
        val text = pendingLayout?.also { file.writeText(it) } ?: if (file.exists()) file.readText() else null
        pendingLayout = null
        if (text == null) {
            dungeon = null
            return
        }
        try {
            val level = server.overworld()
            val rules = level.gameRules
            rules.set(GameRules.SPAWN_MOBS, false, server)
            rules.set(GameRules.SPAWN_MONSTERS, false, server)
            rules.set(GameRules.ADVANCE_TIME, false, server)
            rules.set(GameRules.ADVANCE_WEATHER, false, server)
            rules.set(GameRules.KEEP_INVENTORY, true, server)
            rules.set(GameRules.MOB_GRIEFING, false, server)
            rules.set(GameRules.FALL_DAMAGE, false, server)
            rules.set(GameRules.IMMEDIATE_RESPAWN, true, server)
            rules.set(GameRules.SPAWN_PHANTOMS, false, server)
            server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "time set midnight")
            server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "weather clear 1000000")
            rules.set(GameRules.SHOW_ADVANCEMENT_MESSAGES, false, server)

            val layout = DungeonLayout.deserialize(text)
            layout.validate()?.let { error(it) }
            val d = Dungeon(level, layout)
            val start = System.currentTimeMillis()
            d.build()
            LOGGER.info("Built dungeon with {} rooms in {} ms", d.rooms.size, System.currentTimeMillis() - start)
            dungeon = d
            server.playerList.players.forEach { d.onPlayerJoin(it) }
        } catch (e: Exception) {
            LOGGER.error("Failed to build dungeon", e)
            dungeon = null
        }
    }
}
