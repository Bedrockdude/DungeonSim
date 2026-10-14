package dungeonsim.items

import dungeonsim.dungeon.Dungeon
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Unit
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.component.ItemLore
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID

/** [skyblockId] is the Hypixel item id that SkyBlock mods read from the item's custom data. */
enum class DungeonItem(val item: Item, val displayName: String, val lore: List<String>, val count: Int = 1, val glint: Boolean = false, val skyblockId: String? = null) {
    HYPERION(
        Items.IRON_SWORD, "§dHyperion", listOf(
            "", "§aScroll Abilities:", "§6Ability: Wither Impact §e§lRIGHT CLICK",
            "§7Teleport §a10 blocks§7 ahead of you.", "§7Then implode dealing §c10,000", "§7damage to nearby enemies.",
            "", "§d§lMYTHIC DUNGEON SWORD",
        ), glint = true,
        skyblockId = "HYPERION",
    ),
    ASPECT_OF_THE_VOID(
        Items.DIAMOND_SHOVEL, "§6Aspect of the Void", listOf(
            "", "§6Ability: Instant Transmission §e§lRIGHT CLICK", "§7Teleport §a12 blocks §7ahead of you.",
            "", "§6Ability: Ether Transmission §e§lSNEAK RIGHT CLICK", "§7Teleport to your targeted block up", "§7to §a61 blocks §7away.",
            "", "§6§lLEGENDARY SWORD",
        ),
        skyblockId = "ASPECT_OF_THE_VOID",
    ),
    TERMINATOR(
        Items.BOW, "§6Terminator", listOf(
            "§7Shoots §b3 §7arrows at once.", "",
            "§6Shortbow: Instantly shoots!", "",
            "§6Ability: Salvation §e§lLEFT CLICK", "§7Can be cast after hitting §c3 §7times.", "§7Fire a beam of light, piercing up to",
            "§a5 §7enemies and dealing §ccrit damage§7.", "", "§6§lLEGENDARY BOW",
        ), glint = true,
        skyblockId = "TERMINATOR",
    ),
    DUNGEONBREAKER(
        Items.DIAMOND_PICKAXE, "§9Dungeonbreaker", listOf(
            "§7Allows you to break blocks in Dungeons.", "§7Each block broken costs §e1 §7charge.", "",
            "§7Charges: §e20 §7(§a+2/s§7)", "§7Breaking a 21st block restores the", "§7oldest broken block.", "",
            "§cCannot be used in puzzle rooms or on doors.", "", "§9§lRARE DUNGEON PICKAXE",
        ),
        skyblockId = "DUNGEONBREAKER",
    ),
    ENDER_PEARL(Items.ENDER_PEARL, "§fEnder Pearl", listOf("§8Refills automatically.", "", "§f§lCOMMON"), count = 16, skyblockId = "ENDER_PEARL"),
    SUPERBOOM_TNT(
        Items.TNT, "§9Superboom TNT", listOf(
            "§7Breaks weak walls. Click a cracked", "§7wall to blow it open.", "", "§9§lRARE",
        ), count = 64, skyblockId = "SUPERBOOM_TNT",
    ),
    SPIRIT_SCEPTRE(
        Items.ALLIUM, "§6Spirit Sceptre", listOf(
            "", "§6Ability: Guided Bat §e§lRIGHT CLICK", "§7Shoots a guided spirit bat, following", "§7your aim and exploding for damage.",
            "", "§6§lLEGENDARY DUNGEON SWORD",
        ),
        skyblockId = "BAT_WAND",
    ),
    TACTICAL_INSERTION(
        Items.BLAZE_ROD, "§6Tactical Insertion", listOf(
            "§6Ability: Gorilla Tactics §e§lRIGHT CLICK", "§7Marks your location and teleport back there", "§7after §a3s§7.",
            "", "§6§lLEGENDARY",
        ),
        skyblockId = "TACTICAL_INSERTION",
    ),
    SKYBLOCK_MENU(Items.NETHER_STAR, "§aSkyBlock Menu §7(Right Click)", listOf("§7Talk to §6Mort§7 to start the dungeon.")),
    MAGICAL_MAP(Items.FILLED_MAP, "§bMagical Map", listOf("§7Shows the layout of the Dungeon as", "§7it is explored and completed."));

