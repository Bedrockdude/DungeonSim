package dungeonsim.boss

import dungeonsim.DungeonSim
import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.LegacyText
import dungeonsim.dungeon.MobHealth
import dungeonsim.mixin.LivingEntityAccessor
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerBossEvent
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.BossEvent
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.EnumSet
import java.util.UUID
import kotlin.math.atan2

/**
 * The five Wither King dragons and their relics. Positions are Hypixel's (the same ones Odin, NoammAddons and RSA
 * hard-code): [box] is the area a dragon has to die in to count, [particleX]/[particleZ] the corner of the 7x7 patch
 * its spawn particles appear in, [relic] where its relic waits and [cauldron] where the relic goes.
 */
enum class WitherDragon(
    val display: String, val code: Char, val spawn: BlockPos, val statue: BlockPos, val box: AABB,
    val particleX: Int, val particleZ: Int, val relic: Vec3, val cauldron: BlockPos, val relicItem: Item,
) {
    RED("Power Dragon", 'c', BlockPos(27, 14, 59), BlockPos(32, 22, 59), AABB(14.5, 13.0, 45.5, 39.5, 28.0, 70.5),
        24, 56, Vec3(20.5, 6.0, 59.5), BlockPos(51, 7, 42), Items.RED_CONCRETE),
    ORANGE("Flame Dragon", '6', BlockPos(85, 14, 56), BlockPos(80, 23, 56), AABB(72.0, 8.0, 47.0, 102.0, 28.0, 77.0),
        82, 53, Vec3(92.5, 6.0, 56.5), BlockPos(57, 7, 42), Items.ORANGE_CONCRETE),
    GREEN("Apex Dragon", 'a', BlockPos(27, 14, 94), BlockPos(32, 23, 94), AABB(7.0, 8.0, 80.0, 37.0, 28.0, 110.0),
        23, 91, Vec3(20.5, 6.0, 94.5), BlockPos(49, 7, 44), Items.LIME_CONCRETE),
    BLUE("Ice Dragon", 'b', BlockPos(84, 14, 94), BlockPos(79, 23, 94), AABB(71.5, 13.0, 82.5, 96.5, 26.0, 107.5),
        82, 91, Vec3(91.5, 6.0, 94.5), BlockPos(59, 7, 44), Items.LIGHT_BLUE_CONCRETE),
    PURPLE("Soul Dragon", '5', BlockPos(56, 14, 125), BlockPos(56, 22, 120), AABB(45.5, 13.0, 113.5, 68.5, 23.0, 136.5),
        53, 122, Vec3(56.5, 8.0, 132.5), BlockPos(54, 7, 41), Items.PURPLE_CONCRETE);

    /** "Red", "Orange", ... as Hypixel writes it in "Corrupted Red Relic". */
    val colorName = name.lowercase().replaceFirstChar { it.uppercase() }
    val relicName get() = "§${code}Corrupted $colorName Relic"
}

/**
 * M7 phase 5: the Wither King.
 *
 * Players drop in from where Necron died, carry the five relics to their cauldrons, then kill each dragon inside its
 * own box. A dragon takes 100 ticks to spawn behind the particles mods look for.
 *
 * Spawn order: the first dragon starts spawning as the last relic lands and the second 3 seconds later (2 seconds
 * before the first appears). After that pair, the next dragon (picked at random) starts spawning the moment the
 * arena has no dragon left alive or spawning, until all five have been through.
 *
 * Relics appear [RELIC_DELAY] ticks after the drop. For practice the ones in [AUTO_RELICS] go straight into their
 * cauldrons the moment they appear, leaving only the purple one to carry.
 *
 * This is a timing trainer: dragons don't fly, they hold still where they spawn and die by themselves [LIFETIME]
 * ticks later (sooner if killed). `/dungeonsim boss p5 dragons` skips the relics. The relic skull is a coloured
 * block for now, and nothing here hurts players yet.
 */
class P5(private val dungeon: Dungeon) : BossPhase {
    override val id = "p5"
    private val level = dungeon.level
    private val random = dungeon.random

    private class Live(val color: WitherDragon, val spawnAt: Int) {
        var entity: EnderDragon? = null
        var pos = Vec3.ZERO
        var yaw = 0f
        var dyingSince = -1
    }

