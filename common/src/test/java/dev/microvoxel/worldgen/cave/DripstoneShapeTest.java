package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import dev.microvoxel.worldgen.feature.TreeShape;

class DripstoneShapeTest {
	/** How high the cave is, from the lowest that its floor is to the highest that its roof is, in cells. */
	private static final int HIGH = 60;
	/** The thicknesses that stones are of, from a straw to the greatest. */
	private static final double[] RADII = { 0.5, 0.8, 1.2, 1.7, 2.4, 3.5, 5, 7.5, 11, 16, 24 };

	private record Cell(int x, int y, int z) {
	}

	/** A cave whose floor and roof are uneven, as those are that stones are grown out of. */
	private record Cave(long seed) implements DripstoneShape.Rock {
		int floor(int x, int z) {
			return (int) Math.floor(2 + 2 * Math.sin(x * 0.31 + seed) + 1.5 * Math.cos(z * 0.43 + seed * 0.7));
		}

		int roof(int x, int z) {
			return HIGH - (int) Math.floor(2 + 2 * Math.cos(x * 0.37 + seed * 1.3) + 1.5 * Math.sin(z * 0.29 + seed));
		}

		@Override
		public boolean at(int x, int y, int z) {
			return y < floor(x, z) || y > roof(x, z);
		}
	}

	private static Set<Cell> cells(DripstoneShape shape) {
		Set<Cell> cells = new HashSet<>();
		for (Long2LongMap.Entry entry : shape.cells().long2LongEntrySet()) {
			long block = entry.getLongKey();
			assertNotEquals(0, entry.getLongValue());
			for (int cell = 0; cell < 64; cell++) {
				if ((entry.getLongValue() >>> cell & 1) != 0) {
					cells.add(new Cell(TreeShape.blockX(block) * 4 + (cell & 3), TreeShape.blockY(block) * 4 + (cell >> 4), TreeShape.blockZ(block) * 4 + (cell >> 2 & 3)));
				}
			}
		}
		return cells;
	}

	/**
	 * Whether all of what was grown is held by the rock: each cell of it is in the rock, or side by side with a cell
	 * of the rock, or with one that is held. Cells that are only corner to corner with the rest are taken from the
	 * world as it is generated, as rock that nothing holds.
	 */
	private static void assertHeld(Cave cave, Set<Cell> cells, String which) {
		Set<Cell> left = new HashSet<>(cells);
		ArrayDeque<Cell> queue = new ArrayDeque<>();
		for (Cell cell : cells) {
			if (cave.at(cell.x, cell.y, cell.z) || cave.at(cell.x, cell.y + 1, cell.z) || cave.at(cell.x, cell.y - 1, cell.z)
					|| cave.at(cell.x + 1, cell.y, cell.z) || cave.at(cell.x - 1, cell.y, cell.z) || cave.at(cell.x, cell.y, cell.z + 1) || cave.at(cell.x, cell.y, cell.z - 1)) {
				left.remove(cell);
				queue.add(cell);
			}
		}
		assertFalse(queue.isEmpty(), which + " is not at the rock");
		while (!queue.isEmpty()) {
			Cell cell = queue.poll();
			for (int side = 0; side < 6; side++) {
				int step = (side & 1) * 2 - 1;
				Cell next = new Cell(cell.x + (side >> 1 == 0 ? step : 0), cell.y + (side >> 1 == 1 ? step : 0), cell.z + (side >> 1 == 2 ? step : 0));
				if (left.remove(next)) {
					queue.add(next);
				}
			}
		}
		assertTrue(left.isEmpty(), which + " has " + left.size() + " cells that nothing holds");
	}

	@Test
	void aStoneThatHangsIsHeldByTheRoofAndIsNoLongerThanItIsToBe() {
		for (DripstoneShape.Hang hang : DripstoneShape.Hang.values()) {
			for (double radius : RADII) {
				for (long seed = 0; seed < 40; seed++) {
					Cave cave = new Cave(seed);
					int x = (int) (seed * 7 % 23) - 11, z = (int) (seed * 5 % 19) - 9, roof = cave.roof(x, z);
					int length = radius < 0.75 ? 3 + (int) (seed % 10) : (int) (radius * (hang.least + (hang.most - hang.least) * (seed % 7) / 6.0)) + 1;
					length = Math.min(length, roof - cave.floor(x, z) - 1);
					DripstoneShape shape = new DripstoneShape(cave);
					shape.stalactite(seed * 31 + 5, hang, x, roof, z, length, radius, seed * 0.41);
					String which = hang + " " + radius + " " + seed;
					Set<Cell> cells = cells(shape);
					assertHeld(cave, cells, which);
					int lowest = Integer.MAX_VALUE;
					for (Cell cell : cells) {
						lowest = Math.min(lowest, cell.y);
					}
					assertEquals(roof - length + 1, lowest, which);
					// It comes to a point: the lowest of it is no more than a few cells.
					int low = lowest;
					long tip = cells.stream().filter(cell -> cell.y == low).count();
					assertTrue(tip <= 4, which + " is " + tip + " cells at its tip");
				}
			}
		}
	}

