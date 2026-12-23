package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainHybrid;

class LogMossTest {
	@Test
	void mossIsTheTopOfEachColumn() {
		// A log lying along x, as high as three cells in the middle and two at the sides.
		long mask = 0;
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
			int height = z == 1 || z == 2 ? 3 : 2;
			for (int y = 0; y < height; y++) mask |= 1L << QuarterMask.index(x, y, z);
		}
		TerrainHybrid moss = LogMoss.moss(mask, null);
		assertNotNull(moss);
		assertEquals(HybridMaterials.MOSS, moss.material());
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
			int top = QuarterMask.height(mask, x, z) - 1;
			for (int y = 0; y < 4; y++) {
				assertEquals(y == top, QuarterMask.occupied(moss.cells(), x, y, z), x + " " + y + " " + z);
			}
		}
	}

	@Test
	void aThinLimbHasMossInAChequer() {
		// One layer of cells: all of them are the top, which is more than half.
		long mask = 0xFFFFL;
		TerrainHybrid moss = LogMoss.moss(mask, null);
		assertNotNull(moss);
		assertTrue(TerrainHybrid.fits(mask, moss.cells()));
		assertEquals(8, Long.bitCount(moss.cells()));
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
			assertEquals((x + z & 1) == 0, QuarterMask.occupied(moss.cells(), x, 0, z));
		}
	}

	@Test
	void anotherSecondMaterialStays() {
		long mask = 0xFFFFFFFFL;
		assertNull(LogMoss.moss(mask, new TerrainHybrid(1, HybridMaterials.DIRT)));
	}
}
