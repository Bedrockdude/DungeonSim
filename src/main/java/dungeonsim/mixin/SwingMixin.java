package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Left clicks in the air only reach the server as an arm swing; used for the Terminator's Salvation. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class SwingMixin {
	@Shadow
	public ServerPlayer player;

	@Inject(method = "handleAnimate", at = @At("TAIL"))
	private void dungeonsim$onSwing(ServerboundSwingPacket packet, CallbackInfo ci) {
		DungeonSim.INSTANCE.onSwing(this.player);
	}
}
