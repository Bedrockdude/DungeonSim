package dungeonsim.dungeon

import dungeonsim.SimOptions
import dungeonsim.data.RoomRegistry
import dungeonsim.data.RoomType
import dungeonsim.dungeon.rooms.RoomBehaviours
import dungeonsim.items.DungeonItems
import dungeonsim.layout.DoorType
import dungeonsim.layout.DungeonLayout
import dungeonsim.layout.GRID
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.AABB
import java.util.UUID
import kotlin.random.Random

enum class DungeonState { NOT_STARTED, STARTING, STARTED, BLOOD_DONE }

class Dungeon(val level: ServerLevel, val layout: DungeonLayout, val random: Random = Random.Default) {
    val rooms = mutableListOf<Room>()
    val doors = mutableListOf<Door>()
    private val grid = arrayOfNulls<Room>(GRID * GRID)
    lateinit var entrance: Room

    var state = DungeonState.NOT_STARTED
    var ticks = 0
    private var startCountdown = 0

    var witherKeys = 0
    var bloodKeys = 0
    var deaths = 0
    var secretsFound = 0
    var crypts = 0

    val map = DungeonMap(this)
    val sidebar = DungeonSidebar(this)
    val tabList = DungeonTabList(this)
    val keys = KeyManager(this)
    private val tasks = mutableListOf<Pair<Int, () -> Unit>>()
    private val playerRooms = HashMap<UUID, Room>()
    var mortId: UUID? = null

    init {
        for (placed in layout.rooms) {
            val data = RoomRegistry.load(placed.info)
            val room = Room(this, data, placed.cells.sorted())
            rooms += room
            placed.cells.forEach { grid[it] = room }
        }
        entrance = rooms.first { it.type == RoomType.ENTRANCE }
        for ((slot, type0) in layout.doors) {
            val a = grid[slot.a] ?: continue
            val b = grid[slot.b] ?: continue
            if (a === b) continue
            // Doors that lead out of the entrance are entrance doors (they open when the run starts).
            val type = if (type0 == DoorType.NORMAL && (a === entrance || b === entrance)) DoorType.ENTRANCE else type0
            val door = Door(slot, type)
            door.roomA = a
            door.roomB = b
            doors += door
            a.neighbours += Neighbour(b, door)
            b.neighbours += Neighbour(a, door)
        }
        rooms.forEach {
            it.computeRotation()
            it.behaviour = RoomBehaviours.create(it)
        }
    }

    fun roomAtCell(cell: Int) = grid.getOrNull(cell)

