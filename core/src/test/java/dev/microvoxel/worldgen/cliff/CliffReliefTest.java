package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.QuarterMask;

class CliffReliefTest {
	/** Terrain the density of which is an affine function of position, which the samples of a block give back exactly. */
	private record Plane(double alongX, double alongY, double alongZ, double atOrigin) {
		double at(double x, double y, double z) {
			return atOrigin + alongX * x + alongY * y + alongZ * z;
		}

		double[] samples(int blockX, int blockY, int blockZ) {
			double[] samples = new double[8];
			for (int bit = 0; bit < 8; bit++) {
				samples[bit] = at(blockX + ((bit & 1) == 0 ? 0.25 : 0.75), blockY + ((bit & 2) == 0 ? 0.25 : 0.75),
						blockZ + ((bit & 4) == 0 ? 0.25 : 0.75));
			}
			return samples;
		}
	}

	/** The quarter cells that are rock in a part of the world, counted in quarters from its lowest corner. */
	private static boolean[][][] rock(Plane plane, int fromX, int fromY, int fromZ, int sizeX, int sizeY, int sizeZ) {
		CliffRelief relief = new CliffRelief();
		boolean[][][] rock = new boolean[sizeX * 4][sizeY * 4][sizeZ * 4];
		for (int blockX = 0; blockX < sizeX; blockX++) {
			for (int blockY = 0; blockY < sizeY; blockY++) {
				for (int blockZ = 0; blockZ < sizeZ; blockZ++) {
					long mask = relief.mask(plane.samples(fromX + blockX, fromY + blockY, fromZ + blockZ), 0, fromX + blockX, fromY + blockY,
							fromZ + blockZ, 2, 2, 2, 2);
					for (int cell = 0; cell < 64; cell++) {
						rock[blockX * 4 + (cell & 3)][blockY * 4 + (cell >> 4)][blockZ * 4 + (cell >> 2 & 3)] = (mask >>> cell & 1) != 0;
					}
				}
			}
		}
		return rock;
	}

	@Test
	void reliefSetsInBetweenASteepFaceAndASheerOne() {
		assertEquals(0, CliffRelief.weight(1));
		assertEquals(0, CliffRelief.weight(2.5));
		assertEquals(1, CliffRelief.weight(3.5));
		assertEquals(1, CliffRelief.weight(Double.POSITIVE_INFINITY));
		double last = 0;
		for (double slope = 2.5; slope <= 3.5; slope += 0.05) {
			double weight = CliffRelief.weight(slope);
			assertTrue(weight >= last && weight <= 1, "slope " + slope);
			last = weight;
		}
		assertEquals(0, CliffRelief.weight(Double.NaN));
	}

	@Test
	void fineTextureDoesNotJumpWhenAnAlcoveOrPanelBegins() {
		for (double relief : new double[] {-3, -1, 0.5}) {
			double previous = CliffRelief.combinedRetreat(0, relief, 1);
			for (double macro = 0.0001; macro <= 2; macro += 0.0001) {
				double cut = CliffRelief.combinedRetreat(macro, relief, 1);
				assertTrue(Math.abs(cut - previous) < 0.001, "texture jumped at macro=" + macro);
				previous = cut;
			}
		}
	}

	@Test
	void reliefKeepsToHowFarTheFaceMayMove() {
		Set<Double> seen = new HashSet<>();
		for (CliffGeology.Kind kind : CliffGeology.Kind.values()) for (int i = 0; i < 5000; i++) {
			double relief = new CliffGeology(42, kind).relief(i * 0.37 - 900, i * 0.11 + 40, i * 0.23 - 300);
			assertTrue(relief >= -CliffRelief.CARVE && relief <= CliffRelief.REACH, "relief " + relief);
			assertTrue(Double.isFinite(relief));
			seen.add(relief);
		}
		assertTrue(seen.size() >= 5, "relief takes " + seen);
	}

	@Test
	void groundThatIsNotSteepIsLeftAsItsDensityHasIt() {
		CliffRelief relief = new CliffRelief();
		Plane[] planes = { new Plane(0, -1, 0, 70.4), new Plane(-0.7, -1, 0.5, 71.3), new Plane(0.8, -1, -0.7, 60.2) };
		for (Plane plane : planes) {
			for (int block = 0; block < 400; block++) {
				int x = block % 5 - 2, y = 68 + block / 5 % 6, z = block / 30 - 6;
				double[] samples = plane.samples(x, y, z);
				assertFalse(CliffRelief.reaches(samples, 0));
				long expected = 0;
				for (int cell = 0; cell < 64; cell++) {
					if (plane.at(x + 0.125 + 0.25 * (cell & 3), y + 0.125 + 0.25 * (cell >> 4), z + 0.125 + 0.25 * (cell >> 2 & 3)) > 0) {
						expected |= 1L << cell;
					}
				}
				assertEquals(expected, relief.mask(samples, 0, x, y, z, 2, 2, 2, 2));
			}
		}
	}

