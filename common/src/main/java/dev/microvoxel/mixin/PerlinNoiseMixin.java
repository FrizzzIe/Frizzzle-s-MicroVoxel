package dev.microvoxel.mixin;

import it.unimi.dsi.fastutil.doubles.DoubleList;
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
 * Compacts active non-null octaves and precomputes exact input/value factors in {@link PerlinNoise} without
 * {@code CallbackInfoReturnable<Double>} boxing.
 */
@Mixin(PerlinNoise.class)
public class PerlinNoiseMixin {
	@Shadow
	@Final
	private ImprovedNoise[] noiseLevels;
	@Shadow
	@Final
	private DoubleList amplitudes;
	@Shadow
	@Final
	private double lowestFreqValueFactor;
	@Shadow
	@Final
	private double lowestFreqInputFactor;

	@Unique
	private ImprovedNoise[] microvoxel$activeNoises;
	@Unique
	private double[] microvoxel$inputFactors;
	@Unique
	private double[] microvoxel$valueFactors;
	@Unique
	private double[] microvoxel$amps;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$buildActiveOctaves(CallbackInfo ci) {
		int count = 0;
		for (ImprovedNoise level : this.noiseLevels) {
			if (level != null) {
				count++;
			}
		}
		this.microvoxel$activeNoises = new ImprovedNoise[count];
		this.microvoxel$inputFactors = new double[count];
		this.microvoxel$valueFactors = new double[count];
		this.microvoxel$amps = new double[count];
		double inputFactor = this.lowestFreqInputFactor;
		double valueFactor = this.lowestFreqValueFactor;
		int idx = 0;
		for (int i = 0; i < this.noiseLevels.length; i++) {
			ImprovedNoise level = this.noiseLevels[i];
			if (level != null) {
				this.microvoxel$activeNoises[idx] = level;
				this.microvoxel$inputFactors[idx] = inputFactor;
				this.microvoxel$valueFactors[idx] = valueFactor;
				this.microvoxel$amps[idx] = this.amplitudes.getDouble(i);
				idx++;
			}
			inputFactor *= 2.0;
			valueFactor /= 2.0;
		}
	}

	/**
	 * @author Microvoxel
	 * @reason Iterate only non-null octaves with precomputed factors and without CallbackInfoReturnable boxing
	 */
	@SuppressWarnings("deprecation")
	@Overwrite
	public double getValue(double x, double y, double z, double yScale, double yMax, boolean useOrigin) {
		double total = 0.0;
		ImprovedNoise[] noises = this.microvoxel$activeNoises;
		double[] freqs = this.microvoxel$inputFactors;
		double[] vals = this.microvoxel$valueFactors;
		double[] amps = this.microvoxel$amps;
		for (int i = 0; i < noises.length; i++) {
			ImprovedNoise noise = noises[i];
			double freq = freqs[i];
			double sample = noise.noise(
					PerlinNoise.wrap(x * freq),
					useOrigin ? -noise.yo : PerlinNoise.wrap(y * freq),
					PerlinNoise.wrap(z * freq),
					yScale * freq,
					yMax * freq);
			total += (amps[i] * sample) * vals[i];
		}
		return total;
	}
}