	@Test
	void aStoneThatStandsIsHeldByTheFloorAndIsNoHigherThanItIsToBe() {
		for (DripstoneShape.Stand stand : DripstoneShape.Stand.values()) {
			for (double radius : RADII) {
				for (long seed = 0; seed < 40; seed++) {
					Cave cave = new Cave(seed);
					int x = (int) (seed * 7 % 23) - 11, z = (int) (seed * 5 % 19) - 9, floor = cave.floor(x, z);
					int height = Math.max(2, (int) (radius * (stand.least + (stand.most - stand.least) * (seed % 7) / 6.0)));
					height = Math.min(height, cave.roof(x, z) - floor - 1);
					DripstoneShape shape = new DripstoneShape(cave);
					shape.stalagmite(seed * 31 + 5, stand, x, floor, z, height, radius, seed * 0.41);
					String which = stand + " " + radius + " " + seed;
					Set<Cell> cells = cells(shape);
					assertHeld(cave, cells, which);
					int highest = Integer.MIN_VALUE;
					for (Cell cell : cells) {
						highest = Math.max(highest, cell.y);
					}
					assertEquals(floor + height - 1, highest, which);
				}
			}
		}
	}

	@Test
	void aPillarIsHeldAndGoesFromTheFloorToTheRoof() {
		for (double radius : RADII) {
			for (long seed = 0; seed < 40; seed++) {
				Cave cave = new Cave(seed);
				int x = (int) (seed * 7 % 23) - 11, z = (int) (seed * 5 % 19) - 9, floor = cave.floor(x, z), roof = cave.roof(x, z);
				DripstoneShape shape = new DripstoneShape(cave);
				shape.column(seed * 31 + 5, x, floor, roof, z, radius, seed * 0.41);
				String which = "column " + radius + " " + seed;
				Set<Cell> cells = cells(shape);
				assertHeld(cave, cells, which);
				for (int y = floor; y <= roof; y++) {
					int at = y;
					assertTrue(cells.stream().anyMatch(cell -> cell.y == at), which + " has nothing at " + y);
				}
			}
		}
	}

	@Test
	void aCurtainIsHeldByTheRoofAllAlongIt() {
		for (long seed = 0; seed < 200; seed++) {
			Cave cave = new Cave(seed);
			int x = (int) (seed * 7 % 23) - 11, z = (int) (seed * 5 % 19) - 9, roof = cave.roof(x, z);
			int length = 8 + (int) (seed % 18), drop = 3 + (int) (seed % 8);
			DripstoneShape shape = new DripstoneShape(cave);
			shape.curtain(seed * 31 + 5, x, roof, z, seed * 0.41, length, drop);
			String which = "curtain " + seed;
			Set<Cell> cells = cells(shape);
			assertTrue(cells.size() >= length, which + " is of " + cells.size() + " cells");
			assertHeld(cave, cells, which);
			for (Cell cell : cells) {
				assertFalse(cave.at(cell.x, cell.y, cell.z), which + " is in the rock at " + cell);
				assertTrue(cave.roof(cell.x, cell.z) - cell.y < drop, which + " hangs too far at " + cell);
			}
		}
	}

	@Test
	void stonesThatAreInEachOthersWayAreOneAndAreHeld() {
		for (long seed = 0; seed < 60; seed++) {
			Cave cave = new Cave(seed);
			DripstoneShape shape = new DripstoneShape(cave);
			for (int stone = 0; stone < 12; stone++) {
				int x = (int) ((seed * 7 + stone * 11) % 31) - 15, z = (int) ((seed * 5 + stone * 13) % 29) - 14;
				double radius = RADII[(int) ((seed + stone * 3) % 8)];
				DripstoneShape.Hang hang = DripstoneShape.Hang.values()[stone % 3];
				DripstoneShape.Stand stand = DripstoneShape.Stand.values()[stone % 4];
				shape.stalactite(seed * 131 + stone, hang, x, cave.roof(x, z), z, (int) (radius * hang.least) + 2, radius, seed * 0.2);
				shape.stalagmite(seed * 137 + stone, stand, x, cave.floor(x, z), z, Math.max(2, (int) (radius * stand.least * 1.3)), radius * 1.3, seed * 0.2);
			}
			assertHeld(cave, cells(shape), "cave " + seed);
		}
	}

