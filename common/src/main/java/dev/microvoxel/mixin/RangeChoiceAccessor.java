package dev.microvoxel.mixin;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct field access to {@code DensityFunctions.RangeChoice} for cell-native density compilation. */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$RangeChoice")
public interface RangeChoiceAccessor {
	@Accessor("input")
	DensityFunction microvoxel$input();

	@Accessor("minInclusive")
	double microvoxel$minInclusive();

	@Accessor("maxExclusive")
	double microvoxel$maxExclusive();

	@Accessor("whenInRange")
	DensityFunction microvoxel$whenInRange();

	@Accessor("whenOutOfRange")
	DensityFunction microvoxel$whenOutOfRange();
}
