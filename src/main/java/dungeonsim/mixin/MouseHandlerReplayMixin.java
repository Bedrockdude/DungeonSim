package dungeonsim.mixin;

import dungeonsim.replay.RoutePlayer;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs once per frame right after mouse look, before the frame is drawn: route replay smooths the camera here. */
@Mixin(MouseHandler.class)
public class MouseHandlerReplayMixin {
	@Inject(method = "handleAccumulatedMovement", at = @At("TAIL"))
	private void dungeonsim$replayFrame(CallbackInfo ci) {
		RoutePlayer.frame();
	}
}