	@Test
	void aStoneIsTheSameForTheSameSeedAndNotForAnother() {
		Cave cave = new Cave(3);
		Set<Set<Cell>> hung = new HashSet<>(), stood = new HashSet<>(), pillars = new HashSet<>(), curtains = new HashSet<>();
		for (long seed = 0; seed < 30; seed++) {
			for (int again = 0; again < 2; again++) {
				DripstoneShape hangs = new DripstoneShape(cave), stands = new DripstoneShape(cave), pillar = new DripstoneShape(cave), curtain = new DripstoneShape(cave);
				hangs.stalactite(seed, DripstoneShape.Hang.CONE, 1, cave.roof(1, 2), 2, 30, 6, 0.6);
				stands.stalagmite(seed, DripstoneShape.Stand.PLATES, 1, cave.floor(1, 2), 2, 30, 6, 0.6);
				pillar.column(seed, 1, cave.floor(1, 2), cave.roof(1, 2), 2, 6, 0.6);
				curtain.curtain(seed, 1, cave.roof(1, 2), 2, 0.6, 20, 7);
				assertEquals(again == 0, hung.add(cells(hangs)), "hangs " + seed);
				assertEquals(again == 0, stood.add(cells(stands)), "stands " + seed);
				assertEquals(again == 0, pillars.add(cells(pillar)), "pillar " + seed);
				assertEquals(again == 0, curtains.add(cells(curtain)), "curtain " + seed);
			}
		}
	}

	@Test
	void whatAStoneIsLikeIsToBeSeen() {
		// As long and as thick at the rock, an icicle is the least stone and a candle the most.
		Cave cave = new Cave(1);
		int[] hung = new int[3], stood = new int[4];
		for (long seed = 0; seed < 20; seed++) {
			for (DripstoneShape.Hang hang : DripstoneShape.Hang.values()) {
				DripstoneShape shape = new DripstoneShape(cave);
				shape.stalactite(seed, hang, 0, cave.roof(0, 0), 0, 36, 5, 0);
				hung[hang.ordinal()] += cells(shape).size();
			}
			for (DripstoneShape.Stand stand : DripstoneShape.Stand.values()) {
				DripstoneShape shape = new DripstoneShape(cave);
				shape.stalagmite(seed, stand, 0, cave.floor(0, 0), 0, 36, 5, 0);
				stood[stand.ordinal()] += cells(shape).size();
			}
		}
		assertTrue(hung[DripstoneShape.Hang.ICICLE.ordinal()] * 1.5 < hung[DripstoneShape.Hang.CONE.ordinal()], "icicles " + hung[1] + ", cones " + hung[0]);
		assertTrue(hung[DripstoneShape.Hang.CONE.ordinal()] * 1.2 < hung[DripstoneShape.Hang.BULB.ordinal()], "cones " + hung[0] + ", bulbs " + hung[2]);
		assertTrue(stood[DripstoneShape.Stand.CONE.ordinal()] * 1.15 < stood[DripstoneShape.Stand.CANDLE.ordinal()], "cones " + stood[0] + ", candles " + stood[1]);
	}

	@Test
	void aStoneOnACrackIsMovedOntoIt() {
		for (long seed = 0; seed < 50; seed++) {
			QuarterDripstone.Seep seep = QuarterDripstone.Seep.at(seed * 0x9E3779B97F4A7C15L, (int) (seed * 37) - 900, (int) (seed * 53) - 1300);
			assertTrue(seep.wet() >= 0 && seep.wet() <= 1, "wet " + seep.wet());
			for (int x = -40; x <= 40; x += 7) {
				for (int z = -40; z <= 40; z += 9) {
					double off = seep.off(x, z);
					assertTrue(Math.abs(off) <= seep.apart() / 2.0 + 1e-9, "off " + off + " of " + seep.apart());
					// To the cell, which is not as near as can be for the rounding of each way.
					double left = seep.off(x + (int) Math.round(off * seep.sin()), z - (int) Math.round(off * seep.cos()));
					assertTrue(Math.abs(left) <= 0.75, "left " + left + " of " + off);
				}
			}
		}
	}
}
