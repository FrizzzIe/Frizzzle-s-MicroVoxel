package dev.microvoxel.worldgen.water;

import dev.microvoxel.terrain.geometry.QuarterMask;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class ShoreNotchesTest {
	@Test void cutsARealCavityWithRockAboveAndBelow() {
		var field = new ShoreNotches(8675309);
		double[] distances = new double[16];
		Arrays.fill(distances, 0.125);
		long roof = field.remove(QuarterMask.FULL, 128, 64, -208, 63, distances);
		assertNotEquals(QuarterMask.FULL, roof);
		assertNotEquals(0, roof);
		assertFalse(QuarterMask.isHeightField(roof), "An undercut must preserve rock over empty quarter cells");
		assertEquals(QuarterMask.FULL, field.remove(QuarterMask.FULL, 128, 65, -208, 63, distances));
		assertEquals(QuarterMask.FULL, field.remove(QuarterMask.FULL, 128, 61, -208, 63, distances));
		assertEquals(0, field.remove(QuarterMask.FULL, 128, 63, -208, 63, distances));
	}

	@Test void cutsOnlyExistingCellsAndNeedsAnAdmittedSeaOpening() {
		var field = new ShoreNotches(1);
		double[] distances = new double[16];
		for (double distance : new double[] { Double.POSITIVE_INFINITY, Double.NaN, -1, ShoreNotches.REACH, 20 }) {
			Arrays.fill(distances, distance);
			assertEquals(QuarterMask.FULL, field.remove(QuarterMask.FULL, -16, 63, 32, 63, distances));
		}
		for (int i = 0; i < 16; i++) distances[i] = i / 12.0;
		long original = 0x7cfa6578bead1234L;
		assertEquals(0, field.remove(original, -16, 63, 32, 63, distances) & ~original);
	}

	@Test void retreatIsBoundedContinuousAndReproducibleAcrossNegativeChunkEdges() {
		var field = new ShoreNotches(8675309);
		boolean varies = false;
		for (int z = -50; z <= 50; z++) {
			double value = field.depth(-16, z, 63.1, 63);
			assertTrue(value > 1 && value < ShoreNotches.REACH);
			assertEquals(value, new ShoreNotches(8675309).depth(-16, z, 63.1, 63));
			assertEquals(field.depth(-16 - 1e-5, z, 63.1, 63), field.depth(-16 + 1e-5, z, 63.1, 63), 1e-5);
			varies |= Math.abs(value - field.depth(-16, z + 13, 63.1, 63)) > 0.02;
			assertEquals(0, field.depth(-16, z, 64.25, 63));
			assertEquals(0, field.depth(-16, z, 61.95, 63));
		}
		assertTrue(varies);
	}
}
