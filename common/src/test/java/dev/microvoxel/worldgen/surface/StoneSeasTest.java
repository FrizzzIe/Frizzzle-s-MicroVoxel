package dev.microvoxel.worldgen.surface;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class StoneSeasTest {
	private static final long[] SEEDS = { 0, 1, -1022150457L, 0x5DEECE66DL };

	/** How much of a wide land is of a sea at all, and how much is of the thick of one. */
	private static double[] covered(long seed, double share) {
		int any = 0, thick = 0, all = 0;
		for (int z = -6000; z < 6000; z += 24) {
			for (int x = -6000; x < 6000; x += 24) {
				double here = StoneSeas.share(seed, x + 0.5, z + 0.5, share);
				assertTrue(here >= 0 && here <= 1);
				any += here > 0 ? 1 : 0;
				thick += here >= 1 ? 1 : 0;
				all++;
			}
		}
		return new double[] { (double) any / all, (double) thick / all };
	}

	@Test
	void seasTakeAboutTheShareOfTheLandAskedFor() {
		for (long seed : SEEDS) {
			for (double share : new double[] { 0.07, 0.2, 0.5 }) {
				double[] covered = covered(seed, share);
				assertTrue(covered[0] > share * 0.6 && covered[0] < share * 1.5, seed + " " + share + " " + covered[0]);
				// Most of a sea is the thick of it, and the rest the edge that it thins out over.
				assertTrue(covered[1] > covered[0] * 0.4 && covered[1] < covered[0], seed + " " + share + " " + covered[1]);
			}
		}
	}

	@Test
	void noneOrAllOfTheLandCanBeAskedFor() {
		for (long seed : SEEDS) {
			for (int at = 0; at < 2000; at++) {
				assertEquals(0, StoneSeas.share(seed, at * 13.7, at * -7.3, 0));
				assertEquals(1, StoneSeas.share(seed, at * 13.7, at * -7.3, 1));
			}
		}
	}

	@Test
	void seasThinOutAtTheirEdgesAndAreWide() {
		for (long seed : SEEDS) {
			int runs = 0, within = 0;
			for (int z = -3000; z < 3000; z += 40) {
				double before = StoneSeas.share(seed, -3000, z, 0.07);
				boolean in = before > 0;
				for (int x = -2999; x < 3000; x++) {
					double here = StoneSeas.share(seed, x, z, 0.07);
					// Not from nothing to all of it within less than a stone's length.
					assertTrue(Math.abs(here - before) < 0.4, seed + " " + x + " " + z);
					if (here > 0) {
						within++;
						runs += in ? 0 : 1;
					}
					in = here > 0;
					before = here;
				}
			}
			// A line across a sea is some tens of blocks long, more often than not.
			assertTrue(runs > 0 && (double) within / runs > 40, seed + " " + (double) within / Math.max(1, runs));
		}
	}

	@Test
	void theSameWorldHasTheSameSeas() {
		assertEquals(StoneSeas.share(42, 1234.5, -987.25, 0.07), StoneSeas.share(42, 1234.5, -987.25, 0.07));
		boolean differs = false;
		for (int at = 0; at < 4000 && !differs; at++) {
			differs = StoneSeas.share(42, at * 9.1, at * 5.3, 0.3) != StoneSeas.share(43, at * 9.1, at * 5.3, 0.3);
		}
		assertTrue(differs);
	}
}