    private var ticks = 0
    private val bar = ServerBossEvent(UUID.randomUUID(), LegacyText.of("§c§lWither King"), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS)

    // Relics
    private val relicStands = HashMap<WitherDragon, ArmorStand>()
    /** Who carries which relic, and what was in their last hotbar slot before the relic took it. */
    private val carrying = HashMap<UUID, Pair<WitherDragon, ItemStack>>()
    private val placed = EnumSet.noneOf(WitherDragon::class.java)
    /** When the relics appear; -1 once they have (or if they were skipped). */
    private var relicsAt = -1

    // Dragons
    private var fightStart = -1
    private val pending = ArrayDeque<WitherDragon>()
    private val live = mutableListOf<Live>()
    private val killed = EnumSet.noneOf(WitherDragon::class.java)
    /** When the second dragon of the opening pair starts spawning; -1 once it has. */
    private var secondAt = -1
    private var finishedAt = -1

    /** Every statue's blocks as they were, to put back in [stop]. */
    private val statues = HashMap<WitherDragon, Map<BlockPos, BlockState>>()

    // ------------------------------------------------------------------------------------------------ lifecycle

    override fun start(players: List<ServerPlayer>, variant: String?) {
        for (d in WitherDragon.entries) statues[d] = scanStatue(d)
        for (p in players) {
            bar.addPlayer(p)
            dropIn(p)
        }
        if (variant == "dragons") {
            for (d in WitherDragon.entries) {
                placed += d
                showPlaced(d)
            }
            note("Relics skipped.")
            beginDragons()
        } else {
            relicsAt = ticks + RELIC_DELAY
            note("Relics appear in §e${time(RELIC_DELAY)}§7. §8(/dungeonsim boss p5 dragons skips them)")
        }
    }

    private fun spawnRelics() {
        for (d in WitherDragon.entries) {
            if (d in AUTO_RELICS) {
                placed += d
                showPlaced(d)
            } else {
                relicStands[d] = stand(d.relic.x, d.relic.y - 0.7, d.relic.z, relicStack(d)) ?: continue
            }
        }
        val left = WitherDragon.entries.filter { it !in placed }
        note("Relics are out at §e${time(ticks)}§7. Yours to place: ${left.joinToString("§7, ") { "§${it.code}${it.colorName}" }}§7.")
        if (left.isEmpty()) beginDragons()
    }

    /** Where players fall in from, after Necron. */
    private fun dropIn(p: ServerPlayer) {
        p.teleportTo(level, START.x, START.y, START.z, emptySet(), 0f, 0f, true)
        p.fallDistance = 0.0
    }

    override fun onRespawn(player: ServerPlayer) {
        carrying.remove(player.uuid)?.let { (d, _) ->
            // The relic goes back to where it was picked up.
            relicStands[d] = stand(d.relic.x, d.relic.y - 0.7, d.relic.z, relicStack(d)) ?: return@let
        }
        player.teleportTo(level, START.x, FLOOR_Y, START.z, emptySet(), 0f, 0f, true)
    }

    override fun stop() {
        bar.removeAllPlayers()
        for (l in live) l.entity?.let { MobHealth.forget(it); it.discard() }
        live.clear()
        for (e in level.allEntities.toList()) if (e.entityTags().contains(BossFight.TAG)) e.discard()
        for ((id, held) in carrying) level.server.playerList.getPlayer(id)?.inventory?.setItem(RELIC_SLOT, held.second)
        carrying.clear()
        for (d in killed) statues[d]?.forEach { (pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS) }
        killed.clear()
    }

    override fun tick() {
        ticks++
        for (p in dungeon.players()) if (p !in bar.players) bar.addPlayer(p)
        if (relicsAt >= 0 && ticks >= relicsAt) {
            relicsAt = -1
            spawnRelics()
        }
        if (fightStart >= 0) tickDragons()
        if (finishedAt >= 0) tickEnding()
    }

    // ------------------------------------------------------------------------------------------------ relics

