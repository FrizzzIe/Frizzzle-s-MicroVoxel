package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

final class SectionPlaneMergerTest {
	private record Rect(int side, int planeCoord, int gu, int gv, int w, int h, int payload) {}

	@Test
	void mergesAdjacentStripsAcrossBlockBoundaryUpToOneBlock() {
		SectionPlaneMerger merger = new SectionPlaneMerger(4);
		int light = SectionPlaneMerger.packLightKey(15, 0, false, false);
		int both = SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V;

		// Block (0, 0) has u=3 (1q), Block (1, 0) has u=0..2 (3q) -> combined width = 4q (1.0 block) -> 1 rect!
		merger.add(3, 5, 4, 0, 0, 3, 0, 1, 2, 1, light, both);
		merger.add(3, 5, 4, 1, 0, 0, 0, 3, 2, 1, light, both);

		List<Rect> out = new ArrayList<>();
		merger.flush((s, p, u, v, w, h, payload) -> out.add(new Rect(s, p, u, v, w, h, payload)));

		assertEquals(1, out.size());
		assertEquals(new Rect(3, 24, 3, 0, 4, 2, 1), out.get(0));
		assertTrue(merger.isGridClean());
	}

	@Test
	void neverExceedsOneBlockSpanEvenAcrossSixteenBlocks() {
		for (int cellsPerBlock : new int[] { 2, 4, 8 }) {
			SectionPlaneMerger merger = new SectionPlaneMerger(cellsPerBlock);
			int light = SectionPlaneMerger.packLightKey(15, 0, false, false);
			int both = SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V;
			for (int blkU = 0; blkU < 16; blkU++) {
				// Half-block strip in each block across all 16 blocks (total 16 rects -> should merge 2x into 8 rects)
				merger.add(3, 2, cellsPerBlock, blkU, 0, 0, 0, cellsPerBlock, cellsPerBlock / 2, 1, light, both);
			}
			List<Rect> out = new ArrayList<>();
			merger.flush((s, p, u, v, w, h, payload) -> out.add(new Rect(s, p, u, v, w, h, payload)));
			assertTrue(out.size() <= 16);
			for (Rect r : out) {
				assertTrue(r.w() >= 1 && r.w() <= cellsPerBlock, "Width exceeded 1 block: " + r);
				assertTrue(r.h() >= 1 && r.h() <= cellsPerBlock, "Height exceeded 1 block: " + r);
			}
			assertTrue(merger.isGridClean());
		}
	}

	@Test
	void respectsAxisLocksForVerticallyBandedSideFaces() {
		SectionPlaneMerger merger = new SectionPlaneMerger(4);
		int light = SectionPlaneMerger.packLightKey(15, 0, false, false);

		// Side 4 (NORTH, axis=2): U=X (unlocked), V=Y (locked) -> merges horizontally, NEVER crosses Y block boundary
		int horizOnly = SectionPlaneMerger.ALLOW_U;
		// Two blocks stacked vertically (blkV=0 y=3, blkV=1 y=0) AND two blocks side-by-side (blkU=0 x=3, blkU=1 x=0)
		merger.add(4, 1, 0, 0, 0, 3, 3, 1, 1, 7, light, horizOnly);
		merger.add(4, 1, 0, 1, 0, 0, 3, 1, 1, 7, light, horizOnly);
		merger.add(4, 1, 0, 0, 1, 3, 0, 1, 1, 7, light, horizOnly);
		merger.add(4, 1, 0, 1, 1, 0, 0, 1, 1, 7, light, horizOnly);

		List<Rect> out = new ArrayList<>();
		merger.flush((s, p, u, v, w, h, payload) -> out.add(new Rect(s, p, u, v, w, h, payload)));

		// Horizontal pairs merge (4 -> 2), vertical seam stays strictly uncrossed!
		assertEquals(2, out.size());
		for (Rect r : out) {
			assertEquals(2, r.w());
			assertEquals(1, r.h());
			assertEquals(r.gv() >> 2, (r.gv() + r.h() - 1) >> 2, "Locked V axis must not cross block boundary");
		}
		assertTrue(merger.isGridClean());
	}

