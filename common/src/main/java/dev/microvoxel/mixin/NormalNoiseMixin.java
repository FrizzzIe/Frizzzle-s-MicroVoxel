package dev.microvoxel.mixin;

import dev.microvoxel.worldgen.NativeNoiseHandles;
import dev.microvoxel.worldgen.NativeWorldgen;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Evaluates {@link NormalNoise#getValue} via the bit-exact C++ AVX2 4-wide octave kernel for multi-octave noises,
 * without {@code CallbackInfoReturnable<Double>} boxing.
 */
@Mixin(NormalNoise.class)
public class NormalNoiseMixin {
	@Shadow @Final private double valueFactor;
	@Shadow @Final private PerlinNoise first;
	@Shadow @Final private PerlinNoise second;

	@Unique private long microvoxel$nativeHandle;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$initNative(CallbackInfo ci) {
		this.microvoxel$nativeHandle = NativeNoiseHandles.createNormal(
				(NormalNoise) (Object) this, this.first, this.second, this.valueFactor);
	}

	/**
	 * @author Microvoxel
	 * @reason Dispatch multi-octave NormalNoise to bit-exact AVX2 native kernel without Double boxing
	 */
	@Overwrite
	public double getValue(double x, double y, double z) {
		long handle = this.microvoxel$nativeHandle;
		if (handle != 0L) {
			return NativeWorldgen.normalNoiseEval(handle, x, y, z);
		}
		double sx = x * 1.0181268882175227;
		double sy = y * 1.0181268882175227;
		double sz = z * 1.0181268882175227;
		return (this.first.getValue(x, y, z) + this.second.getValue(sx, sy, sz)) * this.valueFactor;
	}
}
