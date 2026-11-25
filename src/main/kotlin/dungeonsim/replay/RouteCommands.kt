package dungeonsim.replay

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder.literal
import com.mojang.brigadier.builder.RequiredArgumentBuilder.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import java.nio.file.Files

/**
 * /route play           list the Routetracker recordings for the room you're standing in (click one to play it)
 * /route play <file>    play that recording here
 * /route stop | mode <follow|assist|raw> | list | folder
 * Recordings go in config/RoutetrackerData (the same folder Routetracker saves to).
 */
object RouteCommands {
	private typealias Src = FabricClientCommandSource

	fun register() {
		ClientTickEvents.START_CLIENT_TICK.register { RoutePlayer.tick(it) }
		ClientTickEvents.END_CLIENT_TICK.register { RoutePlayer.endTick(it) }
		ClientPlayConnectionEvents.DISCONNECT.register { _, mc -> RoutePlayer.stop(mc, null); RouteRoomScanner.reset() }
		ClientPlayConnectionEvents.JOIN.register { _, _, _ -> RouteRoomScanner.reset() }

		ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
			dispatcher.register(
				literal<Src>("route")
					.executes { usage(it.source); 1 }
					.then(literal<Src>("play")
						.executes { listForRoom(it.source); 1 }
						.then(argument<Src, String>("file", StringArgumentType.greedyString())
							.suggests { _, b -> SharedSuggestionProvider.suggest(filesForRoom().map { it.fileName.toString() }, b) }
							.executes { play(it.source, StringArgumentType.getString(it, "file")); 1 }))
					.then(literal<Src>("stop").executes { RoutePlayer.stop(Minecraft.getInstance(), "stopped"); 1 })
					.then(literal<Src>("status").executes { say(it.source, RoutePlayer.status()); 1 })
					.then(literal<Src>("list").executes { listAll(it.source); 1 })
					.then(literal<Src>("folder").executes { say(it.source, RouteFile.dir.toString()); 1 })
					.then(literal<Src>("mode")
						.executes { say(it.source, "mode ${RoutePlayer.mode.name.lowercase()}: ${RoutePlayer.mode.help}"); 1 }
						.then(argument<Src, String>("mode", StringArgumentType.word())
							.suggests { _, b -> SharedSuggestionProvider.suggest(RoutePlayer.Mode.entries.map { it.name.lowercase() }, b) }
							.executes {
								val m = RoutePlayer.Mode.entries.firstOrNull { e -> e.name.equals(StringArgumentType.getString(it, "mode"), true) }
								if (m == null) say(it.source, "§cmodes: follow, assist, raw") else {
									RoutePlayer.mode = m
									say(it.source, "mode ${m.name.lowercase()}: ${m.help}")
								}
								1
							}))
			)
		}
	}

	private fun currentRoom(): DungeonRoom? = Minecraft.getInstance().let { RouteRoomScanner.currentRoom(it) }

	private fun filesForRoom(): List<java.nio.file.Path> {
		val room = currentRoom() ?: return emptyList()
		return RouteFile.all().filter { RouteFile.peek(it)?.first.equals(room.name, ignoreCase = true) }
	}

	private fun listForRoom(src: Src) {
		val room = currentRoom()
		if (room == null || !room.isKnown) return say(src, "§cStand inside a dungeon room first (couldn't tell which room you're in).")
		val files = RouteFile.all().mapNotNull { p -> RouteFile.peek(p)?.takeIf { it.first.equals(room.name, true) }?.let { p to it } }
		if (files.isEmpty()) return say(src, "No routes for §f${room.name}§r. Put Routetracker files in ${RouteFile.dir}")
		say(src, "Routes for §f${room.name}§r (click to play):")
		for ((path, info) in files) {
			val name = path.fileName.toString()
			val line = Component.literal("  ▶ ").withStyle(ChatFormatting.GREEN)
				.append(Component.literal(info.second).withStyle(ChatFormatting.WHITE))
				.append(Component.literal("  ${info.third.replace('T', ' ').substringBefore('.')}").withStyle(ChatFormatting.GRAY))
				.withStyle { it.withClickEvent(ClickEvent.RunCommand("/route play $name")).withHoverEvent(HoverEvent.ShowText(Component.literal(name))) }
			src.sendFeedback(line)
		}
	}

	private fun listAll(src: Src) {
		val byRoom = RouteFile.all().mapNotNull { RouteFile.peek(it)?.first }.groupingBy { it }.eachCount().toSortedMap()
		if (byRoom.isEmpty()) return say(src, "No route files in ${RouteFile.dir}")
		say(src, byRoom.entries.joinToString(", ") { "${it.key} (${it.value})" })
	}

	private fun play(src: Src, fileName: String) {
		val mc = Minecraft.getInstance()
		val path = RouteFile.dir.resolve(fileName.trim())
		if (!Files.exists(path)) return say(src, "§cNo file $fileName")
		val file = runCatching { RouteFile.load(path) }.getOrElse { return say(src, "§cCan't load $fileName: ${it.message}") }
		val room = currentRoom()
		if (room == null || !room.name.equals(file.roomName, true)) {
			return say(src, "§cThat route is for §f${file.roomName}§c; you're in §f${room?.name ?: "no room"}§c.")
		}
		if (!room.canTransform) return say(src, "§cCan't work out this room's rotation yet; walk around in it and try again.")
		if (file.ticks.isEmpty()) return say(src, "§cThat file has no ticks.")
		RoutePlayer.start(mc, file, room)
	}

	private fun usage(src: Src) = say(src, "/route play, /route play <file>, /route stop, /route mode <follow|assist|raw>, /route list, /route folder")

	private fun say(src: Src, text: String) = src.sendFeedback(Component.literal("§b[Route]§r $text"))
}