	@Test
	void enforcesLightCompatibilityInSmoothAndFlatModes() {
		SectionPlaneMerger merger = new SectionPlaneMerger(4);
		int both = SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V;

		// Smooth mode: skyLight 15 vs 14 (diff 1, same AO band) -> merges 2 -> 1
		int l15 = SectionPlaneMerger.packLightKey(15, 0, false, false);
		int l14 = SectionPlaneMerger.packLightKey(14, 0, false, false);
		merger.add(3, 0, 4, 0, 0, 3, 0, 1, 2, 1, l15, both);
		merger.add(3, 0, 4, 1, 0, 0, 0, 1, 2, 1, l14, both);

		// Smooth mode: skyLight 15 vs 12 (diff 3) -> stays 2 rects
		int l12 = SectionPlaneMerger.packLightKey(12, 0, false, false);
		merger.add(3, 1, 4, 0, 0, 3, 0, 1, 2, 1, l15, both);
		merger.add(3, 1, 4, 1, 0, 0, 0, 1, 2, 1, l12, both);

		// Smooth mode: different AO occlusion band -> stays 2 rects
		int l15Occ = SectionPlaneMerger.packLightKey(15, 0, true, false);
		merger.add(3, 2, 4, 0, 0, 3, 0, 1, 2, 1, l15, both);
		merger.add(3, 2, 4, 1, 0, 0, 0, 1, 2, 1, l15Occ, both);

		// Flat lighting (exactOnly = true): skyLight 15 vs 14 -> MUST NOT merge (stays 2 rects)
		int f15 = SectionPlaneMerger.packLightKey(15, 0, false, true);
		int f14 = SectionPlaneMerger.packLightKey(14, 0, false, true);
		merger.add(3, 3, 4, 0, 0, 3, 0, 1, 2, 1, f15, both);
		merger.add(3, 3, 4, 1, 0, 0, 0, 1, 2, 1, f14, both);

		// Flat lighting (exactOnly = true): identical skyLight 15 -> merges 2 -> 1
		merger.add(3, 4, 4, 0, 0, 3, 0, 1, 2, 1, f15, both);
		merger.add(3, 4, 4, 1, 0, 0, 0, 1, 2, 1, f15, both);

		int[] perPlane = new int[5];
		merger.flush((s, p, u, v, w, h, payload) -> perPlane[(p - 1) >> 2]++);
		assertEquals(1, perPlane[0], "Smooth 1-level gradient should merge");
		assertEquals(2, perPlane[1], "Smooth 3-level jump must not merge");
		assertEquals(2, perPlane[2], "Different AO occlusion band must not merge");
		assertEquals(2, perPlane[3], "Flat mode must require exact light equality");
		assertEquals(1, perPlane[4], "Flat mode with identical light should merge");
		assertTrue(merger.isGridClean());
	}

	@Test
	void dualOrientationBeatsHorizontalFirstAcrossBlocks() {
		SectionPlaneMerger merger = new SectionPlaneMerger(4);
		int light = SectionPlaneMerger.packLightKey(15, 0, false, false);
		int both = SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V;

		// Two vertical strips spanning block V=0 (v=3) and block V=1 (v=0..2) at u=0 and u=2, bridged only at v=3
		// Vertical-first produces 3 rects (col u=0 height 4, col u=1 height 1, col u=2 height 4) vs horizontal-first 5 rects!
		merger.add(3, 0, 4, 0, 0, 0, 3, 3, 1, 1, light, both); // bridge across u=0..2 at v=3
		merger.add(3, 0, 4, 0, 1, 0, 0, 1, 3, 1, light, both); // col u=0 at v=4..6
		merger.add(3, 0, 4, 0, 1, 2, 0, 1, 3, 1, light, both); // col u=2 at v=4..6

		// Note: input is already 3 rects; add one extra split in col u=0 across block boundary so input is 4 -> 3!
		merger.reset();
		merger.add(3, 0, 4, 0, 0, 0, 2, 1, 2, 1, light, both); // u=0, v=2..3
		merger.add(3, 0, 4, 0, 0, 1, 3, 1, 1, 1, light, both); // u=1, v=3
		merger.add(3, 0, 4, 0, 0, 2, 2, 1, 2, 1, light, both); // u=2, v=2..3
		merger.add(3, 0, 4, 0, 1, 0, 0, 1, 2, 1, light, both); // u=0, v=4..5
		merger.add(3, 0, 4, 0, 1, 2, 0, 1, 2, 1, light, both); // u=2, v=4..5
		// Input = 5 rects. U-first merges v=2(2) + v=3(1) + v=4..5(2) = 5 rects (no gain); V-first merges u=0(1) + u=1(1) + u=2(1) = 3 rects!

		List<Rect> out = new ArrayList<>();
		merger.flush((s, p, u, v, w, h, payload) -> out.add(new Rect(s, p, u, v, w, h, payload)));
		assertEquals(3, out.size(), "Vertical-first dual orientation should collapse 5 input rects into 3");
		assertTrue(merger.isGridClean());
	}

