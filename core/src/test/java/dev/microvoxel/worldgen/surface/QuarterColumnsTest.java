package dev.microvoxel.worldgen.surface;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.QuarterMask;

class QuarterColumnsTest {
	/** The density at the centres of a block's octants of terrain that is an affine function of position. */
	private static double[] plane(double alongX, double alongY, double alongZ, double atOrigin) {
		double[] samples = new double[8];
		for (int bit = 0; bit < 8; bit++) {
			samples[bit] = atOrigin + alongX * ((bit & 1) == 0 ? 0.25 : 0.75) + alongY * ((bit & 2) == 0 ? 0.25 : 0.75)
					+ alongZ * ((bit & 4) == 0 ? 0.25 : 0.75);
		}
		return samples;
	}

	private static byte[] levels(double[] samples, double scale) {
		byte[] levels = new byte[16];
		assertTrue(QuarterColumns.ofDensity(samples, 0, scale, levels));
		return levels;
	}

	@Test
	void heightsAreRoundedToTheNearestQuarter() {
		double[] heights = { -1, 0.124, 0.125, 0.374, 0.375, 0.5, 0.624, 0.625, 0.874, 0.875, 2 };
		int[] levels = { 0, 0, 1, 1, 2, 2, 2, 3, 3, 4, 4 };
		for (int i = 0; i < heights.length; i++) {
			assertEquals(levels[i], QuarterColumns.level(heights[i], 1), "height " + heights[i]);
		}
	}

	@Test
	void aSmallerScaleDrawsTheStepsInAroundHalfHeight() {
		// The three treads are 0.05 high each instead of 0.25.
		double[] heights = { 0.42, 0.43, 0.47, 0.48, 0.52, 0.53, 0.57, 0.58 };
		int[] levels = { 0, 1, 1, 2, 2, 3, 3, 4 };
		for (int i = 0; i < heights.length; i++) {
			assertEquals(levels[i], QuarterColumns.level(heights[i], 0.2), "height " + heights[i]);
		}
		assertEquals(0, QuarterColumns.level(0.49, 0));
		assertEquals(4, QuarterColumns.level(0.51, 0));
		assertEquals(1, QuarterColumns.scale(0.25));
		assertEquals(1, QuarterColumns.scale(Double.POSITIVE_INFINITY));
		assertEquals(1, QuarterColumns.scale(Double.NaN));
		assertEquals(0.4, QuarterColumns.scale(0.1));
	}

	@Test
	void nearlyLevelGroundIsWholeOrEmptyButForTheTreadsOfAStep() {
		// Ground that rises a block in twenty-five, with a strip one block wide left along each step.
		double scale = QuarterColumns.scale(0.04 * 1 / 2);
		byte[] empty = new byte[16], whole = new byte[16];
		Arrays.fill(whole, (byte) 4);
		assertArrayEquals(empty, levels(plane(0.04, -1, 0, 0.3), scale));
		assertArrayEquals(empty, levels(plane(0.04, -1, 0, 0.42), scale));
		assertArrayEquals(whole, levels(plane(0.04, -1, 0, 0.56), scale));
		assertArrayEquals(whole, levels(plane(0.04, -1, 0, 0.7), scale));
		// The step itself: where octants have one strip half a block high, a quarter, a half and three quarters.
		byte[] step = levels(plane(0.04, -1, 0, 0.48), scale);
		assertArrayEquals(new byte[] { 1, 2, 2, 3, 1, 2, 2, 3, 1, 2, 2, 3, 1, 2, 2, 3 }, step);
		// The same ground with nothing levelled lies at the nearest quarter.
		assertArrayEquals(new byte[] { 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1 }, levels(plane(0.04, -1, 0, 0.3), 1));
	}

	@Test
	void aSlopeIsReadOffTheEightSamplesOfTheOctants() {
		// The surface is at 0.2 + 0.4 x.
		double[] samples = { 0.05, 0.25, -0.45, -0.25, 0.05, 0.25, -0.45, -0.25 };
		double[] original = samples.clone();
		byte[] levels = levels(samples, 1);
		assertArrayEquals(original, samples);
		assertArrayEquals(new byte[] { 1, 1, 2, 2, 1, 1, 2, 2, 1, 1, 2, 2, 1, 1, 2, 2 }, levels);
		long shape = QuarterMask.fromColumns(levels);
		for (int cell = 0; cell < 16; cell++) {
			assertEquals(levels[cell], QuarterMask.height(shape, cell & 3, cell >> 2));
		}
	}

