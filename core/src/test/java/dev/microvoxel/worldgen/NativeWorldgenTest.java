package dev.microvoxel.worldgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.microvoxel.worldgen.cave.SqueezePassage;
import dev.microvoxel.worldgen.cave.SubmergedPassage;
import dev.microvoxel.worldgen.cliff.CliffEnvelope;
import dev.microvoxel.worldgen.cliff.CliffGeology;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import dev.microvoxel.worldgen.surface.MacroErosion;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

final class NativeWorldgenTest {
	@Test
	void nativeLibraryLoadsWithAvx2() {
		boolean required = Boolean.getBoolean("microvoxel.native.require")
				|| System.getProperty("microvoxel.native.path") != null;
		if (required) {
			assertTrue(NativeWorldgen.available(), "Native AVX2 worldgen library should load when explicitly configured");
		} else {
			assumeTrue(NativeWorldgen.available(), "Optional native library not bundled for this platform");
		}
		assertTrue(NativeWorldgen.hasAvx2());
	}

	@Test
	void cliffGeologyMatchesJavaAcrossAllKindsAndBlends() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		Random rng = new Random(42L);
		for (CliffGeology.Kind forced : new CliffGeology.Kind[] {
				null, CliffGeology.Kind.SANDSTONE, CliffGeology.Kind.GRANITE,
				CliffGeology.Kind.LIMESTONE, CliffGeology.Kind.BASALT }) {
			CliffGeology geology = new CliffGeology(0x123456789ABCDEF0L, forced);
			for (int i = 0; i < 1000; i++) {
				double x = rng.nextDouble(-512.0, 512.0);
				double y = rng.nextDouble(-64.0, 256.0);
				double z = rng.nextDouble(-512.0, 512.0);
				double expected = geology.reliefJava(x, y, z);
				double actual = geology.relief(x, y, z);
				assertEquals(expected, actual, 1e-12,
						"CliffGeology mismatch for forced=" + forced + " at " + x + "," + y + "," + z);
			}
		}
	}

	@Test
	void macroErosionMatchesJava() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		long seed = 0x5EEDBEEFL;
		MacroErosion.Heights heights = (x, z) -> 80.0 + 40.0 * Math.sin(x * 0.03) + 35.0 * Math.cos(z * 0.025);
		MacroErosion erosion = new MacroErosion(seed, heights);
		MacroErosion.Sample javaSample = new MacroErosion.Sample();
		MacroErosion.Sample nativeSample = new MacroErosion.Sample();
		Random rng = new Random(99L);
		for (int i = 0; i < 500; i++) {
			double x = rng.nextDouble(-400.0, 400.0);
			double z = rng.nextDouble(-400.0, 400.0);
			erosion.sampleJava(x, z, javaSample);
			erosion.sample(x, z, nativeSample);
			assertEquals(javaSample.height, nativeSample.height, 1e-12);
			assertEquals(javaSample.slope, nativeSample.slope, 1e-12);
			assertEquals(javaSample.relief, nativeSample.relief, 1e-12);
			assertEquals(javaSample.offset, nativeSample.offset, 1e-11);
		}
	}

	@Test
	void submergedPassageFineMatchesJava() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		SubmergedPassage.Node a = new SubmergedPassage.Node(0, 0, 20, 4.5, 4.5);
		SubmergedPassage.Node b = new SubmergedPassage.Node(1, 0, 14, 34.5, 18.5);
		SubmergedPassage.Plan plan = SubmergedPassage.connect(a, b, 777L);
		int minX = (int) Math.floor(plan.minX()), maxX = (int) Math.ceil(plan.maxX());
		int minY = (int) Math.floor(plan.minY()), maxY = (int) Math.ceil(plan.maxY());
		int minZ = (int) Math.floor(plan.minZ()), maxZ = (int) Math.ceil(plan.maxZ());
		int nonNull = 0;
		for (int x = minX; x < maxX; x += 2) {
			for (int z = minZ; z < maxZ; z += 2) {
				for (int y = minY; y < maxY; y++) {
					long[] expected = plan.fineJava(x, y, z);
					long[] actual = plan.fine(x, y, z);
					if (expected != null) nonNull++;
					assertArrayEquals(expected, actual, "SubmergedPassage.fine mismatch at " + x + "," + y + "," + z);
				}
			}
		}
		assertTrue(nonNull > 20, "Should cover non-empty submerged blocks");
	}

	@Test
	void squeezePassageFineMatchesJava() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		SqueezePassage.Plan plan = SqueezePassage.connect(
				new SubmergedPassage.Point(2.5, 72.0, 2.5),
				new SubmergedPassage.Point(24.5, 52.0, 16.5),
				888L);
		int minX = (int) Math.floor(plan.minX()), maxX = (int) Math.ceil(plan.maxX());
		int minY = (int) Math.floor(plan.minY()), maxY = (int) Math.ceil(plan.maxY());
		int minZ = (int) Math.floor(plan.minZ()), maxZ = (int) Math.ceil(plan.maxZ());
		int nonNull = 0;
		for (int x = minX; x < maxX; x += 2) {
			for (int z = minZ; z < maxZ; z += 2) {
				for (int y = minY; y < maxY; y++) {
					long[] expected = plan.fineJava(x, y, z);
					long[] actual = plan.fine(x, y, z);
					if (expected != null) nonNull++;
					assertArrayEquals(expected, actual, "SqueezePassage.fine mismatch at " + x + "," + y + "," + z);
				}
			}
		}
		assertTrue(nonNull > 20, "Should cover non-empty squeeze blocks");
	}

	@Test
	void cliffReliefMaskMatchesJavaAcrossKindsAndSlopes() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		CliffEnvelope coarse = new CliffEnvelope(
				(x, y, z) -> 18.0 - x + 0.15 * Math.sin(z * 0.25) - (y - 80) * 0.12, 4, 8);
		CliffEnvelope wall = new CliffEnvelope(
				(x, y, z) -> 18.0 - x + 0.18 * Math.cos(z * 0.3) - (y - 80) * 0.1, 1, 1);
		double[] samples = new double[16];
		int nonTrivial = 0;
		for (CliffGeology.Kind forced : new CliffGeology.Kind[] {
				null, CliffGeology.Kind.SANDSTONE, CliffGeology.Kind.GRANITE,
				CliffGeology.Kind.LIMESTONE, CliffGeology.Kind.BASALT }) {
			CliffRelief relief = new CliffRelief(0x9E3779B97F4A7C15L ^ (forced == null ? 0L : forced.ordinal() + 1L),
					forced, coarse, wall);
			for (int bx = 15; bx <= 20; bx++) {
				for (int by = 72; by <= 88; by++) {
					for (int bz = -4; bz <= 4; bz++) {
						for (int c = 0; c < 8; c++) {
							int cx = bx + (c & 1);
							int cy = by + ((c >> 2) & 1);
							int cz = bz + ((c >> 1) & 1);
							samples[4 + c] = 18.0 - cx + 0.15 * Math.sin(cz * 0.25) - (cy - 80) * 0.12;
						}
						if (!CliffRelief.reaches(samples, 4)) continue;
						long expected = relief.maskJava(samples, 4, bx, by, bz, 1, 1, 1, 1);
						long actual = relief.mask(samples, 4, bx, by, bz, 1, 1, 1, 1);
						if (expected != 0L && expected != -1L) nonTrivial++;
						assertEquals(expected, actual,
								"CliffRelief.mask mismatch for " + forced + " at " + bx + "," + by + "," + bz);
					}
				}
			}
		}
		assertTrue(nonTrivial > 100, "Should verify non-trivial cliff face masks, got " + nonTrivial);
	}

	@Test
	void erosionSampleBatchMatchesJava() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		long seed = 0x5EEDBEEFL;
		MacroErosion.Heights heights = (x, z) -> 80.0 + 40.0 * Math.sin(x * 0.03) + 35.0 * Math.cos(z * 0.025);
		MacroErosion erosion = new MacroErosion(seed, heights);
		double[] xs = new double[16], zs = new double[16], batchOut = new double[16 * 4];
		int idx = 0;
		for (int dx = 0; dx < 4; dx++) {
			for (int dz = 0; dz < 4; dz++) {
				xs[idx] = 64.0 + dx * 4.0;
				zs[idx] = -32.0 + dz * 4.0;
				idx++;
			}
		}
		erosion.sampleCellBatch(4, -2, xs, zs, 16, batchOut);
		MacroErosion.Sample expected = new MacroErosion.Sample();
		for (int i = 0; i < 16; i++) {
			erosion.sampleJava(xs[i], zs[i], expected);
			assertEquals(expected.height, batchOut[i * 4], 1e-12);
			assertEquals(expected.slope, batchOut[i * 4 + 1], 1e-12);
			assertEquals(expected.relief, batchOut[i * 4 + 2], 1e-12);
			assertEquals(expected.offset, batchOut[i * 4 + 3], 1e-11);
		}
	}

	@Test
	void submergedAndSqueezeFineBatchMatchPerBlockExactly() {
		assumeTrue(NativeWorldgen.available(), "Native AVX2 worldgen library not available");
		SubmergedPassage.Plan sub = SubmergedPassage.connect(
				new SubmergedPassage.Node(0, 0, 20, 4.5, 4.5),
				new SubmergedPassage.Node(1, 0, 14, 34.5, 18.5), 777L);
		int minX = (int) Math.floor(sub.minX()), maxX = Math.min(minX + 16, (int) Math.ceil(sub.maxX()));
		int minY = (int) Math.floor(sub.minY()), maxY = (int) Math.ceil(sub.maxY());
		int minZ = (int) Math.floor(sub.minZ()), maxZ = Math.min(minZ + 16, (int) Math.ceil(sub.maxZ()));
		int cap = Math.max(1, (maxX - minX) * (maxY - minY) * (maxZ - minZ));
		int[] coords = new int[cap * 3];
		int count = 0;
		for (int x = minX; x < maxX; x++) {
			for (int z = minZ; z < maxZ; z++) {
				for (int y = minY; y < maxY; y++) {
					coords[count * 3] = x; coords[count * 3 + 1] = y; coords[count * 3 + 2] = z;
					count++;
				}
			}
		}
		long[] outLayers = new long[count * 8];
		int[] outIdx = new int[count];
		int hits = sub.fineBatch(coords, count, outLayers, outIdx);
		assertTrue(hits > 20, "Expected non-empty submerged batch hits");
		int hPtr = 0;
		for (int b = 0; b < count; b++) {
			long[] expected = sub.fineJava(coords[b * 3], coords[b * 3 + 1], coords[b * 3 + 2]);
			if (expected == null) {
				assertTrue(hPtr >= hits || outIdx[hPtr] != b);
			} else {
				assertEquals(b, outIdx[hPtr]);
				for (int l = 0; l < 8; l++) {
					assertEquals(expected[l], outLayers[hPtr * 8 + l]);
				}
				hPtr++;
			}
		}
		assertEquals(hits, hPtr);

		SqueezePassage.Plan sq = SqueezePassage.connect(
				new SubmergedPassage.Point(2.5, 72.0, 2.5),
				new SubmergedPassage.Point(24.5, 52.0, 16.5), 888L);
		minX = (int) Math.floor(sq.minX()); maxX = Math.min(minX + 16, (int) Math.ceil(sq.maxX()));
		minY = (int) Math.floor(sq.minY()); maxY = (int) Math.ceil(sq.maxY());
		minZ = (int) Math.floor(sq.minZ()); maxZ = Math.min(minZ + 16, (int) Math.ceil(sq.maxZ()));
		cap = Math.max(1, (maxX - minX) * (maxY - minY) * (maxZ - minZ));
		coords = new int[cap * 3];
		count = 0;
		for (int x = minX; x < maxX; x++) {
			for (int z = minZ; z < maxZ; z++) {
				for (int y = minY; y < maxY; y++) {
					coords[count * 3] = x; coords[count * 3 + 1] = y; coords[count * 3 + 2] = z;
					count++;
				}
			}
		}
		outLayers = new long[count * 8];
		outIdx = new int[count];
		hits = sq.fineBatch(coords, count, outLayers, outIdx);
		assertTrue(hits > 20, "Expected non-empty squeeze batch hits");
		hPtr = 0;
		for (int b = 0; b < count; b++) {
			long[] expected = sq.fineJava(coords[b * 3], coords[b * 3 + 1], coords[b * 3 + 2]);
			if (expected == null) {
				assertTrue(hPtr >= hits || outIdx[hPtr] != b);
			} else {
				assertEquals(b, outIdx[hPtr]);
				for (int l = 0; l < 8; l++) {
					assertEquals(expected[l], outLayers[hPtr * 8 + l]);
				}
				hPtr++;
			}
		}
		assertEquals(hits, hPtr);
	}
}
