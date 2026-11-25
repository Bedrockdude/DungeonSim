package dungeonsim.dungeon

import dungeonsim.stats.PlayerStats
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import java.util.UUID

/**
 * Hypixel-scale health for dungeon mobs. Vanilla health is just a carrier: every hit is
 * translated into SkyBlock damage numbers and applied to a separate health pool shown in the name tag.
 *
 * Mob health is an approximation of Floor 7 numbers; player damage comes from [PlayerStats].
 */
object MobHealth {
    private class Pool(
        val entity: LivingEntity, val name: String, val max: Double, var current: Double, val starred: Boolean, val tag: ArmorStand?,
        val onDamage: ((Double) -> Unit)?, val onKill: ((ServerPlayer?) -> Unit)?,
    )

    private val pools = HashMap<UUID, Pool>()
    private val killing = HashSet<UUID>()

    /**
     * Like Hypixel, the mob itself is unnamed and its name sits on an invisible marker armor stand just above it.
     * Starred mobs get a "✯" prefix; SkyBlock mods find starred mobs by looking for that armor stand.
     */
    /**
     * [nameTag] false leaves the mob without a name tag (bosses show their health elsewhere). [onDamage] gets the health
     * left after every hit; [onKill], if given, replaces the instant kill so the owner can run its own death.
     */
    fun register(
        entity: LivingEntity, name: String, health: Double, starred: Boolean = true, nameTag: Boolean = true,
        onDamage: ((Double) -> Unit)? = null, onKill: ((ServerPlayer?) -> Unit)? = null,
    ) {
        entity.customName = null
        entity.isCustomNameVisible = false
        val level = entity.level() as ServerLevel
        val tag = if (!nameTag) null else EntityType.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED)?.also {
            it.isInvisible = true
            it.isNoGravity = true
            it.isInvulnerable = true
            it.isCustomNameVisible = true
            it.entityData.set(ArmorStand.DATA_CLIENT_FLAGS, ArmorStand.CLIENT_FLAG_MARKER.toByte())
            it.addTag(Dungeon.ENTITY_TAG)
            it.snapTo(entity.x, entity.y + entity.bbHeight, entity.z, 0f, 0f)
            level.addFreshEntity(it)
        }
        pools[entity.uuid] = Pool(entity, name, health, health, starred, tag, onDamage, onKill)
        updateName(entity)
    }

    fun isStarred(entity: LivingEntity) = pools[entity.uuid]?.starred == true

    /** Keeps name tags above their mobs and cleans up tags of mobs that died some other way. */
    fun tick() {
        if (indicators.isNotEmpty()) {
            val now = indicators[0].first.level().gameTime
            indicators.removeIf { (stand, t) -> (t <= now).also { gone -> if (gone) stand.discard() } }
        }
        val it = pools.values.iterator()
        while (it.hasNext()) {
            val p = it.next()
            val e = p.entity
            if (!e.isAlive || e.isRemoved) {
                dungeonsim.DungeonSim.LOGGER.info("[mobs] {} gone without being killed (removal: {}, hp {})", p.name, e.removalReason, e.health)
                p.tag?.discard()
                it.remove()
                continue
            }
            p.tag?.let { t -> if (t.distanceToSqr(e.x, e.y + e.bbHeight, e.z) > 0.0025) t.teleportTo(e.x, e.y + e.bbHeight, e.z) }
        }
    }

    fun isTracked(entity: LivingEntity) = entity.uuid in pools

    /** Stops tracking a mob without killing it (its owner removes it). */
    fun forget(entity: LivingEntity) {
        pools.remove(entity.uuid)?.tag?.discard()
    }

    fun format(v: Double): String = when {
        v >= 1_000_000 -> "%.1fM".format(v / 1_000_000).replace(".0M", "M")
        v >= 1_000 -> "%.0fk".format(v / 1_000)
        else -> "%.0f".format(v)
    }

    private fun updateName(entity: LivingEntity) {
        val p = pools[entity.uuid] ?: return
        val star = if (p.starred) "§6✯ " else ""
        p.tag?.customName = Component.literal("$star§c${p.name} §a${format(p.current)}§c❤")
    }

    /** Floating damage numbers and when they go away. */
    private val indicators = mutableListOf<Pair<ArmorStand, Long>>()

    private fun showDamage(entity: LivingEntity, amount: Double, crit: Boolean, dungeon: Dungeon) {
        val level = dungeon.level
        val stand = EntityType.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED) ?: return
        stand.isInvisible = true
        stand.isNoGravity = true
        stand.isInvulnerable = true
        stand.isCustomNameVisible = true
        stand.entityData.set(ArmorStand.DATA_CLIENT_FLAGS, ArmorStand.CLIENT_FLAG_MARKER.toByte())
        stand.addTag(Dungeon.ENTITY_TAG)
        val r = dungeon.random
        stand.snapTo(entity.x + r.nextDouble(-0.6, 0.6), entity.y + entity.bbHeight * 0.6 + r.nextDouble(0.0, 0.6), entity.z + r.nextDouble(-0.6, 0.6), 0f, 0f)
        val n = "%,.0f".format(amount)
        // Hypixel shows crits as "✧123,456✧" cycling white/yellow/gold/red, normal hits in grey.
        val text = if (crit) {
            val colors = listOf("§f", "§e", "§6", "§c")
            "§f✧" + n.mapIndexed { i, c -> colors[i % colors.size] + c }.joinToString("") + "§c✧"
        } else "§7$n"
        stand.customName = dungeonsim.dungeon.LegacyText.of(text)
        level.addFreshEntity(stand)
        indicators += stand to level.gameTime + 20
    }

    /** Deals SkyBlock damage. Returns true if the mob died. */
    fun damage(entity: LivingEntity, amount: Double, attacker: ServerPlayer?, dungeon: Dungeon, crit: Boolean = false): Boolean {
        val p = pools[entity.uuid] ?: return false
        if (!entity.isAlive) return false
        showDamage(entity, amount, crit, dungeon)
        p.current -= amount
        dungeon.level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, entity.x, entity.y + entity.bbHeight / 2, entity.z, 6, 0.3, 0.3, 0.3, 0.1)
        p.onDamage?.invoke(maxOf(p.current, 0.0))
        if (p.current <= 0) {
            pools.remove(entity.uuid)?.tag?.discard()
            p.onKill?.let { it(attacker); return true }
            killing += entity.uuid
            entity.kill(dungeon.level)
            killing -= entity.uuid
            return true
        }
        updateName(entity)
        entity.hurtTime = 10
        entity.hurtDuration = 10
        dungeon.level.broadcastEntityEvent(entity, 2)
        return false
    }

    /**
     * Called from ALLOW_DAMAGE for tracked mobs: translate vanilla hits to SkyBlock damage, cancel the vanilla hit.
     */
    fun allowDamage(entity: LivingEntity, source: DamageSource, dungeon: Dungeon): Boolean {
        if (entity.uuid in killing) return true
        if (entity.uuid !in pools) return true
        val attacker = source.entity as? ServerPlayer
        val direct = source.directEntity
        // Fire, fall, other mobs etc. do nothing; players deal SkyBlock damage from their stats.
        if (attacker == null) return false
        if (direct is AbstractArrow) {
            dungeonsim.items.DungeonItems.onTerminatorHit(attacker)
            val hit = dungeonsim.items.DungeonItems.modifyHit(attacker, entity, PlayerStats.weaponHit(attacker))
            damage(entity, hit.amount, attacker, dungeon, hit.crit)
            dungeonsim.items.DungeonItems.onArrowHit(direct, entity, hit, dungeon)
            direct.discard()
            return false
        }
        val hit = dungeonsim.items.DungeonItems.modifyHit(attacker, entity, PlayerStats.weaponHit(attacker))
        if (damage(entity, hit.amount, attacker, dungeon, hit.crit)) return false
        // Ferocity: extra swipes of the same hit.
        repeat(PlayerStats.ferocityHits(attacker)) {
            if (entity.isAlive) damage(entity, hit.amount, attacker, dungeon, hit.crit)
        }
        return false
    }

    fun reset() {
        pools.values.forEach { it.tag?.discard() }
        pools.clear(); killing.clear()
        indicators.forEach { it.first.discard() }
        indicators.clear()
    }

    const val TERMINATOR_ARROW_TAG = "ds_term_arrow"
}
