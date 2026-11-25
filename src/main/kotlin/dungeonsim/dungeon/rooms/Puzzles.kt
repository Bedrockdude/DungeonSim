package dungeonsim.dungeon.rooms

import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.Room
import dungeonsim.dungeon.RoomStatus
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.monster.Blaze
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import java.util.UUID

/**
 * Slides real blocks by [rise] blocks over [ticks] ticks, like the door animation: each block becomes a barrier with a
 * block display on it, then air once the display has finished moving.
 */
fun slideBlocks(dungeon: Dungeon, positions: List<BlockPos>, rise: Float, ticks: Int) {
    val level = dungeon.level
    val displays = mutableListOf<net.minecraft.world.entity.Display.BlockDisplay>()
    for (pos in positions) {
        val state = level.getBlockState(pos)
        if (state.isAir) continue
        level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_CLIENTS)
        val display = EntityType.BLOCK_DISPLAY.create(level, EntitySpawnReason.TRIGGERED) ?: continue
        display.snapTo(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble(), 0f, 0f)
        display.setBlockState(state)
        display.addTag(Dungeon.ENTITY_TAG)
        level.addFreshEntity(display)
        displays += display
    }
    // Start on a later tick so clients have the starting transformation first.
    dungeon.schedule(2) {
        displays.forEach {
            it.setTransformationInterpolationDelay(0)
            it.setTransformationInterpolationDuration(ticks)
            it.setTransformation(com.mojang.math.Transformation(org.joml.Vector3f(0f, rise, 0f), org.joml.Quaternionf(), org.joml.Vector3f(1f, 1f, 1f), org.joml.Quaternionf()))
        }
    }
    dungeon.schedule(ticks + 2) {
        positions.forEach { if (level.getBlockState(it).`is`(Blocks.BARRIER)) level.setBlock(it, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS) }
        displays.forEach { it.discard() }
    }
}

/** Ice Fill: port of RustClear's ice_fill.rs. Walk over every ice block of a layer without stepping back. */
class IceFillPuzzle(override val room: Room) : RoomBehaviour {
    private val dungeon get() = room.dungeon
    private var layer = 0
    private var respawnIn = -1
    private var active = false
    private val ice = HashSet<BlockPos>()
    private val obstacles = HashSet<BlockPos>()
    private val remaining = HashSet<BlockPos>()
    private val lastPos = HashMap<UUID, BlockPos>()

    override fun onDiscover() = spawnLayer()

    private fun spawnLayer() {
        val level = dungeon.level
        ice.clear(); obstacles.clear(); remaining.clear(); lastPos.clear()
        // The room data already contains this layer's obstacle stones, so read them from the world
        // rather than placing a second, different set.
        for ((x, y, z) in LAYERS[layer]) {
            val p = room.worldPos(x, y, z)
            level.setBlock(p, Blocks.ICE.defaultBlockState(), Block.UPDATE_CLIENTS)
            ice += p
            if (level.getBlockState(p.above()).isAir) remaining += p else obstacles += p.above()
        }
        active = true
    }

