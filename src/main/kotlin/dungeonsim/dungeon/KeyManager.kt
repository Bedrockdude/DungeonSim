package dungeonsim.dungeon

import dungeonsim.SimOptions
import dungeonsim.layout.DoorType
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * Wither and blood keys. Each locked door gets a key that drops in the room on the entrance side of it
 * once that room is cleared, like a key mob dying on Hypixel.
 */
class KeyManager(private val dungeon: Dungeon) {
    private val pending = HashMap<Room, MutableList<DoorType>>()
    private val dropped = mutableListOf<DroppedKey>()

    private class DroppedKey(val type: DoorType, val item: Display.ItemDisplay, val label: Display.TextDisplay) {
        var age = 0
    }

    /**
     * Each wither/blood door gets a key carried by a mob room you can reach from the Entrance without going
     * through that door (or the blood door). The key drops where the room's last mob died.
     */
    fun planKeys() {
        for (door in dungeon.doors) {
            if (door.type != DoorType.WITHER && door.type != DoorType.BLOOD) continue
            val reachable = reachableWithout(door)
            val mobRooms = reachable.filter {
                it.behaviour is dungeonsim.dungeon.rooms.MobRoom || it.behaviour is dungeonsim.dungeon.rooms.MinibossRoom
            }.filter { it !in pending.keys }
            val holder = mobRooms.randomOrNull(dungeon.random)
                ?: reachable.filter { it.behaviour is dungeonsim.dungeon.rooms.MobRoom }.randomOrNull(dungeon.random)
                ?: dungeon.entrance
            pending.getOrPut(holder) { mutableListOf() } += door.type
        }
    }

    private fun reachableWithout(blocked: Door): Set<Room> {
        val seen = LinkedHashSet<Room>()
        val queue = ArrayDeque<Room>()
        seen += dungeon.entrance
        queue += dungeon.entrance
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            for (n in r.neighbours) {
                if (n.door === blocked || n.door.type == DoorType.BLOOD) continue
                if (seen.add(n.room)) queue += n.room
            }
        }
        return seen
    }

    fun onRoomCompleted(room: Room) {
        val types = pending.remove(room) ?: return
        if (SimOptions.doorTest) return
        val level = dungeon.level
        val center = room.centerOf(room.cells.first())
        val base = room.lastMobDeath ?: room.findFloor(level, center.x, center.z) ?: center
        types.forEachIndexed { i, type -> spawnKey(type, base.offset(i, 0, 0)) }
    }

    private fun spawnKey(type: DoorType, pos: BlockPos) {
        val level = dungeon.level
        val item = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED) ?: return
        val label = EntityType.TEXT_DISPLAY.create(level, EntitySpawnReason.TRIGGERED) ?: return
        val stack = ItemStack(if (type == DoorType.BLOOD) Items.REDSTONE_BLOCK else Items.WITHER_SKELETON_SKULL)
        item.setItemStack(stack)
        item.snapTo(pos.x + 0.5, pos.y + 0.6, pos.z + 0.5, 0f, 0f)
        item.setBillboardConstraints(Display.BillboardConstraints.VERTICAL)
        item.addTag(Dungeon.ENTITY_TAG)
        label.text = Component.literal(if (type == DoorType.BLOOD) "§c§lBlood Key" else "§8§lWither Key")
        label.snapTo(pos.x + 0.5, pos.y + 1.4, pos.z + 0.5, 0f, 0f)
        label.setBillboardConstraints(Display.BillboardConstraints.CENTER)
        label.addTag(Dungeon.ENTITY_TAG)
        level.addFreshEntity(item)
        level.addFreshEntity(label)
        dropped += DroppedKey(type, item, label)
        dungeon.broadcast(if (type == DoorType.BLOOD) "§cA §c§lBlood Key§c has dropped!" else "§8A §8§lWither Key§8 has dropped!")
    }

    fun tick() {
        val it = dropped.iterator()
        while (it.hasNext()) {
            val key = it.next()
            key.age++
            val picker = dungeon.players().firstOrNull { p ->
                p.distanceToSqr(key.item.x, key.item.y, key.item.z) < 2.5 * 2.5
            }
            if (picker != null && key.age > 10) {
                if (key.type == DoorType.BLOOD) dungeon.bloodKeys++ else dungeon.witherKeys++
                val name = if (key.type == DoorType.BLOOD) "§c§lBlood Key" else "§8§lWither Key"
                dungeon.broadcast(Component.literal("§a${picker.name.string} §ehas obtained $name§e!"))
                dungeon.level.playSound(null, picker.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 1.5f)
                key.item.discard()
                key.label.discard()
                it.remove()
            }
        }
    }
}
