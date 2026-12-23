package dev.microvoxel.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.Random;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.core.Direction;

class FloatingTerrainTest {
	private static long cell(int x, int y, int z) {
		return 1L << QuarterMask.index(x, y, z);
	}

	@Test
	void aBlockTouchesItsNeighboursWithTheSideThatIsTowardsThem() {
		for (Direction side : Direction.values()) {
			assertEquals(0, FloatingTerrain.touching(0, side));
			long whole = FloatingTerrain.touching(QuarterMask.FULL, side);
			assertEquals(16, Long.bitCount(whole));
			for (int cell = 0; cell < 64; cell++) {
				int x = cell & 3, y = cell >> 4, z = cell >> 2 & 3;
				// The cell of the neighbour that is next to this one, if this one is on that side at all.
				int nextX = x + side.getStepX(), nextY = y + side.getStepY(), nextZ = z + side.getStepZ();
				boolean outside = (nextX | nextY | nextZ) < 0 || nextX > 3 || nextY > 3 || nextZ > 3;
				assertEquals(outside, (whole >>> cell & 1) != 0, side + " " + cell);
				if (outside) {
					assertEquals(cell(x, y, z), FloatingTerrain.touching(cell(nextX & 3, nextY & 3, nextZ & 3), side), side + " " + cell);
				}
			}
		}
	}

	@Test
	void rockIsJoinedFaceToFaceAndNotAcrossTheBlock() {
		// A column in one corner and a crumb in the other.
		long column = cell(0, 0, 0) | cell(0, 1, 0) | cell(0, 2, 0), crumb = cell(3, 3, 3);
		assertEquals(column, FloatingTerrain.joined(column | crumb, cell(0, 0, 0)));
		assertEquals(crumb, FloatingTerrain.joined(column | crumb, crumb));
		assertEquals(0, FloatingTerrain.joined(column | crumb, 0));
		assertEquals(QuarterMask.FULL, FloatingTerrain.joined(QuarterMask.FULL, cell(2, 1, 3)));
		// Cells at the end of one row and the beginning of the next are next to each other in the mask only.
		assertEquals(cell(3, 0, 0), FloatingTerrain.joined(cell(3, 0, 0) | cell(0, 0, 1), cell(3, 0, 0)));
		assertEquals(cell(0, 0, 1), FloatingTerrain.joined(cell(3, 0, 0) | cell(0, 0, 1), cell(0, 0, 1)));
		assertEquals(cell(3, 0, 3), FloatingTerrain.joined(cell(3, 0, 3) | cell(0, 1, 0), cell(3, 0, 3)));
		assertEquals(cell(0, 1, 0), FloatingTerrain.joined(cell(3, 0, 3) | cell(0, 1, 0), cell(0, 1, 0)));
		// Edge to edge is not joined.
		assertEquals(cell(1, 1, 1), FloatingTerrain.joined(cell(1, 1, 1) | cell(2, 2, 1), cell(1, 1, 1)));
	}

	@Test
	void joiningIsWhatGoingFromCellToCellFinds() {
		Random random = new Random(7);
		for (int round = 0; round < 3000; round++) {
			long mask = random.nextLong() & random.nextLong() | (round % 3 == 0 ? random.nextLong() : 0);
			long held = mask & random.nextLong() & random.nextLong() & random.nextLong();
			long expected = held;
			ArrayDeque<Integer> open = new ArrayDeque<>();
			for (int cell = 0; cell < 64; cell++) {
				if ((held >>> cell & 1) != 0) {
					open.add(cell);
				}
			}
			while (!open.isEmpty()) {
				int cell = open.poll(), x = cell & 3, y = cell >> 4, z = cell >> 2 & 3;
				for (Direction side : Direction.values()) {
					int nextX = x + side.getStepX(), nextY = y + side.getStepY(), nextZ = z + side.getStepZ();
					if ((nextX | nextY | nextZ) < 0 || nextX > 3 || nextY > 3 || nextZ > 3) {
						continue;
					}
					long next = cell(nextX, nextY, nextZ);
					if ((mask & next) != 0 && (expected & next) == 0) {
						expected |= next;
						open.add(QuarterMask.index(nextX, nextY, nextZ));
					}
				}
			}
			assertEquals(expected, FloatingTerrain.joined(mask, held), "mask " + Long.toHexString(mask) + " from " + Long.toHexString(held));
		}
	}
}
