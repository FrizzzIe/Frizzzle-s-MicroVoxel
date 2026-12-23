package dev.microvoxel.client.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.SectionPlaneMerger;
import org.junit.jupiter.api.Test;

final class SodiumZeroRebuildLodTest {
	@Test
	void tieredCommandsNeverExceedSevenAndSwitchBetweenDetailAndHalfLod() {
		int[] split = new int[TieredLodLayout.LENGTH];
		long baseVertex = 1000L;
		// Populate all 7 slices of REST, DETAIL, LEAVES, HALF_LOD plus all 3 shadow proxies
		for (int s = 0; s < 7; s++) {
			split[TieredLodLayout.OFF_REST + s] = 4 * (s + 1);
			split[TieredLodLayout.OFF_DETAIL + s] = 40 * (s + 1);
			split[TieredLodLayout.OFF_LEAVES + s] = 24 * (s + 1);
			split[TieredLodLayout.OFF_HALF_LOD + s] = 8 * (s + 1);
		}
		split[TieredLodLayout.OFF_HALF_PROXY] = 64;
		split[TieredLodLayout.OFF_LEAF_PROXY] = 32;
		split[TieredLodLayout.OFF_FAR_PROXY] = 16;

		long facingList = 0L;
		for (int s = 0; s < 7; s++) {
			facingList |= ((long) s) << (s * 8);
		}

		long[] starts = new long[16];
		long[] lens = new long[16];
		int[] modes = {
				TieredLodLayout.SEEN,
				TieredLodLayout.SEEN_HALF,
				TieredLodLayout.NEAR_SHADOW,
				TieredLodLayout.MID_SHADOW,
				TieredLodLayout.FAR_SHADOW
		};

		long restTotal = 0, detailTotal = 0, leavesTotal = 0, halfLodTotal = 0;
		for (int s = 0; s < 7; s++) {
			restTotal += split[TieredLodLayout.OFF_REST + s];
			detailTotal += split[TieredLodLayout.OFF_DETAIL + s];
			leavesTotal += split[TieredLodLayout.OFF_LEAVES + s];
			halfLodTotal += split[TieredLodLayout.OFF_HALF_LOD + s];
		}
		long detailBase = baseVertex + restTotal;
		long halfLodBase = detailBase + detailTotal + leavesTotal;

		// Exhaustively verify Sodium's 7-command/section MultiDrawBatch hard cap across all 128 masks & 5 modes
		for (int mode : modes) {
			for (boolean cull : new boolean[] {false, true}) {
				for (int mask = 0; mask < 128; mask++) {
					int n = TieredLodLayout.planCommands(
							split, 0, baseVertex, facingList, mask, cull, mode, starts, lens);
					assertTrue(n <= 7, "Exceeded 7 commands: mode=" + mode + " cull=" + cull + " mask=" + mask + " n=" + n);
					for (int i = 0; i < n; i++) {
						assertTrue(lens[i] > 0);
						assertTrue(starts[i] >= baseVertex);
					}
				}
			}
		}

		// Verify SEEN draws REST + DETAIL + LEAVES and skips HALF_LOD
		int nSeen = TieredLodLayout.planCommands(
				split, 0, baseVertex, facingList, 0x7F, true, TieredLodLayout.SEEN, starts, lens);
		long vertsSeen = sum(lens, nSeen);
		assertEquals(restTotal + detailTotal + leavesTotal, vertsSeen);

		// Verify SEEN_HALF draws ONLY REST + HALF_LOD (strictly skipping DETAIL + LEAVES) in 2 commands (all-visible)
		int nHalf = TieredLodLayout.planCommands(
				split, 0, baseVertex, facingList, 0x7F, true, TieredLodLayout.SEEN_HALF, starts, lens);
		assertEquals(2, nHalf);
		assertEquals(baseVertex, starts[0]);
		assertEquals(restTotal, lens[0]);
		assertEquals(halfLodBase, starts[1]);
		assertEquals(halfLodTotal, lens[1]);
		assertTrue(sum(lens, nHalf) < vertsSeen / 4, "HALF_LOD should drastically cut vertex count");

		// Verify SEEN_HALF gracefully falls back to REST + DETAIL + LEAVES when halfLodTotal == 0
		for (int s = 0; s < 7; s++) {
			split[TieredLodLayout.OFF_HALF_LOD + s] = 0;
		}
		int nFallback = TieredLodLayout.planCommands(
				split, 0, baseVertex, facingList, 0x7F, true, TieredLodLayout.SEEN_HALF, starts, lens);
		assertEquals(restTotal + detailTotal + leavesTotal, sum(lens, nFallback));
	}

	@Test
	void halfResolutionSectionPlaneMergerMergesAcrossBlockBoundaries() {
		SectionPlaneMerger merger = new SectionPlaneMerger(2);
		int light = SectionPlaneMerger.packLightKey(15, 0, false, false);
		// Place two adjacent 1/2-block top faces spanning block 0 cell u=1 and block 1 cell u=0
		merger.add(3, 0, 2, 0, 0, 1, 0, 1, 2, 1, light, SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V);
		merger.add(3, 0, 2, 1, 0, 0, 0, 1, 2, 1, light, SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V);
		int[] count = {0};
		int[] widths = {0};
		merger.flush((side, plane, gu, gv, w, h, payload) -> {
			count[0]++;
			widths[0] = w;
			assertEquals(1, gu);
			assertEquals(0, gv);
			assertEquals(2, h);
		});
		assertEquals(1, count[0], "Adjacent half-block faces should merge into 1 full-block quad");
		assertEquals(2, widths[0]);
		assertTrue(merger.isEmpty());
	}

	@Test
	void darkTerrainZeroRebuildFlagTogglesCleanly() {
		boolean prev = DarkTerrain.isZeroRebuildHalfLod();
		try {
			DarkTerrain.zeroRebuildHalfLod(true);
			assertTrue(DarkTerrain.isZeroRebuildHalfLod());
			DarkTerrain.zeroRebuildHalfLod(false);
			assertFalse(DarkTerrain.isZeroRebuildHalfLod());
		} finally {
			DarkTerrain.zeroRebuildHalfLod(prev);
		}
	}

	private static long sum(long[] arr, int n) {
		long s = 0;
		for (int i = 0; i < n; i++) s += arr[i];
		return s;
	}
}
