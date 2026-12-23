package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SnowFootprintsTest {
	@Test
	void eachQuadrantIsFourQuarterCells() {
		assertEquals(0, SnowFootprints.cells(0));
		assertEquals(0xFFFF, SnowFootprints.cells(SnowFootprints.LAST_ID));
		assertEquals(0x0033, SnowFootprints.cells(1));
		assertEquals(0x00CC, SnowFootprints.cells(2));
		assertEquals(0x3300, SnowFootprints.cells(4));
		assertEquals(0xCC00, SnowFootprints.cells(8));
		for (int footprint = 0; footprint <= SnowFootprints.LAST_ID; footprint++) {
			assertEquals(Integer.bitCount(footprint) * 4, Integer.bitCount(SnowFootprints.cells(footprint)));
			for (int quadrant = 0; quadrant < 4; quadrant++) {
				assertEquals((footprint & 1 << quadrant) != 0 ? 1 : 0,
						SnowFootprints.shape(footprint).height(quadrant & 1, quadrant >> 1));
			}
		}
	}
}
