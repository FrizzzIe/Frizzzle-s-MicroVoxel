package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;

class QuarterMaskTest {
	/** Each corner of 2 x 2 x 2 cells, cell by cell. */
	private static long halvedByCells(long mask) {
		long result = 0;
		for (int y = 0; y < 4; y += 2) for (int z = 0; z < 4; z += 2) for (int x = 0; x < 4; x += 2) {
			long corner = 0;
			for (int dy = 0; dy < 2; dy++) for (int dz = 0; dz < 2; dz++) for (int dx = 0; dx < 2; dx++) {
				corner |= 1L << QuarterMask.index(x + dx, y + dy, z + dz);
			}
			if ((mask & corner) != 0) result |= corner;
		}
		return result;
	}

	@Test
	void halvingFillsEachCornerThatHasACell() {
		assertEquals(0, QuarterMask.halved(0));
		assertEquals(QuarterMask.FULL, QuarterMask.halved(QuarterMask.FULL));
		for (int cell = 0; cell < 64; cell++) {
			long halved = QuarterMask.halved(1L << cell);
			assertEquals(8, Long.bitCount(halved), "cell " + cell);
			assertEquals(halvedByCells(1L << cell), halved, "cell " + cell);
		}
		Random random = new Random(7);
		for (int i = 0; i < 10000; i++) {
			long mask = random.nextLong() & random.nextLong() & random.nextLong();
			long halved = QuarterMask.halved(mask);
			assertEquals(halvedByCells(mask), halved);
			assertEquals(mask, mask & halved);
			assertEquals(halved, QuarterMask.halved(halved));
		}
	}

	@Test
	void aHalvedFloorIsAsHighAsItsHighestQuarter() {
		byte[] heights = new byte[16];
		heights[5] = 3;
		long halved = QuarterMask.halved(QuarterMask.fromColumns(heights));
		// The corner of x 0-1, z 0-1 holds column 5 and goes up to 4 quarters; the others are empty.
		assertEquals(4, QuarterMask.height(halved, 0, 0));
		assertEquals(4, QuarterMask.height(halved, 1, 1));
		assertEquals(0, QuarterMask.height(halved, 2, 0));
		assertEquals(0, QuarterMask.height(halved, 0, 2));
	}
}