    fun doorMask(cell: Int): Int {
        val x = cell % GRID
        val z = cell / GRID
        var mask = 0
        for ((dx, dz) in listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)) {
            mask = mask shl 1
            val nx = x + dx
            val nz = z + dz
            if (nx !in 0 until GRID || nz !in 0 until GRID) continue
            val other = nx + nz * GRID
            if (doors.any { (it.slot.a == cell && it.slot.b == other) || (it.slot.b == cell && it.slot.a == other) }) mask = mask or 1
        }
        return mask
    }

    fun roomAt(x: Double, z: Double): Room? {
        val ix = Math.floor(x).toInt()
        val iz = Math.floor(z).toInt()
        val lx = ix - ORIGIN_X
        val lz = iz - ORIGIN_Z
        if (lx < 0 || lz < 0) return null
        val cell = (lx / 32).let { cx -> if (cx >= GRID) return null else cx } + (lz / 32).let { cz -> if (cz >= GRID) return null else cz } * GRID
        return grid[cell]?.takeIf { it.containsColumn(ix, iz) }
    }

    fun schedule(delay: Int, task: () -> Unit) {
        tasks += (ticks + delay) to task
    }

    fun players(): List<ServerPlayer> = level.players()

    fun broadcast(message: Component) = level.server.playerList.broadcastSystemMessage(message, false)
    fun broadcast(message: String) = broadcast(LegacyText.of(message))

    // ------------------------------------------------------------------------------------------------ build

    fun build() {
        // Clear leftovers from a previous session in this world.
        for (e in level.allEntities.toList()) if (e.entityTags().contains(ENTITY_TAG)) e.discard()

        val minChunk = Math.floorDiv(ORIGIN_X - 16, 16)
        val maxChunk = Math.floorDiv(ORIGIN_X + GRID * 32 + 16, 16)
        // Keep every dungeon chunk loaded for the whole session so nothing is lost to chunk unloading.
        for (cx in minChunk..maxChunk) for (cz in Math.floorDiv(ORIGIN_Z - 16, 16)..Math.floorDiv(ORIGIN_Z + GRID * 32 + 16, 16)) {
            level.setChunkForced(cx, cz, true)
            level.getChunk(cx, cz)
        }
        clearArea()
        rooms.forEach { it.build(level) }
        rooms.forEach { it.scanSecrets(level) }
        doors.forEach { it.build(level, random) }
        keys.planKeys()
        spawnMort()
        val spawn = spawnPos()
        level.setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), BlockPos.containing(spawn.first, spawn.second, spawn.third), entrance.rotation.rotateYaw(180f), 0f))
        map.drawAll()
    }

    /** Removes anything left from a previous build in this world. */
    private fun clearArea() {
        val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
        val pos = BlockPos.MutableBlockPos()
        // Stops at the grid's far edge (x/z -9): the boss arena's shell starts right after it, at -8.
        for (x in ORIGIN_X - 8 until ORIGIN_X + GRID * 32) for (z in ORIGIN_Z - 8 until ORIGIN_Z + GRID * 32) {
            val chunk = level.getChunk(x shr 4, z shr 4)
            for (y in level.minY until 256) {
                pos.set(x, y, z)
                if (!chunk.getBlockState(pos).isAir) level.setBlock(pos, air, Door.FLAGS)
            }
        }
    }

    val totalSecrets get() = rooms.sumOf { it.secretCount }

    fun spawnPos(): Triple<Double, Double, Double> {
        val p = entrance.worldPos(15, 72, 18)
        return Triple(p.x + 0.5, p.y.toDouble(), p.z + 0.5)
    }

    private fun spawnMort() {
        val p = entrance.worldPos(15, 69, 4)
        val yaw = entrance.rotation.rotateYaw(0f)
        val cmd = "summon minecraft:mannequin ${p.x + 0.5} ${p.y} ${p.z + 0.5} {Rotation:[${yaw}f,0f],immovable:1b,Invulnerable:1b," +
            "Tags:[\"$ENTITY_TAG\",\"$MORT_TAG\"],description:{text:\"Mort\",color:\"gold\"}," +
            "profile:{name:\"Mort\",properties:[{name:\"textures\",value:\"$MORT_SKIN\"}]}}"
        level.server.commands.performPrefixedCommand(level.server.createCommandSourceStack().withSuppressedOutput().withLevel(level), cmd)
    }

    // ------------------------------------------------------------------------------------------------ players

    fun onPlayerJoin(player: ServerPlayer) {
        val (x, y, z) = spawnPos()
        player.teleportTo(level, x, y, z, emptySet(), entrance.rotation.rotateYaw(180f), 0f, true)
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        DungeonItems.giveLoadout(player, state != DungeonState.NOT_STARTED, this)
        // Health, mana, speed etc. come from the stats profile (config/dungeonsim/stats.json).
        dungeonsim.stats.PlayerStats.reset(player)
        if (layout.boss == null && layout.autoStart && state == DungeonState.NOT_STARTED) schedule(40) { if (state == DungeonState.NOT_STARTED) ready(player) }
        player.foodData.foodLevel = 20
        player.sendSystemMessage(Component.literal("Welcome to Dungeon Sim! Talk to ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal("Mort").withStyle(ChatFormatting.GOLD))
            .append(Component.literal(" to start the run.").withStyle(ChatFormatting.GRAY)))
        sidebar.show(player)
        tabList.reset(player)
        // Boss practice: straight into that phase of the boss fight (a fight already under way just takes the player in).
        layout.boss?.let { spec ->
            val phase = spec.substringBefore(':')
            if (dungeonsim.boss.BossFight.current?.id == phase) dungeonsim.boss.BossFight.onRespawn(player)
            else dungeonsim.boss.BossFight.start(this, phase, listOf(player), spec.substringAfter(':', "").ifEmpty { null })
        }
        layout.studio?.let { name -> rooms.firstOrNull { it.name == name } }?.let { room ->
            // Route Studio: straight into the room being worked on.
            val c = room.centerOf(room.cells.first())
            val floor = room.findFloor(level, c.x, c.z) ?: c
            player.teleportTo(level, floor.x + 0.5, floor.y.toDouble(), floor.z + 0.5, emptySet(), player.yRot, 0f, true)
            player.sendSystemMessage(LegacyText.of("§bRoute Studio: §f${room.name}§7. Every door is open. §f/studio next§7, §f/studio prev§7 or §f/studio <room>§7 to move on; §f/cgc dr§7 to make routes."))
        }
    }

    fun ready(player: ServerPlayer) {
        if (state != DungeonState.NOT_STARTED) {
            player.sendSystemMessage(Component.literal("§e[NPC] §6Mort§f: Good luck."))
            return
        }
        broadcast("§7${player.name.string} §ais now ready!")
        state = DungeonState.STARTING
        startCountdown = 5 * 20 + 1
    }

    private fun start() {
        state = DungeonState.STARTED
        ticks = 0
        broadcast("§e[NPC] §6Mort§f: Here, I found this map when I first entered the dungeon.")
        players().forEach { DungeonItems.giveMap(it, this) }
        entrance.status = RoomStatus.COMPLETE
        map.drawRoom(entrance)
        for (n in entrance.neighbours) {
            n.door.open(this)
            discover(n.room)
        }
        keys.onRoomCompleted(entrance)
    }

    fun discover(room: Room) {
        if (room.status != RoomStatus.UNDISCOVERED) return
        room.status = RoomStatus.DISCOVERED
        room.behaviour.onDiscover()
        map.drawRoom(room)
    }

    fun complete(room: Room, failed: Boolean = false) {
        if (room.status == RoomStatus.COMPLETE || room.status == RoomStatus.FAILED) return
        room.status = if (failed) RoomStatus.FAILED else RoomStatus.COMPLETE
        map.drawRoom(room)
        keys.onRoomCompleted(room)
    }

    /** Right/left clicking a block. Returns true if the click was consumed (door). */
    fun interactBlock(player: ServerPlayer, pos: BlockPos): Boolean {
        if (state != DungeonState.STARTED && state != DungeonState.BLOOD_DONE) return false
        val door = doors.firstOrNull { it.contains(pos) }
        if (door != null && !door.isOpen) {
            if (door.type == DoorType.ENTRANCE) return true
            if (!door.canOpen(this)) {
                val what = if (door.type == DoorType.BLOOD) "§cBlood Key" else "§8Wither Key"
                player.sendSystemMessage(Component.literal("§cYou do not have the key for this door! You need a $what§c."))
                level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                return true
            }
            if (SimOptions.doorTest && door.type != DoorType.NORMAL && ++door.testClicks < Door.TEST_CLICKS) {
                player.sendSystemMessage(Component.literal("§eDoor Test: §f${door.testClicks}/${Door.TEST_CLICKS}"))
                level.playSound(null, pos, SoundEvents.WOODEN_DOOR_CLOSE, SoundSource.PLAYERS, 1f, 1f)
                return true
            }
            door.open(this)
            if (door.type == DoorType.WITHER) broadcast("§a${player.name.string} §aopened a §8§lWITHER §adoor!")
            if (door.type == DoorType.BLOOD) broadcast("§cThe §c§lBLOOD DOOR§c has been opened!")
            discover(door.roomA)
            discover(door.roomB)
            map.drawRoom(door.roomA)
            map.drawRoom(door.roomB)
            return true
        }
        if (SecretData.interactBlock(this, player, pos)) return true
        // Look the chest up across every room: the grid cell under a chest isn't always the room that owns it.
        val chestRoom = rooms.firstOrNull { pos in it.secretChests }
        if (chestRoom != null) {
            val room = chestRoom
            if (room.foundChests.add(pos)) {
                level.playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 1f, 1f)
                level.blockEvent(pos, level.getBlockState(pos).block, 1, 1)
                onSecretFound(room, player, pos)
            } else {
                player.sendOverlayMessage(Component.literal("§cThis chest has already been searched!"))
            }
            return true
        }
        val room = roomAt(pos.x + 0.5, pos.z + 0.5) ?: return false
        return room.behaviour.onInteractBlock(player, pos)
    }

    /** Counts a secret of any kind and shows the Hypixel "x/y Secrets" action bar. */
    fun onSecretFound(room: Room, player: ServerPlayer, pos: BlockPos) {
        room.secretsFound++
        secretsFound++
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 2f)
        player.sendOverlayMessage(Component.literal("§7${room.secretsFound}/${room.secretCount} Secrets"))
        if (room.secretsFound == room.secretCount) map.drawRoom(room)
    }

    // ------------------------------------------------------------------------------------------------ tick

    fun tick() {
        ticks++
        if (tasks.isNotEmpty()) {
            val due = tasks.filter { it.first <= ticks }
            tasks.removeAll(due)
            due.forEach { it.second() }
        }

        if (state == DungeonState.STARTING) {
            startCountdown--
            if (startCountdown <= 0) start()
            else if (startCountdown % 20 == 0) {
                val s = startCountdown / 20
                broadcast("§aStarting in $s second${if (s == 1) "" else "s"}.")
                players().forEach { level.playSound(null, it.blockPosition(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 1f, 1f) }
            }
        }

        if (ticks % 60 == 0) {
            for (p in players()) {
                p.addEffect(MobEffectInstance(MobEffects.HASTE, 200, 2, false, false))
                p.addEffect(MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0, false, false))
                p.foodData.foodLevel = 20
            }
        }

        if (state == DungeonState.STARTED || state == DungeonState.BLOOD_DONE) {
            for (p in players()) {
                val room = roomAt(p.x, p.z)
                val old = playerRooms[p.uuid]
                if (room != old) {
                    if (room == null) playerRooms.remove(p.uuid) else playerRooms[p.uuid] = room
                }
                if (room != null && room.status == RoomStatus.UNDISCOVERED) discover(room)
                // Fell into the void.
                if (p.y < 0) {
                    val (x, y, z) = spawnPos()
                    p.teleportTo(level, x, y, z, emptySet(), p.yRot, p.xRot, true)
                }
            }
            for (room in rooms) if (room.status != RoomStatus.UNDISCOVERED) {
                room.behaviour.tick()
                SecretData.tick(room)
            }
        }
        MobHealth.tick()
        dungeonsim.stats.PlayerStats.tick(this)
        if (state == DungeonState.STARTED || state == DungeonState.BLOOD_DONE) FallingFloors.tick(this)
        keys.tick()
        BossPortal.tick(this)
        dungeonsim.boss.BossFight.tick(this)
        DungeonItems.tick(this)
        if (ticks % 10 == 0) sidebar.update()
        if (ticks % 20 == 0) tabList.update()
        map.flush()
    }

