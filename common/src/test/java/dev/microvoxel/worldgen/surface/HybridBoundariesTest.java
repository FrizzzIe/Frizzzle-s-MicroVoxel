package dev.microvoxel.worldgen.surface;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;

class HybridBoundariesTest {
	@Test
	void bothSidesOfASideAgree() {
		Random random = new Random(7);
		int given = 0, faces = 0;
		for (int i = 0; i < 2000; i++) {
			long seed = random.nextLong();
			int a = random.nextInt(13), b = (a + 1 + random.nextInt(12)) % 13;
			int x = random.nextInt(2000) - 1000, y = random.nextInt(300) - 64, z = random.nextInt(2000) - 1000, axis = random.nextInt(3);
			int[] next = { x, y, z };
			next[axis]++;
			long here = HybridBoundaries.reach(seed, a, b, x, y, z, axis, true);
			long there = HybridBoundaries.reach(seed, b, a, next[0], next[1], next[2], axis, false);
			// Only one of them gives way at each point of the side, and never more than half of itself.
			assertTrue(Long.bitCount(here) <= 32 && Long.bitCount(there) <= 32);
			assertEquals(0, project(here, axis) & project(there, axis));
			given += Long.bitCount(here) + Long.bitCount(there);
			faces++;
		}
		// The line wanders, but not so much that most sides are untouched or whole layers taken.
		double perFace = given / (double) faces;
		assertTrue(perFace > 6 && perFace < 24, "cells per side: " + perFace);
	}

	/** The columns of cells in from the side, as a bit for each. */
	private static int project(long cells, int axis) {
		int u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2, result = 0;
		for (int i = 0; i < 64; i++) {
			if ((cells >>> i & 1) == 0) continue;
			int[] cell = { i & 3, i >> 4 & 3, i >> 2 & 3 };
			result |= 1 << (cell[u] * 4 + cell[v]);
		}
		return result;
	}
}
