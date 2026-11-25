package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dungeon ice (Ice Fill, Ice Path) never melts, even next to the rooms' sea lanterns and glowstone. */
@Mixin(IceBlock.class)
public class IceMeltMixin {
    @Inject(method = "melt", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$noMelt(BlockState state, Level level, BlockPos pos, CallbackInfo ci) {
        if (DungeonSim.INSTANCE.getDungeon() != null) ci.cancel();
    }
}
