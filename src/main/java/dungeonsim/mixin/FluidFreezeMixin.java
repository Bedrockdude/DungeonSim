package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dungeon water and lava never flow (like Hypixel), even when a Dungeonbreaker opens a gap next to them. */
@Mixin(FlowingFluid.class)
public class FluidFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$freeze(ServerLevel level, BlockPos pos, BlockState state, FluidState fluid, CallbackInfo ci) {
        if (DungeonSim.INSTANCE.getDungeon() != null) ci.cancel();
    }
}
