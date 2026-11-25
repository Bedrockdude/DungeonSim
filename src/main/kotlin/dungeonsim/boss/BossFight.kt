package dungeonsim.boss

import dungeonsim.dungeon.Dungeon
import dungeonsim.dungeon.LegacyText
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity

/**
 * One part of the boss fight (P1..P5). A phase owns everything it spawns and must leave the arena as it found it
 * in [stop], so any phase can be started on its own, over and over, for practice.
 */
interface BossPhase {
    val id: String

    /** Sets the phase up and brings [players] in. [variant] is a phase-specific shortcut (see /dungeonsim boss). */
    fun start(players: List<ServerPlayer>, variant: String?)
    fun tick()

    /** Removes everything the phase made and undoes its changes to the arena. */
    fun stop()

    /** A player died and respawned while this phase runs. */
    fun onRespawn(player: ServerPlayer) {}

    /** Right or left click on a block. True if the phase used the click. */
    fun interactBlock(player: ServerPlayer, pos: BlockPos): Boolean = false

    /** Right click on an entity. True if the phase used the click. */
    fun interactEntity(player: ServerPlayer, entity: Entity): Boolean = false
}

/**
 * Runs the boss fight one phase at a time.
 *
 * To add a phase, write a [BossPhase] and put it in [PHASES] in fight order: the Blood Room portal starts the first
 * phase in the list, and a phase that ends with [advance] hands over to the one after it. Until the earlier phases
 * exist the list is just P5, which is also what `/dungeonsim boss p5` and the menu's "Boss: P5" button start.
 */
object BossFight {
    /** Tag on every entity a phase spawns (on top of [Dungeon.ENTITY_TAG]). */
    const val TAG = "dungeonsim_boss"

    val PHASES: List<Pair<String, (Dungeon) -> BossPhase>> = listOf(
        "p5" to ::P5,
    )

    /** Shortcuts a phase understands, for command suggestions. */
    val VARIANTS = mapOf("p5" to listOf("dragons"))

    var current: BossPhase? = null
        private set
    private var owner: Dungeon? = null

    val active get() = current != null

    /** Starts the whole fight from its first phase (the Blood Room portal). */
    fun enter(dungeon: Dungeon, players: List<ServerPlayer>) = start(dungeon, PHASES.first().first, players, null)

    /** Starts [phaseId], ending whatever phase was running. False if there is no such phase or no arena. */
    fun start(dungeon: Dungeon, phaseId: String, players: List<ServerPlayer>, variant: String?): Boolean {
        val make = PHASES.firstOrNull { it.first == phaseId.lowercase() }?.second ?: return false
        if (!BossWorld.installed) {
            players.forEach { it.sendSystemMessage(LegacyText.of("§cThis world has no boss arena (it was made before the boss fight existed). Start a new dungeon.")) }
            return false
        }
        stop()
        for (cx in BossWorld.CHUNKS_X) for (cz in BossWorld.CHUNKS_Z) dungeon.level.setChunkForced(cx, cz, true)
        // Leftovers of a fight that didn't get to clean up (the world was closed mid-fight).
        for (e in dungeon.level.allEntities.toList()) if (e.entityTags().contains(TAG)) e.discard()
        val phase = make(dungeon)
        current = phase
        owner = dungeon
        phase.start(players, variant)
        return true
    }

    /** Called by a phase when it has been beaten: on to the next one, or the end of the fight. */
    fun advance(phase: BossPhase, players: List<ServerPlayer>) {
        if (current !== phase) return
        val dungeon = owner ?: return
        val next = PHASES.getOrNull(PHASES.indexOfFirst { it.first == phase.id } + 1)
        if (next != null) start(dungeon, next.first, players, null)
        // After the last phase the arena is left as it is (dead dragons stay dead) until the next start.
    }

    fun tick(dungeon: Dungeon) {
        if (owner === dungeon) current?.tick()
    }

    fun stop() {
        current?.stop()
        current = null
        owner = null
    }

    fun onRespawn(player: ServerPlayer) = current?.onRespawn(player)
    fun interactBlock(player: ServerPlayer, pos: BlockPos) = current?.interactBlock(player, pos) == true
    fun interactEntity(player: ServerPlayer, entity: Entity) = current?.interactEntity(player, entity) == true
}
