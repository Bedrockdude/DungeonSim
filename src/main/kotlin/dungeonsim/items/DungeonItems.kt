package dungeonsim.items

import dungeonsim.dungeon.Dungeon
import dungeonsim.stats.Hit
import dungeonsim.stats.PlayerStats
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
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.entity.EquipmentSlot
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

/**
 * [skyblockId] is the Hypixel item id that SkyBlock mods read from the item's custom data. Armour has an [armorSlot]
 * (it's worn, not held) and leather pieces a dye [color].
 */
enum class DungeonItem(
    val item: Item, val displayName: String, val lore: List<String>, val count: Int = 1, val glint: Boolean = false,
    val skyblockId: String? = null, val armorSlot: EquipmentSlot? = null, val color: Int? = null,
) {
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
    GYROKINETIC_WAND(
        Items.BLAZE_ROD, "§5Gyrokinetic Wand", listOf(
            "", "§6Ability: Gravity Storm §e§lRIGHT CLICK", "§7Create a large §5rift §7at aimed location,", "§7pulling all mobs together.",
            "§8Mana Cost: §31200", "§8Cooldown: §a30s", "", "§5§lEPIC DUNGEON WAND",
        ),
        skyblockId = "GYROKINETIC_WAND",
    ),
    BONZO_STAFF(
        Items.BLAZE_ROD, "§9Bonzo's Staff", listOf(
            "", "§6Ability: Showtime! §e§lRIGHT CLICK", "§7Shoots balloons that create a large", "§7explosion on impact, dealing up to",
            "§c1,000 §7damage and launching you.", "§8Mana Cost: §380", "", "§9§lRARE DUNGEON SWORD",
        ),
        skyblockId = "BONZO_STAFF",
    ),
    LAST_BREATH(
        Items.BOW, "§6Last Breath", listOf(
            "", "§6Shortbow: Instantly shoots!", "",
            "§7Your arrows reduce the defense of", "§7your target by §a10% §7for §a5 §7seconds.", "§7Stacks up to §a5 §7times.",
            "", "§6§lLEGENDARY DUNGEON BOW",
        ), glint = true,
        skyblockId = "LAST_BREATH",
    ),
    ICE_SPRAY_WAND(
        Items.STICK, "§5Ice Spray Wand", listOf(
            "", "§6Ability: Ice Spray §e§lRIGHT CLICK", "§7Produces a cone of ice in front of", "§7the caster that deals damage and",
            "§7freezes enemies for §a5 §7seconds!", "§7Frozen enemies take §c10% §7increased", "§7damage.",
            "§8Mana Cost: §350", "§8Cooldown: §a5s", "", "§5§lEPIC DUNGEON WAND",
        ), glint = true,
        skyblockId = "ICE_SPRAY_WAND",
    ),
    INFINILEAP(
        Items.ENDER_EYE, "§5Infinileap", listOf(
            "", "§6Ability: Spirit Leap §e§lRIGHT CLICK", "§7Teleport to your next teammate.", "§7Infinite uses!",
            "§8Cooldown: §a2s", "", "§5§lEPIC",
        ), glint = true,
        skyblockId = "INFINITE_SPIRIT_LEAP",
    ),
    ARROW_SWAPPER(
        Items.HOPPER, "§5Arrow Swapper", listOf(
            "§7Swap the arrows your bow shoots.", "", "§6Ability: Swap §e§lRIGHT CLICK", "§7Cycles Flint, Bouncy, Armorshred and", "§7Explosive Arrows.",
            "", "§5§lEPIC",
        ),
        skyblockId = "ARROW_SWAPPER",
    ),
    BOUNCY_ARROW(Items.ARROW, "§9Bouncy Arrow", listOf("§7Bounces off walls up to §a2 §7times.", "", "§eRight click §7to load into your quiver.", "", "§9§lRARE ARROW"), count = 64, skyblockId = "BOUNCY_ARROW"),
    ARMORSHRED_ARROW(Items.ARROW, "§9Armorshred Arrow", listOf("§7Shreds the target, making it take", "§c+20% §7damage for §a10s§7.", "", "§eRight click §7to load into your quiver.", "", "§9§lRARE ARROW"), count = 64, skyblockId = "ARMORSHRED_ARROW"),
    EXPLOSIVE_ARROW(Items.ARROW, "§9Explosive Arrow", listOf("§7Explodes on impact, dealing §c50%", "§7of the hit to nearby enemies.", "", "§eRight click §7to load into your quiver.", "", "§9§lRARE ARROW"), count = 64, skyblockId = "EXPLOSIVE_ARROW"),

    DIAMOND_NECRON_HEAD(
        Items.PLAYER_HEAD, "§6Diamond Necron Head", listOf("", "§6§lLEGENDARY DUNGEON HELMET"), glint = true,
        skyblockId = "DIAMOND_NECRON_HEAD", armorSlot = EquipmentSlot.HEAD,
    ),
    SPIRIT_MASK(
        Items.PLAYER_HEAD, "§6Spirit Mask", listOf(
            "", "§6Ability: Second Wind", "§7Grants §ainvincibility §7for §a3s §7when", "§7you would die.", "§8Cooldown: §a30s",
            "", "§6§lLEGENDARY DUNGEON HELMET",
        ),
        skyblockId = "SPIRIT_MASK", armorSlot = EquipmentSlot.HEAD,
    ),
    COW_HAT(Items.PLAYER_HEAD, "§fCow Hat", listOf("§7Moo.", "", "§f§lCOMMON HELMET"), skyblockId = "COW_HEAD", armorSlot = EquipmentSlot.HEAD),
    SKELETON_MASTER_CHESTPLATE(
        Items.LEATHER_CHESTPLATE, "§6Skeleton Master Chestplate", listOf(
            "", "§6Piece Bonus: Skeleton Hunter", "§7Deal §c+50% §7damage to Skeletons.", "", "§6§lLEGENDARY DUNGEON CHESTPLATE",
        ),
        skyblockId = "SKELETON_MASTER_CHESTPLATE", armorSlot = EquipmentSlot.CHEST, color = 0xE3D8A6,
    ),
    NECRON_LEGGINGS(
        Items.LEATHER_LEGGINGS, "§6Necron's Leggings", listOf("", "§6§lLEGENDARY DUNGEON LEGGINGS"),
        skyblockId = "POWER_WITHER_LEGGINGS", armorSlot = EquipmentSlot.LEGS, color = 0xE7413C,
    ),
    MAXOR_BOOTS(
        Items.LEATHER_BOOTS, "§6Maxor's Boots", listOf("", "§6§lLEGENDARY DUNGEON BOOTS"),
        skyblockId = "SPEED_WITHER_BOOTS", armorSlot = EquipmentSlot.FEET, color = 0x4A14B7,
    ),
    SKYBLOCK_MENU(Items.NETHER_STAR, "§aSkyBlock Menu §7(Right Click)", listOf("§7Talk to §6Mort§7 to start the dungeon.")),
    MAGICAL_MAP(Items.FILLED_MAP, "§bMagical Map", listOf("§7Shows the layout of the Dungeon as", "§7it is explored and completed."));

    fun stack(): ItemStack {
        val s = ItemStack(item, count)
        s.set(DataComponents.CUSTOM_NAME, Component.literal(displayName))
        val stats = dungeonsim.stats.ItemStats.lore(this)
        val lines = if (stats.isEmpty()) lore else stats + lore
        s.set(DataComponents.LORE, ItemLore(lines.map { dungeonsim.dungeon.LegacyText.of(it) }))
        s.set(DataComponents.UNBREAKABLE, Unit.INSTANCE)
        if (glint) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        color?.let { s.set(DataComponents.DYED_COLOR, net.minecraft.world.item.component.DyedItemColor(it)) }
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
    const val LAST_BREATH_ARROW_TAG = "ds_last_breath_arrow"
    /** Ticks between Last Breath shots. */
    private const val LAST_BREATH_DELAY = 5
    private const val ICE_SPRAY_RANGE = 8.0
    /** Cosine of the spray cone's half angle (35 degrees). */
    private const val ICE_SPRAY_COS = 0.819

    private val cooldowns = HashMap<UUID, HashMap<DungeonItem, Long>>()
    private val tacticals = HashMap<UUID, Pair<Long, Vec3>>()
    private val bats = mutableListOf<SpiritBat>()

    private class SpiritBat(val bat: Bat, val owner: ServerPlayer, var age: Int = 0)

    fun giveLoadout(player: ServerPlayer, started: Boolean, dungeon: Dungeon) {
        val inv = player.inventory
        // Hotbar layout chosen in the main menu (Dungeon Maker > Inventory).
        for (i in 0 until Loadout.SLOTS) inv.setItem(i, Loadout.slots[i]?.stack() ?: ItemStack.EMPTY)
        for ((i, slot) in ARMOR_SLOTS.withIndex()) player.setItemSlot(slot, Loadout.armor[i]?.stack() ?: ItemStack.EMPTY)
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
                if (!PlayerStats.useMana(player, 300.0, "Wither Impact")) return true
                instantTransmission(player, dungeon, 10.0)
                witherImpact(player, dungeon)
            }
            DungeonItem.ASPECT_OF_THE_VOID -> {
                if (onCooldown(player, item, 2, dungeon)) return true
                if (player.isShiftKeyDown) {
                    if (PlayerStats.useMana(player, 180.0, "Ether Transmission")) etherwarp(player, dungeon)
                } else if (PlayerStats.useMana(player, 45.0, "Instant Transmission")) instantTransmission(player, dungeon, 12.0)
            }
            DungeonItem.SUPERBOOM_TNT -> {
                if (clickedBlock == null) return true
                if (onCooldown(player, item, 10, dungeon)) return true
                superboom(player, dungeon, clickedBlock)
            }
            DungeonItem.SPIRIT_SCEPTRE -> {
                if (onCooldown(player, item, 5, dungeon)) return true
                if (PlayerStats.useMana(player, 200.0, "Guided Bat")) spawnBat(player, dungeon)
            }
            DungeonItem.TACTICAL_INSERTION -> {
                if (onCooldown(player, item, 5 * 20, dungeon, silent = false)) return true
                tacticals[player.uuid] = (dungeon.level.gameTime + 60) to player.position()
                dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.PLAYERS, 1f, 0.75f)
            }
            DungeonItem.TERMINATOR -> {
                termUses[player.uuid] = dungeon.level.gameTime
                if (onCooldown(player, item, 4, dungeon)) return true
                shootTerminator(player, dungeon)
            }
            DungeonItem.LAST_BREATH -> {
                if (onCooldown(player, item, LAST_BREATH_DELAY, dungeon)) return true
                shootLastBreath(player, dungeon)
            }
            DungeonItem.ICE_SPRAY_WAND -> {
                if (onCooldown(player, item, 5 * 20, dungeon, silent = false)) return true
                if (PlayerStats.useMana(player, 50.0, "Ice Spray")) iceSpray(player, dungeon)
                else cooldowns[player.uuid]?.remove(item)
            }
            DungeonItem.GYROKINETIC_WAND -> {
                if (onCooldown(player, item, 30 * 20, dungeon, silent = false)) return true
                if (PlayerStats.useMana(player, 1200.0, "Gravity Storm")) gravityStorm(player, dungeon)
                else cooldowns[player.uuid]?.remove(item)
            }
            DungeonItem.BONZO_STAFF -> {
                if (onCooldown(player, item, 4, dungeon)) return true
                if (PlayerStats.useMana(player, 80.0, "Showtime!")) {
                    balloons += Balloon(player.eyePosition, player.lookAngle.normalize(), player)
                    dungeon.level.playSound(null, player.blockPosition(), SoundEvents.CHICKEN_EGG, SoundSource.PLAYERS, 1f, 1.4f)
                }
            }
            DungeonItem.INFINILEAP -> {
                if (onCooldown(player, item, 40, dungeon)) return true
                spiritLeap(player, dungeon)
            }
            DungeonItem.ARROW_SWAPPER -> {
                if (onCooldown(player, item, 4, dungeon)) return true
                selectArrows(player, ArrowType.entries[(arrowType(player).ordinal + 1) % ArrowType.entries.size], dungeon)
            }
            DungeonItem.BOUNCY_ARROW -> selectArrows(player, ArrowType.BOUNCY, dungeon)
            DungeonItem.ARMORSHRED_ARROW -> selectArrows(player, ArrowType.ARMORSHRED, dungeon)
            DungeonItem.EXPLOSIVE_ARROW -> selectArrows(player, ArrowType.EXPLOSIVE, dungeon)
            // Worn, not used; swallow the click so vanilla doesn't swap them into the armour slot.
            DungeonItem.DIAMOND_NECRON_HEAD, DungeonItem.SPIRIT_MASK, DungeonItem.COW_HAT, DungeonItem.SKELETON_MASTER_CHESTPLATE,
            DungeonItem.NECRON_LEGGINGS, DungeonItem.MAXOR_BOOTS -> return true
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
                else Loadout.slotOf(DungeonItem.ENDER_PEARL)?.let { s -> if (p.inventory.getItem(s).isEmpty) p.inventory.setItem(s, DungeonItem.ENDER_PEARL.stack()) }
            }
        }
        tickBats(dungeon)
        tickStorms(dungeon)
        tickBalloons(dungeon)
        tickArrows(dungeon)
        Dungeonbreaker.tick(dungeon)
    }

    // ------------------------------------------------------------------------------------------- terminator

    private val termHits = HashMap<UUID, Int>()
    /** Game time of each player's last Terminator right click; the client swings its arm after one. */
    private val termUses = HashMap<UUID, Long>()

    fun onTerminatorHit(player: ServerPlayer) {
        if (DungeonItem.of(player.mainHandItem) != DungeonItem.TERMINATOR) return
        val n = minOf(3, (termHits[player.uuid] ?: 0) + 1)
        termHits[player.uuid] = n
        PlayerStats.flash(player, if (n >= 3) "§6§lT3!" else "§7Salvation: §e$n§7/§e3", 30)
    }

    // ---------------------------------------------------------------------------------------------- Last Breath, Ice Spray

    /** Mob uuid -> (Last Breath stacks, game time they wear off). */
    private val lastBreath = HashMap<UUID, Pair<Int, Long>>()
    /** Mob uuid -> game time its Ice Spray freeze wears off. */
    private val frozen = HashMap<UUID, Long>()

    /** One full-power arrow per right click (the sim has no bow charging). */
    private fun shootLastBreath(player: ServerPlayer, dungeon: Dungeon) {
        val arrow = net.minecraft.world.entity.projectile.arrow.Arrow(dungeon.level, player, ItemStack(Items.ARROW), player.mainHandItem)
        arrow.shootFromRotation(player, player.xRot, player.yRot, 0f, 3f, 0f)
        arrow.pickup = net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.DISALLOWED
        arrow.setCritArrow(true)
        arrow.addTag(LAST_BREATH_ARROW_TAG)
        arrow.addTag(Dungeon.ENTITY_TAG)
        dungeon.level.addFreshEntity(arrow)
        dungeon.schedule(60) { if (!arrow.isRemoved) arrow.discard() }
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, 0.9f)
    }

    /**
     * Everything within [ICE_SPRAY_RANGE] blocks and inside the cone takes a hit and is frozen for 5 seconds. Like on
     * Hypixel, a frozen mob gets an armor stand wearing packed ice next to it: that is what mods watch for to tell
     * that a dragon was sprayed.
     */
    private fun iceSpray(player: ServerPlayer, dungeon: Dungeon) {
        val level = dungeon.level
        val eye = player.eyePosition
        val dir = player.lookAngle.normalize()
        for (i in 1..8) {
            val p = eye.add(dir.scale(i.toDouble()))
            level.sendParticles(ParticleTypes.SNOWFLAKE, p.x, p.y, p.z, 4 + i * 2, i * 0.18, i * 0.18, i * 0.18, 0.02)
        }
        level.playSound(null, player.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1f, 1.6f)
        val hit = PlayerStats.abilityHit(player, 17_000.0, 0.1)
        var n = 0
        for (m in mobsNear(dungeon, eye, ICE_SPRAY_RANGE + 12.0)) {
            // Big mobs (dragons) count by the nearest point of their body, not their feet.
            val box = m.boundingBox
            val near = Vec3(eye.x.coerceIn(box.minX, box.maxX), eye.y.coerceIn(box.minY, box.maxY), eye.z.coerceIn(box.minZ, box.maxZ))
            val to = near.subtract(eye)
            val dist = to.length()
            if (dist > ICE_SPRAY_RANGE) continue
            if (dist > 0.5 && to.normalize().dot(dir) < ICE_SPRAY_COS) continue
            n++
            val until = level.gameTime + 100
            frozen[m.uuid] = until
            val ice = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED)
            if (ice != null) {
                ice.isInvisible = true
                ice.isNoGravity = true
                ice.isInvulnerable = true
                ice.entityData.set(net.minecraft.world.entity.decoration.ArmorStand.DATA_CLIENT_FLAGS, net.minecraft.world.entity.decoration.ArmorStand.CLIENT_FLAG_MARKER.toByte())
                ice.addTag(Dungeon.ENTITY_TAG)
                ice.snapTo(m.x, m.y, m.z, 0f, 0f)
                level.addFreshEntity(ice)
                // Equipped after it exists for clients, so they get the equipment packet mods listen for.
                dungeon.schedule(1) { if (!ice.isRemoved) ice.setItemSlot(EquipmentSlot.HEAD, ItemStack(Items.PACKED_ICE)) }
                dungeon.schedule(100) { ice.discard() }
            }
            // Ordinary mobs stop moving; dragons are left alone (the boss fight places them itself).
            if (m is net.minecraft.world.entity.Mob && m !is net.minecraft.world.entity.boss.enderdragon.EnderDragon && !m.isNoAi) {
                m.isNoAi = true
                dungeon.schedule(100) { if (m.isAlive && (frozen[m.uuid] ?: 0L) <= level.gameTime) m.isNoAi = false }
            }
            if (dungeonsim.dungeon.MobHealth.isTracked(m)) dungeonsim.dungeon.MobHealth.damage(m, hit.amount, player, dungeon, hit.crit)
        }
        if (n > 0) PlayerStats.flash(player, "§bIce Spray froze §f$n §benem${if (n == 1) "y" else "ies"}!", 40)
    }

    private fun shootTerminator(player: ServerPlayer, dungeon: Dungeon) {
        for (offset in listOf(-5f, 0f, 5f)) {
            val arrow = net.minecraft.world.entity.projectile.arrow.Arrow(dungeon.level, player, ItemStack(Items.ARROW), player.mainHandItem)
            arrow.shootFromRotation(player, player.xRot, player.yRot + offset, 0f, 3f, 0f)
            arrow.pickup = net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.DISALLOWED
            arrow.setCritArrow(true)
            arrow.addTag(dungeonsim.dungeon.MobHealth.TERMINATOR_ARROW_TAG)
            arrow.addTag(Dungeon.ENTITY_TAG)
            val type = arrowType(player)
            if (type != ArrowType.FLINT) specialArrows[arrow.uuid] = SpecialArrow(arrow, type, player)
            dungeon.level.addFreshEntity(arrow)
            dungeon.schedule(60) { if (!arrow.isRemoved) arrow.discard() }
        }
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, 1.2f)
    }

    /**
     * Left click (arm swing) with the Terminator. Like every SkyBlock shortbow it shoots on left click too;
     * after 3 hits the left click casts Salvation instead.
     */
    fun onSwing(player: ServerPlayer, dungeon: Dungeon) {
        if (DungeonItem.of(player.mainHandItem) != DungeonItem.TERMINATOR) return
        // Ignore the swing that follows a right click.
        if (dungeon.level.gameTime - (termUses[player.uuid] ?: Long.MIN_VALUE / 2) <= 1) return
        if ((termHits[player.uuid] ?: 0) < 3) {
            if (!onCooldown(player, DungeonItem.TERMINATOR, 4, dungeon)) shootTerminator(player, dungeon)
            return
        }
        termHits[player.uuid] = 0
        val start = player.eyePosition
        val dir = player.lookAngle.normalize()
        var hit = 0
        // Salvation's beam always crits.
        val beam = PlayerStats.weaponHit(player, forceCrit = true)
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
                if (dungeonsim.dungeon.MobHealth.isTracked(t)) dungeonsim.dungeon.MobHealth.damage(t, beam.amount, player, dungeon, beam.crit)
                else t.hurtServer(dungeon.level, dungeon.level.damageSources().playerAttack(player), 100f)
            }
            val bp = BlockPos.containing(p)
            if (!dungeon.level.getBlockState(bp).getCollisionShape(dungeon.level, bp).isEmpty) break
            i += 0.5
        }
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.GUARDIAN_ATTACK, SoundSource.PLAYERS, 1f, 1.5f)
        PlayerStats.flash(player, "§6Used §aSalvation§6!")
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

    /** Where a player could stand with [ray] (the block the look vector is in) at their feet or head, if anywhere. */
    private fun standAt(dungeon: Dungeon, ray: BlockPos): BlockPos? = when {
        passable(dungeon, ray.above()) -> ray
        passable(dungeon, ray.below()) -> ray.below()
        else -> null
    }

    /**
     * Port of RustClear's instant_transmission: step along the look vector until it hits a block. Like Hypixel, the
     * ray only needs open blocks, so it threads 1-block holes; the player lands at the last spot along it with room to stand.
     */
    fun instantTransmission(player: ServerPlayer, dungeon: Dungeon, distance: Double) {
        val dir = player.lookAngle.normalize().scale(0.5)
        var cur = player.eyePosition
        var last: BlockPos = BlockPos.containing(cur)
        var target: BlockPos? = if (passable(dungeon, last)) standAt(dungeon, last) else null
        val steps = Math.ceil(distance / 0.5).toInt()
        for (i in 1 until steps) {
            cur = cur.add(dir)
            val bp = BlockPos.containing(cur)
            if (bp == last) continue
            if (!passable(dungeon, bp)) break
            last = bp
            standAt(dungeon, bp)?.let { target = it }
        }
        val t = target ?: return
        player.teleportTo(dungeon.level, t.x + 0.5, t.y.toDouble(), t.z + 0.5, emptySet(), player.yRot, player.xRot, false)
        player.resetFallDistance()
        dungeon.level.playSound(null, t, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.5f, 1f)
    }

    /**
     * Port of RustClear's etherwarp voxel traversal. Traces from the player's real eye position: Hypixel's fixed
     * 1.54 sneak height doesn't match a modern client's 1.27 crouch camera, so aiming through a 1-block gap missed.
     */
    fun etherwarp(player: ServerPlayer, dungeon: Dungeon) {
        val start = player.eyePosition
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

    private fun damageAround(player: ServerPlayer, dungeon: Dungeon, center: Vec3, radius: Double, hit: Hit): Int {
        val box = AABB(center, center).inflate(radius)
        val targets = dungeon.level.getEntitiesOfClass(LivingEntity::class.java, box) {
            // Spirit bats are ours; secret bats are fair game.
            it !is Player && !it.entityTags().contains(SPIRIT_BAT_TAG) && it.isAlive && dungeon.tagged(it) && it !is net.minecraft.world.entity.decoration.ArmorStand &&
                !it.entityTags().contains(Dungeon.MORT_TAG)
        }
        for (t in targets) {
            if (dungeonsim.dungeon.MobHealth.isTracked(t)) dungeonsim.dungeon.MobHealth.damage(t, hit.amount, player, dungeon, hit.crit)
            else t.hurtServer(dungeon.level, dungeon.level.damageSources().playerAttack(player), 100f)
        }
        return targets.size
    }

    private fun witherImpact(player: ServerPlayer, dungeon: Dungeon) {
        // Wither Impact: 10,000 base damage, 0.3 Intelligence scaling.
        val implosion = PlayerStats.abilityHit(player, 10_000.0, 0.3)
        val hit = damageAround(player, dungeon, player.position(), 6.0, implosion)
        dungeon.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.x, player.y, player.z, 1, 0.0, 0.0, 0.0, 0.0)
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1f, 1f)
        if (hit > 0) player.sendSystemMessage(Component.literal("§7Your Implosion hit §c$hit §7enem${if (hit == 1) "y" else "ies"} for §c${dungeonsim.dungeon.MobHealth.format(hit * implosion.amount)} §7damage."), true)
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
        if (room != null && dungeonsim.dungeon.Crypts.blast(dungeon, room, pos) > 0) {
            player.sendSystemMessage(Component.literal("§7Crypts: §6${dungeon.crypts}"), true)
        }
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
                // Guided Bat: 2,000 base damage, 0.2 Intelligence scaling.
                damageAround(b.owner, dungeon, b.bat.position(), 4.0, PlayerStats.abilityHit(b.owner, 2_000.0, 0.2))
                dungeon.level.sendParticles(ParticleTypes.EXPLOSION, b.bat.x, b.bat.y, b.bat.z, 3, 0.5, 0.5, 0.5, 0.0)
                dungeon.level.playSound(null, b.bat.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1f, 0.9f)
                b.bat.discard()
                it.remove()
            }
        }
    }

    private const val SPIRIT_BAT_TAG = "ds_spirit_bat"

    // ------------------------------------------------------------------------------------------- arrows

    enum class ArrowType(val displayName: String) {
        FLINT("§fFlint Arrow"), BOUNCY("§9Bouncy Arrow"), ARMORSHRED("§9Armorshred Arrow"), EXPLOSIVE("§9Explosive Arrow"),
    }

    private class SpecialArrow(val arrow: AbstractArrow, val type: ArrowType, val owner: ServerPlayer, var bounces: Int = 0)

    private val selectedArrows = HashMap<UUID, ArrowType>()
    private val specialArrows = HashMap<UUID, SpecialArrow>()
    /** Mob uuid -> game time its Armorshred wears off. */
    private val shredded = HashMap<UUID, Long>()

    fun arrowType(player: ServerPlayer) = selectedArrows[player.uuid] ?: ArrowType.FLINT

    private fun selectArrows(player: ServerPlayer, type: ArrowType, dungeon: Dungeon) {
        selectedArrows[player.uuid] = type
        PlayerStats.flash(player, "§7Quiver: ${type.displayName}")
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6f, 1.6f)
    }

    /** Damage bonuses that depend on the target: Skeleton Master Chestplate, Armorshred. */
    fun modifyHit(player: ServerPlayer, target: LivingEntity, hit: Hit): Hit {
        var amount = hit.amount
        if (target is AbstractSkeleton && wearing(player, DungeonItem.SKELETON_MASTER_CHESTPLATE)) amount *= 1.5
        if ((shredded[target.uuid] ?: 0L) > target.level().gameTime) amount *= 1.2
        // Last Breath: each stack takes 10% off the target's defense; here that is 10% more damage per stack.
        lastBreath[target.uuid]?.let { (stacks, until) -> if (until > target.level().gameTime) amount *= 1.0 + 0.1 * stacks }
        if ((frozen[target.uuid] ?: 0L) > target.level().gameTime) amount *= 1.1
        return Hit(amount, hit.crit)
    }

    /** A Terminator arrow hit [target] for [hit]; apply its arrow type. */
    fun onArrowHit(arrow: Entity, target: LivingEntity, hit: Hit, dungeon: Dungeon) {
        if (arrow.entityTags().contains(LAST_BREATH_ARROW_TAG)) {
            val now = dungeon.level.gameTime
            val old = lastBreath[target.uuid]?.takeIf { it.second > now }?.first ?: 0
            val stacks = minOf(5, old + 1)
            lastBreath[target.uuid] = stacks to now + 100
            (arrow as? net.minecraft.world.entity.projectile.Projectile)?.owner?.let { it as? ServerPlayer }
                ?.let { PlayerStats.flash(it, "§6Last Breath §e$stacks§7/§e5", 30) }
            dungeon.level.sendParticles(ParticleTypes.ENCHANTED_HIT, target.x, target.y + target.bbHeight / 2, target.z, 6, 0.3, 0.3, 0.3, 0.1)
            return
        }
        val special = specialArrows.remove(arrow.uuid) ?: return
        when (special.type) {
            ArrowType.ARMORSHRED -> {
                shredded[target.uuid] = dungeon.level.gameTime + 200
                dungeon.level.sendParticles(ParticleTypes.ENCHANTED_HIT, target.x, target.y + target.bbHeight / 2, target.z, 10, 0.3, 0.3, 0.3, 0.1)
            }
            ArrowType.EXPLOSIVE -> explodeArrow(special, target.position(), Hit(hit.amount * 0.5, hit.crit), dungeon)
            else -> {}
        }
    }

    private fun explodeArrow(a: SpecialArrow, at: Vec3, hit: Hit, dungeon: Dungeon) {
        damageAround(a.owner, dungeon, at, 3.0, hit)
        dungeon.level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y + 0.5, at.z, 2, 0.4, 0.4, 0.4, 0.0)
        dungeon.level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.6f, 1.3f)
    }

    private fun clip(dungeon: Dungeon, from: Vec3, to: Vec3, entity: Entity) =
        dungeon.level.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity))

    /** Looks one tick ahead for arrows about to hit a block: bouncy ones reflect, explosive ones blow up. */
    private fun tickArrows(dungeon: Dungeon) {
        val it = specialArrows.values.iterator()
        while (it.hasNext()) {
            val a = it.next()
            if (a.arrow.isRemoved) { it.remove(); continue }
            val v = a.arrow.deltaMovement
            val hit = clip(dungeon, a.arrow.position(), a.arrow.position().add(v), a.arrow)
            if (hit.type != HitResult.Type.BLOCK) continue
            when (a.type) {
                ArrowType.EXPLOSIVE -> {
                    explodeArrow(a, hit.location, Hit(PlayerStats.weaponHit(a.owner).amount * 0.5, false), dungeon)
                    a.arrow.discard(); it.remove()
                }
                ArrowType.BOUNCY -> if (a.bounces < 2) {
                    a.bounces++
                    val nv = when (hit.direction.axis) {
                        Direction.Axis.X -> Vec3(-v.x, v.y, v.z)
                        Direction.Axis.Y -> Vec3(v.x, -v.y, v.z)
                        else -> Vec3(v.x, v.y, -v.z)
                    }.scale(0.8)
                    val out = hit.direction
                    a.arrow.setPos(hit.location.add(out.stepX * 0.05, out.stepY * 0.05, out.stepZ * 0.05))
                    a.arrow.deltaMovement = nv
                    a.arrow.hurtMarked = true
                    dungeon.level.playSound(null, hit.blockPos, SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 0.5f, 1.5f)
                }
                else -> {}
            }
        }
    }

    // ------------------------------------------------------------------------------------------- armour

    private val ARMOR_SLOTS = Loadout.ARMOR_SLOTS

    fun worn(player: Player): List<DungeonItem> = ARMOR_SLOTS.mapNotNull { DungeonItem.of(player.getItemBySlot(it)) }

    fun wearing(player: Player, item: DungeonItem) = item.armorSlot?.let { DungeonItem.of(player.getItemBySlot(it)) == item } == true

    private val invincibleUntil = HashMap<UUID, Long>()

    fun invincible(player: ServerPlayer, dungeon: Dungeon) = (invincibleUntil[player.uuid] ?: 0L) > dungeon.level.gameTime

    /** Spirit Mask's Second Wind: called when [player] would die. Returns true if the mask saved them. */
    fun secondWind(player: ServerPlayer, dungeon: Dungeon): Boolean {
        if (!wearing(player, DungeonItem.SPIRIT_MASK)) return false
        if (onCooldown(player, DungeonItem.SPIRIT_MASK, 30 * 20, dungeon)) return false
        invincibleUntil[player.uuid] = dungeon.level.gameTime + 60
        player.sendSystemMessage(Component.literal("§6Second Wind Activated§a! Your Spirit Mask saved your life!"))
        dungeon.level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.PLAYERS, 0.5f, 2f)
        return true
    }

    // ------------------------------------------------------------------------------------------- gyro / bonzo / leap

    private class Storm(val center: Vec3, val until: Long)
    private class Balloon(var pos: Vec3, val dir: Vec3, val owner: ServerPlayer, var age: Int = 0)

    private val storms = mutableListOf<Storm>()
    private val balloons = mutableListOf<Balloon>()
    private val leapTargets = HashMap<UUID, Int>()

    private fun mobsNear(dungeon: Dungeon, center: Vec3, radius: Double) =
        dungeon.level.getEntitiesOfClass(LivingEntity::class.java, AABB(center, center).inflate(radius)) {
            it !is Player && it.isAlive && dungeon.tagged(it) && it !is net.minecraft.world.entity.decoration.ArmorStand &&
                !it.entityTags().contains(SPIRIT_BAT_TAG) && !it.entityTags().contains(Dungeon.MORT_TAG)
        }

    private fun gravityStorm(player: ServerPlayer, dungeon: Dungeon) {
        // Aimed location: the first block within 30, or the end of the ray.
        val center = clip(dungeon, player.eyePosition, player.eyePosition.add(player.lookAngle.normalize().scale(30.0)), player).location
        storms += Storm(center, dungeon.level.gameTime + 4 * 20)
        dungeon.level.playSound(null, BlockPos.containing(center), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.6f, 1.6f)
    }

    /** Gravity Storm pulls mobs to its centre by moving them directly, so it works on no-AI mobs too. */
    private fun tickStorms(dungeon: Dungeon) {
        storms.removeIf { it.until <= dungeon.level.gameTime }
        for (s in storms) {
            dungeon.level.sendParticles(ParticleTypes.PORTAL, s.center.x, s.center.y + 0.5, s.center.z, 20, 1.5, 1.0, 1.5, 0.5)
            for (m in mobsNear(dungeon, s.center, 10.0)) {
                val to = s.center.subtract(m.position()).multiply(1.0, 0.0, 1.0)
                if (to.length() < 0.8) continue
                val step = to.normalize().scale(minOf(0.45, to.length()))
                if (dungeon.level.noCollision(m, m.boundingBox.move(step))) m.setPos(m.x + step.x, m.y, m.z + step.z)
            }
        }
    }

    private fun tickBalloons(dungeon: Dungeon) {
        val it = balloons.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.age++
            val hit = clip(dungeon, b.pos, b.pos.add(b.dir.scale(1.2)), b.owner)
            val hitBlock = hit.type == HitResult.Type.BLOCK
            b.pos = hit.location
            dungeon.level.sendParticles(ParticleTypes.NOTE, b.pos.x, b.pos.y, b.pos.z, 1, 0.0, 0.0, 0.0, 0.0)
            if (!hitBlock && mobsNear(dungeon, b.pos, 0.8).isEmpty() && b.age < 30 && !b.owner.isRemoved) continue
            it.remove()
            // Showtime!: 1,000 base damage, 0.1 Intelligence scaling, then the blast throws the caster away from it.
            damageAround(b.owner, dungeon, b.pos, 3.0, PlayerStats.abilityHit(b.owner, 1_000.0, 0.1))
            dungeon.level.sendParticles(ParticleTypes.EXPLOSION, b.pos.x, b.pos.y, b.pos.z, 2, 0.3, 0.3, 0.3, 0.0)
            dungeon.level.playSound(null, BlockPos.containing(b.pos), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.7f, 1.5f)
            val p = b.owner
            val chest = p.position().add(0.0, 1.0, 0.0)
            if (chest.distanceTo(b.pos) <= 4.0) {
                val away = chest.subtract(b.pos).normalize()
                p.deltaMovement = Vec3(away.x * 1.4, 0.5 + maxOf(0.0, away.y) * 0.5, away.z * 1.4)
                p.hurtMarked = true
                p.resetFallDistance()
            }
        }
    }

    /** Spirit Leap: teleport to the next other player in the dungeon, cycling through them. */
    private fun spiritLeap(player: ServerPlayer, dungeon: Dungeon) {
        val others = dungeon.players().filter { it != player && it.isAlive }
        if (others.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cThere are no teammates to leap to!"))
            return
        }
        val i = ((leapTargets[player.uuid] ?: -1) + 1) % others.size
        leapTargets[player.uuid] = i
        val t = others[i]
        player.teleportTo(dungeon.level, t.x, t.y, t.z, emptySet(), player.yRot, player.xRot, false)
        player.resetFallDistance()
        dungeon.level.playSound(null, t.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1f)
        player.sendSystemMessage(Component.literal("§aYou have teleported to §e${t.name.string}§a!"))
    }

    fun reset() {
        cooldowns.clear(); tacticals.clear(); bats.clear(); termHits.clear(); Dungeonbreaker.reset()
        lastBreath.clear(); frozen.clear()
        storms.clear(); balloons.clear(); specialArrows.clear(); shredded.clear(); invincibleUntil.clear(); leapTargets.clear()
    }
}
