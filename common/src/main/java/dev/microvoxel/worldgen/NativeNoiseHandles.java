package dev.microvoxel.worldgen;

import dev.microvoxel.mixin.ImprovedNoiseAccessor;
import dev.microvoxel.mixin.PerlinNoiseAccessor;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.lang.ref.Cleaner;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/**
 * Lifecycle manager for bit-exact C++ AVX2 native handles backing {@link BlendedNoise} and {@link NormalNoise}.
 * Automatically frees native memory via {@link Cleaner} when noise instances are garbage collected.
 */
public final class NativeNoiseHandles {
	private static final Cleaner CLEANER = Cleaner.create();
	/** Minimum combined octave count for NormalNoise to amortize JNI call overhead over branchless AVX2 evaluation. */
	private static final int MIN_NORMAL_OCTAVES = 4;

	private NativeNoiseHandles() {
	}

	public static long createBlended(
			BlendedNoise owner,
			PerlinNoise mainNoise, PerlinNoise minLimitNoise, PerlinNoise maxLimitNoise,
			double xzMultiplier, double yMultiplier, double xzFactor, double yFactor, double smearScaleMultiplier) {
		if (!NativeWorldgen.available()) {
			return 0L;
		}
		PackedBlendedGroup main = packBlendedGroup(mainNoise, 8);
		PackedBlendedGroup min = packBlendedGroup(minLimitNoise, 16);
		PackedBlendedGroup max = packBlendedGroup(maxLimitNoise, 16);
		if (main == null || min == null || max == null) {
			return 0L;
		}
		long handle = NativeWorldgen.createBlendedNoise(
				main.perms, main.origins, main.freqs, main.count,
				min.perms, min.origins, min.freqs, min.count,
				max.perms, max.origins, max.freqs, max.count,
				xzMultiplier, yMultiplier, xzFactor, yFactor, smearScaleMultiplier);
		if (handle != 0L) {
			final long h = handle;
			CLEANER.register(owner, () -> NativeWorldgen.freeBlendedNoise(h));
		}
		return handle;
	}

	public static long createNormal(NormalNoise owner, PerlinNoise first, PerlinNoise second, double valueFactor) {
		if (!NativeWorldgen.available() || !((Object) first instanceof PerlinNoiseAccessor) || !((Object) second instanceof PerlinNoiseAccessor)) {
			return 0L;
		}
		PackedNormalGroup g1 = packNormalGroup(first);
		PackedNormalGroup g2 = packNormalGroup(second);
		if (g1 == null || g2 == null || g1.count + g2.count < MIN_NORMAL_OCTAVES) {
			return 0L;
		}
		long handle = NativeWorldgen.createNormalNoise(
				g1.perms, g1.origins, g1.freqs, g1.amps, g1.vals, g1.count,
				g2.perms, g2.origins, g2.freqs, g2.amps, g2.vals, g2.count,
				valueFactor);
		if (handle != 0L) {
			final long h = handle;
			CLEANER.register(owner, () -> NativeWorldgen.freeNormalNoise(h));
		}
		return handle;
	}

	private record PackedBlendedGroup(byte[] perms, double[] origins, double[] freqs, int count) { }

	private static PackedBlendedGroup packBlendedGroup(PerlinNoise noise, int maxOctaves) {
		int count = 0;
		for (int i = 0; i < maxOctaves; i++) {
			if (noise.getOctaveNoise(i) != null) count++;
		}
		byte[] perms = new byte[count * 256];
		double[] origins = new double[count * 3];
		double[] freqs = new double[count];
		double scale = 1.0;
		int idx = 0;
		for (int i = 0; i < maxOctaves; i++) {
			ImprovedNoise oct = noise.getOctaveNoise(i);
			if (oct != null) {
				if (!((Object) oct instanceof ImprovedNoiseAccessor acc)) return null;
				byte[] p = acc.microvoxel$permBytes();
				System.arraycopy(p, 0, perms, idx * 256, 256);
				origins[idx * 3] = oct.xo;
				origins[idx * 3 + 1] = oct.yo;
				origins[idx * 3 + 2] = oct.zo;
				freqs[idx] = scale;
				idx++;
			}
			scale /= 2.0;
		}
		return new PackedBlendedGroup(perms, origins, freqs, count);
	}

	private record PackedNormalGroup(byte[] perms, double[] origins, double[] freqs, double[] amps, double[] vals, int count) { }

	private static PackedNormalGroup packNormalGroup(PerlinNoise noise) {
		PerlinNoiseAccessor acc = (PerlinNoiseAccessor) (Object) noise;
		ImprovedNoise[] levels = acc.microvoxel$noiseLevels();
		DoubleList amplitudes = acc.microvoxel$amplitudes();
		int count = 0;
		for (ImprovedNoise oct : levels) {
			if (oct != null) count++;
		}
		byte[] perms = new byte[count * 256];
		double[] origins = new double[count * 3];
		double[] freqs = new double[count];
		double[] amps = new double[count];
		double[] vals = new double[count];
		double inputFactor = acc.microvoxel$lowestFreqInputFactor();
		double valueFactor = acc.microvoxel$lowestFreqValueFactor();
		int idx = 0;
		for (int i = 0; i < levels.length; i++) {
			ImprovedNoise oct = levels[i];
			if (oct != null) {
				if (!((Object) oct instanceof ImprovedNoiseAccessor iacc)) return null;
				byte[] p = iacc.microvoxel$permBytes();
				System.arraycopy(p, 0, perms, idx * 256, 256);
				origins[idx * 3] = oct.xo;
				origins[idx * 3 + 1] = oct.yo;
				origins[idx * 3 + 2] = oct.zo;
				freqs[idx] = inputFactor;
				amps[idx] = amplitudes.getDouble(i);
				vals[idx] = valueFactor;
				idx++;
			}
			inputFactor *= 2.0;
			valueFactor /= 2.0;
		}
		return new PackedNormalGroup(perms, origins, freqs, amps, vals, count);
	}
}
