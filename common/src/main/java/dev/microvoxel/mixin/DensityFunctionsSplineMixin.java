package dev.microvoxel.mixin;

import net.minecraft.world.level.levelgen.DensityFunctions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Memoizes immutable {@link DensityFunctions.Spline#hashCode()} to speed up {@code NoiseChunk.wrap}. */
@Mixin(DensityFunctions.Spline.class)
public abstract class DensityFunctionsSplineMixin {
	@Unique
	private int microvoxel$hash;

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void microvoxel$getHash(CallbackInfoReturnable<Integer> cir) {
		int h = this.microvoxel$hash;
		if (h != 0) {
			cir.setReturnValue(h);
		}
	}

	@Inject(method = "hashCode", at = @At("RETURN"))
	private void microvoxel$putHash(CallbackInfoReturnable<Integer> cir) {
		int h = cir.getReturnValueI();
		if (h != 0) {
			this.microvoxel$hash = h;
		}
	}
}