/** Run time as Hypixel shows it: "1m 23s" (tab list) or "01m 23s" (sidebar). */
    fun elapsedText(padded: Boolean = false): String {
        val secs = if (state == DungeonState.STARTED || state == DungeonState.BLOOD_DONE) ticks / 20 else 0
        val m = secs / 60
        val s = secs % 60
        return if (padded) (if (m > 0) "%02dm %02ds".format(m, s) else "%02ds".format(s))
            else if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    /** Rough Hypixel score: skill + exploration + speed + bonus. */
    val score: Int
        get() {
            val skill = (20 + clearedPercent * 0.8 - deaths * 2).toInt().coerceIn(20, 100)
            val secretPct = if (totalSecrets == 0) 1.0 else secretsFound.toDouble() / totalSecrets
            val explore = (clearedPercent * 0.6 + minOf(1.0, secretPct) * 40).toInt()
            val bonus = minOf(crypts, 5)
            return skill + explore + 100 + bonus
        }

    fun playersIn(room: Room) = players().filter { roomAt(it.x, it.z) === room }

    val clearedPercent: Int
        get() {
            val total = rooms.sumOf { it.cells.size }
            val done = rooms.filter { it.status == RoomStatus.COMPLETE || it.status == RoomStatus.FAILED }.sumOf { it.cells.size }
            return if (total == 0) 0 else Math.round(done * 100f / total)
        }

    fun onBloodCleared() {
        state = DungeonState.BLOOD_DONE
        broadcast("§c[BOSS] The Watcher§r: You have proven yourself. You may pass.")
        val blood = rooms.firstOrNull { it.type == RoomType.BLOOD } ?: return
        BossPortal.spawn(this, blood)
    }

    fun tagged(entity: Entity) = entity.entityTags().contains(ENTITY_TAG)

    companion object {
        const val ORIGIN_X = -200
        const val ORIGIN_Z = -200
        const val ENTITY_TAG = "dungeonsim"
        const val MORT_TAG = "dungeonsim_mort"
        const val MORT_SKIN =
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODc4MTA4Mzk0NywKICAicHJvZmlsZUlkIiA6ICJhNzdkNmQ2YmFjOWE0NzY3YTFhNzU1NjYxOTllYmY5MiIsCiAgInByb2ZpbGVOYW1lIiA6ICIwOEJFRDUiLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOWI1Njg5NWI5NjU5ODk2YWQ2NDdmNTg1OTkyMzhhZjUzMmQ0NmRiOWMxYjAzODliOGJiZWI3MDk5OWRhYjMzZCIsCiAgICAgICJtZXRhZGF0YSIgOiB7CiAgICAgICAgIm1vZGVsIiA6ICJzbGltIgogICAgICB9CiAgICB9CiAgfQp9"
    }
}
