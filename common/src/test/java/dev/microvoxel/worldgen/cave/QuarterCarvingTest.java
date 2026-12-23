package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;

import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import org.junit.jupiter.api.Test;

class QuarterCarvingTest {
	/** The cave carver's: an ellipsoid with its floor cut flat. */
	private static WorldCarver.CarveSkipChecker cave(double floor) {
		return (context, dx, dy, dz, y) -> dy <= floor || dx * dx + dy * dy + dz * dz >= 1.0;
	}

	@Test void blocksDeepInsideAreWholeAndFarOutsideUntouched() {
		var skip = cave(-1);
		assertEquals(QuarterMask.FULL, QuarterCarving.cells(null, skip, 0.5, 10.5, 0.5, 4, 3, 0, 11, 0));
		assertEquals(0, QuarterCarving.cells(null, skip, 0.5, 10.5, 0.5, 4, 3, 6, 11, 0));
	}

	@Test void edgeBlocksArePartAndFollowTheOutline() {
		var skip = cave(-1);
		// Radius 2.4 about x = 0.5: the block from 2 to 3 is cut up to 2.9 at most, and the one past it not at all.
		long cells = QuarterCarving.cells(null, skip, 0.5, 10.5, 0.5, 2.4, 2.4, 2, 11, 0);
		assertNotEquals(0, cells);
		assertNotEquals(QuarterMask.FULL, cells);
		long outer = QuarterCarving.cells(null, skip, 0.5, 10.5, 0.5, 2.4, 2.4, 3, 11, 0);
		assertEquals(0, outer);
		for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
			// Nearer the middle is never less carved.
			if (x > 0 && QuarterMask.occupied(cells, x, y, z)) assertTrue(QuarterMask.occupied(cells, x - 1, y, z));
			if (QuarterMask.occupied(outer, x, y, z)) assertTrue(QuarterMask.occupied(cells, x, y, z));
		}
	}

	@Test void floorIsCutFlatAtAQuarter() {
		// The floor at dy = -0.6 of a vertical radius 2 is 1.2 under the middle, measured from a block lower: at
		// 9.8, so of the block from 9 only the top quarter is cut.
		var skip = cave(-0.6);
		long cells = QuarterCarving.cells(null, skip, 0.5, 10.0, 0.5, 4, 2, 0, 9, 0);
		for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
			assertEquals(y == 3, QuarterMask.occupied(cells, x, y, z));
		}
	}

	@Test void wholeBlockCellsAgreeWithTheMiddleVanillaAsks() {
		var skip = cave(-0.7);
		double cx = 3.3, cy = 20.6, cz = -4.2, h = 3.4, v = 2.1;
		for (int wx = -2; wx <= 8; wx++) for (int wy = 16; wy <= 25; wy++) for (int wz = -9; wz <= 1; wz++) {
			long cells = QuarterCarving.cells(null, skip, cx, cy, cz, h, v, wx, wy, wz);
			double dx = (wx + 0.5 - cx) / h, dy = (wy - 0.5 - cy) / v, dz = (wz + 0.5 - cz) / h;
			boolean middle = dx * dx + dz * dz < 1 && !skip.shouldSkip(null, dx, dy, dz, wy);
			// All of a block in means its middle is; none of it means the middle is not, for a convex outline.
			if (cells == QuarterMask.FULL) assertTrue(middle);
			if (cells == 0) assertFalse(middle);
		}
	}
}
