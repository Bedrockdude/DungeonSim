package dungeonsim.dungeon.rooms

import dungeonsim.data.RoomType
import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.Room
import dungeonsim.dungeon.RoomStatus
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor

interface RoomBehaviour {
    val room: Room
    fun onDiscover() {}
    fun tick() {}
    fun onInteractBlock(player: ServerPlayer, pos: BlockPos): Boolean = false

    /** Return false to cancel damage to an entity that belongs to this room. */
    fun allowDamage(entity: LivingEntity, source: DamageSource): Boolean = true
}

object RoomBehaviours {
    fun create(room: Room): RoomBehaviour = when {
        room.type == RoomType.ENTRANCE -> EntranceRoom(room)
        room.type == RoomType.FAIRY -> FairyRoom(room)
        room.type == RoomType.BLOOD -> BloodRoom(room)
        room.type == RoomType.YELLOW -> MinibossRoom(room)
        room.name.equals("King Midas", true) -> MinibossRoom(room, Miniboss.KING_MIDAS)
        room.name.equals("Ice Fill", true) -> IceFillPuzzle(room)
        room.name.equals("Ice Path", true) -> IcePathPuzzle(room)
        room.name.equals("Blaze Lower", true) -> BlazePuzzle(room, ascending = true)
        room.name.equals("Blaze Upper", true) -> BlazePuzzle(room, ascending = false)
        room.name.equals("Quiz", true) -> QuizPuzzle(room)
        room.type == RoomType.PUZZLE -> UnsimulatedPuzzle(room)
        room.type == RoomType.TRAP -> MobRoom(room, extraMobs = 3)
        else -> MobRoom(room)
    }
}

class EntranceRoom(override val room: Room) : RoomBehaviour

class FairyRoom(override val room: Room) : RoomBehaviour {
    override fun onDiscover() = room.dungeon.complete(room)
    override fun tick() {
        if (room.dungeon.ticks % 20 != 0) return
        room.dungeon.playersIn(room).forEach { it.addEffect(MobEffectInstance(MobEffects.REGENERATION, 40, 2, false, false)) }
    }
}

/**
 * Shared mob tracking. Like Hypixel, the room is cleared (and its key drops) once every starred mob is dead;
 * unstarred mobs are just in the way.
 */
abstract class MobTrackingRoom(final override val room: Room) : RoomBehaviour {
    /** Starred mobs that still need to die. */
    protected val mobs = mutableListOf<LivingEntity>()
    protected var doneSpawning = true
    protected val dungeon: Dungeon get() = room.dungeon

    /** Where each starred mob spawned, so mobs that get stuck or fall out of the room can be put back. */
    private val homes = HashMap<LivingEntity, BlockPos>()

    override fun tick() {
        if (room.status != RoomStatus.DISCOVERED) return
        // Environmental damage is cancelled for dungeon mobs, so a mob in a wall, in lava or below the room
        // would otherwise live forever and the room could never clear.
        if (dungeon.ticks % 20 == 0) for (m in mobs) {
            val home = homes[m] ?: continue
            val lost = m.y < room.data.bottom - 2 || dungeon.roomAt(m.x, m.z) == null || m.isInWall || m.isInLava
            if (lost) m.teleportTo(home.x + 0.5, home.y.toDouble(), home.z + 0.5)
        }
        mobs.removeIf { m ->
            val dead = !m.isAlive || m.isRemoved
            if (dead) room.lastMobDeath = m.blockPosition()
            dead
        }
        if (doneSpawning && mobs.isEmpty()) onCleared()
    }

    protected open fun onCleared() = dungeon.complete(room)

