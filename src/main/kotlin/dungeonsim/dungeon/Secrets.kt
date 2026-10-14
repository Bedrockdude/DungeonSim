package dungeonsim.dungeon

import com.google.gson.JsonParser
import dungeonsim.DungeonSim
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChestBlock
import kotlin.io.path.readText
import com.mojang.authlib.GameProfile
import net.minecraft.core.component.DataComponentMap
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.world.item.component.ResolvableProfile
import java.util.UUID

enum class SecretType { CHEST, ITEM, BAT, ESSENCE }

/** A non-chest secret: an item on the floor, a bat, or a wither essence. Chests live in [Room.secretChests]. */
class Secret(val room: Room, val type: SecretType, val pos: BlockPos) {
    var found = false
    var entity: Entity? = null
}

/**
 * Secret locations per room, converted from DungeonRoomsMod's secretlocations.json (GPL-3.0, Quantizr) into
 * room-data coordinates. Our room scans are missing many chests, so chests listed here are placed if absent.
 */
object SecretData {
    class Entry(val type: String, val x: Int, val y: Int, val z: Int)

    private val byRoom: Map<String, List<Entry>> by lazy {
        val path = FabricLoader.getInstance().getModContainer(DungeonSim.MOD_ID).orElseThrow()
            .findPath("data/dungeonsim/secrets.json").orElse(null) ?: return@lazy emptyMap()
        val json = JsonParser.parseString(path.readText()).asJsonObject
        json.entrySet().filter { it.value.isJsonArray }.associate { (name, list) ->
            name.lowercase() to list.asJsonArray.map { e ->
                val o = e.asJsonObject
                Entry(o["type"].asString, o["x"].asInt, o["y"].asInt, o["z"].asInt)
            }
        }
    }

    fun forRoom(name: String) = byRoom[name.lowercase()].orEmpty()

    /** Hypixel secret items; mods only care that it's an item on the floor. */
    private val ITEMS = listOf(
        "§9Spirit Leap" to Items.ENDER_PEARL, "§aDecoy" to Items.ZOMBIE_SPAWN_EGG, "§9Inflatable Jerry" to Items.VILLAGER_SPAWN_EGG,
        "§aTreasure Talisman" to Items.GOLD_NUGGET, "§fTraining Weights" to Items.LEATHER_HELMET, "§9Healing VIII Splash Potion" to Items.SPLASH_POTION,
    )

    /** Places missing chests and records the other secrets. Runs once, after the room is built. */
    fun setup(room: Room, level: ServerLevel) {
        for (e in forRoom(room.name)) {
            val pos = room.worldPos(e.x, e.y, e.z)
            when (e.type) {
                "chest" -> {
                    if (pos in room.secretChests) continue
                    if (!level.getBlockState(pos).isAir) continue
                    val facing = Direction.Plane.HORIZONTAL.firstOrNull { level.getBlockState(pos.relative(it)).isAir } ?: Direction.NORTH
                    level.setBlock(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing), Block.UPDATE_CLIENTS)
                    room.secretChests += pos
                }
                "item" -> room.secrets += Secret(room, SecretType.ITEM, pos)
                "bat" -> room.secrets += Secret(room, SecretType.BAT, pos)
                "essence" -> room.secrets += Secret(room, SecretType.ESSENCE, pos)
                "superboom" -> room.superboomWalls += pos
            }
        }
        for (s in room.secrets) if (s.type != SecretType.BAT) spawn(s, level)
    }

    /** Bats only appear once someone walks in, like on Hypixel. */
    fun onDiscover(room: Room) {
        for (s in room.secrets) if (s.type == SecretType.BAT && !s.found && s.entity == null) spawn(s, room.dungeon.level)
    }

    private fun spawn(s: Secret, level: ServerLevel) {
        val x = s.pos.x + 0.5
        val z = s.pos.z + 0.5
        val e: Entity = when (s.type) {
            SecretType.ITEM -> {
                val (name, item) = ITEMS[Math.floorMod(s.pos.hashCode(), ITEMS.size)]
                val stack = ItemStack(item)
                stack.set(DataComponents.CUSTOM_NAME, Component.literal(name))
                ItemEntity(level, x, s.pos.y.toDouble(), z, stack, 0.0, 0.0, 0.0).apply { setUnlimitedLifetime() }
            }
            SecretType.BAT -> EntityType.BAT.create(level, EntitySpawnReason.TRIGGERED)!!.apply {
                snapTo(x, s.pos.y + 0.5, z, 0f, 0f)
                setPersistenceRequired()
            }
            SecretType.ESSENCE -> {
                // Hypixel's essence is a player head block owned by a fixed profile; mods recognise it by that UUID.
                if (!level.getBlockState(s.pos).isAir) return
                level.setBlock(s.pos, Blocks.PLAYER_HEAD.defaultBlockState(), Block.UPDATE_CLIENTS)
                level.getBlockEntity(s.pos)?.applyComponents(
                    DataComponentMap.builder().set(DataComponents.PROFILE, ResolvableProfile.createResolved(GameProfile(ESSENCE_ID, "Wither Essence"))).build(),
                    DataComponentPatch.EMPTY,
                )
                return
            }
            SecretType.CHEST -> return
        }
        e.addTag(Dungeon.ENTITY_TAG)
        level.addFreshEntity(e)
        s.entity = e
    }

    /** Items and bats are collected by picking them up or killing them. */
    fun tick(room: Room) {
        for (s in room.secrets) {
            if (s.found) continue
            val e = s.entity ?: continue
            when (s.type) {
                SecretType.ITEM -> if (e.isRemoved) {
                    val p = room.dungeon.players().minByOrNull { it.distanceToSqr(e) }
                    if (p != null) found(s, p)
                }
                SecretType.BAT -> if (!e.isAlive || e.isRemoved) {
                    val p = room.dungeon.players().minByOrNull { it.distanceToSqr(e) }
                    if (p != null) found(s, p)
                }
                else -> {}
            }
        }
    }

    /** Clicking a wither essence skull. Returns true if [pos] was one. */
    fun interactBlock(dungeon: Dungeon, player: ServerPlayer, pos: BlockPos): Boolean {
        val s = dungeon.rooms.firstNotNullOfOrNull { r -> r.secrets.firstOrNull { it.type == SecretType.ESSENCE && it.pos == pos && !it.found } } ?: return false
        dungeon.level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
        found(s, player)
        player.sendSystemMessage(Component.literal("§a${player.name.string} §efound a §dWither Essence§e! Everyone gains an extra essence!"))
        return true
    }

    fun found(s: Secret, player: ServerPlayer) {
        if (s.found) return
        s.found = true
        s.room.dungeon.onSecretFound(s.room, player, s.pos)
    }

    val ESSENCE_ID: UUID = UUID.fromString("2865274b-3097-394e-8149-ec629c72d850")
}