    override fun tick() {
        if (room.status != RoomStatus.DISCOVERED) return
        if (respawnIn > 0) {
            if (--respawnIn == 0) spawnLayer()
            return
        }
        if (!active) return
        var result: Boolean? = null
        for (p in dungeon.playersIn(room)) {
            val pos = BlockPos.containing(p.x, p.y - 0.5, p.z)
            if (pos !in ice) continue
            val last = lastPos[p.uuid]
            if (last == pos) continue
            // Players are fast enough to cross several tiles in one tick, so fill every tile on a straight line.
            val path = if (last == null || last.y != pos.y) listOf(pos)
                else if (last.x == pos.x) (if (pos.z > last.z) last.z + 1..pos.z else pos.z until last.z).map { BlockPos(pos.x, pos.y, it) }
                else if (last.z == pos.z) (if (pos.x > last.x) last.x + 1..pos.x else pos.x until last.x).map { BlockPos(it, pos.y, pos.z) }
                else {
                    p.sendSystemMessage(Component.literal("§cDon't move diagonally! Bad!")); result = false; break
                }
            lastPos[p.uuid] = pos
            if (path.any { it !in remaining }) {
                p.sendSystemMessage(Component.literal("§cOops! You stepped on the wrong block!")); result = false; break
            }
            for (t in path) {
                dungeon.level.setBlock(t, Blocks.PACKED_ICE.defaultBlockState(), Block.UPDATE_CLIENTS)
                remaining -= t
            }
            dungeon.level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1f, 1f)
            if (remaining.isEmpty()) { result = true; break }
        }
        when (result) {
            true -> {
                dungeon.playersIn(room).forEach { p ->
                    for ((i, pitch) in listOf(1.2f, 1.3f, 1.4f).withIndex()) dungeon.schedule(i * 5) {
                        dungeon.level.playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.BLOCKS, 1f, pitch + layer * 0.2f)
                    }
                }
                layer++
                if (layer == LAYERS.size) {
                    active = false
                    complete()
                } else spawnLayer()
            }
            false -> {
                // The layer's floor breaks so everyone on it falls through, then the ice comes back two seconds
                // later. The obstacles are part of the room and stay.
                for (p in ice) {
                    dungeon.level.levelEvent(net.minecraft.world.level.block.LevelEvent.PARTICLES_DESTROY_BLOCK, p, Block.getId(Blocks.ICE.defaultBlockState()))
                    dungeon.level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
                }
                dungeon.level.playSound(null, ice.first(), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1f, 1f)
                active = false
                respawnIn = 40
            }
            null -> {}
        }
    }

    private fun complete() {
        dungeon.complete(room)
        dungeon.broadcast("§aPUZZLE SOLVED! §eIce Fill§a has been completed.")
        // Raise the iron bar gate at the end, sliding up like RustClear's (and Hypixel's) moving blocks.
        val gate = (13..17).flatMap { x -> (74..79).map { y -> room.worldPos(x, y, 27) } }
        slideBlocks(dungeon, gate, rise = 4f, ticks = 20)
        for (i in 0 until 50 step 5) dungeon.schedule(i) {
            dungeon.level.playSound(null, room.worldPos(14, 74, 27), SoundEvents.WOODEN_BUTTON_CLICK_ON, SoundSource.BLOCKS, 2f, 0.5f)
        }
    }

    companion object {
        private fun grid(y: Int, xs: IntRange, zs: IntRange, extra: Triple<Int, Int, Int>) =
            zs.flatMap { z -> xs.map { x -> Triple(x, y, z) } } + extra

        val LAYERS: List<List<Triple<Int, Int, Int>>> = listOf(
            grid(69, 14..16, 7..9, Triple(15, 69, 10)),
            grid(70, 13..17, 12..16, Triple(15, 70, 17)),
            grid(71, 12..18, 19..25, Triple(15, 71, 26)),
        )
    }
}

/**
 * Higher/Lower blaze. Ten blazes hang in a spiral around the room's centre column; kill them lowest health first
 * (Blaze Lower) or highest first (Blaze Upper). Killing one out of order fails the puzzle, like Hypixel. The health
 * sits on an armor stand 2 blocks above each blaze ("[Lv15] ♨ Blaze 2,345/2,345❤"), which is what solver mods read.
 *
 * Layout and chest movement are taken from a recorded Hypixel run: blazes 4 blocks apart vertically, alternating
 * between the four spots 2 blocks off the centre, and the secret chest on the centre chain moving 1 block every
 * 5 ticks towards a height that advances ~5 blocks per kill (49 blocks for the whole puzzle). In Blaze Lower the
 * chest climbs the chain, eating the bars; Blaze Upper is the mirror image, the chest lowering into the pit and
 * leaving chain behind it.
 */
class BlazePuzzle(room: Room, private val ascending: Boolean) : MobTrackingRoom(room) {
    private class PuzzleBlaze(val blaze: Blaze, val hp: Int, val tag: net.minecraft.world.entity.decoration.ArmorStand?)

    private val blazes = mutableListOf<PuzzleBlaze>()
    private var total = 0
    private var failed = false

    /** Blaze Lower's chest sits on the floor and climbs; Blaze Upper's hangs over the pit and lowers. */
    private val climbs get() = ascending
    private val chestStartY get() = if (climbs) 70 else 69
    private var chest: BlockPos? = null
    private var chestTarget = 0

