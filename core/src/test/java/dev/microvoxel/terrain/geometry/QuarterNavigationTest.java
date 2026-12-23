package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.microvoxel.terrain.storage.TerrainFine;
import org.junit.jupiter.api.Test;

final class QuarterNavigationTest {
	@Test
	void maxHeightQuartersCoversAllLayers() {
		assertEquals(0, QuarterNavigation.maxHeightQuarters(0L));
		assertEquals(1, QuarterNavigation.maxHeightQuarters(1L << QuarterMask.index(0, 0, 0)));
		assertEquals(1, QuarterNavigation.maxHeightQuarters(1L << QuarterMask.index(3, 0, 3)));
		assertEquals(2, QuarterNavigation.maxHeightQuarters(1L << QuarterMask.index(0, 1, 0)));
		assertEquals(3, QuarterNavigation.maxHeightQuarters(1L << QuarterMask.index(2, 2, 1)));
		assertEquals(4, QuarterNavigation.maxHeightQuarters(1L << QuarterMask.index(3, 3, 3)));
		assertEquals(4, QuarterNavigation.maxHeightQuarters(QuarterMask.FULL));
	}

	@Test
	void columnMaskMatchesHalfOpenFootprint() {
		assertEquals(0, QuarterNavigation.columnMask(-0.5, 0.0, 0.0, 1.0));
		assertEquals(0, QuarterNavigation.columnMask(1.0, 1.5, 0.0, 1.0));
		assertEquals(0xFFFF, QuarterNavigation.columnMask(0.0, 1.0, 0.0, 1.0));
		assertEquals(QuarterNavigation.CENTER_COLUMNS, QuarterNavigation.columnMask(0.25, 0.75, 0.25, 0.75));
		assertEquals(1 << (0 + 4 * 0), QuarterNavigation.columnMask(0.0, 0.25, 0.0, 0.25));
		assertEquals(1 << (3 + 4 * 2), QuarterNavigation.columnMask(0.75, 1.0, 0.50, 0.75));
	}

	@Test
	void representativeHeightIgnoresIsolatedCornerPeak() {
		// Flat 0.25 plateau with a lone 1.0 pillar at corner (0, 0).
		byte[] heights = new byte[16];
		java.util.Arrays.fill(heights, (byte) 1);
		heights[0] = 4;
		long mask = QuarterMask.fromColumns(heights);
		assertEquals(0.25, QuarterNavigation.representativeFloorHeight(mask, false, 0, null, false));
		assertEquals(0.375, QuarterNavigation.representativeFloorHeight(mask, true, 0xFFFF, null, false));
		// Footprint touching corner (0, 0) still reports the real 1.0 height there.
		assertEquals(1.0, QuarterNavigation.heightInRegion(mask, false, 0, null, 0.0, 0.3, 0.0, 0.3));
		assertEquals(0.25, QuarterNavigation.heightInRegion(mask, false, 0, null, 0.3, 0.9, 0.3, 0.9));
	}

	@Test
	void representativeHeightEmptyCenterFallbackBehavior() {
		// Only edge column (0, 0) has height 0.25; central 2x2 is empty.
		long edge = 1L << QuarterMask.index(0, 0, 0);
		assertEquals(0.0, QuarterNavigation.representativeFloorHeight(edge, false, 0, null, true));
		assertEquals(0.25, QuarterNavigation.representativeFloorHeight(edge, false, 0, null, false));
		// Snow floor supported from below covers empty central columns at 0.125.
		assertEquals(0.125, QuarterNavigation.representativeFloorHeight(edge, true, 0xFFFF, null, true));
	}

	@Test
	void lowTerrainMatchesVanillaHalfBlockThreshold() {
		long layer0 = 0xFFFFL;
		long layer1 = 0xFFFF_FFFFL;
		assertTrue(QuarterNavigation.isLowTerrain(layer0, false, null));
		assertTrue(QuarterNavigation.isLowTerrain(layer0, true, null)); // 0.375 < 0.5
		assertFalse(QuarterNavigation.isLowTerrain(layer1, false, null)); // 0.5 is NOT < 0.5
		assertFalse(QuarterNavigation.isLowTerrain(layer1, true, null)); // 0.625
		assertFalse(QuarterNavigation.isLowTerrain(0L, false, null));

		// TerrainFine: layer 0..2 => top <= 0.375 (< 0.5); layer 3 => top 0.5 (not low).
		long[] fine375 = new long[TerrainFine.SIZE];
		fine375[0] = fine375[1] = fine375[2] = -1L;
		TerrainFine fineLow = TerrainFine.of(fine375);
		assertTrue(QuarterNavigation.isLowTerrain(fineLow.coarse(), false, fineLow));
		assertEquals(0.375, QuarterNavigation.heightInRegion(fineLow.coarse(), false, 0, fineLow, 0.25, 0.75, 0.25, 0.75));

		long[] fine500 = new long[TerrainFine.SIZE];
		fine500[0] = fine500[1] = fine500[2] = fine500[3] = -1L;
		// Keep a single eighth cell in layer 3 so it differs from coarse layer 1.
		fine500[3] = 1L;
		TerrainFine fineHalf = TerrainFine.of(fine500);
		assertFalse(QuarterNavigation.isLowTerrain(fineHalf.coarse(), false, fineHalf));
	}

	@Test
	void shallowWaterAndStableSupportClassification() {
		long layer1 = 0xFFFF_FFFFL;
		long layer2 = layer1 | (1L << QuarterMask.index(1, 2, 1));
		assertTrue(QuarterNavigation.isShallowWaterTerrain(layer1));
		assertFalse(QuarterNavigation.isShallowWaterTerrain(layer2));

		assertFalse(QuarterNavigation.hasStableSupport(0L));
		assertFalse(QuarterNavigation.hasStableSupport(1L << QuarterMask.index(0, 0, 0)));
		assertTrue(QuarterNavigation.hasStableSupport(1L << QuarterMask.index(1, 0, 1))); // central column
		long fourEdge = (1L << QuarterMask.index(0, 0, 0)) | (1L << QuarterMask.index(1, 0, 0))
				| (1L << QuarterMask.index(2, 0, 0)) | (1L << QuarterMask.index(3, 0, 0));
		assertTrue(QuarterNavigation.hasStableSupport(fourEdge));
	}
}