    private fun relicStack(d: WitherDragon): ItemStack {
        val s = ItemStack(d.relicItem)
        s.set(DataComponents.CUSTOM_NAME, Component.literal(d.relicName))
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(CompoundTag().also { it.putString("id", "${d.name}_KING_RELIC") }))
        return s
    }

    /** An invisible armor stand wearing [head]: how Hypixel shows relics, both waiting and placed. */
    private fun stand(x: Double, y: Double, z: Double, head: ItemStack): ArmorStand? =
        EntityType.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED)?.also {
            it.isInvisible = true
            it.isNoGravity = true
            it.isInvulnerable = true
            it.addTag(Dungeon.ENTITY_TAG)
            it.addTag(BossFight.TAG)
            it.setItemSlot(EquipmentSlot.HEAD, head)
            it.snapTo(x, y, z, 0f, 0f)
            level.addFreshEntity(it)
        }

    private fun showPlaced(d: WitherDragon) {
        stand(d.cauldron.x + 0.5, d.cauldron.y - 0.4, d.cauldron.z + 0.5, relicStack(d))
    }

    override fun interactEntity(player: ServerPlayer, entity: Entity): Boolean {
        val d = relicStands.entries.firstOrNull { it.value === entity }?.key ?: return entity.entityTags().contains(BossFight.TAG)
        if (player.uuid in carrying) {
            player.sendSystemMessage(LegacyText.of("§cYou are already carrying a relic!"))
            return true
        }
        relicStands.remove(d)
        entity.discard()
        val inv = player.inventory
        carrying[player.uuid] = d to inv.getItem(RELIC_SLOT).copy()
        inv.setItem(RELIC_SLOT, relicStack(d))
        dungeon.broadcast("§a${player.name.string} §6picked the ${d.relicName}§6!")
        return true
    }

    override fun interactBlock(player: ServerPlayer, pos: BlockPos): Boolean {
        val (d, held) = carrying[player.uuid] ?: return false
        if (player.inventory.selectedSlot != RELIC_SLOT) return false
        // From here the click is always ours: the relic is a block item and must never be placed in the world.
        val target = WitherDragon.entries.firstOrNull { pos == it.cauldron || pos == it.cauldron.below() } ?: return true
        if (target != d) {
            player.sendSystemMessage(LegacyText.of("§cThat is the ${target.colorName} cauldron. This relic goes in the ${d.colorName} one."))
            level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
            return true
        }
        carrying.remove(player.uuid)
        player.inventory.setItem(RELIC_SLOT, held)
        placed += d
        showPlaced(d)
        level.playSound(null, d.cauldron.x.toDouble(), d.cauldron.y.toDouble(), d.cauldron.z.toDouble(), SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 5f, 0.49f)
        note("§${d.code}${d.colorName} §7relic placed at §e${time(ticks)}§7. §8(${placed.size}/5)")
        if (placed.size == WitherDragon.entries.size) beginDragons()
        return true
    }

    // ------------------------------------------------------------------------------------------------ dragons

    private fun beginDragons() {
        fightStart = ticks
        king("You... again?")
        pending.clear()
        pending.addAll(WitherDragon.entries.shuffled(random))
        startSpawning()
        secondAt = ticks + SECOND_DRAGON_DELAY
    }

    /** Starts the next dragon's 5 second spawn. */
    private fun startSpawning() {
        val d = pending.removeFirstOrNull() ?: return
        live += Live(d, ticks + SPAWN_TICKS)
        // Hypixel growls from just behind the spawn point as a dragon starts to form.
        val back = Vec3.atLowerCornerOf(d.spawn.subtract(d.statue)).multiply(1.0, 0.0, 1.0).normalize().scale(4.0)
        level.playSound(null, d.spawn.x + back.x, d.spawn.y + 6.0, d.spawn.z + back.z, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 30f, 0.49f)
        note("§${d.code}${d.display} §7is spawning. §8(${time(ticks - fightStart)})")
    }

    private fun tickDragons() {
        when (ticks - fightStart) {
            62 -> king("I no longer wish to fight, but I know that will not stop you.")
            125 -> king("We will decide it all, here, now.")
        }
        if (ticks == secondAt) {
            secondAt = -1
            startSpawning()
        }
        val it = live.iterator()
        while (it.hasNext()) {
            val l = it.next()
            val e = l.entity
            when {
                e == null -> if (ticks >= l.spawnAt) spawn(l) else if ((l.spawnAt - ticks) % 2 == 0) spawnParticles(l.color)
                l.dyingSince >= 0 -> if (ticks - l.dyingSince >= DEATH_TICKS || e.isRemoved) { e.discard(); it.remove() }
                e.isRemoved -> {
                    // Removed by something else (a command, a chunk unload): it has to be fought again.
                    MobHealth.forget(e)
                    pending.addLast(l.color)
                    it.remove()
                }
                ticks - l.spawnAt >= LIFETIME -> {
                    // Time's up: it dies on the spot, exactly as if it had been killed.
                    MobHealth.forget(e)
                    onKilled(l)
                }
                else -> hold(l, e)
            }
        }
        // After the opening pair: the next dragon starts spawning as soon as none is alive or spawning.
        if (secondAt < 0 && pending.isNotEmpty() && live.none { it.dyingSince < 0 }) startSpawning()
    }

    /**
     * Exactly the packet mods recognise a spawning dragon by: 20 flames at y 19, spread 2/3/2, speed 0, on whole
     * coordinates within the dragon's 7x7 patch, sent with the "long distance" flag.
     */
    private fun spawnParticles(d: WitherDragon) {
        val x = d.particleX + random.nextInt(7)
        val z = d.particleZ + random.nextInt(7)
        level.sendParticles(ParticleTypes.FLAME, true, true, x.toDouble(), 19.0, z.toDouble(), 20, 2.0, 3.0, 2.0, 0.0)
    }

    private fun spawn(l: Live) {
        val d = l.color
        val e = EntityType.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED) ?: return
        l.pos = Vec3(d.spawn.x + 0.5, d.spawn.y + 5.0, d.spawn.z + 0.5)
        // Facing out of its statue.
        l.yaw = yawOf(Vec3.atLowerCornerOf(d.spawn.subtract(d.statue)))
        e.snapTo(l.pos.x, l.pos.y, l.pos.z, l.yaw, 0f)
        e.addTag(Dungeon.ENTITY_TAG)
        e.addTag(BossFight.TAG)
        // Hovering keeps vanilla's own flight out of the way; hold() pins the dragon every tick.
        e.phaseManager.setPhase(EnderDragonPhase.HOVERING)
        level.addFreshEntity(e)
        l.entity = e
        MobHealth.register(e, d.display, HEALTH, starred = false, nameTag = false, onDamage = { hp -> showHealth(e, hp) }, onKill = { onKilled(l) })
        showHealth(e, HEALTH)
        note("§${d.code}${d.display} §7spawned at §e${time(ticks - fightStart)}§7.")
    }

    /** Hypixel dragons carry their real health (1B) in the entity's health value; mods read it from there. */
    private fun showHealth(e: EnderDragon, hp: Double) {
        e.entityData.set(LivingEntityAccessor.`dungeonsim$healthId`(), hp.toFloat())
    }

    /** Dragons don't fly here: each stays exactly where it spawned. */
    private fun hold(l: Live, e: EnderDragon) {
        e.setPos(l.pos.x, l.pos.y, l.pos.z)
        e.deltaMovement = Vec3.ZERO
        e.yRot = l.yaw
    }

    /** The dragon model looks down -Z at yaw 0, the opposite of everything else. */
    private fun yawOf(v: Vec3) = Mth.wrapDegrees((180.0 - Math.toDegrees(atan2(v.x, v.z))).toFloat())

    private fun onKilled(l: Live) {
        val e = l.entity ?: return
        val d = l.color
        val counts = d.box.contains(e.position())
        // Health 0 starts vanilla's dragon death; it is removed after DEATH_TICKS.
        showHealth(e, 0.0)
        l.dyingSince = ticks
        val alive = time(ticks - l.spawnAt)
        if (counts) {
            killed += d
            bar.progress = 1f - killed.size / WitherDragon.entries.size.toFloat()
            king(COUNTED.random(random))
            breakStatue(d)
            note("§${d.code}${d.display} §adied in its box §7after §e$alive§7. §8(${killed.size}/5)")
            if (killed.size == WitherDragon.entries.size) {
                finishedAt = ticks
                note("§aAll five dragons down in §e${time(ticks - fightStart)}§a.")
            }
        } else {
            pending.addLast(d)
            king(WASTED.random(random))
            note("§${d.code}${d.display} §cdied outside its box §7after §e$alive§7 and will come back.")
        }
    }

    // ------------------------------------------------------------------------------------------------ statues

    /** The statue's blocks: everything statue-coloured connected to [WitherDragon.statue]. */
    private fun scanStatue(d: WitherDragon): Map<BlockPos, BlockState> {
        val found = LinkedHashMap<BlockPos, BlockState>()
        val queue = ArrayDeque<BlockPos>()
        queue += d.statue
        while (queue.isNotEmpty()) {
            val pos = queue.removeFirst()
            if (pos in found) continue
            if (pos.y !in 14..34 || Math.abs(pos.x - d.statue.x) > 13 || Math.abs(pos.z - d.statue.z) > 13) continue
            val state = level.getBlockState(pos)
            if (state.block !in STATUE_BLOCKS) continue
            found[pos] = state
            for (dir in net.minecraft.core.Direction.entries) queue += pos.relative(dir)
        }
        if (found.isEmpty()) DungeonSim.LOGGER.warn("[boss] no statue found for {} at {}", d, d.statue)
        return found
    }

    private fun breakStatue(d: WitherDragon) {
        val air = Blocks.AIR.defaultBlockState()
        statues[d]?.keys?.forEach { level.setBlock(it, air, Block.UPDATE_CLIENTS) }
        val c = d.statue
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, true, true, c.x + 0.5, c.y + 0.5, c.z + 0.5, 3, 2.0, 2.0, 2.0, 0.0)
        level.playSound(null, c, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 10f, 0.7f)
    }

    // ------------------------------------------------------------------------------------------------ ending

    private fun tickEnding() {
        when (ticks - finishedAt) {
            40 -> king("Incredible. You did what I couldn't do myself.")
            100 -> king("In a way I should thank you, I lost all hopes centuries ago that it would ever end.")
            160 -> king("I hope you'll become the Lords this place deserve.")
            220 -> king("My strengths are depleting, this... this is it...")
            260 -> {
                bar.removeAllPlayers()
                note("§aP5 complete in §e${time(finishedAt)}§a. §7/dungeonsim boss p5 §8(or §7p5 dragons§8)§7 to go again.")
                finishedAt = -1
                BossFight.advance(this, dungeon.players())
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ chat

    private fun king(text: String) = dungeon.broadcast("§4[BOSS] Wither King§c: $text")

    /** Practice feedback; not something Hypixel sends. */
    private fun note(text: String) = dungeon.broadcast("§8[§5P5§8] §7$text")

    private fun time(t: Int) = "%.2fs".format(t / 20.0)

    companion object {
        /** Where the fall into P5 starts, and the floor under it. */
        val START = Vec3(54.5, 61.0, 77.5)
        const val FLOOR_Y = 5.0

        /** How long after the drop the relics appear. */
        const val RELIC_DELAY = 100
        /** Practice: relics that place themselves as soon as they appear. Empty this to carry all five. */
        val AUTO_RELICS: Set<WitherDragon> = EnumSet.of(WitherDragon.RED, WitherDragon.ORANGE, WitherDragon.GREEN, WitherDragon.BLUE)

        const val HEALTH = 1_000_000_000.0
        /** From the first spawn particle to the dragon appearing. */
        const val SPAWN_TICKS = 100
        /** The second dragon starts spawning this long after the last relic is placed. */
        const val SECOND_DRAGON_DELAY = 60
        /** A dragon dies by itself this long after it appears. */
        const val LIFETIME = 60
        /** How long a dead dragon's death animation plays before it is removed. */
        const val DEATH_TICKS = 60
        /** Hotbar slot a carried relic takes (the last one), as on Hypixel. */
        const val RELIC_SLOT = 8

        private val STATUE_BLOCKS = setOf(Blocks.COBBLESTONE, Blocks.COBBLESTONE_SLAB, Blocks.COBBLESTONE_STAIRS, Blocks.GRANITE, Blocks.SEA_LANTERN)
        private val COUNTED = listOf("Oh, this one hurts!", "I have more of those.", "My soul is disposable.")
        private val WASTED = listOf("Futile.", "You just made a terrible mistake!", "I am not impressed.", "Your skills have faded humans.")
    }
}