    override fun onDiscover() {
        val level = dungeon.level
        // Blaze Lower: 77, 81 .. 113 above the floor. Blaze Upper: 62, 58 .. 26 down in the pit.
        val heights = (0 until 10).map { if (climbs) 77 + it * 4 else 62 - it * 4 }
        val offsets = listOf(-2 to 0, 0 to 2, 2 to 0, 0 to -2)
        val values = (2_000..4_000).shuffled(dungeon.random).take(heights.size)
        for ((i, y) in heights.withIndex()) {
            val (ox, oz) = offsets[i % offsets.size]
            val hp = values[i]
            val blaze = EntityType.BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED) as? Blaze ?: continue
            val rx = 15.0 + ox
            val rz = 15.0 + oz
            blaze.snapTo(room.worldX(rx, rz), y.toDouble(), room.worldZ(rx, rz), dungeon.random.nextFloat() * 360f, 0f)
            blaze.setNoAi(true)
            blaze.isNoGravity = true
            blaze.isSilent = true
            blaze.setPersistenceRequired()
            blaze.addTag(Dungeon.ENTITY_TAG)
            blaze.health = 1f
            level.addFreshEntity(blaze)
            val tag = EntityType.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED)?.also {
                it.isInvisible = true
                it.isNoGravity = true
                it.isInvulnerable = true
                it.isCustomNameVisible = true
                it.entityData.set(net.minecraft.world.entity.decoration.ArmorStand.DATA_CLIENT_FLAGS, net.minecraft.world.entity.decoration.ArmorStand.CLIENT_FLAG_MARKER.toByte())
                it.addTag(Dungeon.ENTITY_TAG)
                val n = "%,d".format(java.util.Locale.US, hp)
                // Styled, not a literal with § codes: solver mods match getString() against "^\[Lv15].*Blaze x/y❤$".
                it.customName = dungeonsim.dungeon.LegacyText.of("§8[§7Lv15§8] §4♨ §cBlaze §a$n§f/§a$n§c❤")
                it.snapTo(blaze.x, blaze.y + 2.0, blaze.z, 0f, 0f)
                level.addFreshEntity(it)
            }
            blazes += PuzzleBlaze(blaze, hp, tag)
            mobs += blaze
        }
        total = blazes.size
        if (total == 0) { dungeon.complete(room); return }
        blazes.sortBy { it.hp }
        if (!ascending) blazes.reverse()
        chest = room.worldPos(15, chestStartY, 15).takeIf { it in room.secretChests }
        chestTarget = chestStartY
    }

    override fun tick() {
        if (dungeon.ticks % 5 == 0) moveChest()
        super.tick()
    }

    /** Steps the chest one block towards [chestTarget]. */
    private fun moveChest() {
        val from = chest ?: return
        if (from.y == chestTarget || from in room.hiddenChests) return
        val level = dungeon.level
        val state = level.getBlockState(from)
        if (!state.`is`(Blocks.CHEST) && !state.`is`(Blocks.TRAPPED_CHEST)) { chest = null; return }
        val to = if (chestTarget > from.y) from.above() else from.below()
        level.setBlock(to, state, Block.UPDATE_CLIENTS)
        level.setBlock(from, if (climbs) Blocks.AIR.defaultBlockState() else Blocks.IRON_BARS.defaultBlockState(), Block.UPDATE_CLIENTS)
        val i = room.secretChests.indexOf(from)
        if (i >= 0) room.secretChests[i] = to
        if (room.foundChests.remove(from)) room.foundChests += to
        chest = to
    }

    override fun allowDamage(entity: LivingEntity, source: DamageSource): Boolean {
        if (failed) return false
        val i = blazes.indexOfFirst { it.blaze === entity }
        if (i < 0) return true
        if (source.entity !is ServerPlayer) return false // lava, fire etc. never count as a kill
        val b = blazes.removeAt(i)
        b.tag?.discard()
        if (i != 0) {
            val who = (source.entity as? ServerPlayer)?.name?.string ?: "Someone"
            dungeon.broadcast("§cPUZZLE FAIL! §e$who §ckilled a Blaze in the wrong order! §eYikes!")
            failed = true
            blazes.forEach { it.blaze.discard(); it.tag?.discard() }
            blazes.clear()
            mobs.clear()
            dungeon.complete(room, failed = true)
            return true
        }
        val killed = total - blazes.size
        val travel = Math.round(killed * CHEST_TRAVEL / total.toFloat())
        chestTarget = if (climbs) chestStartY + travel else chestStartY - travel
        return true
    }

    override fun onCleared() {
        if (failed) return
        dungeon.broadcast("§aPUZZLE SOLVED! §eBlaze§a has been completed.")
        dungeon.complete(room)
    }

    companion object {
        private const val CHEST_TRAVEL = 49
    }
}

