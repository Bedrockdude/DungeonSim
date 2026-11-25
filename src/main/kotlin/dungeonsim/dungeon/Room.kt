package dungeonsim.dungeon

import com.google.gson.JsonObject
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import com.google.common.collect.ImmutableMultimap
import dungeonsim.data.RoomData
import dungeonsim.data.RoomShape
import dungeonsim.data.RoomType
import dungeonsim.layout.GRID
import dungeonsim.world.LegacyBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponentMap
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SkullBlock
import net.minecraft.world.level.block.WallSkullBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.core.Direction
import java.util.UUID
import dungeonsim.dungeon.rooms.RoomBehaviour

enum class RoomStatus { UNDISCOVERED, DISCOVERED, COMPLETE, FAILED }

class Neighbour(val room: Room, val door: Door)

class Room(val dungeon: Dungeon, val data: RoomData, val cells: List<Int>) {
    val neighbours = mutableListOf<Neighbour>()
    var rotation = Rot.NORTH
    var status = RoomStatus.UNDISCOVERED
    var lastMobDeath: BlockPos? = null
    var secretsFound = 0
    val secretChests = mutableListOf<BlockPos>()
    /** Item, bat and wither essence secrets. */
    val secrets = mutableListOf<Secret>()
    /** Spots next to the weak walls a Superboom can blow open (from DungeonRoomsMod's data). */
    val superboomWalls = mutableListOf<BlockPos>()
    /** Crypts not yet blown up, each as its blocks (see [Crypts]). */
    val crypts = mutableListOf<Set<BlockPos>>()
    /** Floor blocks that drop away when stepped on (see [FallingFloors]). */
    val fallingFloor = HashSet<BlockPos>()
    val secretCount get() = secretChests.size + secrets.size
    val foundChests = HashSet<BlockPos>()
    /** Secret chests taken out of the world until a player comes near (see [SecretData.reveal]). */
    val hiddenChests = HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>()
    /** Dungeon tick at which each hidden secret (by position) should appear, once a player has come near it. */
    val secretRevealAt = HashMap<BlockPos, Int>()
    lateinit var behaviour: RoomBehaviour

    val type: RoomType get() = data.type
    val name: String get() = data.name

    val minCellX get() = cells.minOf { it % GRID }
    val minCellZ get() = cells.minOf { it / GRID }

    /** Computes rotation once neighbours are known (port of RustClear's get_rotation_from_segments). */
    fun computeRotation() {
        val xs = cells.map { it % GRID }
        val zs = cells.map { it / GRID }
        val width = xs.max() - xs.min() + 1
        val length = zs.max() - zs.min() + 1
        rotation = when (cells.size) {
            1 -> {
                // For a 1x1 the rotation is driven by door positions: mask bits are N,E,S,W.
                when (dungeon.doorMask(cells[0])) {
                    // Straight room data has its doors north and south.
                    0b1111, 0b1010 -> Rot.NORTH
                    0b0101 -> Rot.EAST
                    0b1000, 0b0011, 0b1011 -> Rot.NORTH
                    0b0100, 0b1001, 0b1101 -> Rot.EAST
                    0b0010, 0b1100, 0b1110 -> Rot.SOUTH
                    0b0001, 0b0110, 0b0111 -> Rot.WEST
                    else -> Rot.NORTH
                }
            }
            // Long room data runs along Z (e.g. 1x2 is 31x63), so rooms laid out along X are rotated EAST.
            2 -> if (width == 1) Rot.NORTH else Rot.EAST
            3 -> if (width == 2 && length == 2) {
                val corner = cells.first { a ->
                    cells.all { b -> Math.abs(a % GRID - b % GRID) + Math.abs(a / GRID - b / GRID) <= 1 }
                }
                val cx = corner % GRID
                val cz = corner / GRID
                when {
                    cx == xs.min() && cz == zs.min() -> Rot.EAST
                    cx == xs.max() && cz == zs.min() -> Rot.SOUTH
                    cx == xs.max() && cz == zs.max() -> Rot.WEST
                    else -> Rot.NORTH
                }
            } else if (width == 1) Rot.NORTH else Rot.EAST
            else -> if (width == 2 && length == 2) Rot.NORTH else if (width == 1) Rot.NORTH else Rot.EAST
        }
    }

    val cornerX: Int
        get() {
            val x = minCellX * 32 + Dungeon.ORIGIN_X
            return when (rotation) {
                Rot.NORTH, Rot.WEST -> x
                Rot.EAST -> x + data.length - 1
                Rot.SOUTH -> x + data.width - 1
            }
        }