    protected fun spawn(
        kind: MobKind, pos: BlockPos, nameOverride: String? = null, health: Double? = null, starred: Boolean = true, yaw: Float? = null,
    ): LivingEntity? {
        val name = nameOverride ?: kind.displayName
        val hp = health ?: if (starred) kind.health else kind.health / 3
        val mob = spawnMob(MobLooks.carrier(kind.displayName) ?: kind.type, name, pos, yaw, kind.attack, hp, starred) { mob ->
            kind.speed?.let { mob.getAttribute(Attributes.MOVEMENT_SPEED)?.baseValue = it }
            kind.weapon?.let { mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack(it)) }
            kind.gear.forEach { (slot, stack) -> mob.setItemSlot(slot, stack.copy()) }
            if (kind.baby) mob.isBaby = true
            MobLooks.apply(mob, kind.displayName)
        }
        return mob
    }

    protected fun spawnBoss(boss: Miniboss, pos: BlockPos, yaw: Float? = null): LivingEntity? =
        spawnMob(MobLooks.carrier(boss.displayName) ?: boss.type, boss.displayName, pos, yaw, boss.attack, boss.health, true) { mob ->
            mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack(boss.weapon))
            boss.gear.forEach { (slot, stack) -> mob.setItemSlot(slot, stack.copy()) }
            MobLooks.apply(mob, boss.displayName)
        }

    private fun spawnMob(
        type: EntityType<*>, name: String, pos: BlockPos, yaw: Float?, attack: Double, hp: Double, starred: Boolean, dress: (Mob) -> Unit,
    ): LivingEntity? {
        if (!dungeonsim.SimOptions.mobSpawns || dungeon.layout.studio != null) return null
        val level = dungeon.level
        val mob = type.create(level, EntitySpawnReason.MOB_SUMMONED) as? Mob ?: return null
        val facing = yaw ?: (dungeon.random.nextFloat() * 360f)
        mob.snapTo(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, facing, 0f)
        mob.yHeadRot = facing
        mob.yBodyRot = facing
        mob.setPersistenceRequired()
        mob.getAttribute(Attributes.ATTACK_DAMAGE)?.baseValue = attack
        mob.addTag(Dungeon.ENTITY_TAG)
        // A helmet stops skeletons/zombies burning; mobs with their own gear overwrite it.
        mob.setItemSlot(EquipmentSlot.HEAD, ItemStack(Items.LEATHER_HELMET))
        dress(mob)
        EquipmentSlot.entries.forEach { mob.setDropChance(it, 0f) }
        level.addFreshEntity(mob)
        dungeonsim.dungeon.MobHealth.register(mob, name, hp, starred)
        if (starred) {
            mobs += mob
            homes[mob] = pos
        }
        return mob
    }

    /** Recorded spawn position in this room, nudged up out of slabs/stairs the recorded feet position can land in. */
    protected fun recordedPos(s: MobSpawnData.Spawn): BlockPos {
        val level = dungeon.level
        var pos = room.worldPos(s.x, s.y, s.z)
        var tries = 0
        while (tries++ < 3 && !(level.getBlockState(pos).getCollisionShape(level, pos).isEmpty && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty)) pos = pos.above()
        return pos
    }

    protected fun recordedYaw(s: MobSpawnData.Spawn) = s.yaw?.let { room.rotation.rotateYaw(it) }
}

/**
 * How each mob looks on Hypixel (entity, armour, dye colours, skull skins), recorded from real runs
 * (see tools/extract_mob_data.py). Hypixel draws some mobs as fake players; their skins aren't in the recordings, so
 * they become zombies (skeletons if they shoot) wearing the recorded gear.
 */
object MobLooks {
    private class Look(val entity: String, val equipment: Map<EquipmentSlot, ItemStack>)

    private val SLOTS = mapOf(
        "mainhand" to EquipmentSlot.MAINHAND, "offhand" to EquipmentSlot.OFFHAND, "head" to EquipmentSlot.HEAD,
        "chest" to EquipmentSlot.CHEST, "legs" to EquipmentSlot.LEGS, "feet" to EquipmentSlot.FEET,
    )