/**
 * Ice Path: hit the silverfish to send it sliding across the packed ice, away from you, until it hits a stone. Get it
 * out through the gap at the far end. The obstacles are the room's own stones; the start is a random open tile that
 * can actually reach the exit, so solver mods (which path-find from the silverfish to the exit) always find a route.
 */
class IcePathPuzzle(override val room: Room) : RoomBehaviour {
    private val dungeon get() = room.dungeon
    private val open = HashSet<BlockPos>()
    private val exit = HashSet<BlockPos>()
    private var fish: net.minecraft.world.entity.monster.Silverfish? = null
    private val slide = ArrayDeque<BlockPos>()
    private var at: BlockPos? = null
    private var solved = false

    override fun onDiscover() {
        val level = dungeon.level
        for (x in 7..23) for (z in 8..24) {
            val p = room.worldPos(x, 67, z)
            if (level.getBlockState(p).isAir && level.getBlockState(p.below()).`is`(Blocks.PACKED_ICE)) open += p
        }
        for (x in 14..16) room.worldPos(x, 67, 25).let { if (level.getBlockState(it).isAir) exit += it }
        if (open.isEmpty() || exit.isEmpty()) { dungeon.complete(room); return }

        val moves = distances()
        val far = room.worldPos(15, 67, 8)
        val start = moves.filter { it.value in 3..12 }.keys.sortedBy { it.distSqr(far) }.take(12).randomOrNull(dungeon.random)
            ?: moves.maxByOrNull { it.value }?.key ?: run { dungeon.complete(room); return }
        val f = EntityType.SILVERFISH.create(level, EntitySpawnReason.MOB_SUMMONED) as? net.minecraft.world.entity.monster.Silverfish ?: return
        f.snapTo(start.x + 0.5, start.y.toDouble(), start.z + 0.5, 0f, 0f)
        f.setNoAi(true)
        f.isNoGravity = true
        f.setPersistenceRequired()
        f.addTag(Dungeon.ENTITY_TAG)
        level.addFreshEntity(f)
        fish = f
        at = start
    }

    /** Where the silverfish stops when pushed from [from] towards [dir], or null if it doesn't move. */
    private fun slideFrom(from: BlockPos, dir: net.minecraft.core.Direction): List<BlockPos> {
        val path = mutableListOf<BlockPos>()
        var p = from
        while (true) {
            val next = p.relative(dir)
            if (next in exit) { path += next; return path }
            if (next !in open) return path
            path += next
            p = next
        }
    }

    /** Fewest pushes from each tile to the exit (tiles that can't reach it are absent). */
    private fun distances(): Map<BlockPos, Int> {
        val result = HashMap<BlockPos, Int>()
        for (startTile in open) {
            val seen = hashMapOf(startTile to 0)
            val queue = ArrayDeque(listOf(startTile))
            search@ while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                for (dir in net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    val path = slideFrom(cur, dir)
                    val end = path.lastOrNull() ?: continue
                    if (end in exit) { result[startTile] = seen.getValue(cur) + 1; break@search }
                    if (end !in seen) { seen[end] = seen.getValue(cur) + 1; queue += end }
                }
            }
        }
        return result
    }

    override fun allowDamage(entity: LivingEntity, source: DamageSource): Boolean {
        val f = fish ?: return true
        if (entity !== f) return true
        val player = source.entity as? ServerPlayer ?: return false
        val from = at ?: return false
        if (solved || slide.isNotEmpty()) return false
        // Pushed straight away from whoever hit it, along the dominant axis.
        val dx = f.x - player.x
        val dz = f.z - player.z
        val dir = if (Math.abs(dx) > Math.abs(dz)) (if (dx > 0) net.minecraft.core.Direction.EAST else net.minecraft.core.Direction.WEST)
            else (if (dz > 0) net.minecraft.core.Direction.SOUTH else net.minecraft.core.Direction.NORTH)
        slide.addAll(slideFrom(from, dir))
        if (slide.isNotEmpty()) dungeon.level.playSound(null, f.blockPosition(), SoundEvents.SILVERFISH_HURT, SoundSource.HOSTILE, 1f, 1f)
        return false
    }

    override fun tick() {
        val f = fish ?: return
        val next = slide.removeFirstOrNull() ?: return
        f.teleportTo(next.x + 0.5, next.y.toDouble(), next.z + 0.5)
        at = next
        if (next in exit && !solved) {
            solved = true
            slide.clear()
            dungeon.broadcast("§aPUZZLE SOLVED! §eIce Path§a has been completed.")
            dungeon.complete(room)
            dungeon.level.playSound(null, next, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1f, 1f)
            dungeon.schedule(20) { f.discard() }
        }
    }
}

