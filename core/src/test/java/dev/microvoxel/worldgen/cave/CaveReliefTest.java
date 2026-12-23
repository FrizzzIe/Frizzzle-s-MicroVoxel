package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class CaveReliefTest {
	/** How high the cells of the noise are, the lowest blocks of which know of no others. */
	private static final int CELL = 8;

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

		long occupancy(int blockX, int blockY, int blockZ) {
			long mask = 0;
			for (int cell = 0; cell < 64; cell++) {
				if (at(blockX + 0.125 + 0.25 * (cell & 3), blockY + 0.125 + 0.25 * (cell >> 4), blockZ + 0.125 + 0.25 * (cell >> 2 & 3)) > 0) {
					mask |= 1L << cell;
				}
			}
			return mask;
		}
	}

	private static CaveRelief under(int surface) {
		CaveRelief relief = new CaveRelief();
		relief.surface(surface, surface, surface, surface, 4);
		return relief;
	}

	/** A block's rock as the cell of the noise that it is in has it, which is the height of this one. */
	private static long mask(CaveRelief relief, Plane plane, int x, int y, int z) {
		int inCell = Math.floorMod(y, CELL);
		return relief.mask(plane.samples(x, y, z), 0, x, y, z, Math.floorMod(x, 4), Math.floorMod(z, 4), inCell > 0 ? (inCell - 1) * 4 : 0,
				inCell > 0 ? (CELL - 1 - inCell) * 4 : 0);
	}

	/** The quarter cells that are rock in a part of the world, counted in quarters from its lowest corner. */
	private static boolean[][][] rock(CaveRelief relief, Plane plane, int fromX, int fromY, int fromZ, int sizeX, int sizeY, int sizeZ) {
		boolean[][][] rock = new boolean[sizeX * 4][sizeY * 4][sizeZ * 4];
		for (int blockX = 0; blockX < sizeX; blockX++) {
			for (int blockY = 0; blockY < sizeY; blockY++) {
				for (int blockZ = 0; blockZ < sizeZ; blockZ++) {
					long mask = mask(relief, plane, fromX + blockX, fromY + blockY, fromZ + blockZ);
					for (int cell = 0; cell < 64; cell++) {
						rock[blockX * 4 + (cell & 3)][blockY * 4 + (cell >> 4)][blockZ * 4 + (cell >> 2 & 3)] = (mask >>> cell & 1) != 0;
					}
				}
			}
		}
		return rock;
	}

	@Test
	void reliefFadesOutAsAFaceGetsSteepAndTowardsTheSurface() {
		assertEquals(1, CaveRelief.level(0));
		assertEquals(1, CaveRelief.level(0.8));
		assertEquals(0, CaveRelief.level(1.2));
		assertEquals(0, CaveRelief.level(Double.POSITIVE_INFINITY));
		assertEquals(0, CaveRelief.deep(-30));
		assertEquals(0, CaveRelief.deep(8));
		assertEquals(1, CaveRelief.deep(12));
		assertEquals(1, CaveRelief.deep(200));
		double level = 1, deep = 0;
		for (double step = 0; step <= 20; step += 0.05) {
			assertTrue(CaveRelief.level(step) <= level && CaveRelief.level(step) >= 0, "slope " + step);
			assertTrue(CaveRelief.deep(step) >= deep && CaveRelief.deep(step) <= 1, "depth " + step);
			level = CaveRelief.level(step);
			deep = CaveRelief.deep(step);
		}
	}

	@Test
	void mostOfACaveIsLeftAsItIs() {
		Set<Double> floors = new HashSet<>(), roofs = new HashSet<>();
		int moved = 0, total = 200000;
		for (int i = 0; i < total; i++) {
			boolean floor = (i & 1) == 0;
			double relief = CaveRelief.relief(i % 900 * 0.25 + 0.125 - 300, i % 11 * 2.7 - 40, i / 900 * 0.25 + 0.125 + 70, floor);
			assertTrue(relief >= -CaveRelief.CARVE && relief <= CaveRelief.REACH, "relief " + relief);
			if (relief != 0) {
				moved++;
			}
			(floor ? floors : roofs).add(Math.rint(relief * 4) / 4 + 0.0);
		}
		assertTrue(moved > total / 20 && moved < total / 3, moved + " of " + total + " places are moved");
		assertTrue(floors.contains(-0.25) && floors.contains(0.25) && floors.contains(0.5) && floors.contains(0.75), "floors are moved by " + floors);
		assertTrue(roofs.contains(-0.5) && roofs.contains(-0.25) && roofs.contains(0.25) && roofs.contains(0.75), "roofs are moved by " + roofs);
	}

	@Test
	void whatHangsFromTheRoofIsOverWhatStandsOnTheFloor() {
		int hanging = 0, under = 0;
		for (int i = 0; i < 400000; i++) {
			double x = i % 800 * 0.25 + 0.125, z = i / 800 * 0.25 + 0.125 - 60;
			// The same height for both: how rough a place is changes with that.
			if (CaveRelief.relief(x, 10, z, false) == 0.75 && CaveRelief.relief(x + 0.25, 10, z, false) >= 0.25) {
				hanging++;
				if (CaveRelief.relief(x, 10, z, true) >= 0.5) {
					under++;
				}
			}
		}
		assertTrue(hanging > 20, hanging + " places have rock hanging");
		assertTrue(under > hanging / 3 && under < hanging, under + " of " + hanging + " have rock standing under it");
	}

	@Test
	void groundNearTheSurfaceIsLeftAsItsDensityHasIt() {
		Plane floor = new Plane(0.1, -1, 0.05, 20.4);
		CaveRelief shallow = under(24), deep = under(80);
		int reached = 0;
		for (int block = 0; block < 2000; block++) {
			int x = block % 20, y = 17 + block / 20 % 5, z = block / 100;
			double[] samples = floor.samples(x, y, z);
			assertFalse(shallow.reaches(samples, 0, y));
			assertEquals(floor.occupancy(x, y, z), mask(shallow, floor, x, y, z));
			assertFalse(shallow.touched());
			if (deep.reaches(samples, 0, y)) {
				reached++;
			} else {
				assertEquals(floor.occupancy(x, y, z), mask(deep, floor, x, y, z));
				assertFalse(deep.touched(), "a block the relief does not reach has nothing moved");
			}
		}
		assertTrue(reached > 300, reached + " blocks are reached far under the surface");
	}

	@Test
	void wallsAreLeftToTheCliffs() {
		Plane[] walls = { new Plane(-1, 0, 0, 8.4), new Plane(-1, -0.5, 0.6, 13.3), new Plane(0.9, 0.6, 0, -2.7) };
		CaveRelief relief = under(200);
		for (Plane wall : walls) {
			for (int block = 0; block < 1500; block++) {
				int x = block % 15, y = block / 15 % 10 - 5, z = block / 150;
				assertEquals(wall.occupancy(x, y, z), mask(relief, wall, x, y, z));
				assertFalse(relief.touched());
			}
		}
	}

	@Test
	void aFloorIsUnevenInPlacesAndNothingOnItIsInTheAir() {
		for (Plane floor : new Plane[] { new Plane(0, -1, 0, 20.4), new Plane(0.4, -1.3, -0.3, 31.7), new Plane(-0.02, -0.4, 0.05, 9.1) }) {
			boolean[][][] rock = rock(under(300), floor, 0, 12, 0, 40, 16, 40);
			int moved = 0, columns = 0;
			Set<Double> heights = new HashSet<>();
			for (int x = 0; x < rock.length; x++) {
				for (int z = 0; z < rock[0][0].length; z++) {
					double face = -floor.at(0.125 + 0.25 * x, 12, 0.125 + 0.25 * z) / floor.alongY;
					if (face < 1 || face > 15) {
						continue;
					}
					columns++;
					int top = -1;
					for (int y = 0; y < rock[0].length; y++) {
						double depth = face - (0.125 + 0.25 * y);
						if (depth >= CaveRelief.CARVE) {
							assertTrue(rock[x][y][z], "rock deep under the floor");
						} else if (depth <= -CaveRelief.REACH) {
							assertFalse(rock[x][y][z], "open far over the floor");
						}
						if (rock[x][y][z]) {
							assertTrue(y == 0 || rock[x][y - 1][z], "held at " + x + ", " + y + ", " + z);
							top = y;
						}
					}
					double height = Math.rint((0.25 * (top + 1) - face) * 4) / 4 + 0.0;
					heights.add(height);
					if (height != 0 && Math.abs(0.25 * (top + 1) - face) > 0.13) {
						moved++;
					}
				}
			}
			assertTrue(heights.size() >= 5, "the floor is moved by " + heights);
			assertTrue(moved > columns / 25 && moved < columns / 3, moved + " of " + columns + " columns of " + floor + " are moved");
		}
	}

	@Test
	void whatHangsFromARoofReachesBackToIt() {
		for (Plane roof : new Plane[] { new Plane(0, 1, 0, -20.6), new Plane(-0.3, 1.1, 0.5, -30.2) }) {
			boolean[][][] rock = rock(under(300), roof, 0, 12, 0, 40, 16, 40);
			Set<Double> heights = new HashSet<>();
			for (int x = 0; x < rock.length; x++) {
				for (int z = 0; z < rock[0][0].length; z++) {
					double face = -roof.at(0.125 + 0.25 * x, 12, 0.125 + 0.25 * z) / roof.alongY;
					if (face < 1 || face > 15) {
						continue;
					}
					int bottom = rock[0].length;
					for (int y = rock[0].length - 1; y >= 0; y--) {
						double depth = 0.125 + 0.25 * y - face;
						if (depth >= CaveRelief.CARVE) {
							assertTrue(rock[x][y][z], "rock deep over the roof");
						} else if (depth <= -CaveRelief.REACH) {
							assertFalse(rock[x][y][z], "open far under the roof");
						}
						if (rock[x][y][z]) {
							assertTrue(y == rock[0].length - 1 || rock[x][y + 1][z], "held at " + x + ", " + y + ", " + z);
							bottom = y;
						}
					}
					heights.add(Math.rint((face - 0.25 * bottom) * 4) / 4 + 0.0);
				}
			}
			assertTrue(heights.size() >= 5, "the roof is moved by " + heights);
		}
	}

	@Test
	void nothingIsBroughtOutOfAFloorOrARoofThatIsNotKnownToBeThere() {
		// A floor and a roof a little outside the blocks that are asked after, which are open all through.
		Plane floor = new Plane(0, -1, 0, 15.95), roof = new Plane(0, 1, 0, -17.05);
		CaveRelief relief = under(300);
		int known = 0;
		for (int block = 0; block < 6400; block++) {
			int x = block % 80, z = block / 80;
			assertEquals(0, relief.mask(floor.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 0, 0));
			assertEquals(0, relief.mask(roof.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 0, 0));
			assertEquals(0, relief.mask(floor.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 0, 8));
			assertEquals(0, relief.mask(roof.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 8, 0));
			if (relief.mask(floor.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 4, 0) != 0) {
				known++;
			}
			if (relief.mask(roof.samples(x, 16, z), 0, x, 16, z, x & 3, z & 3, 0, 4) != 0) {
				known++;
			}
		}
		assertTrue(known > 100, known + " blocks have rock brought out into them from the block under or over them");
	}

	@Test
	void aBlockIsTheSameWheneverItIsAsked() {
		Plane floor = new Plane(0.2, -0.9, 0.1, 3.3);
		CaveRelief first = under(120), second = under(120);
		for (int block = 0; block < 3000; block++) {
			int x = block % 30 - 10, y = block / 30 % 5 + 1, z = block / 150 + 40;
			long mask = mask(first, floor, x, y, z);
			boolean touched = first.touched();
			// The other has asked nothing before, and this one a great deal.
			assertEquals(mask, mask(second, floor, x, y, z));
			assertEquals(touched, second.touched());
			assertEquals(mask, mask(first, floor, x, y, z));
			second = under(120);
		}
	}
}