    private val looks: Map<String, Look> by lazy {
        val path = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(dungeonsim.DungeonSim.MOD_ID).orElseThrow()
            .findPath("data/dungeonsim/mob_appearance.json").orElse(null) ?: return@lazy emptyMap()
        val json = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).asJsonObject
        json.entrySet().associate { (name, v) ->
            val o = v.asJsonObject
            val gear = o.getAsJsonObject("equipment").entrySet().mapNotNull { (slot, item) ->
                val s = SLOTS[slot] ?: return@mapNotNull null
                s to item(item.asJsonObject)
            }.toMap()
            name.lowercase() to Look(o["entity"].asString, gear)
        }
    }

    private fun item(o: com.google.gson.JsonObject): ItemStack {
        val item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(o["id"].asString))
        val stack = ItemStack(item)
        o["color"]?.let { stack.set(DataComponents.DYED_COLOR, DyedItemColor(it.asInt)) }
        o["texture"]?.let { stack.set(DataComponents.PROFILE, Room.profile(it.asString)) }
        if (o["glint"]?.asBoolean == true) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        return stack
    }

    /** The entity to spawn for this mob, or null to keep the default. */
    fun carrier(name: String): EntityType<*>? {
        val look = looks[name.lowercase()] ?: return null
        if (look.entity == "minecraft:player") {
            val ranged = look.equipment[EquipmentSlot.MAINHAND]?.`is`(Items.BOW) == true
            return if (ranged) EntityType.SKELETON else EntityType.ZOMBIE
        }
        return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.parse(look.entity))
    }

    /** Replaces the mob's gear with its recorded Hypixel gear. Slots Hypixel leaves empty are cleared. */
    fun apply(mob: Mob, name: String) {
        val look = looks[name.lowercase()] ?: return
        for (slot in SLOTS.values) {
            val stack = look.equipment[slot]
            // Keep the anti-burn helmet on bare-headed undead.
            if (stack == null && slot == EquipmentSlot.HEAD) continue
            mob.setItemSlot(slot, stack?.copy() ?: ItemStack.EMPTY)
        }
    }
}

private fun dyed(item: Item, rgb: Int) = ItemStack(item).also { it.set(DataComponents.DYED_COLOR, DyedItemColor(rgb)) }

private fun armor(head: ItemStack, chest: ItemStack, legs: ItemStack, feet: ItemStack) =
    mapOf(EquipmentSlot.HEAD to head, EquipmentSlot.CHEST to chest, EquipmentSlot.LEGS to legs, EquipmentSlot.FEET to feet)

private fun leather(rgb: Int) = armor(dyed(Items.LEATHER_HELMET, rgb), dyed(Items.LEATHER_CHESTPLATE, rgb), dyed(Items.LEATHER_LEGGINGS, rgb), dyed(Items.LEATHER_BOOTS, rgb))

private fun suit(head: Item, chest: Item, legs: Item, feet: Item) = armor(ItemStack(head), ItemStack(chest), ItemStack(legs), ItemStack(feet))

private val IRON = suit(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS)
private val GOLD = suit(Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS)
private val DIAMOND = suit(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS)
private val NETHERITE = suit(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS)
private val CHAIN = suit(Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS)

/**
 * The Catacombs mob roster, named as on Hypixel. [health] is SkyBlock health (approx. Floor 7), [attack] is vanilla
 * damage (1 = 1k SkyBlock damage vs. a 40 HP player). Names are plain; MobHealth adds the "✯" for starred mobs.
 * Hypixel gives many of these player skins; dyed armour stands in for them.
 */