    val cornerZ: Int
        get() {
            val z = minCellZ * 32 + Dungeon.ORIGIN_Z
            return when (rotation) {
                Rot.NORTH, Rot.EAST -> z
                Rot.SOUTH -> z + data.length - 1
                Rot.WEST -> z + data.width - 1
            }
        }

    /** Room-relative block position (as used by RustClear constants) to world position. */
    fun worldPos(x: Int, y: Int, z: Int) = BlockPos(cornerX + rotation.rx(x, z), y, cornerZ + rotation.rz(x, z))

    fun worldX(x: Double, z: Double) = cornerX + rotation.rx(x, z)
    fun worldZ(x: Double, z: Double) = cornerZ + rotation.rz(x, z)

    /** World position back to room-relative position. */
    fun relative(pos: BlockPos): BlockPos {
        val (rx, rz) = rotation.unrotate(pos.x - cornerX, pos.z - cornerZ)
        return BlockPos(rx, pos.y, rz)
    }

    fun containsColumn(x: Int, z: Int): Boolean {
        val lx = x - Dungeon.ORIGIN_X
        val lz = z - Dungeon.ORIGIN_Z
        if (lx < 0 || lz < 0) return false
        val cx = lx / 32
        val cz = lz / 32
        if (cx >= GRID || cz >= GRID) return false
        val idx = cx + cz * GRID
        if (idx !in cells) return false
        val inX = lx % 32
        val inZ = lz % 32
        // Edge column (31) belongs to this room only if the neighbouring cell is part of the same room.
        if (inX == 31 && (idx + 1) !in cells) return false
        if (inZ == 31 && (idx + GRID) !in cells) return false
        if (inX == 31 && inZ == 31 && (idx + GRID + 1) !in cells) return false
        return true
    }

    fun centerOf(cell: Int): BlockPos {
        val x = (cell % GRID) * 32 + Dungeon.ORIGIN_X + 15
        val z = (cell / GRID) * 32 + Dungeon.ORIGIN_Z + 15
        return BlockPos(x, 69, z)
    }

    // ------------------------------------------------------------------------------------------------ building

    fun build(level: ServerLevel) {
        val d = data
        val blocks = d.blocks
        val area = d.width * d.length
        val pos = BlockPos.MutableBlockPos()
        val connecting = mutableListOf<BlockPos>()
        for (i in blocks.indices) {
            val legacy = blocks[i].toInt() and 0xFFFF
            if (legacy == 0) continue
            val x = i % d.width
            val z = (i / d.width) % d.length
            val y = d.bottom + i / area
            var state = LegacyBlocks.get(legacy)
            if (state.isAir) continue
            state = state.rotate(rotation.mc)
            pos.set(cornerX + rotation.rx(x, z), y, cornerZ + rotation.rz(x, z))
            level.setBlock(pos, state, Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SKIP_ON_PLACE)
            if (connects(state)) connecting += pos.immutable()
            if (FallingFloors.matches(name, legacy, y)) fallingFloor += pos.immutable()
        }
        fallingFloor.retainAll { FallingFloors.hasDrop(dungeon, it) }
        if (fallingFloor.isNotEmpty()) dungeonsim.DungeonSim.LOGGER.info("[floors] {} has {} falling floor blocks", name, fallingFloor.size)
        // 1.8 worked out wall/fence/bar/pane/stair connections from neighbours instead of storing them, so the
        // converted states have none (a bare wall has no collision at all). Recompute them now everything is placed.
        for (p in connecting) {
            val updated = Block.updateFromNeighbourShapes(level.getBlockState(p), level, p)
            level.setBlock(p, updated, Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SKIP_ON_PLACE)
        }
        placeBlockEntities(level)
        spawnProps(level)
    }

    private fun connects(state: BlockState) = state.block.let {
        it is net.minecraft.world.level.block.WallBlock || it is net.minecraft.world.level.block.CrossCollisionBlock ||
            it is net.minecraft.world.level.block.StairBlock
    }

    private fun placeBlockEntities(level: ServerLevel) {
        val list = data.json.getAsJsonArray("block_entities") ?: return
        for (el in list) {
            val obj = el.asJsonObject
            val p = obj.getAsJsonArray("position")
            val rx = p[0].asInt
            val ry = p[1].asInt
            val rz = p[2].asInt
            val be = obj.getAsJsonObject("block_entity")
            if (be["type"].asString != "skull") continue
            val worldPos = worldPos(rx, data.bottom + ry, rz)
            val index = rx + rz * data.width + ry * data.width * data.length
            val meta = if (index in data.blocks.indices) data.blocks[index].toInt() and 0xF else 1
            val state = skullState(be, meta) ?: continue
            level.setBlock(worldPos, state, Block.UPDATE_CLIENTS)
            val texture = be["texture"]?.asString ?: continue
            level.getBlockEntity(worldPos)?.applyComponents(
                DataComponentMap.builder().set(DataComponents.PROFILE, profile(texture)).build(),
                DataComponentPatch.EMPTY,
            )
        }
    }

