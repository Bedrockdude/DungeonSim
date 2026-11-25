package dungeonsim.stats

import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.LegacyText
import dungeonsim.dungeon.MobHealth
import dungeonsim.items.DungeonItem
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import java.util.UUID
import kotlin.random.Random

/** One SkyBlock hit: the number and whether it crit (crits are shown differently). */
class Hit(val amount: Double, val crit: Boolean)

/**
 * SkyBlock stats for players in the dungeon: health and mana pools, defense, speed and the damage formulas.
 * Vanilla health only mirrors the SkyBlock health bar (40 vanilla HP = full), like Hypixel's heart display.
 */
object PlayerStats {
    private class State(var profile: StatProfile, var health: Double, var mana: Double) {
        var flash: String? = null
        var flashUntil = 0L
        var dying = false
    }

    private val states = HashMap<UUID, State>()

    private const val VANILLA_MAX = 40.0

    /** Hypixel's speed cap. */
    private const val SPEED_CAP = 500.0

    private fun state(p: ServerPlayer) = states.getOrPut(p.uuid) {
        val profile = StatProfile.load()
        State(profile, 0.0, 0.0).also { s -> s.health = max(p, s, Stat.HEALTH); s.mana = maxMana(p, s) }
    }

    private fun max(p: ServerPlayer, s: State, stat: Stat) = stats(p, s)[stat] ?: 0.0
    private fun maxMana(p: ServerPlayer, s: State) = 100.0 + max(p, s, Stat.INTELLIGENCE)

    private fun stats(p: ServerPlayer, s: State): StatMap {
        // Held weapon plus worn armour, on top of the profile.
        val items = (listOfNotNull(DungeonItem.of(p.mainHandItem)) + dungeonsim.items.DungeonItems.worn(p)).map { ItemStats.of(it) }
        val keys = s.profile.base.keys + items.flatMap { it.keys }
        return keys.associateWith { k -> (s.profile.base[k] ?: 0.0) + items.sumOf { it[k] ?: 0.0 } }
    }

    /** Current stats including the held weapon. */
    fun stats(p: ServerPlayer): StatMap = stats(p, state(p))

    fun profile(p: ServerPlayer) = state(p).profile

    /** Fresh pools and a re-read profile, on joining or respawning. */
    fun reset(p: ServerPlayer) {
        states.remove(p.uuid)
        val s = state(p)
        p.getAttribute(Attributes.MAX_HEALTH)?.baseValue = VANILLA_MAX
        // Hypixel runs 1.8 combat: no attack cooldown.
        p.getAttribute(Attributes.ATTACK_SPEED)?.baseValue = 1024.0
        applySpeed(p, s)
        p.health = p.maxHealth
    }

    fun clear() = states.clear()

    private fun applySpeed(p: ServerPlayer, s: State) {
        // Vanilla's 0.1 walk speed is SkyBlock's 100 Speed.
        val speed = max(p, s, Stat.SPEED).coerceIn(1.0, SPEED_CAP)
        p.getAttribute(Attributes.MOVEMENT_SPEED)?.let { if (it.baseValue != speed / 1000) it.baseValue = speed / 1000 }
    }

    fun tick(dungeon: Dungeon) {
        for (p in dungeon.players()) {
            val s = state(p)
            val maxHp = max(p, s, Stat.HEALTH)
            val maxMana = maxMana(p, s)
            if (dungeon.ticks % 20 == 0) {
                // Dungeon mana regen is 2% of max mana a second; health regen follows Hypixel's natural regen.
                s.mana = minOf(maxMana, s.mana + maxMana * 0.02)
                if (dungeon.ticks % 40 == 0) s.health = minOf(maxHp, s.health + (1.5 + maxHp * 0.01) * (1 + max(p, s, Stat.HEALTH_REGEN) / 100))
            }
            if (dungeonsim.SimOptions.infiniteHealth) s.health = maxHp
            if (dungeonsim.SimOptions.infiniteMana || dungeonsim.DungeonSim.dungeon?.layout?.studio != null) s.mana = maxMana
            s.health = minOf(s.health, maxHp)
            s.mana = minOf(s.mana, maxMana)
            applySpeed(p, s)
            if (!s.dying && p.isAlive) {
                val vanilla = (s.health / maxHp * VANILLA_MAX).coerceIn(1.0, VANILLA_MAX).toFloat()
                if (p.health != vanilla) p.health = vanilla
            }
            p.foodData.foodLevel = 20
            if (dungeon.ticks % 5 == 0) actionBar(p, s, dungeon)
        }
    }

    /** Hypixel's action bar: health, then defense (or the last ability used), then mana. */
    private fun actionBar(p: ServerPlayer, s: State, dungeon: Dungeon) {
        val st = stats(p, s)
        val hp = "§c${"%,.0f".format(s.health)}/${"%,.0f".format(st[Stat.HEALTH] ?: 0.0)}❤"
        val middle = s.flash?.takeIf { dungeon.level.gameTime < s.flashUntil } ?: "§a${"%,.0f".format(st[Stat.DEFENSE] ?: 0.0)}§a❈ Defense"
        val mana = "§b${"%,.0f".format(s.mana)}/${"%,.0f".format(maxMana(p, s))}✎ Mana"
        p.sendOverlayMessage(LegacyText.of("$hp     $middle     $mana"))
    }

