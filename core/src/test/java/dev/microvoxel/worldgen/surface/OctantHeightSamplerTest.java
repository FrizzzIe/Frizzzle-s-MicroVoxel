package dev.microvoxel.worldgen.surface;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OctantHeightSamplerTest {
	@Test
	void flatGroundKeepsItsOriginalWholeBlockHeight() {
		for (double fractional : new double[] { 0, 0.1, 0.3, 0.7, 0.99 }) {
			assertEquals(255, OctantHeightSampler.mask(63, 63 + fractional, 63 + fractional, 63 + fractional, 63 + fractional, 63, 1));
			assertEquals(0, OctantHeightSampler.mask(64, 63 + fractional, 63 + fractional, 63 + fractional, 63 + fractional, 63, 1));
		}
	}

	@Test
	void aStepProducesFourDifferentHalfColumns() {
		assertEquals(0xBB, OctantHeightSampler.mask(64, 63.9, 64.4, 63.9, 64.4, 64, 1));
		assertEquals(0x77, OctantHeightSampler.mask(64, 64.4, 63.9, 64.4, 63.9, 64, 1));
	}

	@Test
	void aDiagonalSlopeUsesTheOctantBitOrdering() {
		assertEquals(0xB3, OctantHeightSampler.mask(64, 63.9, 64.1, 63.9, 64.4, 64, 1));
	}

	@Test
	void gentlerSlopesKeepHalfHeightsOnlyNearTheStep() {
		assertEquals(255, OctantHeightSampler.mask(64, 64.18, 64.22, 64.18, 64.22, 64, 1));
		assertEquals(0, OctantHeightSampler.mask(64, 63.78, 63.82, 63.78, 63.82, 63, 1));
		assertEquals(0x33, OctantHeightSampler.mask(64, 63.99, 64.01, 63.99, 64.01, 64, 1));
	}

	@Test
	void veryHighAndNegativeCoordinatesUseTheSameGeometry() {
		for (int y : new int[] { -639, -100, 64, 10_000 }) {
			assertEquals(0xBB, OctantHeightSampler.mask(y, y - 0.1, y + 0.4, y - 0.1, y + 0.4, y, 1));
		}
	}

	@Test
	void finalRiverBedCorrectionsAreRetainedWithoutRoundingSubsamples() {
		assertEquals(70.2, OctantHeightSampler.boundary(100.2, 64, 70), 1e-9);
		assertEquals(49.8, OctantHeightSampler.boundary(-10.2, 64, 49), 1e-9);
		assertEquals(165, OctantHeightSampler.boundary(100, 64, 164), 1e-9);
	}

	@Test
	void missingSamplesCannotBeMistakenForSolidGround() {
		assertThrows(IllegalArgumentException.class, () -> OctantHeightSampler.mask(0, Double.NaN, 0, 0, 0, 0, 1));
		assertThrows(IllegalArgumentException.class, () -> OctantHeightSampler.mask(0, 0, Double.POSITIVE_INFINITY, 0, 0, 0, 1));
	}
}
