package dev.microvoxel.mixin;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct access to {@code DensityFunctions.Clamp} for cell-native density compilation. */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$Clamp")
public interface ClampAccessor {
	@Accessor("input")
	DensityFunction microvoxel$input();
}
