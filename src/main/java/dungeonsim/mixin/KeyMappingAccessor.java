package dungeonsim.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the route replayer queue key presses exactly like a real press would (clickCount++). */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
	@Accessor("clickCount")
	int dungeonsim$getClickCount();

	@Accessor("clickCount")
	void dungeonsim$setClickCount(int count);
}