	@Test
	void planesGiveTheHeightOfTheSurfaceAtEachColumnsCentre() {
		Random random = new Random(42);
		for (int i = 0; i < 20_000; i++) {
			double alongX = random.nextDouble(-4, 4), alongZ = random.nextDouble(-4, 4), atOrigin = random.nextDouble(-3, 4);
			byte[] levels = levels(plane(alongX, -1, alongZ, atOrigin), 1);
			for (int cell = 0; cell < 16; cell++) {
				double height = atOrigin + alongX * ((cell & 3) + 0.5) / 4 + alongZ * ((cell >> 2) + 0.5) / 4;
				if (Math.abs((height + 0.125) * 4 - Math.rint((height + 0.125) * 4)) > 1e-9) {
					assertEquals(dev.microvoxel.MathCompat.clamp((int) Math.floor(height * 4 + 0.5), 0, 4), levels[cell]);
				}
			}
		}
	}

	@Test
	void openGroundStaysEmptyAndBuriedGroundWhole() {
		// However steep: heights extended from the four columns of octants blow up beside a cliff, and would
		// put terrain in blocks that are wholly in the open.
		Random random = new Random(42);
		byte[] empty = new byte[16], whole = new byte[16];
		Arrays.fill(whole, (byte) 4);
		for (int i = 0; i < 20_000; i++) {
			double alongX = random.nextDouble(-50, 50), alongZ = random.nextDouble(-50, 50);
			double alongY = -random.nextDouble(0.01, 2), reach = Math.abs(alongX) + Math.abs(alongZ) - alongY;
			assertArrayEquals(empty, levels(plane(alongX, alongY, alongZ, -reach - 0.001 - random.nextDouble(10)), 1));
			assertArrayEquals(whole, levels(plane(alongX, alongY, alongZ, reach + 0.001 + random.nextDouble(10)), 1));
		}
		assertEquals(0, QuarterMask.fromColumns(empty));
		assertEquals(QuarterMask.FULL, QuarterMask.fromColumns(whole));
	}

	@Test
	void aCliffIsColumnsThatAreWholeOrEmpty() {
		// A wall a little off the vertical, crossing the block at x = 0.5.
		for (double alongY : new double[] { -0.01, 0, 0.01 }) {
			byte[] levels = levels(plane(1, alongY, 0, -0.5 - alongY / 2), 1);
			assertArrayEquals(new byte[] { 0, 0, 4, 4, 0, 0, 4, 4, 0, 0, 4, 4, 0, 0, 4, 4 }, levels);
			assertEquals(QuarterMask.fromLegacyOctants(0xAA), QuarterMask.fromColumns(levels));
		}
	}

	@Test
	void ceilingsAreNotHeightFields() {
		assertFalse(QuarterColumns.ofDensity(new double[] { -1, -1, 1, 1, -1, -1, 1, 1 }, 0, 1, new byte[16]));
		assertFalse(QuarterColumns.ofDensity(new double[] { 1, 1, 1, 1, -1, 1, 1, 1 }, 0, 1, new byte[16]));
	}

	@Test
	void theSampleOffsetIsHonoured() {
		double[] samples = new double[24];
		Arrays.fill(samples, Double.NaN);
		System.arraycopy(plane(0.4, -1, 0, 0.2), 0, samples, 8, 8);
		byte[] levels = new byte[16];
		assertTrue(QuarterColumns.ofDensity(samples, 8, 1, levels));
		assertArrayEquals(new byte[] { 1, 1, 2, 2, 1, 1, 2, 2, 1, 1, 2, 2, 1, 1, 2, 2 }, levels);
	}

	@Test
	void theLowestDensityIsThatOfTheOutermostQuarterCell() {
		// All eight octants are solid, but the quarter cells at the top are not.
		assertEquals(-0.075, QuarterColumns.lowestDensity(new double[] { 0.55, 0.55, 0.05, 0.05, 0.55, 0.55, 0.05, 0.05 }, 0), 1e-12);
		for (int i = 0; i < 128; i++) {
			double a = Math.sin(i), b = Math.cos(i * 3), c = Math.sin(i * 5), d = i * 0.01;
			double[] samples = new double[16];
			Arrays.fill(samples, Double.NaN);
			System.arraycopy(plane(a, b, c, d), 0, samples, 4, 8);
			double expected = d + a * (a < 0 ? 0.875 : 0.125) + b * (b < 0 ? 0.875 : 0.125) + c * (c < 0 ? 0.875 : 0.125);
			assertEquals(expected, QuarterColumns.lowestDensity(samples, 4), 1e-12);
		}
	}

	@Test
	void heightsOfTheFourQuadrantsAreSpreadOverTheSixteenColumns() {
		byte[] levels = new byte[16];
		// A block up for a block along x: a quarter to each column.
		QuarterColumns.ofHeights(0.4, 0.9, 0.4, 0.9, 1, levels);
		assertArrayEquals(new byte[] { 1, 2, 3, 4, 1, 2, 3, 4, 1, 2, 3, 4, 1, 2, 3, 4 }, levels);
		QuarterColumns.ofHeights(0.3, 0.3, 0.3, 0.3, 1, levels);
		assertArrayEquals(new byte[] { 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1 }, levels);
	}
}
