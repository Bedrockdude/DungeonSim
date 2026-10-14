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
                // Reset this layer's ice; the obstacles are part of the room and stay.
                ice.forEach { dungeon.level.setBlock(it, Blocks.ICE.defaultBlockState(), Block.UPDATE_CLIENTS) }
                active = false
                respawnIn = 20
            }
            null -> {}
        }
    }

    private fun complete() {
        dungeon.complete(room)
        dungeon.broadcast("§aPUZZLE SOLVED! §eIce Fill§a has been completed.")
        // Raise the iron bar gate at the end.
        for (x in 13..17) for (y in 74..79) {
            dungeon.level.setBlock(room.worldPos(x, y, 27), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
        dungeon.level.playSound(null, room.worldPos(14, 74, 27), SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundSource.BLOCKS, 2f, 0.5f)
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
 * Higher/Lower blaze. Ten blazes float in the room; kill them lowest health first (Lower) or highest first (Upper).
 * Killing one out of order fails the puzzle, like Hypixel. As on Hypixel the health sits on an armor stand above each
 * blaze ("[Lv15] ♨ Blaze 12,345/12,345❤"), which is what blaze solver mods read.
 */
class BlazePuzzle(room: Room, private val ascending: Boolean) : MobTrackingRoom(room) {
    private class PuzzleBlaze(val blaze: Blaze, val hp: Int, val tag: net.minecraft.world.entity.decoration.ArmorStand?, val baseY: Double)

    private val blazes = mutableListOf<PuzzleBlaze>()
    private var failed = false

    override fun onDiscover() {
        val level = dungeon.level
        val spots = room.airSpots(level, 10, dungeon.random)
        if (spots.isEmpty()) { dungeon.complete(room); return }
        val values = (1_000..40_000).shuffled(dungeon.random).take(spots.size)
        for ((pos, hp) in spots.zip(values)) {
            val blaze = EntityType.BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED) as? Blaze ?: continue
            blaze.snapTo(pos.x + 0.5, pos.y - 0.5, pos.z + 0.5, dungeon.random.nextFloat() * 360f, 0f)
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
                it.customName = Component.literal("§e[Lv15] §c♨ Blaze §a$n§f/§a$n§c❤")
                it.snapTo(blaze.x, blaze.y + blaze.bbHeight, blaze.z, 0f, 0f)
                level.addFreshEntity(it)
            }
            blazes += PuzzleBlaze(blaze, hp, tag, blaze.y)
            mobs += blaze
        }
        blazes.sortBy { it.hp }
        if (!ascending) blazes.reverse()
    }

    override fun tick() {
        if (room.status == RoomStatus.DISCOVERED) {
            // Hypixel's blazes bob gently in place.
            val t = dungeon.ticks / 10.0
            for ((i, b) in blazes.withIndex()) {
                if (!b.blaze.isAlive) continue
                val y = b.baseY + Math.sin(t + i) * 0.25
                b.blaze.teleportTo(b.blaze.x, y, b.blaze.z)
                b.tag?.teleportTo(b.blaze.x, y + b.blaze.bbHeight, b.blaze.z)
            }
        }
        super.tick()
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
        }
        return true
    }

    override fun onCleared() {
        if (failed) return
        dungeon.broadcast("§aPUZZLE SOLVED! §eBlaze§a has been completed.")
        dungeon.complete(room)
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
