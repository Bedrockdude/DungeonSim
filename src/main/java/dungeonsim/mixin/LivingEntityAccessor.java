package dungeonsim.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets boss mobs show SkyBlock-sized health (1B) in their synced health value, like Hypixel's dragons do. */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("DATA_HEALTH_ID")
    static EntityDataAccessor<Float> dungeonsim$healthId() {
        throw new AssertionError();
    }
}
