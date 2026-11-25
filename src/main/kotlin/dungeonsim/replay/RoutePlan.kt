package dungeonsim.replay

import dungeonsim.replay.RouteFile.Companion.obj
import dungeonsim.replay.RouteFile.Companion.str

/** Something the replayer does on a given recorded tick. relYaw/pitch = where the player looked when they did it. */
sealed class RouteAction(val t: Int, val relYaw: Float?, val pitch: Float?) {
	class Select(t: Int, val slot: Int, val itemId: String?) : RouteAction(t, null, null)
	class Click(t: Int, relYaw: Float?, pitch: Float?, val key: Key) : RouteAction(t, relYaw, pitch)
	class ContainerClick(t: Int, val slot: Int, val button: Int, val input: String) : RouteAction(t, null, null)
	class CloseContainer(t: Int) : RouteAction(t, null, null)

	enum class Key { USE, ATTACK, DROP, SWAP_OFFHAND }
}

/**
 * Turns the recorded packets back into the key presses that made them. Vanilla sends several packets for one
 * press (use on block -> UseItemOn [+ UseItem] + Swing; attack -> Attack + Swing), so packets are grouped.
 * Held keys (breaking a block, drawing a bow) aren't presses: they come from the per-tick key state instead.
 */
object RoutePlan {
	/** Blocks you click to get a secret: chests, levers, wither essence (player heads). */
	private val SECRET_BLOCKS = listOf("minecraft:chest", "minecraft:trapped_chest", "minecraft:lever", "minecraft:player_head", "minecraft:player_wall_head")

	/**
	 * The tick of the first secret, taking the earliest of every sign of one:
	 *  - the action bar's "x/y Secrets" count going up (Routetracker 2+),
	 *  - picking up an item (Routetracker 2+; item secrets send nothing else),
	 *  - chat: "<you> has obtained ...", "You found a Wither Essence", "DUNGEON BUFF! You found ...",
	 *  - clicking a chest / lever / essence, or hitting a bat.
	 */
	fun firstSecretTick(route: RouteFile): Int? {
		val me = route.player
		return route.events.filter { e ->
			when (e.kind) {
				"secrets" -> e.name == "secretFound"
				"itemPickup" -> true
				"chat" -> e.data.str("text")?.trim()?.let { t ->
					t.startsWith("$me has obtained ") || t.startsWith("You found a Wither Essence") ||
						t.startsWith("DUNGEON BUFF! You found") || t.startsWith("$me found a ")
				} == true
				"packet" -> when (e.name) {
					"ServerboundUseItemOnPacket" -> e.data.obj("block")?.str("state")?.let { s -> SECRET_BLOCKS.any { "{$it}" in s } } == true
					"ServerboundAttackPacket" -> e.data.obj("entity")?.str("type") == "minecraft:bat"
					else -> false
				}
				else -> false
			}
		}.minOfOrNull { it.t }
	}

	fun build(route: RouteFile): List<RouteAction> {
		val attackHeldAt = route.ticks.associate { it.t to it.attackHeld }
		val out = ArrayList<RouteAction>()
		for ((t, events) in route.events.filter { it.kind == "packet" }.groupBy { it.t }.toSortedMap()) {
			val attackHeld = attackHeldAt[t] == true || attackHeldAt[t - 1] == true
			var group: RouteAction.Key? = null
			var groupHasUseItem = false
			for (e in events.sortedBy { it.order }) {
				when (e.name) {
					"ServerboundSetCarriedItemPacket" -> {
						out += RouteAction.Select(t, e.data["slot"].asInt, e.data.obj("item")?.str("sbId"))
						group = null
					}
					"ServerboundUseItemOnPacket", "ServerboundInteractPacket" -> {
						out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.USE)
						group = RouteAction.Key.USE
						groupHasUseItem = false
					}
					"ServerboundUseItemPacket" -> {
						if (group == RouteAction.Key.USE && !groupHasUseItem) {
							groupHasUseItem = true // the fallback UseItem of the same press
						} else {
							out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.USE)
							group = RouteAction.Key.USE
							groupHasUseItem = true
						}
					}
					"ServerboundAttackPacket" -> {
						out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.ATTACK)
						group = RouteAction.Key.ATTACK
					}
					"ServerboundPlayerActionPacket" -> when (e.data.str("action")) {
						"START_DESTROY_BLOCK" -> {
							// A fresh press; while attack was already held, vanilla starts the next block by itself.
							if (attackHeldAt[t - 1] != true) out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.ATTACK)
							group = RouteAction.Key.ATTACK
						}
						"DROP_ITEM", "DROP_ALL_ITEMS" -> out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.DROP)
						"SWAP_ITEM_WITH_OFFHAND" -> out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.SWAP_OFFHAND)
						else -> {} // stop/abort/release follow the held-key state
					}
					"ServerboundSwingPacket" -> {
						// A swing on its own is a left click on air (holding attack swings every tick while breaking).
						if (group == null && !attackHeld) out += RouteAction.Click(t, e.relYaw, e.pitch, RouteAction.Key.ATTACK)
					}
					"ServerboundContainerClickPacket" -> out += RouteAction.ContainerClick(
						t, e.data["slot"].asInt, e.data["button"].asInt, e.data["input"].asString
					)
					"ServerboundContainerClosePacket" -> out += RouteAction.CloseContainer(t)
					"Pos", "PosRot", "Rot", "StatusOnly" -> group = null // ServerboundMovePlayerPacket subclasses
					else -> {}
				}
			}
		}
		return out
	}
}
