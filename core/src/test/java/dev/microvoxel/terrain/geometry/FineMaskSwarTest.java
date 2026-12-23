package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import dev.microvoxel.terrain.storage.TerrainFine;
import org.junit.jupiter.api.Test;

class FineMaskSwarTest {
	@Test
	void swarCoarseInscribedMajorityWholeAndIsCoarseMatchBruteForce() {
		Random rng = new Random(0xC0FFEE1234L);
		for (int trial = 0; trial < 200; trial++) {
			long[] layers = new long[8];
			for (int y = 0; y < 8; y++) {
				layers[y] = rng.nextLong();
			}
			long expectedCoarse = 0L, expectedInscribed = 0L, expectedMajority = 0L;
			boolean expectedIsCoarse = true;
			for (int qy = 0; qy < 4; qy++) {
				for (int qz = 0; qz < 4; qz++) {
					for (int qx = 0; qx < 4; qx++) {
						int count = 0;
						for (int dy = 0; dy < 2; dy++) {
							for (int dz = 0; dz < 2; dz++) {
								for (int dx = 0; dx < 2; dx++) {
									if ((layers[qy * 2 + dy] >>> ((qx * 2 + dx) + 8 * (qz * 2 + dz)) & 1L) != 0L) {
										count++;
									}
								}
							}
						}
						int qbit = QuarterMask.index(qx, qy, qz);
						if (count > 0) expectedCoarse |= 1L << qbit;
						if (count == 8) expectedInscribed |= 1L << qbit;
						if (count >= 4) expectedMajority |= 1L << qbit;
						if (count != 0 && count != 8) expectedIsCoarse = false;
					}
				}
			}
			assertEquals(expectedCoarse, TerrainFine.coarse(layers));
			assertEquals(expectedInscribed, TerrainFine.inscribedCoarse(layers, 0));
			assertEquals(expectedMajority, TerrainFine.majorityCoarse(layers, 0));
			assertEquals(expectedIsCoarse, TerrainFine.isCoarse(layers, 0));

			long qMask = rng.nextLong();
			long[] whole = TerrainFine.whole(qMask);
			assertTrue(TerrainFine.isCoarse(whole, 0));
			assertEquals(qMask, TerrainFine.coarse(whole));
			assertEquals(qMask, TerrainFine.inscribedCoarse(whole, 0));
			assertEquals(qMask, TerrainFine.majorityCoarse(whole, 0));
			assertNull(TerrainFine.of(whole));
		}
	}

	@Test
	void upDownPlaneSolidFacesAndRectangleMatchBruteForce() {
		Random rng = new Random(0xF14E5678L);
		for (int trial = 0; trial < 200; trial++) {
			int q16 = rng.nextInt(0x10000);
			long expectedUp = 0L;
			for (int qv = 0; qv < 4; qv++) {
				for (int qu = 0; qu < 4; qu++) {
					if ((q16 & (1 << (qu + 4 * qv))) != 0) {
						expectedUp |= 3L << (qu * 2 + 8 * (qv * 2)) | 3L << (qu * 2 + 8 * (qv * 2 + 1));
					}
				}
			}
			assertEquals(expectedUp, FineMask.up(q16));
			assertEquals(q16, FineMask.down(expectedUp));

			long plane = rng.nextLong();
			int expectedDown = 0;
			for (int qv = 0; qv < 4; qv++) {
				for (int qu = 0; qu < 4; qu++) {
					long four = 3L << (qu * 2 + 8 * (qv * 2)) | 3L << (qu * 2 + 8 * (qv * 2 + 1));
					if ((plane & four) == four) expectedDown |= 1 << (qu + 4 * qv);
				}
			}
			assertEquals(expectedDown, FineMask.down(plane));
		}

		// Exhaustively verify FineMask.rectangle for all valid (u, v, w, h)
		for (int v = 0; v < 8; v++) {
			for (int u = 0; u < 8; u++) {
				for (int h = 1; h <= 8 - v; h++) {
					for (int w = 1; w <= 8 - u; w++) {
						long expected = 0L;
						for (int dv = 0; dv < h; dv++) {
							for (int du = 0; du < w; du++) {
								expected |= 1L << ((u + du) + 8 * (v + dv));
							}
						}
						assertEquals(expected, FineMask.rectangle(u, v, w, h));
					}
				}
			}
		}

		// Verify QuarterMask.solidFaces and FineMask.solidFaces match boundary == FULL
		for (int trial = 0; trial < 200; trial++) {
			long q = rng.nextLong();
			// Randomly force some faces solid
			if (rng.nextBoolean()) q |= 0xFFFFL;
			if (rng.nextBoolean()) q |= 0x1111_1111_1111_1111L;
			int expected = 0;
			if (QuarterMask.boundary(q, 1, false) == 0xFFFF) expected |= QuarterMask.FACE_DOWN;
			if (QuarterMask.boundary(q, 1, true) == 0xFFFF) expected |= QuarterMask.FACE_UP;
			if (QuarterMask.boundary(q, 2, false) == 0xFFFF) expected |= QuarterMask.FACE_NORTH;
			if (QuarterMask.boundary(q, 2, true) == 0xFFFF) expected |= QuarterMask.FACE_SOUTH;
			if (QuarterMask.boundary(q, 0, false) == 0xFFFF) expected |= QuarterMask.FACE_WEST;
			if (QuarterMask.boundary(q, 0, true) == 0xFFFF) expected |= QuarterMask.FACE_EAST;
			assertEquals(expected, QuarterMask.solidFaces(q));

			long[] layers = TerrainFine.whole(q);
			assertEquals(expected, FineMask.solidFaces(layers, 0));
			layers[0] ^= 1L;
			int expectedFine = 0;
			if (FineMask.boundary(layers, 0, 1, false) == -1L) expectedFine |= QuarterMask.FACE_DOWN;
			if (FineMask.boundary(layers, 0, 1, true) == -1L) expectedFine |= QuarterMask.FACE_UP;
			if (FineMask.boundary(layers, 0, 2, false) == -1L) expectedFine |= QuarterMask.FACE_NORTH;
			if (FineMask.boundary(layers, 0, 2, true) == -1L) expectedFine |= QuarterMask.FACE_SOUTH;
			if (FineMask.boundary(layers, 0, 0, false) == -1L) expectedFine |= QuarterMask.FACE_WEST;
			if (FineMask.boundary(layers, 0, 0, true) == -1L) expectedFine |= QuarterMask.FACE_EAST;
			assertEquals(expectedFine, FineMask.solidFaces(layers, 0));
		}
	}