    /** Shows [text] in the middle of the action bar for a moment (ability names, Terminator hit count...). */
    fun flash(p: ServerPlayer, text: String, ticks: Int = 40) {
        val s = state(p)
        s.flash = text
        s.flashUntil = p.level().gameTime + ticks
    }

    /**
     * Spends mana for an ability. Returns false (and tells the player, like Hypixel) if there isn't enough.
     * [cost] is the item's base cost; the profile's reduction (Ultimate Wise etc.) is applied here.
     */
    fun useMana(p: ServerPlayer, cost: Double, ability: String): Boolean {
        val s = state(p)
        if (!s.profile.manaCosts || dungeonsim.SimOptions.infiniteMana || dungeonsim.DungeonSim.dungeon?.layout?.studio != null) { flash(p, "§6$ability"); return true }
        val real = Math.round(cost * (1 - s.profile.manaCostReduction / 100)).toDouble()
        if (s.mana < real) {
            flash(p, "§c§lNOT ENOUGH MANA")
            return false
        }
        s.mana -= real
        flash(p, "§b-${"%,.0f".format(real)} Mana (§6$ability§b)")
        return true
    }

    // ------------------------------------------------------------------------------------------------ outgoing damage

    private fun rollCrit(st: StatMap) = Random.nextDouble(100.0) < (st[Stat.CRIT_CHANCE] ?: 0.0)

    /**
     * Melee and arrow damage, Hypixel's formula:
     * (5 + Damage) × (1 + Strength/100) × (1 + additive%/100) × multipliers × (1 + Crit Damage/100 on a crit).
     */
    fun weaponHit(p: ServerPlayer, forceCrit: Boolean = false): Hit {
        val s = state(p)
        val st = stats(p, s)
        val crit = forceCrit || rollCrit(st)
        var dmg = (5 + (st[Stat.DAMAGE] ?: 0.0)) * (1 + (st[Stat.STRENGTH] ?: 0.0) / 100)
        dmg *= (1 + s.profile.additiveMultiplier / 100) * s.profile.weaponMultiplier
        if (crit) dmg *= 1 + (st[Stat.CRIT_DAMAGE] ?: 0.0) / 100
        return Hit(dmg, crit)
    }

    /**
     * Ability damage: base × (1 + Intelligence/100 × scaling) × (1 + Ability Damage/100) × multipliers.
     * Abilities don't crit.
     */
    fun abilityHit(p: ServerPlayer, base: Double, scaling: Double): Hit {
        val s = state(p)
        val st = stats(p, s)
        val dmg = base * (1 + (st[Stat.INTELLIGENCE] ?: 0.0) / 100 * scaling) * (1 + (st[Stat.ABILITY_DAMAGE] ?: 0.0) / 100) * s.profile.abilityMultiplier
        return Hit(dmg, false)
    }

    /** Ferocity: every 100 is a guaranteed extra hit, the rest is the chance of one more. */
    fun ferocityHits(p: ServerPlayer): Int {
        val f = stats(p)[Stat.FEROCITY] ?: 0.0
        return (f / 100).toInt() + if (Random.nextDouble(100.0) < f % 100) 1 else 0
    }

    // ------------------------------------------------------------------------------------------------ incoming damage

    /**
     * ALLOW_DAMAGE for players: vanilla damage becomes SkyBlock damage, reduced by Defense, and comes off the
     * SkyBlock health pool. The vanilla hit is cancelled; knockback and the hurt flash are applied by hand.
     */
    fun allowDamage(p: ServerPlayer, source: DamageSource, amount: Float, dungeon: Dungeon): Boolean {
        val s = state(p)
        if (s.dying) return true
        if (source.`is`(DamageTypes.FELL_OUT_OF_WORLD) || source.`is`(DamageTypes.GENERIC_KILL)) return true
        if (p.invulnerableTime > 10 && !source.`is`(DamageTypeTags.BYPASSES_COOLDOWN)) return false
        if (dungeonsim.items.DungeonItems.invincible(p, dungeon)) return false
        val st = stats(p, s)
        val maxHp = st[Stat.HEALTH] ?: 1.0
        val attacker = source.entity as? LivingEntity
        val fromMob = attacker != null && dungeon.tagged(attacker) && MobHealth.isTracked(attacker)
        val dmg = if (fromMob) {
            // Mobs hit with their vanilla attack scaled up, reduced by Defense: damage × 100 / (Defense + 100).
            amount * s.profile.mobDamageScale * 100 / ((st[Stat.DEFENSE] ?: 0.0) + 100)
        } else {
            // Environmental damage (fire, lava, cactus...) is true damage, a share of max health.
            amount / 20.0 * maxHp * 100 / ((st[Stat.TRUE_DEFENSE] ?: 0.0) + 100)
        }
        if (dmg <= 0) return false
        if (!dungeonsim.SimOptions.infiniteHealth) s.health -= dmg
        p.invulnerableTime = 20
        dungeon.level.broadcastDamageEvent(p, source)
        val from = source.sourcePosition ?: attacker?.position()
        if (from != null) {
            p.knockback(0.4, from.x - p.x, from.z - p.z)
            p.hurtMarked = true
        }
        if (s.health <= 0 && dungeonsim.items.DungeonItems.secondWind(p, dungeon)) s.health = 1.0
        if (s.health <= 0) {
            s.health = 0.0
            s.dying = true
            p.health = 0.1f
            p.kill(dungeon.level)
        }
        return false
    }
}
