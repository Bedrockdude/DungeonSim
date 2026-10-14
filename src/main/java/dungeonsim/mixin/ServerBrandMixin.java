package dungeonsim.mixin;

import dungeonsim.DungeonSim;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * SkyBlock mods (NoammAddons, Odin...) only switch their dungeon features on when the server brand says Hypixel.
 * Only applies while a Dungeon Sim dungeon is loaded, so normal worlds keep the vanilla brand.
 */
@Mixin(MinecraftServer.class)
public abstract class ServerBrandMixin {
    @Inject(method = "getServerModName", at = @At("HEAD"), cancellable = true)
    private void dungeonsim$hypixelBrand(CallbackInfoReturnable<String> cir) {
        if (DungeonSim.INSTANCE.getDungeon() != null) cir.setReturnValue("Hypixel BungeeCord (Dungeon Sim)");
    }
}
