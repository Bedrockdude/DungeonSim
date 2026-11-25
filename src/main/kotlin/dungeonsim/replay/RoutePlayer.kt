package dungeonsim.replay

import dungeonsim.mixin.KeyMappingAccessor
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.phys.Vec3
import net.minecraft.world.entity.PositionMoveRotation
import kotlin.math.abs

/**
 * Plays a Routetracker recording back in the sim by pressing the same keys, looking the same way and holding the
 * same items as the recorded player, tick by tick. Room-relative positions are converted to this run's room.
 */
object RoutePlayer {
	enum class Mode(val help: String) {
		FOLLOW("moves exactly along the recorded path (smooth), clicks and items replayed for real"),
		ASSIST("sim physics from the recorded inputs, snapped back when it drifts more than ${ASSIST_SNAP} blocks"),
		RAW("sim physics from the recorded inputs only, never corrected"),
	}

	var mode = Mode.FOLLOW

	private var route: RouteFile? = null
	private var room: DungeonRoom? = null
	private var ticks: Map<Int, RouteTick> = emptyMap()
	private val pending = ArrayDeque<RouteAction>()
	private var actions: List<RouteAction> = emptyList()
	private var nextAction = 0
	private var tick = -1
	private var lastTick = 0
	private var snaps = 0
	private var dropped = 0

	val playing get() = route != null

	fun start(mc: Minecraft, file: RouteFile, simRoom: DungeonRoom) {
		stop(mc, null)
		route = file
		room = simRoom
		ticks = file.ticks.associateBy { it.t }
		// Skip mob killing: start LEAD_IN ticks before the first secret.
		val firstTick = file.ticks.minOf { it.t }
		val secret = RoutePlan.firstSecretTick(file)
		val startT = file.ticks.map { it.t }.filter { it >= (secret ?: firstTick) - LEAD_IN }.minOrNull() ?: firstTick
		actions = RoutePlan.build(file).filter { it.t > startT }
		nextAction = 0
		pending.clear()
		lastTick = file.ticks.maxOf { it.t }
		snaps = 0
		dropped = 0
		tick = startT
		startTick = ticks.getValue(startT)
		holdTicks = HOLD_TICKS
		releaseKeys(mc)
		teleport(mc, startTick!!)
		val from = if (secret == null) "§7no secret click found, starting from the beginning" else
			"starting ${"%.1f".format((secret - startT) / 20.0)}s before the first secret"
		msg(mc, "§aPlaying §f${file.fileName}§a (${"%.1f".format((lastTick - startT) / 20.0)}s, mode ${mode.name.lowercase()}), $from§a. §7/route stop to stop.")
	}

	private var startTick: RouteTick? = null
	private var holdTicks = 0

	/**
	 * Teleports through the sim's own server (absolute position, rotation, zero velocity), so the server and the
	 * client agree on the start spot, and sets the client to it at once.
	 */
	private fun teleport(mc: Minecraft, t: RouteTick) {
		val r = room ?: return
		val player = mc.player ?: return
		val pos = r.toWorld(t.relPos)
		val yaw = r.toWorldYaw(t.relYaw)
		val pitch = t.pitch.coerceIn(-90f, 90f)
		val server = mc.singleplayerServer
		val uuid = player.uuid
		server?.execute {
			server.playerList.getPlayer(uuid)?.connection?.teleport(
				PositionMoveRotation(Vec3(pos.x, pos.y, pos.z), Vec3.ZERO, yaw, pitch), emptySet()
			)
		}
		player.setPos(pos.x, pos.y, pos.z)
		player.setDeltaMovement(0.0, 0.0, 0.0)
		look(mc, t.relYaw, t.pitch)
	}

	fun stop(mc: Minecraft, reason: String?) {
		if (route == null) return
		route = null
		pending.clear()
		releaseKeys(mc)
		if (reason != null) msg(mc, "§eRoute $reason§e. Corrections: $snaps${if (dropped > 0) ", skipped actions: $dropped" else ""}.")
	}