enum class MobKind(
    val type: EntityType<*>,
    val displayName: String,
    val weapon: Item?,
    val health: Double,
    val attack: Double,
    val gear: Map<EquipmentSlot, ItemStack> = emptyMap(),
    val speed: Double? = null,
    val baby: Boolean = false,
) {
    // Zombies
    CRYPT_LURKER(EntityType.ZOMBIE, "Crypt Lurker", Items.IRON_SWORD, 2_000_000.0, 5.0),
    CRYPT_DREADLORD(EntityType.ZOMBIE, "Crypt Dreadlord", Items.NETHERITE_SWORD, 3_500_000.0, 7.0, leather(0x1D1D21)),
    CRYPT_SOULEATER(EntityType.ZOMBIE, "Crypt Souleater", Items.DIAMOND_SWORD, 3_000_000.0, 6.0, leather(0x3B0A45)),
    CRYPT_UNDEAD(EntityType.ZOMBIE, "Crypt Undead", Items.STONE_SWORD, 1_000_000.0, 4.0, baby = true),
    ZOMBIE_GRUNT(EntityType.ZOMBIE, "Zombie Grunt", Items.WOODEN_SWORD, 1_200_000.0, 4.0, leather(0x6B4A2B)),
    ZOMBIE_SOLDIER(EntityType.ZOMBIE, "Zombie Soldier", Items.IRON_SWORD, 2_000_000.0, 5.0, IRON),
    ZOMBIE_KNIGHT(EntityType.ZOMBIE, "Zombie Knight", Items.GOLDEN_SWORD, 3_000_000.0, 6.0, GOLD),
    ZOMBIE_COMMANDER(EntityType.ZOMBIE, "Zombie Commander", Items.DIAMOND_SWORD, 4_000_000.0, 7.0, DIAMOND),
    ZOMBIE_LORD(EntityType.ZOMBIE, "Zombie Lord", Items.DIAMOND_SWORD, 5_000_000.0, 8.0, leather(0x9B01C1)),
    TANK_ZOMBIE(EntityType.ZOMBIE, "Tank Zombie", null, 5_000_000.0, 6.0, leather(0x7F3300), speed = 0.18),
    SUPER_TANK_ZOMBIE(EntityType.ZOMBIE, "Super Tank Zombie", null, 8_000_000.0, 8.0, NETHERITE, speed = 0.18),

    // Skeletons
    SKELETON_GRUNT(EntityType.SKELETON, "Skeleton Grunt", Items.BOW, 1_000_000.0, 3.0),
    SKELETON_SOLDIER(EntityType.SKELETON, "Skeleton Soldier", Items.BOW, 1_500_000.0, 4.0, CHAIN),
    SKELETON_MASTER(EntityType.SKELETON, "Skeleton Master", Items.BOW, 4_000_000.0, 6.0, leather(0xFF6B0B)),
    SKELETON_LORD(EntityType.SKELETON, "Skeleton Lord", Items.BOW, 5_000_000.0, 7.0, leather(0x268105)),
    SKELETOR(EntityType.SKELETON, "Skeletor", Items.BOW, 3_000_000.0, 6.0, leather(0x5B5B5B)),
    SNIPER(EntityType.SKELETON, "Sniper", Items.BOW, 2_000_000.0, 7.0, leather(0x2F5E2F)),
    SUPER_ARCHER(EntityType.SKELETON, "Super Archer", Items.BOW, 3_500_000.0, 7.0, leather(0xB02E26)),
    SCARED_SKELETON(EntityType.SKELETON, "Scared Skeleton", null, 800_000.0, 2.0, speed = 0.35),

    // Others
    WITHERMANCER(EntityType.WITHER_SKELETON, "Withermancer", Items.STONE_SWORD, 3_500_000.0, 7.0),
    LONELY_SPIDER(EntityType.SPIDER, "Lonely Spider", null, 1_000_000.0, 3.0),
    CELLAR_SPIDER(EntityType.CAVE_SPIDER, "Cellar Spider", null, 700_000.0, 3.0),
    FELS(EntityType.ENDERMAN, "Fels", null, 4_000_000.0, 8.0),
    DEATHMITE(EntityType.SILVERFISH, "Deathmite", null, 600_000.0, 4.0),

    // The Watcher's undeads (blood room)
    REVOKER(EntityType.ZOMBIE, "Revoker", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x404040)),
    PSYCHO(EntityType.ZOMBIE, "Psycho", Items.IRON_AXE, 6_000_000.0, 7.0, leather(0xAA0000)),
    REAPER(EntityType.WITHER_SKELETON, "Reaper", Items.NETHERITE_HOE, 6_000_000.0, 8.0, leather(0x101010)),
    CANNIBAL(EntityType.ZOMBIE, "Cannibal", Items.BONE, 6_000_000.0, 7.0, leather(0x8B4513)),
    MUTE(EntityType.ZOMBIE, "Mute", Items.STONE_SWORD, 6_000_000.0, 7.0, leather(0xFFFFFF)),
    OOZE(EntityType.ZOMBIE, "Ooze", Items.SLIME_BALL, 6_000_000.0, 7.0, leather(0x55FF55)),
    PUTRID(EntityType.HUSK, "Putrid", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x6B8E23)),
    FREAK(EntityType.ZOMBIE, "Freak", Items.GOLDEN_AXE, 6_000_000.0, 7.0, leather(0xFF55FF)),
    LEECH(EntityType.ZOMBIE, "Leech", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x5C0000)),
    TEAR(EntityType.ZOMBIE, "Tear", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x5555FF)),
    PARASITE(EntityType.ZOMBIE, "Parasite", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x7FCC19)),
    FLAMER(EntityType.ZOMBIE, "Flamer", Items.BLAZE_ROD, 6_000_000.0, 7.0, leather(0xFF8800)),
    SKULL(EntityType.SKELETON, "Skull", Items.BOW, 6_000_000.0, 7.0, leather(0xDDDDDD)),
    MR_DEAD(EntityType.ZOMBIE, "Mr. Dead", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x222222)),
    VADER(EntityType.WITHER_SKELETON, "Vader", Items.NETHERITE_SWORD, 6_000_000.0, 8.0, leather(0x000000)),
    FROST(EntityType.STRAY, "Frost", Items.BOW, 6_000_000.0, 7.0, leather(0x9AD3F0)),
    WALKER(EntityType.ZOMBIE, "Walker", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x996633)),
    WANDERING_SOUL(EntityType.ZOMBIE, "Wandering Soul", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0xB5E6FF)),
    BONZO(EntityType.ZOMBIE, "Bonzo", Items.BLAZE_ROD, 6_000_000.0, 7.0, leather(0xFF5555)),
    SCARF(EntityType.ZOMBIE, "Scarf", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0x8E44AD)),
    LIVID(EntityType.ZOMBIE, "Livid", Items.IRON_SWORD, 6_000_000.0, 7.0, leather(0xEEEEEE)),
    SPIRIT_BEAR(EntityType.POLAR_BEAR, "Spirit Bear", null, 6_000_000.0, 8.0);

    companion object {
        /** Mobs found in ordinary rooms. */
        val NORMAL = listOf(
            CRYPT_LURKER, CRYPT_DREADLORD, CRYPT_SOULEATER, CRYPT_UNDEAD, ZOMBIE_GRUNT, ZOMBIE_SOLDIER, ZOMBIE_KNIGHT,
            ZOMBIE_COMMANDER, TANK_ZOMBIE, SUPER_TANK_ZOMBIE, SKELETON_GRUNT, SKELETON_SOLDIER, SKELETON_MASTER, SKELETOR,
            SNIPER, SUPER_ARCHER, SCARED_SKELETON, WITHERMANCER, LONELY_SPIDER, CELLAR_SPIDER, FELS,
        )

        /** The Watcher's undeads, spawned in the blood room. */
        val WATCHER = listOf(
            REVOKER, PSYCHO, REAPER, CANNIBAL, MUTE, OOZE, PUTRID, FREAK, LEECH, TEAR, PARASITE, FLAMER, SKULL,
            MR_DEAD, VADER, FROST, WALKER, WANDERING_SOUL, BONZO, SCARF, LIVID, SPIRIT_BEAR,
        )

        fun byName(name: String) = entries.firstOrNull { it.displayName.equals(name, true) }
    }
}