    fun stack(): ItemStack {
        val s = ItemStack(item, count)
        s.set(DataComponents.CUSTOM_NAME, Component.literal(displayName))
        s.set(DataComponents.LORE, ItemLore(lore.map { Component.literal(it) }))
        s.set(DataComponents.UNBREAKABLE, Unit.INSTANCE)
        if (glint) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        val tag = CompoundTag()
        tag.putString(TAG, name)
        skyblockId?.let { tag.putString("id", it) }
        // Hypixel marks Ether Transmission on the AOTV with this flag; etherwarp mods look for it.
        if (this == ASPECT_OF_THE_VOID) tag.putByte("ethermerge", 1)
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag))
        return s
    }

    companion object {
        const val TAG = "dungeonsim_item"

        fun of(stack: ItemStack): DungeonItem? {
            val data = stack.get(DataComponents.CUSTOM_DATA) ?: return null
            val name = data.copyTag().getStringOr(TAG, "")
            return entries.firstOrNull { it.name == name }
        }
    }
}

object DungeonItems {
    private val cooldowns = HashMap<UUID, HashMap<DungeonItem, Long>>()
    private val tacticals = HashMap<UUID, Pair<Long, Vec3>>()
    private val bats = mutableListOf<SpiritBat>()

    private class SpiritBat(val bat: Bat, val owner: ServerPlayer, var age: Int = 0)

    fun giveLoadout(player: ServerPlayer, started: Boolean, dungeon: Dungeon) {
        val inv = player.inventory
        inv.setItem(0, DungeonItem.HYPERION.stack())
        inv.setItem(1, DungeonItem.ASPECT_OF_THE_VOID.stack())
        inv.setItem(2, DungeonItem.ENDER_PEARL.stack())
        inv.setItem(3, DungeonItem.SUPERBOOM_TNT.stack())
        inv.setItem(4, DungeonItem.SPIRIT_SCEPTRE.stack())
        inv.setItem(5, DungeonItem.TACTICAL_INSERTION.stack())
        inv.setItem(6, DungeonItem.TERMINATOR.stack())
        inv.setItem(7, DungeonItem.DUNGEONBREAKER.stack())
        if (started) giveMap(player, dungeon) else inv.setItem(8, DungeonItem.SKYBLOCK_MENU.stack())
    }

    fun giveMap(player: ServerPlayer, dungeon: Dungeon) {
        val map = DungeonItem.MAGICAL_MAP.stack()
        map.set(DataComponents.MAP_ID, dungeon.map.id)
        player.inventory.setItem(8, map)
    }

    private fun onCooldown(player: ServerPlayer, item: DungeonItem, ticks: Int, dungeon: Dungeon, silent: Boolean = true): Boolean {
        val map = cooldowns.getOrPut(player.uuid) { HashMap() }
        val now = dungeon.level.gameTime
        val until = map[item] ?: 0L
        if (now < until) {
            if (!silent) player.sendSystemMessage(Component.literal("§cThis ability is on cooldown for ${(until - now) / 20 + 1}s."))
            return true
        }
        map[item] = now + ticks
        return false
    }