	/** START_CLIENT_TICK: everything set here is what vanilla's tick then acts on (pick, keybinds, movement). */
	fun tick(mc: Minecraft) {
		val file = route ?: return
		val player = mc.player
		if (player == null || player.isDeadOrDying) return stop(mc, "stopped (no player)")
		val r = room ?: return

		// Stand still on the start spot for a moment so the teleport has landed on both sides before moving.
		if (holdTicks > 0) {
			holdTicks--
			releaseKeys(mc)
			startTick?.let { s ->
				val pos = r.toWorld(s.relPos)
				player.setPos(pos.x, pos.y, pos.z)
				player.setDeltaMovement(0.0, 0.0, 0.0)
				look(mc, s.relYaw, s.pitch)
				// Last held tick: give it the recorded speed so the route starts moving like the recording did.
				if (holdTicks == 0) { place(mc, s); syncServer(mc, s) }
			}
			return
		}

		val prev = ticks[tick]
		tick++
		if (tick > lastTick) return stop(mc, "finished")
		val cur = ticks[tick] ?: prev ?: return

		// 1. Keep on the recorded path. prev = where the recording was when this tick started.
		if (prev != null && mode == Mode.FOLLOW) {
			// The client is already there (set at the end of the last tick); tell the sim server too, before this
			// tick's clicks reach it, so AOTV / etherwarp / chests act from the recorded spot.
			syncServer(mc, prev)
		} else if (prev != null && mode == Mode.ASSIST) {
			val expected = r.toWorld(prev.relPos)
			val off = player.position().distanceTo(Vec3(expected.x, expected.y, expected.z))
			if (off > ASSIST_SNAP) {
				snaps++
				place(mc, prev)
			}
		}

		// 2. Held keys.
		val o = mc.options
		o.keyUp.setDown(cur.forward); o.keyDown.setDown(cur.backward)
		o.keyLeft.setDown(cur.left); o.keyRight.setDown(cur.right)
		o.keyJump.setDown(cur.jump); o.keyShift.setDown(cur.shift); o.keySprint.setDown(cur.sprint)
		o.keyAttack.setDown(cur.attackHeld)
		// Use is only held while an item is being used (bow, etc.): separate right clicks come from the actions,
		// so holding it otherwise would add vanilla's hold-to-use repeats on top.
		o.keyUse.setDown(cur.usingItem)

		// 3. Actions for this tick, in recorded order.
		while (nextAction < actions.size && actions[nextAction].t <= tick) pending.addLast(actions[nextAction++])
		var lookYaw = cur.relYaw
		var lookPitch = cur.pitch
		var clicked = false
		var clickYaw: Float? = null
		while (pending.isNotEmpty()) {
			val a = pending.first()
			when (a) {
				is RouteAction.Select -> {
					// Vanilla handles every number key before any click in a tick, so a slot change after a click
					// waits for the next tick.
					if (clicked) break
					player.inventory.setSelectedSlot(slotFor(mc, a.slot, a.itemId))
				}
				is RouteAction.Click -> {
					if (mc.screen != null) { if (expire(a)) continue else break }
					// All clicks in one tick use one rotation; a click aimed elsewhere waits a tick.
					if (clickYaw != null && a.relYaw != null && abs(wrapDegrees(a.relYaw - clickYaw)) > 1f) break
					if (a.relYaw != null && a.pitch != null) { lookYaw = a.relYaw; lookPitch = a.pitch; clickYaw = a.relYaw }
					val key = when (a.key) {
						RouteAction.Key.USE -> o.keyUse
						RouteAction.Key.ATTACK -> o.keyAttack
						RouteAction.Key.DROP -> o.keyDrop
						RouteAction.Key.SWAP_OFFHAND -> o.keySwapOffhand
					}
					click(key)
					clicked = true
				}
				is RouteAction.ContainerClick -> {
					val screen = mc.screen as? AbstractContainerScreen<*>
					if (screen == null) { if (expire(a)) continue else break }
					val input = runCatching { ContainerInput.valueOf(a.input) }.getOrNull()
					if (input != null && a.slot < screen.menu.slots.size) {
						mc.gameMode?.handleContainerInput(screen.menu.containerId, a.slot, a.button, input, player)
					} else dropped++
				}
				is RouteAction.CloseContainer -> {
					if (mc.screen is AbstractContainerScreen<*>) player.closeContainer()
				}
			}
			pending.removeFirst()
		}

		// 4. Look. Set before vanilla's pick() this tick, so clicks hit what the recorded player was aiming at.
		look(mc, lookYaw, lookPitch)
	}

