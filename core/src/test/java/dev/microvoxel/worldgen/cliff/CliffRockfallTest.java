package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class CliffRockfallTest {
	private static final long SEED = java.util.stream.LongStream.range(0, 100)
			.filter(seed -> CliffRockfall.unit(seed, 0) <= 0.55).findFirst().orElseThrow();

	private static CliffRockfall.Ground wall(double thickness, double floor, double top) {
		return new CliffRockfall.Ground() {
			public double height(double x, double z) { return x >= 9 && x < 9 + thickness ? top : floor; }
			public boolean rock(double x, double y, double z) { return y < height(x, z); }
		};
	}

	@Test void sourceAndRunoutAreChosenTogetherAndStayInsideOneChunk() {
		List<CliffRockfall.Plan> plans = CliffRockfall.candidates(wall(100, 70, 100), SEED, 63, 320);
		assertFalse(plans.isEmpty());
		for (var p : plans) {
			assertEquals(-1, p.nx()); assertEquals(0, p.nz());
			assertTrue(p.contained()); assertTrue(p.bottom() > p.floor() + 3);
			assertTrue(p.scar(p.x() + 1, p.bottom() + 3, p.z()));
			assertTrue(p.fragment(p.x() - 3.7, p.floor() + 1, p.z(), 1) >= 0);
			assertFalse(p.scar(p.x() - 3.7, p.floor() + 1, p.z()));
		}
	}

	@Test void noPairIsPlannedForPlainsWetFeetThinRidgesOrInsufficientRoof() {
		assertTrue(CliffRockfall.candidates(wall(100, 70, 70), SEED, 63, 320).isEmpty());
		assertTrue(CliffRockfall.candidates(wall(100, 64, 100), SEED, 63, 320).isEmpty());
		assertTrue(CliffRockfall.candidates(wall(2, 70, 100), SEED, 63, 320).isEmpty());
		assertTrue(CliffRockfall.candidates(wall(100, 70, 82), SEED, 63, 320).isEmpty());
		assertTrue(CliffRockfall.candidates(wall(100, 300, 319), SEED, 63, 320).isEmpty());
	}

	@Test void irregularFootprintCannotProduceHalfAnEvent() {
		CliffRockfall.Ground holes = new CliffRockfall.Ground() {
			public double height(double x, double z) { return x >= 9 ? 100 : ((int) z % 2 == 0 ? 70 : 65); }
			public boolean rock(double x, double y, double z) { return y < height(x, z); }
		};
		assertTrue(CliffRockfall.candidates(holes, SEED, 63, 320).isEmpty());
	}

	@Test void planSelectionIsStableRegardlessOfOtherChunksOrPreviousQueries() {
		var expected = CliffRockfall.candidates(wall(100, 70, 100), SEED, 63, 320);
		for (long seed = 1; seed < 80; seed++) CliffRockfall.candidates(wall(100, 70, 100), seed, 63, 320);
		assertEquals(expected, CliffRockfall.candidates(wall(100, 70, 100), SEED, 63, 320));
	}

	@Test void allFourFaceDirectionsCanProduceTheSameCompletePair() {
		for (int rotation = 0; rotation < 4; rotation++) {
			final int r = rotation;
			CliffRockfall.Ground rotated = new CliffRockfall.Ground() {
				public double height(double x, double z) {
					double inward = switch (r) { case 0 -> x; case 1 -> z; case 2 -> 16 - x; default -> 16 - z; };
					return inward >= 9 ? 100 : 70;
				}
				public boolean rock(double x, double y, double z) { return y < height(x, z); }
			};
			assertFalse(CliffRockfall.candidates(rotated, SEED, 63, 320).isEmpty(), "missing direction " + r);
		}
	}

	@Test void rubbleColumnsStayConnectedToUnevenGroundAndHaveLargeQuietMasses() {
		var p = new CliffRockfall.Plan(8, 8, 70, 75, 1, 0, SEED);
		int[] volumes = new int[3];
		for (double x = 9; x < 15; x += 0.25) for (double z = 4; z < 12; z += 0.25) {
			boolean gap = false;
			for (double y = 68.375; y < 78; y += 0.25) {
				int fragment = p.fragment(x, y, z, 1.2);
				assertFalse(gap && fragment >= 0, "floating debris microcolumn");
				if (fragment < 0) gap = true; else volumes[fragment]++;
			}
		}
		assertTrue(volumes[0] > volumes[1] * 2 && volumes[1] > volumes[2]);
		assertTrue(volumes[2] > 100, "smallest fragment became voxel noise");
	}
}
