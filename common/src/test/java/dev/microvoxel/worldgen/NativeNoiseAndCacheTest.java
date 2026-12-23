package dev.microvoxel.worldgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.microvoxel.config.TerrainSettings;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.lang.reflect.Field;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class NativeNoiseAndCacheTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static byte[] permOf(ImprovedNoise oct) throws Exception {
		Field f = ImprovedNoise.class.getDeclaredField("p");
		f.setAccessible(true);
		return (byte[]) f.get(oct);
	}

	private static Object fieldOf(Object obj, String name) throws Exception {
		Field f = obj.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(obj);
	}

	@Test
	void nativeBlendedNoiseMatchesReferenceBitForBit() throws Exception {
		if (!NativeWorldgen.available()) {
			return;
		}
		var rng = new XoroshiroRandomSource(123456789L, 987654321L);
		PerlinNoise minN = PerlinNoise.createLegacyForBlendedNoise(rng, java.util.stream.IntStream.rangeClosed(-15, 0));
		PerlinNoise maxN = PerlinNoise.createLegacyForBlendedNoise(rng, java.util.stream.IntStream.rangeClosed(-15, 0));
		PerlinNoise mainN = PerlinNoise.createLegacyForBlendedNoise(rng, java.util.stream.IntStream.rangeClosed(-7, 0));
		double xzMult = 684.412 * 0.25;
		double yMult = 684.412 * 0.125;
		double xzFac = 80.0, yFac = 160.0, smear = 8.0;

		var main = packBlended(mainN, 8);
		var min = packBlended(minN, 16);
		var max = packBlended(maxN, 16);
		long handle = NativeWorldgen.createBlendedNoise(
				main.perms, main.origins, main.freqs, main.count,
				min.perms, min.origins, min.freqs, min.count,
				max.perms, max.origins, max.freqs, max.count,
				xzMult, yMult, xzFac, yFac, smear);
		assertTrue(handle != 0L);
		try {
			Random pts = new Random(0xBEEF1234L);
			int[][] edgeCoords = {
					{0, 0, 0}, {-1, -64, -1}, {4096, 64, -4096}, {-29999984, 319, 29999984},
					{255 * 16, 128, -257 * 16}, {123456, -32, -654321}
			};
			for (int[] c : edgeCoords) {
				double expected = javaBlended(minN, maxN, mainN, xzMult, yMult, xzFac, yFac, smear, c[0], c[1], c[2]);
				double actual = NativeWorldgen.blendedNoiseEval(handle, c[0], c[1], c[2]);
				assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual),
						"Bit mismatch at " + c[0] + "," + c[1] + "," + c[2] + ": expected=" + expected + " actual=" + actual);
			}
			for (int i = 0; i < 2000; i++) {
				int x = pts.nextInt(200_000) - 100_000;
				int y = pts.nextInt(384) - 64;
				int z = pts.nextInt(200_000) - 100_000;
				double expected = javaBlended(minN, maxN, mainN, xzMult, yMult, xzFac, yFac, smear, x, y, z);
				double actual = NativeWorldgen.blendedNoiseEval(handle, x, y, z);
				assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual),
						"Bit mismatch at " + x + "," + y + "," + z + ": expected=" + expected + " actual=" + actual);
			}
			// Verify batched column evaluation matches single-point bit-for-bit across 20 columns x 49 Y-levels
			int[] ys = new int[49];
			for (int i = 0; i < 49; i++) ys[i] = -64 + i * 8;
			double[] colOut = new double[49];
			for (int c = 0; c < 20; c++) {
				int x = pts.nextInt(200_000) - 100_000;
				int z = pts.nextInt(200_000) - 100_000;
				NativeWorldgen.blendedNoiseEvalColumn(handle, x, z, ys, 49, colOut);
				for (int i = 0; i < 49; i++) {
					double expected = javaBlended(minN, maxN, mainN, xzMult, yMult, xzFac, yFac, smear, x, ys[i], z);
					assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(colOut[i]),
							"Column bit mismatch at " + x + "," + ys[i] + "," + z);
				}
			}
			// Quick warmup + timing comparison
			double sink = 0;
			for (int w = 0; w < 2000; w++) {
				sink += javaBlended(minN, maxN, mainN, xzMult, yMult, xzFac, yFac, smear, 4096 + (w & 63), -64 + (w & 63) * 4, -4096);
				sink += NativeWorldgen.blendedNoiseEval(handle, 4096 + (w & 63), -64 + (w & 63) * 4, -4096);
			}
			for (int w = 0; w < 100; w++) NativeWorldgen.blendedNoiseEvalColumn(handle, 4096 + w * 4, -4096, ys, 49, colOut);
			long t0 = System.nanoTime();
			for (int c = 0; c < 200; c++) {
				int x = 4096 + c * 4, z = -4096 + c * 4;
				for (int i = 0; i < 49; i++) sink += javaBlended(minN, maxN, mainN, xzMult, yMult, xzFac, yFac, smear, x, ys[i], z);
			}
			long tJava = System.nanoTime() - t0;
			t0 = System.nanoTime();
			for (int c = 0; c < 200; c++) {
				int x = 4096 + c * 4, z = -4096 + c * 4;
				for (int i = 0; i < 49; i++) sink += NativeWorldgen.blendedNoiseEval(handle, x, ys[i], z);
			}
			long tNatSingle = System.nanoTime() - t0;
			t0 = System.nanoTime();
			for (int c = 0; c < 200; c++) {
				NativeWorldgen.blendedNoiseEvalColumn(handle, 4096 + c * 4, -4096 + c * 4, ys, 49, colOut);
				sink += colOut[0];
			}
			long tNatCol = System.nanoTime() - t0;
			System.out.printf("BENCH BlendedNoise (200x49=%d pts): java=%.1f ns/pt, natSingle=%.1f ns/pt (%.2fx), natCol=%.1f ns/pt (%.2fx) sink=%.1f%n",
					200 * 49, tJava / 9800.0, tNatSingle / 9800.0, (double) tJava / tNatSingle, tNatCol / 9800.0, (double) tJava / tNatCol, sink);
		} finally {
			NativeWorldgen.freeBlendedNoise(handle);
		}
	}

	@Test
	void nativeNormalNoiseMatchesReferenceBitForBit() throws Exception {
		if (!NativeWorldgen.available()) {
			return;
		}
		var rng = new XoroshiroRandomSource(424242L, 848484L);
		var amps = new DoubleArrayList(new double[] {1.0, 1.0, 2.0, 2.0, 2.0, 1.0, 1.0, 1.0, 1.0});
		PerlinNoise first = PerlinNoise.create(rng, -7, amps);
		PerlinNoise second = PerlinNoise.create(rng, -7, amps);
		double valueFactor = (1.0 / 6.0) / (0.1 * (1.0 + 1.0 / 9.0));

		var g1 = packNormal(first);
		var g2 = packNormal(second);
		long handle = NativeWorldgen.createNormalNoise(
				g1.perms, g1.origins, g1.freqs, g1.amps, g1.vals, g1.count,
				g2.perms, g2.origins, g2.freqs, g2.amps, g2.vals, g2.count,
				valueFactor);
		assertTrue(handle != 0L);
		try {
			Random pts = new Random(0xCAFEBABEL);
			for (int i = 0; i < 2000; i++) {
				double x = (pts.nextDouble() - 0.5) * 100_000.0;
				double y = (pts.nextDouble() - 0.5) * 512.0;
				double z = (pts.nextDouble() - 0.5) * 100_000.0;
				double expected = (first.getValue(x, y, z)
						+ second.getValue(x * 1.0181268882175227, y * 1.0181268882175227, z * 1.0181268882175227)) * valueFactor;
				double actual = NativeWorldgen.normalNoiseEval(handle, x, y, z);
				assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual),
						"NormalNoise bit mismatch at " + x + "," + y + "," + z + ": expected=" + expected + " actual=" + actual);
			}
			// Timing across octave counts (2+2=4, 3+3=6, 4+4=8, 9+9=18)
			int[] octCounts = {2, 3, 4, 6, 9};
			for (int oc : octCounts) {
				double[] aArr = new double[oc];
				java.util.Arrays.fill(aArr, 1.0);
				PerlinNoise f1 = PerlinNoise.create(rng, -oc, new DoubleArrayList(aArr));
				PerlinNoise f2 = PerlinNoise.create(rng, -oc, new DoubleArrayList(aArr));
				var p1 = packNormal(f1);
				var p2 = packNormal(f2);
				long h = NativeWorldgen.createNormalNoise(p1.perms, p1.origins, p1.freqs, p1.amps, p1.vals, p1.count,
						p2.perms, p2.origins, p2.freqs, p2.amps, p2.vals, p2.count, valueFactor);
				try {
					double sink = 0;
					for (int i = 0; i < 5000; i++) {
						sink += (f1.getValue(i * 0.13, i * 0.07, -i * 0.11) + f2.getValue(i * 0.13 * 1.0181268882175227, i * 0.07 * 1.0181268882175227, -i * 0.11 * 1.0181268882175227)) * valueFactor;
						sink += NativeWorldgen.normalNoiseEval(h, i * 0.13, i * 0.07, -i * 0.11);
					}
					long t0 = System.nanoTime();
					for (int i = 0; i < 40000; i++) {
						double x = i * 0.13, y = (i & 255) * 0.07, z = -i * 0.11;
						sink += (f1.getValue(x, y, z) + f2.getValue(x * 1.0181268882175227, y * 1.0181268882175227, z * 1.0181268882175227)) * valueFactor;
					}
					long tJ = System.nanoTime() - t0;
					t0 = System.nanoTime();
					for (int i = 0; i < 40000; i++) {
						sink += NativeWorldgen.normalNoiseEval(h, i * 0.13, (i & 255) * 0.07, -i * 0.11);
					}
					long tN = System.nanoTime() - t0;
					System.out.printf("BENCH NormalNoise (%d+%d=%d oct): java=%.1f ns/pt, native=%.1f ns/pt (%.2fx) sink=%.1f%n",
							oc, oc, oc * 2, tJ / 40000.0, tN / 40000.0, (double) tJ / tN, sink);
				} finally {
					NativeWorldgen.freeNormalNoise(h);
				}
			}
		} finally {
			NativeWorldgen.freeNormalNoise(handle);
		}
	}

	@Test
	void cornerSliceCacheHandlesSubBandsMergesAndNegativeCoords() {
		CornerSliceCache cache = new CornerSliceCache(-64, 384, 4, 8, true, 63, TerrainSettings.DEFAULT);
		assertTrue(cache.supportsBitmask());
		assertEquals(-8, cache.worldMinCellY());
		assertEquals(49, cache.worldSlots());

		Object n0 = new Object();
		Object n1 = new Object();
		int id0 = cache.internInterpolator(n0);
		int id1 = cache.internInterpolator(n1);
		assertEquals(id0, cache.internInterpolator(n0));
		assertEquals(0, id0);
		assertEquals(1, id1);

		double[] full = new double[49];
		for (int i = 0; i < 49; i++) full[i] = i * 0.25 - 5.0;
		cache.put(id0, -4096, 256, 0, 49, full);

		double[] subWater = new double[19];
		assertTrue(cache.get(id0, -4096, 256, 0, 19, subWater));
		for (int i = 0; i < 19; i++) assertEquals(full[i], subWater[i]);

		double[] subSqueeze = new double[9];
		assertTrue(cache.get(id0, -4096, 256, 12, 9, subSqueeze));
		for (int i = 0; i < 9; i++) assertEquals(full[12 + i], subSqueeze[i]);

		assertFalse(cache.get(id1, -4096, 256, 0, 19, subWater));

		double[] lowPart = {1.0, 2.0, 3.0};
		double[] highPart = {4.0, 5.0, 6.0};
		cache.put(id1, 100, -200, 0, 3, lowPart);
		double[] combined = new double[6];
		assertFalse(cache.get(id1, 100, -200, 0, 6, combined));
		cache.put(id1, 100, -200, 3, 3, highPart);
		assertTrue(cache.get(id1, 100, -200, 0, 6, combined));
		assertArrayEquals(new double[] {1.0, 2.0, 3.0, 4.0, 5.0, 6.0}, combined);
	}

	private record BG(byte[] perms, double[] origins, double[] freqs, int count) { }
	private record NG(byte[] perms, double[] origins, double[] freqs, double[] amps, double[] vals, int count) { }

	private static BG packBlended(PerlinNoise noise, int maxOctaves) throws Exception {
		int count = 0;
		for (int i = 0; i < maxOctaves; i++) if (noise.getOctaveNoise(i) != null) count++;
		byte[] perms = new byte[count * 256];
		double[] origins = new double[count * 3];
		double[] freqs = new double[count];
		double scale = 1.0;
		int idx = 0;
		for (int i = 0; i < maxOctaves; i++) {
			ImprovedNoise oct = noise.getOctaveNoise(i);
			if (oct != null) {
				System.arraycopy(permOf(oct), 0, perms, idx * 256, 256);
				origins[idx * 3] = oct.xo; origins[idx * 3 + 1] = oct.yo; origins[idx * 3 + 2] = oct.zo;
				freqs[idx] = scale;
				idx++;
			}
			scale /= 2.0;
		}
		return new BG(perms, origins, freqs, count);
	}

	private static NG packNormal(PerlinNoise noise) throws Exception {
		ImprovedNoise[] levels = (ImprovedNoise[]) fieldOf(noise, "noiseLevels");
		DoubleList amplitudes = (DoubleList) fieldOf(noise, "amplitudes");
		double inputFactor = (Double) fieldOf(noise, "lowestFreqInputFactor");
		double valueFactor = (Double) fieldOf(noise, "lowestFreqValueFactor");
		int count = 0;
		for (ImprovedNoise oct : levels) if (oct != null) count++;
		byte[] perms = new byte[count * 256];
		double[] origins = new double[count * 3];
		double[] freqs = new double[count];
		double[] amps = new double[count];
		double[] vals = new double[count];
		int idx = 0;
		for (int i = 0; i < levels.length; i++) {
			ImprovedNoise oct = levels[i];
			if (oct != null) {
				System.arraycopy(permOf(oct), 0, perms, idx * 256, 256);
				origins[idx * 3] = oct.xo; origins[idx * 3 + 1] = oct.yo; origins[idx * 3 + 2] = oct.zo;
				freqs[idx] = inputFactor; amps[idx] = amplitudes.getDouble(i); vals[idx] = valueFactor;
				idx++;
			}
			inputFactor *= 2.0; valueFactor /= 2.0;
		}
		return new NG(perms, origins, freqs, amps, vals, count);
	}

	private static double javaBlended(
			PerlinNoise minN, PerlinNoise maxN, PerlinNoise mainN,
			double xzMult, double yMult, double xzFac, double yFac, double smear,
			int bx, int by, int bz) {
		double d = bx * xzMult, e = by * yMult, f = bz * xzMult;
		double g = d / xzFac, h = e / yFac, j = f / xzFac;
		double k = yMult * smear, l = k / yFac;
		double min = 0.0, max = 0.0, main = 0.0;
		double scale = 1.0;
		for (int i = 0; i < 8; i++) {
			ImprovedNoise oct = mainN.getOctaveNoise(i);
			if (oct != null) {
				main += oct.noise(PerlinNoise.wrap(g * scale), PerlinNoise.wrap(h * scale), PerlinNoise.wrap(j * scale), l * scale, h * scale) / scale;
			}
			scale /= 2.0;
		}
		double q = (main / 10.0 + 1.0) / 2.0;
		boolean skipMin = q >= 1.0, skipMax = q <= 0.0;
		scale = 1.0;
		for (int i = 0; i < 16; i++) {
			double wx = PerlinNoise.wrap(d * scale), wy = PerlinNoise.wrap(e * scale), wz = PerlinNoise.wrap(f * scale);
			double ys = k * scale;
			if (!skipMin) {
				ImprovedNoise oct = minN.getOctaveNoise(i);
				if (oct != null) min += oct.noise(wx, wy, wz, ys, e * scale) / scale;
			}
			if (!skipMax) {
				ImprovedNoise oct = maxN.getOctaveNoise(i);
				if (oct != null) max += oct.noise(wx, wy, wz, ys, e * scale) / scale;
			}
			scale /= 2.0;
		}
		return Mth.clampedLerp(min / 512.0, max / 512.0, q) / 128.0;
	}
}