	/**
	 * END_CLIENT_TICK in follow mode: put the player on the recorded end-of-tick position. The tick started at the
	 * previous recorded position, so the game draws a smooth move between the two.
	 */
	fun endTick(mc: Minecraft) {
		if (route == null || holdTicks > 0 || mode != Mode.FOLLOW) return
		ticks[tick]?.let { place(mc, it) }
	}

	/** Every frame (after vanilla's mouse look): turn smoothly from this tick's recorded rotation to the next one. */
	@JvmStatic
	fun frame() {
		if (route == null || holdTicks > 0) return
		val mc = Minecraft.getInstance()
		val a = ticks[tick] ?: return
		val b = ticks[tick + 1] ?: return
		val f = mc.deltaTracker.getGameTimeDeltaPartialTick(true)
		val yaw = a.relYaw + wrapDegrees(b.relYaw - a.relYaw) * f
		look(mc, yaw, a.pitch + (b.pitch - a.pitch) * f)
	}

	private fun syncServer(mc: Minecraft, t: RouteTick) {
		val r = room ?: return
		val server = mc.singleplayerServer ?: return
		val uuid = mc.player?.uuid ?: return
		val pos = r.toWorld(t.relPos)
		val vel = r.rotation.rotateRealFixed(t.relVel)
		server.execute {
			server.playerList.getPlayer(uuid)?.let { sp ->
				sp.setPos(pos.x, pos.y, pos.z)
				sp.setDeltaMovement(vel.x, vel.y, vel.z)
			}
		}
	}

	/** Actions that can't happen yet (no container open, a screen in the way) wait up to 2 seconds. */
	private fun expire(a: RouteAction): Boolean {
		if (tick - a.t <= 40) return false
		pending.remove(a)
		dropped++
		return true
	}

	private fun click(key: KeyMapping) {
		val acc = key as KeyMappingAccessor
		acc.`dungeonsim$setClickCount`(acc.`dungeonsim$getClickCount`() + 1)
	}

	/** The hotbar slot holding the same SkyBlock item as the recording, or the recorded slot number. */
	private fun slotFor(mc: Minecraft, recordedSlot: Int, itemId: String?): Int {
		val inv = mc.player?.inventory ?: return recordedSlot
		if (itemId != null) {
			for (i in 0..8) {
				val tag = inv.getItem(i).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
				if (tag.getStringOr("id", "") == itemId) return i
			}
		}
		return recordedSlot.coerceIn(0, 8)
	}

	private fun place(mc: Minecraft, t: RouteTick) {
		val player = mc.player ?: return
		val r = room ?: return
		val pos = r.toWorld(t.relPos)
		val vel = r.rotation.rotateRealFixed(t.relVel)
		player.setPos(pos.x, pos.y, pos.z)
		player.setDeltaMovement(vel.x, vel.y, vel.z)
	}

	private fun look(mc: Minecraft, relYaw: Float, pitch: Float) {
		val player = mc.player ?: return
		val r = room ?: return
		val yaw = r.toWorldYaw(relYaw)
		player.yRot = yaw
		player.xRot = pitch.coerceIn(-90f, 90f)
		player.yRotO = player.yRot
		player.xRotO = player.xRot
		player.yHeadRot = yaw
	}

	private fun releaseKeys(mc: Minecraft) {
		val o = mc.options
		listOf(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyAttack, o.keyUse)
			.forEach { it.setDown(false) }
		KeyMapping.setAll() // put back whatever the real keyboard is holding
	}

	fun msg(mc: Minecraft, text: String) = mc.player?.sendSystemMessage(Component.literal("§b[Route]§r $text"))

	fun status(): String = route?.let { "playing ${it.fileName}: tick $tick/$lastTick, corrections $snaps" } ?: "not playing"
}

private const val ASSIST_SNAP = 0.35
/** Start this many ticks (2 s) before the first secret. */
private const val LEAD_IN = 40
/** Ticks to stand on the start spot after the teleport before playing. */
private const val HOLD_TICKS = 10
