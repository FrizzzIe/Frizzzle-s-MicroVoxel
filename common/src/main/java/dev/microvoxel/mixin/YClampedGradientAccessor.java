package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct field access to {@code DensityFunctions.YClampedGradient} for cell-native density compilation. */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$YClampedGradient")
public interface YClampedGradientAccessor {
	@Accessor("fromY")
	int microvoxel$fromY();

	@Accessor("toY")
	int microvoxel$toY();

	@Accessor("fromValue")
	double microvoxel$fromValue();

	@Accessor("toValue")
	double microvoxel$toValue();
}