    private fun skullState(be: JsonObject, meta: Int): BlockState? {
        val type = be["skull_type"]?.asInt ?: 0
        val floor = meta and 7 <= 1
        val block = when (type) {
            0 -> if (floor) Blocks.SKELETON_SKULL else Blocks.SKELETON_WALL_SKULL
            1 -> if (floor) Blocks.WITHER_SKELETON_SKULL else Blocks.WITHER_SKELETON_WALL_SKULL
            2 -> if (floor) Blocks.ZOMBIE_HEAD else Blocks.ZOMBIE_WALL_HEAD
            4 -> if (floor) Blocks.CREEPER_HEAD else Blocks.CREEPER_WALL_HEAD
            else -> if (floor) Blocks.PLAYER_HEAD else Blocks.PLAYER_WALL_HEAD
        }
        var state = block.defaultBlockState()
        state = if (floor) {
            state.setValue(SkullBlock.ROTATION, (be["rotation"]?.asInt ?: 0) and 15)
        } else {
            val facing = when (meta and 7) {
                2 -> Direction.NORTH
                3 -> Direction.SOUTH
                4 -> Direction.WEST
                else -> Direction.EAST
            }
            state.setValue(WallSkullBlock.FACING, facing)
        }
        return state.rotate(rotation.mc)
    }

    private fun spawnProps(level: ServerLevel) {
        val list = data.json.getAsJsonArray("prop_entities") ?: return
        for (el in list) {
            val obj = el.asJsonObject
            if (obj["type"].asString != "armor_stand") continue
            val helmet = obj.getAsJsonObject("helmet") ?: continue
            val texture = helmet["skull_texture"]?.asString ?: continue
            val p = obj.getAsJsonArray("position")
            val stand = EntityType.ARMOR_STAND.create(level, EntitySpawnReason.STRUCTURE) ?: continue
            val x = p[0].asDouble
            val z = p[2].asDouble
            stand.snapTo(worldX(x, z), p[1].asDouble, worldZ(x, z), rotation.rotateYaw(obj["yaw"]?.asFloat ?: 0f), 0f)
            stand.isInvisible = obj["is_invisible"]?.asBoolean ?: true
            stand.isNoGravity = true
            stand.isInvulnerable = true
            val head = ItemStack(Items.PLAYER_HEAD)
            head.set(DataComponents.PROFILE, profile(texture))
            stand.setItemSlot(EquipmentSlot.HEAD, head)
            stand.addTag(Dungeon.ENTITY_TAG)
            level.addFreshEntity(stand)
        }
    }

    // ------------------------------------------------------------------------------------------------ spawning

    /** Finds safe, open floor spots in this room (used for mobs and keys). Avoids pits, lava, cobwebs and tight gaps. */
    fun floorSpots(level: ServerLevel, count: Int, random: kotlin.random.Random): List<BlockPos> {
        val spots = mutableListOf<BlockPos>()
        var tries = 0
        while (spots.size < count && tries < count * 60) {
            tries++
            val cell = cells.random(random)
            val x = (cell % GRID) * 32 + Dungeon.ORIGIN_X + 4 + random.nextInt(23)
            val z = (cell / GRID) * 32 + Dungeon.ORIGIN_Z + 4 + random.nextInt(23)
            findFloor(level, x, z, strict = true)?.let { if (spots.none { s -> s.distSqr(it) < 6 }) spots += it }
        }
        return spots
    }

    private fun hazardous(state: net.minecraft.world.level.block.state.BlockState) =
        !state.fluidState.isEmpty || state.`is`(Blocks.LAVA) || state.`is`(Blocks.MAGMA_BLOCK) || state.`is`(Blocks.FIRE) ||
            state.`is`(Blocks.COBWEB) || state.`is`(Blocks.CACTUS) || state.`is`(Blocks.CAMPFIRE) || state.`is`(Blocks.TNT) ||
            state.`is`(Blocks.STICKY_PISTON) || state.`is`(Blocks.PISTON) || state.`is`(Blocks.PISTON_HEAD) || state.`is`(Blocks.HOPPER) ||
            state.`is`(Blocks.CHEST) || state.`is`(Blocks.TRAPPED_CHEST)

