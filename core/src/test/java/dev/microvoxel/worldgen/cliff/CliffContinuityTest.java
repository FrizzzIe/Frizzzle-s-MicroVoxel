package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import dev.microvoxel.worldgen.surface.QuarterColumns;

/** Check actual composed quarter occupancy, rather than only each algorithm's requested retreat. */
class CliffContinuityTest {
	@Test
	void twoTallOpposingWallsKeepTheirSharedCoreAndSummitConnected() {
		CliffEnvelope.Density density = (x,y,z) -> Math.min(Math.min(12-Math.abs(x),40-Math.abs(z)),128-y);
		assertConnectedAfterCuts(density, -14, 88, -2, 28, 40, 4);
	}

	@Test
	void aWideningRockCapStaysJoinedThroughItsThinCurvingNeck() {
		CliffEnvelope.Density density = (x, y, z) -> {
			double center = 0.8 * Math.sin((y - 64) / 12.0);
			double width = 1.5 + dev.microvoxel.MathCompat.clamp((y - 78) * 0.6, 0, 8);
			return Math.min(Math.min(width - Math.abs(x - center), 5 - Math.abs(z)), 96 - y);
		};
		assertConnectedAfterCuts(density, -12, 64, -6, 24, 32, 12);
	}

	@Test
	void obliqueOpposingFacesAndAThinFinStayConnectedAfterAllCuts() {
		CliffEnvelope.Density density = (x, y, z) -> {
			double width = 3 + dev.microvoxel.MathCompat.clamp((84 - y) * 0.45, 0, 6);
			return Math.min(Math.min(width - Math.abs(x + 0.35 * z), 5 - Math.abs(z)), 96 - y);
		};
		assertConnectedAfterCuts(density, -14, 64, -6, 28, 32, 12);
	}

	private static void assertConnectedAfterCuts(CliffEnvelope.Density density, int fromX, int fromY, int fromZ,
			int sizeX, int sizeY, int sizeZ) {
		int nx = sizeX * 4, ny = sizeY * 4, nz = sizeZ * 4;
		boolean[] original = new boolean[nx * ny * nz], shaped = new boolean[original.length];
		CliffEnvelope envelope = new CliffEnvelope(density, 1, 1);
		CliffRelief relief = new CliffRelief(42, null, envelope);
		double[] samples = new double[8];
		int changed = 0;
		for (int by = 0; by < sizeY; by++) for (int bz = 0; bz < sizeZ; bz++) for (int bx = 0; bx < sizeX; bx++) {
			// Density is interpolated between world-aligned integer grid nodes, as in the envelope.
			for (int bit = 0; bit < 8; bit++) samples[bit] = envelope.sample(fromX + bx + ((bit & 1) == 0 ? 0.25 : 0.75),
					fromY + by + ((bit & 2) == 0 ? 0.25 : 0.75), fromZ + bz + ((bit & 4) == 0 ? 0.25 : 0.75));
			long plain = QuarterColumns.occupancy(samples, 0);
			long mask = CliffRelief.reaches(samples, 0) ? relief.mask(samples, 0, fromX + bx, fromY + by, fromZ + bz, 0, 0, 0, 0) : plain;
			changed += Long.bitCount(plain ^ mask);
			for (int bit = 0; bit < 64; bit++) {
				int at = (((by * 4 + (bit >> 4)) * nz + bz * 4 + (bit >> 2 & 3)) * nx + bx * 4 + (bit & 3));
				original[at] = (plain & 1L << bit) != 0;
				shaped[at] = (mask & 1L << bit) != 0;
			}
		}
		assertEquals(count(original), connectedToBase(original, nx, ny, nz), "original fixture already has detached rock");
		assertTrue(changed > 100, "fixture did not exercise cliff geometry");
		assertEquals(count(shaped), connectedToBase(shaped, nx, ny, nz), "combined cuts detached part of the rock from its base");
	}

	private static int count(boolean[] cells) { int count = 0; for (boolean cell : cells) if (cell) count++; return count; }

	private static int connectedToBase(boolean[] cells, int nx, int ny, int nz) {
		boolean[] visited = new boolean[cells.length];
		int[] queue = new int[cells.length];
		int head = 0, tail = 0, layer = nx * nz;
		for (int at = 0; at < layer; at++) if (cells[at]) { queue[tail++] = at; visited[at] = true; }
		while (head < tail) {
			int at = queue[head++], x = at % nx, z = at / nx % nz, y = at / layer;
			if (x > 0) tail = add(at - 1, cells, visited, queue, tail);
			if (x + 1 < nx) tail = add(at + 1, cells, visited, queue, tail);
			if (z > 0) tail = add(at - nx, cells, visited, queue, tail);
			if (z + 1 < nz) tail = add(at + nx, cells, visited, queue, tail);
			if (y > 0) tail = add(at - layer, cells, visited, queue, tail);
			if (y + 1 < ny) tail = add(at + layer, cells, visited, queue, tail);
		}
		return tail;
	}

	private static int add(int at, boolean[] cells, boolean[] visited, int[] queue, int tail) {
		if (cells[at] && !visited[at]) { visited[at] = true; queue[tail++] = at; }
		return tail;
	}
}
