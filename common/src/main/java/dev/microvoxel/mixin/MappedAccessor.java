package dev.microvoxel.mixin;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Direct access to {@code DensityFunctions.Mapped} for cell-native density compilation. */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$Mapped")
public interface MappedAccessor {
	@Accessor("input")
	DensityFunction microvoxel$input();

	@Invoker("transform")
	double microvoxel$transform(double value);
}
