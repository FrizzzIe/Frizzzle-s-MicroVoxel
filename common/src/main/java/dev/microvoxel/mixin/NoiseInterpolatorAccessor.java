package dev.microvoxel.mixin;

import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Direct access to package-private {@link NoiseChunk.NoiseInterpolator} methods and corner slices without lambdas. */
@Mixin(NoiseChunk.NoiseInterpolator.class)
public interface NoiseInterpolatorAccessor {
	@Accessor("slice0")
	double[][] microvoxel$slice0();

	@Accessor("slice1")
	double[][] microvoxel$slice1();

	@Invoker("updateForX")
	void microvoxel$updateForX(double qx);

	@Invoker("updateForY")
	void microvoxel$updateForY(double qy);

	@Invoker("updateForZ")
	void microvoxel$updateForZ(double qz);

	@Invoker("swapSlices")
	void microvoxel$swapSlices();
}