    /** Right click. Returns true if the use was handled (and vanilla should not run). */
    fun use(player: ServerPlayer, stack: ItemStack, dungeon: Dungeon, clickedBlock: BlockPos?): Boolean {
        val item = DungeonItem.of(stack) ?: return false
        when (item) {
            DungeonItem.HYPERION -> {
                if (onCooldown(player, item, 3, dungeon)) return true
                instantTransmission(player, dungeon, 10.0)
                witherImpact(player, dungeon)
            }
            DungeonItem.ASPECT_OF_THE_VOID -> {
                if (onCooldown(player, item, 2, dungeon)) return true
                if (player.isShiftKeyDown) etherwarp(player, dungeon) else instantTransmission(player, dungeon, 12.0)
            }
            DungeonItem.SUPERBOOM_TNT -> {
                if (clickedBlock == null) return true
                if (onCooldown(player, item, 10, dungeon)) return true
                superboom(player, dungeon, clickedBlock)
            }
            DungeonItem.SPIRIT_SCEPTRE -> {
                if (onCooldown(player, item, 5, dungeon)) return true
                spawnBat(player, dungeon)
            }
            DungeonItem.TACTICAL_INSERTION -> {
                if (onCooldown(player, item, 20 * 20, dungeon, silent = false)) return true
                tacticals[player.uuid] = (dungeon.level.gameTime + 60) to player.position()
                dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.PLAYERS, 1f, 0.75f)
            }
            DungeonItem.TERMINATOR -> {
                if (onCooldown(player, item, 4, dungeon)) return true
                shootTerminator(player, dungeon)
            }
            DungeonItem.DUNGEONBREAKER -> return false
            DungeonItem.SKYBLOCK_MENU -> player.sendSystemMessage(Component.literal("§7Talk to §6Mort §7in the entrance to start the run."))
            DungeonItem.ENDER_PEARL -> return false // vanilla pearl, refilled in tick()
            DungeonItem.MAGICAL_MAP -> return true
        }
        return true
    }

    fun leftClickBlock(player: ServerPlayer, stack: ItemStack, dungeon: Dungeon, pos: BlockPos): Boolean {
        if (DungeonItem.of(stack) == DungeonItem.DUNGEONBREAKER) {
            Dungeonbreaker.mine(player, dungeon, pos)
            return true
        }
        if (DungeonItem.of(stack) == DungeonItem.SUPERBOOM_TNT) {
            if (!onCooldown(player, DungeonItem.SUPERBOOM_TNT, 7, dungeon)) superboom(player, dungeon, pos)
            return true
        }
        return false
    }

    fun tick(dungeon: Dungeon) {
        val now = dungeon.level.gameTime
        // Tactical insertion returns
        val done = tacticals.filter { it.value.first <= now }
        for ((id, value) in done) {
            tacticals.remove(id)
            val p = dungeon.level.server.playerList.getPlayer(id) ?: continue
            p.teleportTo(dungeon.level, value.second.x, value.second.y, value.second.z, emptySet(), p.yRot, p.xRot, false)
            dungeon.level.playSound(null, p.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.PLAYERS, 0.7f, 1.9f)
        }
        // Pearl refill
        if (dungeon.ticks % 100 == 0) {
            for (p in dungeon.players()) {
                val slot = (0 until p.inventory.containerSize).firstOrNull { DungeonItem.of(p.inventory.getItem(it)) == DungeonItem.ENDER_PEARL }
                if (slot != null) p.inventory.getItem(slot).count = 16
                else if (p.inventory.getItem(2).isEmpty) p.inventory.setItem(2, DungeonItem.ENDER_PEARL.stack())
            }
        }
        tickBats(dungeon)
        Dungeonbreaker.tick(dungeon)
    }

    // ------------------------------------------------------------------------------------------- terminator

    private val termHits = HashMap<UUID, Int>()

    fun onTerminatorHit(player: ServerPlayer) {
        if (DungeonItem.of(player.mainHandItem) != DungeonItem.TERMINATOR) return
        val n = minOf(3, (termHits[player.uuid] ?: 0) + 1)
        termHits[player.uuid] = n
        player.sendOverlayMessage(Component.literal(if (n >= 3) "§6§lT3!" else "§7Salvation: §e$n§7/§e3"))
    }

    private fun shootTerminator(player: ServerPlayer, dungeon: Dungeon) {
        for (offset in listOf(-5f, 0f, 5f)) {
            val arrow = net.minecraft.world.entity.projectile.arrow.Arrow(dungeon.level, player, ItemStack(Items.ARROW), player.mainHandItem)
            arrow.shootFromRotation(player, player.xRot, player.yRot + offset, 0f, 3f, 0f)
            arrow.pickup = net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.DISALLOWED
            arrow.setCritArrow(true)
            arrow.addTag(dungeonsim.dungeon.MobHealth.TERMINATOR_ARROW_TAG)
            arrow.addTag(Dungeon.ENTITY_TAG)
            dungeon.level.addFreshEntity(arrow)
            dungeon.schedule(60) { if (!arrow.isRemoved) arrow.discard() }
        }
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, 1.2f)
    }

    /** Left click (arm swing) with the Terminator after 3 hits: Salvation beam. */
    fun onSwing(player: ServerPlayer, dungeon: Dungeon) {
        if (DungeonItem.of(player.mainHandItem) != DungeonItem.TERMINATOR) return
        if ((termHits[player.uuid] ?: 0) < 3) return
        termHits[player.uuid] = 0
        val start = player.eyePosition
        val dir = player.lookAngle.normalize()
        var hit = 0
        val hitSet = HashSet<UUID>()
        var i = 0.0
        while (i < 32 && hit < 5) {
            val p = start.add(dir.scale(i))
            dungeon.level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.0, 0.0, 0.0, 0.0)
            val targets = dungeon.level.getEntitiesOfClass(LivingEntity::class.java, AABB(p, p).inflate(0.8)) {
                it !is Player && it.isAlive && dungeon.tagged(it) && it.uuid !in hitSet
            }
            for (t in targets) {
                if (hit >= 5) break
                hitSet += t.uuid; hit++
                if (dungeonsim.dungeon.MobHealth.isTracked(t)) dungeonsim.dungeon.MobHealth.damage(t, dungeonsim.dungeon.MobHealth.DAMAGE.SALVATION, player, dungeon)
                else t.hurtServer(dungeon.level, dungeon.level.damageSources().playerAttack(player), 100f)
            }
            val bp = BlockPos.containing(p)
            if (!dungeon.level.getBlockState(bp).getCollisionShape(dungeon.level, bp).isEmpty) break
            i += 0.5
        }
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.GUARDIAN_ATTACK, SoundSource.PLAYERS, 1f, 1.5f)
        player.sendOverlayMessage(Component.literal("§6Used §aSalvation§6!"))
    }

    /** /items: a chest of every dungeon item. */
    fun openItemsMenu(player: ServerPlayer, dungeon: Dungeon?) {
        val container = net.minecraft.world.SimpleContainer(27)
        DungeonItem.entries.filter { it != DungeonItem.MAGICAL_MAP || dungeon != null }.forEachIndexed { i, item ->
            val st = item.stack()
            if (item == DungeonItem.MAGICAL_MAP && dungeon != null) st.set(DataComponents.MAP_ID, dungeon.map.id)
            container.setItem(i, st)
        }
        player.openMenu(net.minecraft.world.SimpleMenuProvider({ id, inv, _ ->
            net.minecraft.world.inventory.ChestMenu.threeRows(id, inv, container)
        }, Component.literal("Dungeon Items")))
    }

    // ------------------------------------------------------------------------------------------- abilities

    private fun passable(dungeon: Dungeon, pos: BlockPos): Boolean {
        val state = dungeon.level.getBlockState(pos)
        return state.getCollisionShape(dungeon.level, pos).isEmpty
    }

    /** Port of RustClear's instant_transmission: step along the look vector, stop before blocks. */
    fun instantTransmission(player: ServerPlayer, dungeon: Dungeon, distance: Double) {
        val dir = player.lookAngle.normalize().scale(0.5)
        var cur = player.eyePosition
        var last: BlockPos = BlockPos.containing(cur)
        var target: BlockPos? = if (passable(dungeon, last) && passable(dungeon, last.above())) last else null
        val steps = Math.ceil(distance / 0.5).toInt()
        for (i in 1 until steps) {
            cur = cur.add(dir)
            val bp = BlockPos.containing(cur)
            if (bp == last) continue
            if (!(passable(dungeon, bp) && passable(dungeon, bp.above()))) break
            last = bp
            target = bp
        }
        val t = target ?: return
        player.teleportTo(dungeon.level, t.x + 0.5, t.y.toDouble(), t.z + 0.5, emptySet(), player.yRot, player.xRot, false)
        player.resetFallDistance()
        dungeon.level.playSound(null, t, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.5f, 1f)
    }

    /** Port of RustClear's etherwarp voxel traversal. */
    fun etherwarp(player: ServerPlayer, dungeon: Dungeon) {
        val start = player.position().add(0.0, 1.54, 0.0)
        val end = start.add(player.lookAngle.normalize().scale(61.0))
        var x = Math.floor(start.x).toInt()
        var y = Math.floor(start.y).toInt()
        var z = Math.floor(start.z).toInt()
        val ex = Math.floor(end.x).toInt()
        val ey = Math.floor(end.y).toInt()
        val ez = Math.floor(end.z).toInt()
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dz = end.z - start.z
        val sx = Math.signum(dx).toInt()
        val sy = Math.signum(dy).toInt()
        val sz = Math.signum(dz).toInt()
        val ix = if (dx != 0.0) 1.0 / dx else Double.MAX_VALUE
        val iy = if (dy != 0.0) 1.0 / dy else Double.MAX_VALUE
        val iz = if (dz != 0.0) 1.0 / dz else Double.MAX_VALUE
        val tdx = Math.abs(ix * sx)
        val tdy = Math.abs(iy * sy)
        val tdz = Math.abs(iz * sz)
        var tmx = Math.abs((x + (if (sx > 0) 1.0 else 0.0) - start.x) * ix)
        var tmy = Math.abs((y + (if (sy > 0) 1.0 else 0.0) - start.y) * iy)
        var tmz = Math.abs((z + (if (sz > 0) 1.0 else 0.0) - start.z) * iz)
        repeat(1000) {
            val pos = BlockPos(x, y, z)
            if (!passable(dungeon, pos)) {
                if (passable(dungeon, pos.above()) && passable(dungeon, pos.above(2))) {
                    dungeon.level.sendParticles(ParticleTypes.WITCH, player.x, player.y + 1, player.z, 25, 0.25, 1.0, 0.25, 0.0)
                    player.teleportTo(dungeon.level, x + 0.5, y + 1.05, z + 0.5, emptySet(), player.yRot, player.xRot, false)
                    player.resetFallDistance()
                    dungeon.level.playSound(null, pos, SoundEvents.ENDER_DRAGON_HURT, SoundSource.PLAYERS, 1f, 0.54f)
                }
                return
            }
            if (x == ex && y == ey && z == ez) return
            if (tmx <= tmy && tmx <= tmz) { tmx += tdx; x += sx }
            else if (tmy <= tmz) { tmy += tdy; y += sy }
            else { tmz += tdz; z += sz }
        }
    }

    private fun damageAround(player: ServerPlayer, dungeon: Dungeon, center: Vec3, radius: Double, skyblockDamage: Double): Int {
        val box = AABB(center, center).inflate(radius)
        val targets = dungeon.level.getEntitiesOfClass(LivingEntity::class.java, box) {
            // Spirit bats are ours; secret bats are fair game.
            it !is Player && !it.entityTags().contains(SPIRIT_BAT_TAG) && it.isAlive && dungeon.tagged(it) && it !is net.minecraft.world.entity.decoration.ArmorStand &&
                !it.entityTags().contains(Dungeon.MORT_TAG)
        }
        for (t in targets) {
            if (dungeonsim.dungeon.MobHealth.isTracked(t)) dungeonsim.dungeon.MobHealth.damage(t, skyblockDamage, player, dungeon)
            else t.hurtServer(dungeon.level, dungeon.level.damageSources().playerAttack(player), 100f)
        }
        return targets.size
    }

    private fun witherImpact(player: ServerPlayer, dungeon: Dungeon) {
        val hit = damageAround(player, dungeon, player.position(), 6.0, dungeonsim.dungeon.MobHealth.DAMAGE.IMPLOSION)
        dungeon.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.x, player.y, player.z, 1, 0.0, 0.0, 0.0, 0.0)
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1f, 1f)
        if (hit > 0) player.sendSystemMessage(Component.literal("§7Your Implosion hit §c$hit §7enem${if (hit == 1) "y" else "ies"} for §c${dungeonsim.dungeon.MobHealth.format(hit * dungeonsim.dungeon.MobHealth.DAMAGE.IMPLOSION)} §7damage."), true)
    }

    /**
     * Like Hypixel, only marked weak walls blow open: the cracked bricks connected to a wall marker near the
     * click are cleared, and other cracked bricks are left alone.
     */
    private fun superboom(player: ServerPlayer, dungeon: Dungeon, pos: BlockPos) {
        val level = dungeon.level
        val room = dungeon.roomAt(pos.x + 0.5, pos.z + 0.5)
        val walls = room?.superboomWalls.orEmpty().filter { it.distSqr(pos) <= 36 }
        val seen = HashSet<BlockPos>()
        val queue = ArrayDeque<BlockPos>()
        for (w in walls) for (dx in -2..2) for (dy in -2..2) for (dz in -2..2) {
            val p = w.offset(dx, dy, dz)
            if (weakWall(level.getBlockState(p)) && seen.add(p)) queue += p
        }
        while (queue.isNotEmpty() && seen.size < 80) {
            val p = queue.removeFirst()
            for (dir in net.minecraft.core.Direction.entries) {
                val n = p.relative(dir)
                if (n !in seen && walls.any { it.distSqr(n) <= 25 } && weakWall(level.getBlockState(n))) { seen += n; queue += n }
            }
        }
        for (p in seen) level.setBlock(p, Blocks.AIR.defaultBlockState(), 3)
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 1, 0.0, 0.0, 0.0, 0.0)
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1f, 0.8f)
    }

    private fun weakWall(state: net.minecraft.world.level.block.state.BlockState) =
        state.`is`(Blocks.CRACKED_STONE_BRICKS) || state.`is`(Blocks.INFESTED_CRACKED_STONE_BRICKS)

    private fun spawnBat(player: ServerPlayer, dungeon: Dungeon) {
        val bat = EntityType.BAT.create(dungeon.level, EntitySpawnReason.TRIGGERED) ?: return
        val eye = player.eyePosition
        bat.snapTo(eye.x, eye.y - 0.3, eye.z, player.yRot, player.xRot)
        bat.setNoAi(true)
        bat.isNoGravity = true
        bat.isInvulnerable = true
        bat.isSilent = true
        bat.addTag(Dungeon.ENTITY_TAG)
        bat.addTag(SPIRIT_BAT_TAG)
        dungeon.level.addFreshEntity(bat)
        bats += SpiritBat(bat, player)
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 0.3f, 1f)
    }

    private fun tickBats(dungeon: Dungeon) {
        val it = bats.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.age++
            val dir = b.owner.lookAngle
            val next = b.bat.position().add(dir)
            b.bat.snapTo(next.x, next.y, next.z, b.owner.yRot, b.owner.xRot)
            val box = b.bat.boundingBox
            val hitBlock = !dungeon.level.noCollision(box)
            val hitMob = dungeon.level.getEntitiesOfClass(LivingEntity::class.java, box.inflate(0.5)) {
                it !is Player && it !is Bat && it.isAlive && dungeon.tagged(it)
            }.isNotEmpty()
            if (hitBlock || hitMob || b.age > 40 || b.owner.isRemoved) {
                damageAround(b.owner, dungeon, b.bat.position(), 4.0, dungeonsim.dungeon.MobHealth.DAMAGE.SPIRIT_BAT)
                dungeon.level.sendParticles(ParticleTypes.EXPLOSION, b.bat.x, b.bat.y, b.bat.z, 3, 0.5, 0.5, 0.5, 0.0)
                dungeon.level.playSound(null, b.bat.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1f, 0.9f)
                b.bat.discard()
                it.remove()
            }
        }
    }

    private const val SPIRIT_BAT_TAG = "ds_spirit_bat"

    fun reset() {
        cooldowns.clear(); tacticals.clear(); bats.clear(); termHits.clear(); Dungeonbreaker.reset()
    }
}