	@Test
	void fineRectanglesCrossWordSeamsAndCappedPassesLeaveNoSeeds() {
		SectionPlaneMerger merger = new SectionPlaneMerger(8);
		List<Rect> out = new ArrayList<>();
		SectionPlaneMerger.RectConsumer collect = (s, p, u, v, w, h, id) -> out.add(new Rect(s, p, u, v, w, h, id));
		for (int side : new int[] { 3, 5 }) {
			// Split a square at both 63/64 seams. An isolated last cell makes both passes run.
			for (int x = 7; x <= 8; x++) {
				for (int y = 7; y <= 8; y++) {
					merger.add(side, 15, 8, x, y, x == 7 ? 4 : 0, y == 7 ? 4 : 0, 4, 4, 1, 15, 3);
				}
			}
			merger.add(side, 15, 8, 15, 15, 7, 7, 1, 1, 2, 15, 3);
			merger.flush(collect);
			assertEquals(List.of(new Rect(side, 128, 60, 60, 8, 8, 1),
					new Rect(side, 128, 127, 127, 1, 1, 2)), out);
			assertTrue(merger.isGridClean());
			out.clear();

			// No reduction, both passes stop before the last occupied cell. Preserve raw order.
			merger.add(side, 0, 1, 0, 0, 0, 0, 1, 1, 1, 15, 3);
			merger.add(side, 0, 1, 15, 15, 7, 7, 1, 1, 1, 15, 3);
			merger.flush(collect);
			assertEquals(List.of(new Rect(side, 1, 127, 127, 1, 1, 1), new Rect(side, 1, 0, 0, 1, 1, 1)), out);
			assertTrue(merger.isGridClean());
			out.clear();
		}
	}