/** Quiz: answer three dungeon trivia questions by clicking in chat. */
class QuizPuzzle(override val room: Room) : RoomBehaviour {
    private val dungeon get() = room.dungeon
    private var question = -1
    private var questions = emptyList<Triple<String, List<String>, Int>>()

    override fun onDiscover() {
        questions = POOL.shuffled(dungeon.random).take(3)
        dungeon.schedule(40) { ask(0) }
        active = this
    }

    private fun ask(i: Int) {
        question = i
        val (q, answers, _) = questions[i]
        dungeon.broadcast("§4[STATUE] Oruo the Omniscient§r: §f$q")
        answers.forEachIndexed { idx, a ->
            val letter = 'A' + idx
            val msg = Component.literal("   §6$letter§f) §a$a")
                .withStyle { s ->
                    s.withClickEvent(ClickEvent.RunCommand("/dungeonsim quiz $idx"))
                        .withHoverEvent(HoverEvent.ShowText(Component.literal("Click to answer $letter")))
                }
            dungeon.level.server.playerList.broadcastSystemMessage(msg, false)
        }
    }

    fun answer(player: ServerPlayer, idx: Int) {
        if (room.status != RoomStatus.DISCOVERED || question < 0) return
        val correct = questions[question].third
        if (idx != correct) {
            dungeon.broadcast("§4[STATUE] Oruo the Omniscient§r: §c${player.name.string} chose the wrong answer! I shall never forget this moment of misrememberance.")
            dungeon.broadcast("§cPUZZLE FAIL! §e${player.name.string} §cgot a question wrong.")
            dungeon.complete(room, failed = true)
            question = -1
            return
        }
        dungeon.broadcast("§4[STATUE] Oruo the Omniscient§r: §a${player.name.string} answered Question #${question + 1} correctly!")
        if (question + 1 >= questions.size) {
            question = -1
            dungeon.broadcast("§aPUZZLE SOLVED! §eQuiz§a has been completed.")
            dungeon.complete(room)
        } else {
            val next = question + 1
            question = -1
            dungeon.schedule(30) { ask(next) }
        }
    }

    companion object {
        var active: QuizPuzzle? = null

        val POOL = listOf(
            Triple("What is the name of the Floor 1 boss?", listOf("Bonzo", "Scarf", "Thorn"), 0),
            Triple("What is the name of the Floor 2 boss?", listOf("Livid", "Scarf", "Sadan"), 1),
            Triple("What is the name of the Floor 3 boss?", listOf("The Professor", "Necron", "Bonzo"), 0),
            Triple("What is the name of the Floor 4 boss?", listOf("Sadan", "Livid", "Thorn"), 2),
            Triple("What is the name of the Floor 5 boss?", listOf("Livid", "Scarf", "The Professor"), 0),
            Triple("What is the name of the Floor 6 boss?", listOf("Thorn", "Sadan", "Bonzo"), 1),
            Triple("What is the name of the Floor 7 boss?", listOf("Maxor", "Necron", "Goldor"), 1),
            Triple("Who watches over the Blood Room?", listOf("The Watcher", "Mort", "Oruo"), 0),
            Triple("Which NPC helps you start a dungeon run?", listOf("Oruo", "Mort", "Elle"), 1),
            Triple("What do you need to open a black door?", listOf("Blood Key", "Superboom TNT", "Wither Key"), 2),
            Triple("What color is the Fairy room on the map?", listOf("Pink", "Purple", "Orange"), 0),
            Triple("What do you need to open the Blood door?", listOf("Wither Key", "Blood Key", "Nothing"), 1),
        )
    }
}
