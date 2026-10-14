package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hypixel's dungeon fire burns forever. Vanilla fire on non-flammable blocks goes out after a few seconds, which
 * also changes the room "core" column that SkyBlock mods use to identify rooms (e.g. Red Blue).
 */
@Mixin(FireBlock.class)
public class FireFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$freeze(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (DungeonSim.INSTANCE.getDungeon() != null) ci.cancel();
    }
}
