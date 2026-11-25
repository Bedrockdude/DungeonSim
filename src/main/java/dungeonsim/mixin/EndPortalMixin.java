package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The boss arena uses end portal blocks as decoration (the relic pedestals). They never send anyone to the End. */
@Mixin(EndPortalBlock.class)
public class EndPortalMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$noPortal(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier applier, boolean intersects, CallbackInfo ci) {
        if (DungeonSim.INSTANCE.getDungeon() != null) ci.cancel();
    }
}
