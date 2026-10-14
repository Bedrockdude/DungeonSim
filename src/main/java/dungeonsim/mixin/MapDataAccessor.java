package dungeonsim.mixin;

import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

/** Lets the Magical Map place player markers itself, the way Hypixel sends them. */
@Mixin(MapItemSavedData.class)
public interface MapDataAccessor {
    @Accessor("decorations")
    Map<String, MapDecoration> dungeonsim$decorations();

    @Invoker("setDecorationsDirty")
    void dungeonsim$setDecorationsDirty();
}