/**
 * Hypixel rooms spawn their mobs in small packs of one mob type, mostly starred with a few unstarred hangers-on.
 * We don't have Hypixel's per-room spawn points, so packs are placed on open floor inside the room.
 */
class MobRoom(room: Room, private val extraMobs: Int = 0) : MobTrackingRoom(room) {
    override fun onDiscover() {
        if (spawnRecorded()) return
        val r = dungeon.random
        val packs = room.cells.size + r.nextInt(2) + if (extraMobs > 0) 1 else 0
        // The Deathmite room is full of Deathmites instead of the usual mobs.
        val pool = if (room.name.equals("Deathmite", true)) listOf(MobKind.DEATHMITE) else MobKind.NORMAL
        for (center in room.floorSpots(dungeon.level, packs, r)) {
            val kind = pool.random(r)
            val starred = 1 + r.nextInt(2)
            val unstarred = r.nextInt(3)
            val spots = listOf(center) + room.spotsNear(dungeon.level, center, starred + unstarred - 1, r)
            spots.forEachIndexed { i, pos -> spawn(kind, pos, starred = i < starred) }
        }
        dungeonsim.DungeonSim.LOGGER.info("[mobs] {} spawned {} starred mobs", room.name, mobs.size)
    }

    /** Spawns the mobs recorded in real Hypixel runs for this room (see [MobSpawnData]). False if there are none. */
    private fun spawnRecorded(): Boolean {
        val spawns = MobSpawnData.forRoom(room.name, dungeon.random)
        if (spawns.isEmpty()) return false
        for (s in spawns) {
            val pos = recordedPos(s)
            // On later floors Hypixel also puts minibosses in ordinary rooms.
            val boss = Miniboss.byName(s.mob)
            if (boss != null) { spawnBoss(boss, pos, recordedYaw(s)); continue }
            val kind = MobKind.byName(s.mob) ?: continue
            spawn(kind, pos, starred = s.starred, yaw = recordedYaw(s))
        }
        dungeonsim.DungeonSim.LOGGER.info("[mobs] {} spawned {} recorded mobs ({} starred)", room.name, spawns.size, mobs.size)
        return true
    }
}

