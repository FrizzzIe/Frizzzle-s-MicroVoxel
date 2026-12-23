package dev.microvoxel.mixin;

import dev.microvoxel.worldgen.NativeNoiseHandles;
import dev.microvoxel.worldgen.NativeWorldgen;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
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
 * Evaluates {@link BlendedNoise#compute} via the bit-exact C++ AVX2 4-wide octave kernel when native worldgen is
 * available, without {@code CallbackInfoReturnable<Double>} boxing.
 */
@Mixin(BlendedNoise.class)
public abstract class BlendedNoiseMixin implements DensityFunction.SimpleFunction {
	@Shadow @Final private PerlinNoise minLimitNoise;
	@Shadow @Final private PerlinNoise maxLimitNoise;
	@Shadow @Final private PerlinNoise mainNoise;
	@Shadow @Final private double xzMultiplier;
	@Shadow @Final private double yMultiplier;
	@Shadow @Final private double xzFactor;
	@Shadow @Final private double yFactor;
	@Shadow @Final private double smearScaleMultiplier;

	@Unique private long microvoxel$nativeHandle;
	@Unique private static final ThreadLocal<int[]> MICROVOXEL$COLUMN_YS = ThreadLocal.withInitial(() -> new int[64]);

	@Inject(method = "<init>(Lnet/minecraft/world/level/levelgen/synth/PerlinNoise;Lnet/minecraft/world/level/levelgen/synth/PerlinNoise;Lnet/minecraft/world/level/levelgen/synth/PerlinNoise;DDDDD)V", at = @At("TAIL"))
	private void microvoxel$initNative(CallbackInfo ci) {
		this.microvoxel$nativeHandle = NativeNoiseHandles.createBlended(
				(BlendedNoise) (Object) this,
				this.mainNoise, this.minLimitNoise, this.maxLimitNoise,
				this.xzMultiplier, this.yMultiplier, this.xzFactor, this.yFactor, this.smearScaleMultiplier);
	}

	@Override
	public void fillArray(double[] values, DensityFunction.ContextProvider provider) {
		long handle = this.microvoxel$nativeHandle;
		int n = values.length;
		if (handle != 0L && n >= 4) {
			int[] ys = MICROVOXEL$COLUMN_YS.get();
			if (ys.length < n) {
				ys = new int[n];
				MICROVOXEL$COLUMN_YS.set(ys);
			}
			DensityFunction.FunctionContext first = provider.forIndex(0);
			int bx = first.blockX();
			int bz = first.blockZ();
			ys[0] = first.blockY();
			boolean sameXZ = true;
			for (int i = 1; i < n; i++) {
				DensityFunction.FunctionContext ctx = provider.forIndex(i);
				if (ctx.blockX() != bx || ctx.blockZ() != bz) {
					sameXZ = false;
					break;
				}
				ys[i] = ctx.blockY();
			}
			if (sameXZ) {
				NativeWorldgen.blendedNoiseEvalColumn(handle, bx, bz, ys, n, values);
				return;
			}
		}
		provider.fillAllDirectly(values, (DensityFunction) (Object) this);
	}

	/**
	 * @author Microvoxel
	 * @reason Dispatch BlendedNoise to bit-exact AVX2 native kernel without Double boxing
	 */
	@Overwrite
	public double compute(DensityFunction.FunctionContext context) {
		long handle = this.microvoxel$nativeHandle;
		if (handle != 0L) {
			return NativeWorldgen.blendedNoiseEval(handle, context.blockX(), context.blockY(), context.blockZ());
		}
		double d = (double) context.blockX() * this.xzMultiplier;
		double e = (double) context.blockY() * this.yMultiplier;
		double f = (double) context.blockZ() * this.xzMultiplier;
		double g = d / this.xzFactor;
		double h = e / this.yFactor;
		double j = f / this.xzFactor;
		double k = this.yMultiplier * this.smearScaleMultiplier;
		double l = k / this.yFactor;
		double min = 0.0;
		double max = 0.0;
		double main = 0.0;
		double scale = 1.0;
		for (int i = 0; i < 8; i++) {
			ImprovedNoise oct = this.mainNoise.getOctaveNoise(i);
			if (oct != null) {
				main += oct.noise(PerlinNoise.wrap(g * scale), PerlinNoise.wrap(h * scale), PerlinNoise.wrap(j * scale), l * scale, h * scale) / scale;
			}
			scale /= 2.0;
		}
		double q = (main / 10.0 + 1.0) / 2.0;
		boolean skipMin = q >= 1.0;
		boolean skipMax = q <= 0.0;
		scale = 1.0;
		for (int i = 0; i < 16; i++) {
			double wx = PerlinNoise.wrap(d * scale);
			double wy = PerlinNoise.wrap(e * scale);
			double wz = PerlinNoise.wrap(f * scale);
			double ys = k * scale;
			if (!skipMin) {
				ImprovedNoise oct = this.minLimitNoise.getOctaveNoise(i);
				if (oct != null) {
					min += oct.noise(wx, wy, wz, ys, e * scale) / scale;
				}
			}
			if (!skipMax) {
				ImprovedNoise oct = this.maxLimitNoise.getOctaveNoise(i);
				if (oct != null) {
					max += oct.noise(wx, wy, wz, ys, e * scale) / scale;
				}
			}
			scale /= 2.0;
		}
		return Mth.clampedLerp(min / 512.0, max / 512.0, q) / 128.0;
	}
}
