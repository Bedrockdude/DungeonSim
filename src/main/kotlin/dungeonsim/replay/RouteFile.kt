package dungeonsim.replay

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files
import java.nio.file.Path

/** One tick of a Routetracker recording, in room-relative terms (state at the END of that client tick). */
class RouteTick(
	val t: Int,
	val relPos: Vec,
	val relYaw: Float,
	val pitch: Float,
	val relVel: Vec,
	val forward: Boolean, val backward: Boolean, val left: Boolean, val right: Boolean,
	val jump: Boolean, val shift: Boolean, val sprint: Boolean,
	val attackHeld: Boolean,
	val usingItem: Boolean,
	val slot: Int,
	val heldId: String?,
)

/** One recorded event (mostly outgoing packets). [relYaw]/[pitch] = where the player looked at that moment. */
class RouteEvent(
	val t: Int,
	val order: Int,
	val kind: String,
	val name: String,
	val relYaw: Float?,
	val pitch: Float?,
	val data: JsonObject,
)

class RouteFile(
	val path: Path,
	val roomName: String,
	val player: String,
	val recordedAt: String,
	val ticks: List<RouteTick>,
	val events: List<RouteEvent>,
) {
	val fileName: String get() = path.fileName.toString()
	val seconds: Double get() = ticks.size / 20.0

	companion object {
		val dir: Path get() = FabricLoader.getInstance().configDir.resolve("RoutetrackerData")

		/** Room name and player from the header only, without parsing every tick. Null if not a usable file. */
		fun peek(path: Path): Triple<String, String, String>? = runCatching {
			val root = JsonParser.parseString(Files.readString(path)).asJsonObject
			val room = root.getAsJsonObject("room")
			if (room?.get("relativeValid")?.asBoolean != true) return null
			Triple(room["name"].asString, root.str("player") ?: "?", root.str("recordedAt") ?: "")
		}.getOrNull()

		fun all(): List<Path> = runCatching {
			Files.createDirectories(dir)
			Files.list(dir).use { s -> s.filter { it.toString().endsWith(".json") }.sorted().toList() }
		}.getOrDefault(emptyList())

		fun load(path: Path): RouteFile {
			val root = JsonParser.parseString(Files.readString(path)).asJsonObject
			val room = root.getAsJsonObject("room")
			require(room["relativeValid"]?.asBoolean == true) { "room rotation was unknown when it was recorded, so it can't be replayed" }
			val srcRot = RoomRotation.valueOf(room["rotation"].asString)

			val ticks = root.getAsJsonArray("ticks").map { it.asJsonObject }.map { o ->
				val input = o.getAsJsonObject("input")
				val keys = o.getAsJsonObject("keys")
				val vel = o.getAsJsonArray("vel").vec()
				RouteTick(
					t = o["t"].asInt,
					relPos = o.getAsJsonArray("relPos").vec(),
					relYaw = o["relYaw"].asFloat,
					pitch = o.getAsJsonArray("rot")[1].asFloat,
					// Velocity is stored in world terms; un-rotate it with the room's rotation in the recording.
					relVel = srcRot.rotateRelativeFixed(vel),
					forward = input.bool("forward"), backward = input.bool("backward"),
					left = input.bool("left"), right = input.bool("right"),
					jump = input.bool("jump"), shift = input.bool("shift"), sprint = input.bool("sprint"),
					attackHeld = keys.bool("attack"),
					usingItem = o.bool("usingItem"),
					slot = o["slot"].asInt,
					heldId = o.obj("held")?.str("sbId"),
				)
			}
			val events = root.getAsJsonArray("events").map { it.asJsonObject }.map { o ->
				RouteEvent(
					t = o["t"].asInt,
					order = o["order"].asInt,
					kind = o["kind"].asString,
					name = o["name"].asString,
					relYaw = o["relYaw"]?.takeUnless { it.isJsonNull }?.asFloat,
					pitch = o["rot"]?.takeUnless { it.isJsonNull }?.asJsonArray?.get(1)?.asFloat,
					data = o.obj("data") ?: JsonObject(),
				)
			}
			return RouteFile(path, room["name"].asString, root.str("player") ?: "?", root.str("recordedAt") ?: "", ticks, events)
		}

		private fun JsonArray.vec() = Vec(this[0].asDouble, this[1].asDouble, this[2].asDouble)
		private fun JsonObject.bool(k: String) = get(k)?.takeUnless { it.isJsonNull }?.asBoolean ?: false
		fun JsonObject.str(k: String): String? = get(k)?.takeUnless { it.isJsonNull }?.asString
		fun JsonObject.obj(k: String): JsonObject? = get(k)?.takeIf(JsonElement::isJsonObject)?.asJsonObject
	}
}