/**
 * Mob spawn points per room, extracted from recorded Hypixel runs (Examples/Data): each mob's first-seen position,
 * converted to room-data coordinates, with its name and star from the armor stand above it.
 */
object MobSpawnData {
    /** [yaw] is room-relative (unrotated). */
    class Spawn(val x: Int, val y: Int, val z: Int, val mob: String, val starred: Boolean, val yaw: Float?)

    /** Room -> one spawn set per recorded run. Hypixel rolls a room's mobs fresh every run, so sets are never merged. */
    private val byRoom: Map<String, List<List<Spawn>>> by lazy {
        val path = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(dungeonsim.DungeonSim.MOD_ID).orElseThrow()
            .findPath("data/dungeonsim/mob_spawns.json").orElse(null) ?: return@lazy emptyMap()
        val json = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).asJsonObject
        json.entrySet().filter { it.value.isJsonArray }.associate { (name, sets) ->
            name.lowercase() to sets.asJsonArray.map { set ->
                set.asJsonArray.map { e ->
                    val o = e.asJsonObject
                    Spawn(o["x"].asInt, o["y"].asInt, o["z"].asInt, o["mob"].asString, o["starred"].asBoolean, o["yaw"]?.asFloat)
                }
            }
        }
    }

    /**
     * One recorded run's mobs for this room. Sets much smaller than the biggest come from runs where the recording
     * only caught part of the room (teammates got there first), so only near-complete sets are picked.
     */
    fun forRoom(name: String, random: kotlin.random.Random): List<Spawn> {
        val sets = byRoom[name.lowercase()].orEmpty()
        val biggest = sets.maxOfOrNull { it.size } ?: return emptyList()
        return sets.filter { it.size >= biggest * 0.6 }.random(random)
    }
}