	@Test
	void randomizedFuzzPreservesExactCoverageSpanLocksAndMonotonicity() {
		Random rng = new Random(0xC4055B10L);
		for (int cellsPerBlock : new int[] { 2, 4, 8 }) {
			SectionPlaneMerger merger = new SectionPlaneMerger(cellsPerBlock);
			int gridSize = 16 * cellsPerBlock;
			int shift = Integer.numberOfTrailingZeros(cellsPerBlock);

			for (int trial = 0; trial < 200; trial++) {
				int side = rng.nextInt(6);
				boolean positive = (side & 1) == 1;
				int blkAxis = rng.nextInt(16);
				int localPlane = positive ? 1 + rng.nextInt(cellsPerBlock) : rng.nextInt(cellsPerBlock);
				int expectedPlaneCoord = (blkAxis << shift) + localPlane;

				int[] expectedPayload = new int[gridSize * gridSize];
				int[] expectedLight = new int[gridSize * gridSize];
				int[] expectedFlags = new int[gridSize * gridSize];
				int inputCount = 0;

				// Populate 2..8 random nearby blocks in a 4x4 block neighborhood so cross-block merges happen frequently
				int baseBU = rng.nextInt(13);
				int baseBV = rng.nextInt(13);
				int blocks = 2 + rng.nextInt(10);
				boolean[] usedBlock = new boolean[16];
				boolean flatMode = rng.nextInt(5) == 0;
				int baseSl = 10 + rng.nextInt(6);

				for (int bi = 0; bi < blocks; bi++) {
					int du = rng.nextInt(4), dv = rng.nextInt(4);
					if (usedBlock[du * 4 + dv]) continue;
					usedBlock[du * 4 + dv] = true;
					int bu = baseBU + du, bv = baseBV + dv;

					int payload = 1 + rng.nextInt(3);
					int flags = payload == 1 ? (SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V)
							: payload == 2 ? SectionPlaneMerger.ALLOW_U : 0;
					int sl = dev.microvoxel.MathCompat.clamp(baseSl + rng.nextInt(3) - 1, 0, 15);
					int bl = rng.nextInt(3);
					boolean occ = rng.nextInt(6) == 0;
					int lightKey = SectionPlaneMerger.packLightKey(sl, bl, occ, flatMode);

					// Stamp 1..3 non-overlapping sub-rectangles inside this block
					boolean[] localUsed = new boolean[cellsPerBlock * cellsPerBlock];
					int subRects = 1 + rng.nextInt(3);
					for (int si = 0; si < subRects; si++) {
						int lu = rng.nextInt(cellsPerBlock);
						int lv = rng.nextInt(cellsPerBlock);
						int lw = 1 + rng.nextInt(cellsPerBlock - lu);
						int lh = 1 + rng.nextInt(cellsPerBlock - lv);
						boolean conflict = false;
						for (int y = lv; y < lv + lh && !conflict; y++) {
							for (int x = lu; x < lu + lw; x++) {
								if (localUsed[y * cellsPerBlock + x]) {
									conflict = true;
									break;
								}
							}
						}
						if (conflict) continue;
						for (int y = lv; y < lv + lh; y++) {
							for (int x = lu; x < lu + lw; x++) {
								localUsed[y * cellsPerBlock + x] = true;
								int gu = (bu << shift) + x;
								int gv = (bv << shift) + y;
								int cell = gv * gridSize + gu;
								expectedPayload[cell] = payload;
								expectedLight[cell] = lightKey;
								expectedFlags[cell] = flags;
							}
						}
						merger.add(side, blkAxis, localPlane, bu, bv, lu, lv, lw, lh, payload, lightKey, flags);
						inputCount++;
					}
				}

				if (inputCount == 0) {
					merger.reset();
					continue;
				}

				List<Rect> out = new ArrayList<>();
				merger.flush((s, p, u, v, w, h, payload) -> out.add(new Rect(s, p, u, v, w, h, payload)));

				assertTrue(merger.isGridClean(), "Scratch grid must be completely cleared after flush");
				assertTrue(out.size() <= inputCount, "Monotonicity violated: out=" + out.size() + " > in=" + inputCount);

				int[] covered = new int[gridSize * gridSize];
				for (Rect r : out) {
					assertEquals(side, r.side());
					assertEquals(expectedPlaneCoord, r.planeCoord());
					assertTrue(r.w() >= 1 && r.w() <= cellsPerBlock);
					assertTrue(r.h() >= 1 && r.h() <= cellsPerBlock);

					int seedCell = r.gv() * gridSize + r.gu();
					int seedLight = expectedLight[seedCell];
					int seedFlags = expectedFlags[seedCell];
					if ((seedFlags & SectionPlaneMerger.ALLOW_U) == 0) {
						assertEquals(r.gu() >> shift, (r.gu() + r.w() - 1) >> shift, "Locked U crossed block boundary");
					}
					if ((seedFlags & SectionPlaneMerger.ALLOW_V) == 0) {
						assertEquals(r.gv() >> shift, (r.gv() + r.h() - 1) >> shift, "Locked V crossed block boundary");
					}

					for (int y = r.gv(); y < r.gv() + r.h(); y++) {
						for (int x = r.gu(); x < r.gu() + r.w(); x++) {
							int cell = y * gridSize + x;
							assertEquals(r.payload(), expectedPayload[cell], "Wrong payload at (" + x + "," + y + ")");
							assertEquals(0, covered[cell], "Duplicate coverage at (" + x + "," + y + ")");
							assertTrue(SectionPlaneMerger.lightCompatible(seedLight, expectedLight[cell]),
									"Incompatible lights merged at (" + x + "," + y + ")");
							covered[cell] = r.payload();
						}
					}
				}

				for (int i = 0; i < covered.length; i++) {
					assertEquals(expectedPayload[i], covered[i], "Coverage mismatch at cell " + i);
				}
			}
		}
		assertFalse(SectionPlaneMerger.lightCompatible(
				SectionPlaneMerger.packLightKey(15, 0, false, false),
				SectionPlaneMerger.packLightKey(13, 0, false, false)));
	}
}