	@Test
	void aSheerFaceIsBrokenUpWithinItsBounds() {
		// Rock to the west of x = 8.5, a block to the block.
		Plane wall = new Plane(-1, 0, 0, 8.5);
		boolean[][][] rock = rock(wall, 6, 60, 0, 5, 12, 12);
		Set<Integer> fronts = new HashSet<>();
		for (int y = 0; y < rock[0].length; y++) {
			for (int z = 0; z < rock[0][0].length; z++) {
				int front = -1;
				for (int x = 0; x < rock.length; x++) {
					double depth = 8.5 - (6 + 0.125 + 0.25 * x);
					if (depth >= CliffRelief.CARVE * 0.35) {
						assertTrue(rock[x][y][z], "rock deep in the face");
					} else if (depth <= -CliffRelief.REACH) {
						assertFalse(rock[x][y][z], "open far from the face");
					}
					if (rock[x][y][z]) {
						// Nothing stands in the air: all of it reaches back into the face.
						assertTrue(x == 0 || rock[x - 1][y][z], "held at " + x + ", " + y + ", " + z);
						front = x;
					}
				}
				fronts.add(front);
			}
		}
		assertTrue(fronts.size() >= 2 && fronts.size() <= 7, "quiet shallow texture stands at " + fronts);
	}

	@Test
	void whatStandsOutOfAFaceThatLooksBetweenTheAxesIsHeldToo() {
		Plane wall = new Plane(-1, -0.2, -0.8, 30.3);
		boolean[][][] rock = rock(wall, 4, 60, 4, 16, 6, 16);
		int changed = 0;
		for (int x = 4; x < rock.length; x++) {
			for (int y = 0; y < rock[0].length; y++) {
				for (int z = 4; z < rock[0][0].length; z++) {
					boolean plain = wall.at(4 + 0.125 + 0.25 * x, 60 + 0.125 + 0.25 * y, 4 + 0.125 + 0.25 * z) > 0;
					if (rock[x][y][z] != plain) {
						changed++;
					}
					if (rock[x][y][z]) {
						assertTrue(rock[x - 1][y][z] || rock[x][y][z - 1], "held at " + x + ", " + y + ", " + z);
					}
				}
			}
		}
		assertTrue(changed > 100, changed + " cells differ");
	}

	@Test
	void nothingIsBroughtOutOfAFaceThatIsNotKnownToBeThere() {
		// Open all through the block, with rock a little way to the west if the density goes on as it does here.
		Plane wall = new Plane(-1, 0, 0, 8.1);
		CliffRelief relief = new CliffRelief();
		int known = 0;
		for (int block = 0; block < 600; block++) {
			int y = 60 + block % 30, z = block / 30;
			double[] samples = wall.samples(8, y, z);
			assertTrue(CliffRelief.reaches(samples, 0));
			assertEquals(0, relief.mask(samples, 0, 8, y, z, 0, 3, 3, 0));
			if (relief.mask(samples, 0, 8, y, z, 1, 2, 3, 0) != 0) {
				known++;
			}
		}
		assertTrue(known > 0, known + " blocks have rock brought out into them from the block to the west");
	}

	@Test
	void erosionOnOpposingFacesLeavesThinRidgesContinuous() {
		CliffEnvelope envelope = new CliffEnvelope((x, y, z) -> 0.625 - Math.abs(x), 1, 1);
		int changed = 0;
		for (CliffGeology.Kind kind : CliffGeology.Kind.values()) {
			CliffRelief protectedRelief = new CliffRelief(42, kind, envelope);
			CliffRelief original = new CliffRelief(42, kind);
			for (int y = 60; y < 76; y++) for (int z = -8; z < 8; z++) for (int x = -1; x <= 0; x++) {
				Plane face = new Plane(x < 0 ? 1 : -1, 0, 0, 0.625);
				double[] samples = face.samples(x, y, z);
				long mask = protectedRelief.mask(samples, 0, x, y, z, 2, 2, 2, 2);
				long before = original.mask(samples, 0, x, y, z, 2, 2, 2, 2);
				if (mask != before) changed++;
				for (int qy = 0; qy < 4; qy++) for (int qz = 0; qz < 4; qz++) {
					int qx = x < 0 ? 3 : 0;
					assertTrue((mask & 1L << QuarterMask.index(qx, qy, qz)) != 0,
							kind + " broke the central core at " + x + "," + y + "," + z);
				}
			}
		}
		assertTrue(changed > 100, "fixture failed to exercise protection");
	}

	@Test
	void aBlockIsTheSameWheneverItIsAsked() {
		Plane wall = new Plane(0.3, 0.1, 1.2, -20.1);
		CliffRelief first = new CliffRelief(), second = new CliffRelief();
		for (int block = 0; block < 300; block++) {
			int x = block % 7 - 3, y = 90 + block / 7 % 5, z = 15 + block / 35 % 4;
			double[] samples = wall.samples(x, y, z);
			long mask = first.mask(samples, 0, x, y, z, 2, 2, 2, 2);
			// The other has asked nothing before, and this one a great deal.
			assertEquals(mask, second.mask(samples, 0, x, y, z, 2, 2, 2, 2));
			assertEquals(mask, first.mask(samples, 0, x, y, z, 2, 2, 2, 2));
			if (!CliffRelief.reaches(samples, 0)) {
				assertTrue(mask == 0 || mask == QuarterMask.FULL, "a block the relief does not reach is whole or open");
			}
			second = new CliffRelief();
		}
	}
}