    /** Lowest walkable floor at or above door level. With [strict], also requires a 3x3 open, safe floor. */
    fun findFloor(level: ServerLevel, x: Int, z: Int, strict: Boolean = false): BlockPos? {
        if (!containsColumn(x, z)) return null
        val pos = BlockPos.MutableBlockPos(x, 68, z)
        val top = minOf(data.bottom + data.height, 120)
        for (y in 67..top) {
            pos.setY(y)
            val below = level.getBlockState(pos)
            if (!below.isCollisionShapeFullBlock(level, pos) || hazardous(below)) continue
            val a = level.getBlockState(pos.above())
            val b = level.getBlockState(pos.above(2))
            if (!(a.isAir && b.isAir)) continue
            // Anything standing on the roof is outside the room; real floors always have something overhead.
            if (strict && !hasCeiling(level, pos)) return null
            if (strict && !openArea(level, pos)) return null
            return pos.above().immutable()
        }
        return null
    }

    private fun hasCeiling(level: ServerLevel, floor: BlockPos): Boolean {
        val top = data.bottom + data.height
        val p = BlockPos.MutableBlockPos(floor.x, floor.y + 3, floor.z)
        while (p.y <= top) {
            if (!level.getBlockState(p).isAir) return true
            p.setY(p.y + 1)
        }
        return false
    }

    /** Up to [count] safe floor spots within a few blocks of [center], for spawning a pack of mobs. */
    fun spotsNear(level: ServerLevel, center: BlockPos, count: Int, random: kotlin.random.Random): List<BlockPos> {
        val spots = mutableListOf<BlockPos>()
        var tries = 0
        while (spots.size < count && tries < count * 30) {
            tries++
            val x = center.x + random.nextInt(-3, 4)
            val z = center.z + random.nextInt(-3, 4)
            val pos = findFloor(level, x, z, strict = true) ?: continue
            if (Math.abs(pos.y - center.y) <= 2 && (spots + center).none { it.distSqr(pos) < 2 }) spots += pos
        }
        return spots
    }

    private fun openArea(level: ServerLevel, floor: BlockPos): Boolean {
        for (dx in -1..1) for (dz in -1..1) {
            val f = floor.offset(dx, 0, dz)
            val st = level.getBlockState(f)
            if (!st.isCollisionShapeFullBlock(level, f) || hazardous(st)) return false
            if (!level.getBlockState(f.above()).isAir || !level.getBlockState(f.above(2)).isAir) return false
        }
        for (dx in -2..2) for (dy in -1..2) for (dz in -2..2) if (hazardous(level.getBlockState(floor.offset(dx, dy, dz)))) return false
        return true
    }

    /** Open mid-air positions (3x3x3 of air), used to float the blaze puzzle blazes. */
    fun airSpots(level: ServerLevel, count: Int, random: kotlin.random.Random): List<BlockPos> {
        val spots = mutableListOf<BlockPos>()
        val minY = maxOf(data.bottom + 4, 60)
        val maxY = data.bottom + data.height - 4
        var tries = 0
        while (spots.size < count && tries < 4000 && maxY > minY) {
            tries++
            val p = worldPos(6 + random.nextInt(19), minY + random.nextInt(maxY - minY), 6 + random.nextInt(19))
            if (!containsColumn(p.x, p.z)) continue
            var ok = true
            loop@ for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) if (!level.getBlockState(p.offset(dx, dy, dz)).isAir) { ok = false; break@loop }
            if (ok && spots.none { it.distSqr(p) < 9 }) spots += p
        }
        return spots
    }

    /** Every chest in a Hypixel room is a secret chest; the rest come from [SecretData]. */
    fun scanSecrets(level: ServerLevel) {
        secretChests.clear()
        secrets.clear()
        val d = data
        val area = d.width * d.length
        for (i in d.blocks.indices) {
            val id = (d.blocks[i].toInt() and 0xFFFF) shr 4
            if (id != 54 && id != 146) continue
            val x = i % d.width
            val z = (i / d.width) % d.length
            secretChests += BlockPos(cornerX + rotation.rx(x, z), d.bottom + i / area, cornerZ + rotation.rz(x, z))
        }
        SecretData.setup(this, level)
        Crypts.setup(this)
    }

    companion object {
        fun profile(raw: String): ResolvableProfile {
            // Some textures in the data have trailing junk; keep only a valid base64 prefix.
            var texture = raw.trim().replace(Regex("[^A-Za-z0-9+/=]"), "")
            while (texture.isNotEmpty() && runCatching { java.util.Base64.getDecoder().decode(texture) }.isFailure) texture = texture.dropLast(1)
            val props = PropertyMap(ImmutableMultimap.of("textures", Property("textures", texture)))
            val id = UUID.nameUUIDFromBytes(texture.toByteArray())
            return ResolvableProfile.createResolved(GameProfile(id, "", props))
        }
    }

    val isOneByOne get() = data.shape.isOneByOne || cells.size == 1
    val shape: RoomShape get() = data.shape
}
