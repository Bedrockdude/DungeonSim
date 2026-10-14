package dungeonsim.dungeon

import dungeonsim.items.DungeonItem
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
 * Values are approximations of Floor 7 numbers; tweak [DAMAGE] / mob health to taste.
 */
object MobHealth {
    private class Pool(val entity: LivingEntity, val name: String, val max: Double, var current: Double, val starred: Boolean, val tag: ArmorStand?)

    private val pools = HashMap<UUID, Pool>()
    private val killing = HashSet<UUID>()

    /** SkyBlock damage dealt per hit, by source. */
    object DAMAGE {
        const val HYPERION_MELEE = 1_200_000.0
        const val IMPLOSION = 2_500_000.0
        const val TERMINATOR_ARROW = 900_000.0
        const val SALVATION = 3_000_000.0
        const val SPIRIT_BAT = 1_500_000.0
        const val OTHER_MELEE = 150_000.0
    }

    /**
     * Like Hypixel, the mob itself is unnamed and its name sits on an invisible marker armor stand just above it.
     * Starred mobs get a "✯" prefix; SkyBlock mods find starred mobs by looking for that armor stand.
     */
    fun register(entity: LivingEntity, name: String, health: Double, starred: Boolean = true) {
        entity.customName = null
        entity.isCustomNameVisible = false
        val level = entity.level() as ServerLevel
        val tag = EntityType.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED)?.also {
            it.isInvisible = true
            it.isNoGravity = true
            it.isInvulnerable = true
            it.isCustomNameVisible = true
            it.entityData.set(ArmorStand.DATA_CLIENT_FLAGS, ArmorStand.CLIENT_FLAG_MARKER.toByte())
            it.addTag(Dungeon.ENTITY_TAG)
            it.snapTo(entity.x, entity.y + entity.bbHeight, entity.z, 0f, 0f)
            level.addFreshEntity(it)
        }
        pools[entity.uuid] = Pool(entity, name, health, health, starred, tag)
        updateName(entity)
    }

    fun isStarred(entity: LivingEntity) = pools[entity.uuid]?.starred == true

    /** Keeps name tags above their mobs and cleans up tags of mobs that died some other way. */
    fun tick() {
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

    /** Deals SkyBlock damage. Returns true if the mob died. */
    fun damage(entity: LivingEntity, amount: Double, attacker: ServerPlayer?, dungeon: Dungeon): Boolean {
        val p = pools[entity.uuid] ?: return false
        if (!entity.isAlive) return false
        p.current -= amount
        dungeon.level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, entity.x, entity.y + entity.bbHeight / 2, entity.z, 6, 0.3, 0.3, 0.3, 0.1)
        if (p.current <= 0) {
            pools.remove(entity.uuid)?.tag?.discard()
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
        val amount = when {
            direct is AbstractArrow && direct.entityTags().contains(TERMINATOR_ARROW_TAG) -> DAMAGE.TERMINATOR_ARROW
            direct is AbstractArrow -> DAMAGE.OTHER_MELEE
            attacker != null && DungeonItem.of(attacker.mainHandItem) == DungeonItem.HYPERION -> DAMAGE.HYPERION_MELEE
            attacker != null -> DAMAGE.OTHER_MELEE
            else -> 0.0 // fire, fall, other mobs etc. do nothing
        }
        if (amount > 0) {
            if (direct is AbstractArrow && attacker != null) dungeonsim.items.DungeonItems.onTerminatorHit(attacker)
            damage(entity, amount, attacker, dungeon)
            direct?.let { if (it is AbstractArrow) it.discard() }
        }
        return false
    }

    fun reset() {
        pools.values.forEach { it.tag?.discard() }
        pools.clear(); killing.clear()
    }

    const val TERMINATOR_ARROW_TAG = "ds_term_arrow"
}
