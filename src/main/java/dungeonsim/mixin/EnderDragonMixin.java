package dungeonsim.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A boss-fight dragon that is playing its death animation can't be hit: vanilla would otherwise bring it back to
 * 1 health and send it flying off to the End's exit portal.
 */
@Mixin(EnderDragon.class)
public class EnderDragonMixin {
    @Inject(method = "hurt(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/boss/enderdragon/EnderDragonPart;Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$noHitWhileDying(ServerLevel level, EnderDragonPart part, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        EnderDragon self = (EnderDragon) (Object) this;
        if (self.isDeadOrDying() && self.entityTags().contains("dungeonsim_boss")) cir.setReturnValue(false);
    }
}