/** Dungeon minibosses. Like a starred mob, killing one clears the room. */
enum class Miniboss(val type: EntityType<*>, val displayName: String, val weapon: Item, val gear: Map<EquipmentSlot, ItemStack>, val health: Double, val attack: Double) {
    LOST_ADVENTURER(EntityType.ZOMBIE, "Lost Adventurer", Items.DIAMOND_SWORD,
        armor(dyed(Items.LEATHER_HELMET, 0xF0C64B), ItemStack(Items.GOLDEN_CHESTPLATE), ItemStack(Items.GOLDEN_LEGGINGS), ItemStack(Items.GOLDEN_BOOTS)), 30_000_000.0, 10.0),
    ANGRY_ARCHAEOLOGIST(EntityType.ZOMBIE, "Angry Archaeologist", Items.DIAMOND_SWORD, DIAMOND, 35_000_000.0, 12.0),
    FROZEN_ADVENTURER(EntityType.STRAY, "Frozen Adventurer", Items.BOW,
        armor(ItemStack(Items.ICE), dyed(Items.LEATHER_CHESTPLATE, 0xA0D8F0), dyed(Items.LEATHER_LEGGINGS, 0xA0D8F0), dyed(Items.LEATHER_BOOTS, 0xA0D8F0)), 30_000_000.0, 10.0),
    SHADOW_ASSASSIN(EntityType.ZOMBIE, "Shadow Assassin", Items.IRON_SWORD, leather(0x1B1B1B), 25_000_000.0, 14.0),
    KING_MIDAS(EntityType.ZOMBIE, "King Midas", Items.GOLDEN_SWORD, GOLD, 40_000_000.0, 12.0);

    companion object {
        /** Bosses a yellow room can roll when the room itself doesn't decide. */
        val RANDOM = listOf(LOST_ADVENTURER, ANGRY_ARCHAEOLOGIST, FROZEN_ADVENTURER)

        fun byName(name: String) = entries.firstOrNull { it.displayName.equals(name, true) }
    }
}

/** Only the miniboss is starred; any recorded room mobs around it are just in the way. */
class MinibossRoom(room: Room, private val forced: Miniboss? = null) : MobTrackingRoom(room) {
    override fun onDiscover() {
        val recorded = MobSpawnData.forRoom(room.name, dungeon.random)
        val bossSpot = recorded.firstOrNull { Miniboss.byName(it.mob) != null }
        for (s in recorded) if (s !== bossSpot) MobKind.byName(s.mob)?.let { spawn(it, recordedPos(s), starred = false, yaw = recordedYaw(s)) }

        val pos = bossSpot?.let(::recordedPos) ?: run {
            val center = room.centerOf(room.cells.first())
            room.findFloor(dungeon.level, center.x, center.z) ?: room.floorSpots(dungeon.level, 1, dungeon.random).firstOrNull()
        } ?: run { dungeon.complete(room); return }
        val boss = forced ?: if (room.name.equals("Shadow Assassin", true)) Miniboss.SHADOW_ASSASSIN else Miniboss.RANDOM.random(dungeon.random)
        spawnBoss(boss, pos, bossSpot?.let(::recordedYaw))
    }
}

/** Blood room: The Watcher spawns waves of mobs. Clearing them opens the (boss) portal. */
class BloodRoom(room: Room) : MobTrackingRoom(room) {
    private var toSpawn = 0
    private var started = false

    override fun onDiscover() {
        doneSpawning = false
        dungeon.broadcast("§c[BOSS] The Watcher§r: Things feel a little more roomy now, eh?")
        dungeon.schedule(40) { dungeon.broadcast("§c[BOSS] The Watcher§r: Let's see how you can handle this.") }
        toSpawn = 10 + dungeon.random.nextInt(5)
        started = true
    }

    override fun tick() {
        if (started && toSpawn > 0 && dungeon.ticks % 40 == 0 && dungeon.playersIn(room).isNotEmpty()) {
            val n = minOf(toSpawn, 2)
            room.floorSpots(dungeon.level, n, dungeon.random).forEach { spawn(MobKind.WATCHER.random(dungeon.random), it) }
            toSpawn -= n
            if (toSpawn <= 0) {
                doneSpawning = true
                dungeon.broadcast("§c[BOSS] The Watcher§r: That will be enough for now.")
            }
        }
        super.tick()
    }

    override fun onCleared() {
        dungeon.complete(room)
        dungeon.onBloodCleared()
    }
}

/** Puzzles we have room data for but no simulation of yet: solved on entry so the run can continue. */
class UnsimulatedPuzzle(override val room: Room) : RoomBehaviour {
    override fun onDiscover() {
        room.dungeon.broadcast("§d${room.name} §7isn't simulated yet, so it has been auto-completed.")
        room.dungeon.complete(room)
    }
}
