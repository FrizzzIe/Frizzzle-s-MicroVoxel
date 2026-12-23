package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.Random;

import org.junit.jupiter.api.Test;

class CliffEnvelopeTest {
	@Test
	void cachedCellsPreserveEveryInterpolationBitAfterCollisionsAndNodeEviction() {
		CliffEnvelope.Density field = (x, y, z) -> Math.sin(x * .031) + Math.cos(z * .023) - y * .001 + x * z * 1E-6;
		for (int width : new int[] {1, 3, 4}) for (int height : new int[] {1, 7, 8}) {
			var envelope = new CliffEnvelope(field, width, height);
			var random = new Random(817);
			for (int i = 0; i < 5000; i++) {
				double x = random.nextDouble() * 240 - 120, y = random.nextDouble() * 240 - 64, z = random.nextDouble() * 240 - 120;
				assertEquals(Double.doubleToLongBits(interpolated(field, width, height, x, y, z)),
						Double.doubleToLongBits(envelope.sample(x, y, z)));
				// Revisit the same corners at different fractions, including a cell just across each boundary.
				for (double shift : new double[] {.125, -.125, width}) {
					assertEquals(Double.doubleToLongBits(interpolated(field, width, height, x + shift, y, z)),
							Double.doubleToLongBits(envelope.sample(x + shift, y, z)));
				}
			}
		}
	}

	private static double interpolated(CliffEnvelope.Density field, int width, int height, double x, double y, double z) {
		int ix = (int) Math.floor(x / width), iy = (int) Math.floor(y / height), iz = (int) Math.floor(z / width);
		double fx = x / width - ix, fy = y / height - iy, fz = z / width - iz;
		double a = field.at(ix * width, iy * height, iz * width), b = field.at((ix + 1) * width, iy * height, iz * width);
		double c = field.at(ix * width, iy * height, (iz + 1) * width), d = field.at((ix + 1) * width, iy * height, (iz + 1) * width);
		double low = mix(mix(a, b, fx), mix(c, d, fx), fz);
		a = field.at(ix * width, (iy + 1) * height, iz * width); b = field.at((ix + 1) * width, (iy + 1) * height, iz * width);
		c = field.at(ix * width, (iy + 1) * height, (iz + 1) * width); d = field.at((ix + 1) * width, (iy + 1) * height, (iz + 1) * width);
		return mix(low, mix(mix(a, b, fx), mix(c, d, fx), fz), fy);
	}
	private static double mix(double a, double b, double t) { return a + (b - a) * t; }

	@Test
	void opposingCutsRetainTheCoreOfThinRidges() {
		for (double thickness : new double[] {0.5, 1.25, 2, 4, 8}) {
			CliffEnvelope envelope = new CliffEnvelope((x, y, z) -> thickness / 2 - Math.abs(x), 1, 1);
			double west = envelope.retreat(-thickness / 2, 70, 0, 1, 0);
			double east = envelope.retreat(thickness / 2, 70, 0, -1, 0);
			assertEquals(west, east, 1.0E-9);
			assertTrue(thickness - west - east >= 0.5 - 1.0E-9, "ridge perforated: " + thickness);
		}
	}

	@Test
	void opposingMacroCutsKeepSixBlocksOfCoreWhenThereIsThatMuchRock() {
		for (double thickness : new double[] {4, 6, 8, 12, 20, 24}) {
			CliffEnvelope envelope = new CliffEnvelope((x, y, z) -> thickness / 2 - Math.abs(x), 1, 1);
			double a = envelope.retreat(-thickness / 2, 70, 0, 1, 0, 4);
			double b = envelope.retreat(thickness / 2, 70, 0, -1, 0, 4);
			assertTrue(thickness - a - b >= Math.min(thickness, 6), "core lost: " + thickness);
		}
	}

	@Test
	void thickMountainsRetainTheFullGeologicalRelief() {
		CliffEnvelope envelope = new CliffEnvelope((x, y, z) -> -x, 4, 8);
		assertEquals(CliffRelief.CARVE, envelope.retreat(0, 70, 0, -1, 0));
	}

	@Test
	void finalCutAlsoProtectsNarrowFinsAndThinRoofsBesideTheNormal() {
		CliffEnvelope fin = new CliffEnvelope((x, y, z) -> Math.min(-x, 1.5 - Math.abs(z)), 1, 1);
		assertEquals(4, fin.retreat(0, 70, 0, -1, 0, 4));
		assertEquals(0, fin.protectedRetreat(0, 70, 0, -1, 0, 4));
		CliffEnvelope roof = new CliffEnvelope((x, y, z) -> Math.min(-x, 1.5 - Math.abs(y - 70)), 1, 1);
		assertEquals(4, roof.retreat(0, 70, 0, -1, 0, 4));
		assertEquals(0, roof.protectedRetreat(0, 70, 0, -1, 0, 4));
		CliffEnvelope mountain = new CliffEnvelope((x, y, z) -> -x, 4, 8);
		assertEquals(4, mountain.protectedRetreat(0, 70, 0, -1, 0, 4));
		CliffEnvelope incline = new CliffEnvelope((x, y, z) -> -x - (y - 70) / 3.5, 4, 8);
		assertEquals(4, incline.protectedRetreat(0, 70, 0, -1, 0, 4), 1.0E-8);
	}

	@Test
	void interpolationAndCacheHistoryAgreeAcrossWorldGridBoundaries() {
		AtomicInteger calls = new AtomicInteger();
		CliffEnvelope envelope = new CliffEnvelope((x, y, z) -> { calls.incrementAndGet(); return 3 * x - y + 2 * z; }, 4, 8);
		for (int i = -80; i <= 80; i++) {
			double x = i * 0.317, y = 71.193, z = -17.13 + i * 0.273;
			assertEquals(3 * x - y + 2 * z, envelope.sample(x, y, z), 1.0E-9);
		}
		int once = calls.get();
		for (int i = -80; i <= 80; i++) envelope.sample(i * 0.317, 71.193, -17.13 + i * 0.273);
		assertEquals(once, calls.get(), "repeated probes recomputed density nodes");
		for (int i = 0; i < 1500; i++) envelope.sample(i * 12, 60 + i % 30, -i * 9);
		assertEquals(3 * -25.31 - 71.193 + 2 * -38.970, envelope.sample(-25.31, 71.193, -38.970), 1.0E-9);
	}
}