	@Test
	void forEachFaceCoversExactExposedFineCells() {
		Random rng = new Random(0xFACE8888L);
		long[] layers = new long[8];
		for (int y = 0; y < 8; y++) layers[y] = rng.nextLong();
		TerrainFine fine = TerrainFine.of(layers);
		assertNotNull(fine);
		long[] neighbors = new long[6];
		for (int i = 0; i < 6; i++) neighbors[i] = rng.nextLong();

		List<int[]> rects = new ArrayList<>();
		FineMask.forEachFace(fine, neighbors, (axis, positive, plane, u, v, w, h) ->
				rects.add(new int[] { axis, positive ? 1 : 0, plane, u, v, w, h }));
		assertFalse(rects.isEmpty());

		// Reconstruct exposed bitmask per (axis, side, coord) and compare with oracle
		long[][][] actual = new long[3][2][8];
		for (int[] r : rects) {
			int axis = r[0], side = r[1], coord = r[2] - side;
			long rect = FineMask.rectangle(r[3], r[4], r[5], r[6]);
			assertEquals(0L, actual[axis][side][coord] & rect, "Overlapping face rect");
			actual[axis][side][coord] |= rect;
		}
		for (int axis = 0; axis < 3; axis++) {
			for (int side = 0; side < 2; side++) {
				for (int coord = 0; coord < 8; coord++) {
					long plane = FineMask.plane(fine, axis, coord);
					int next = coord + (side == 1 ? 1 : -1);
					long blocker = (next >= 0 && next < 8) ? FineMask.plane(fine, axis, next) : neighbors[axis * 2 + side];
					assertEquals(plane & ~blocker, actual[axis][side][coord]);
				}
			}
		}
	}

	@Test
	void fineDualOrientationMinimizesRectanglesAndMatchesExactCoverage() {
		for (int bit = 0; bit < 64; bit++) {
			int u = bit & 7, v = bit >> 3;
			assertEquals(1L << (v + 8 * u), FineMask.transpose(1L << bit));
		}

		// Upscaled 8x8 shape where U-first needs 6 rects while V-first needs only 4 rects
		long vWins = FineMask.up(0xF6F4);
		assertEquals(vWins, FineMask.transpose(FineMask.transpose(vWins)));
		assertEquals(6, FineMask.countGreedy(vWins));
		assertEquals(4, FineMask.countGreedy(FineMask.transpose(vWins)));

		long[] layers = new long[8];
		layers[0] = vWins;
		int[] upRects = { 0 };
		long[] covered = { 0L };
		FineMask.forEachFace(layers, 0, -1L, null, (axis, positive, plane, u, v, w, h) -> {
			if (axis == 1 && positive && plane == 1) {
				upRects[0]++;
				long r = FineMask.rectangle(u, v, w, h);
				assertEquals(0L, covered[0] & r, "Overlapping fine rect");
				covered[0] |= r;
			}
		});
		assertEquals(vWins, covered[0]);
		assertEquals(4, upRects[0], "FineMask dual-orientation should pick 4 rects over 6");

		// Verify across 200 random fine shapes that every plane emits <= min(countU, countV) with exact coverage
		Random rng = new Random(0x51A7E88L);
		for (int trial = 0; trial < 200; trial++) {
			for (int y = 0; y < 8; y++) layers[y] = rng.nextLong();
			long[][][] actual = new long[3][2][8];
			int[][][] counts = new int[3][2][8];
			FineMask.forEachFace(layers, 0, -1L, null, (axis, positive, plane, u, v, w, h) -> {
				int side = positive ? 1 : 0;
				int coord = plane - side;
				long r = FineMask.rectangle(u, v, w, h);
				assertEquals(0L, actual[axis][side][coord] & r);
				actual[axis][side][coord] |= r;
				counts[axis][side][coord]++;
			});
			for (int axis = 0; axis < 3; axis++) {
				for (int side = 0; side < 2; side++) {
					for (int coord = 0; coord < 8; coord++) {
						long p = FineMask.plane(layers, 0, axis, coord);
						int next = coord + (side == 1 ? 1 : -1);
						long blocker = (next >= 0 && next < 8) ? FineMask.plane(layers, 0, axis, next) : 0L;
						long exposed = p & ~blocker;
						assertEquals(exposed, actual[axis][side][coord]);
						int expectedMin = Math.min(FineMask.countGreedy(exposed), FineMask.countGreedy(FineMask.transpose(exposed)));
						assertEquals(expectedMin, counts[axis][side][coord]);
					}
				}
			}
		}
	}
}
