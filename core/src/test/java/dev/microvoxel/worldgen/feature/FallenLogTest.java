package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import it.unimi.dsi.fastutil.longs.Long2LongMap;

class FallenLogTest {
	private record Cell(int x, int y, int z) {
	}

	private static final FallenLog.Ground FLAT = (x, z) -> 0;
	/** A slope that a quarter of a cell is gone up on with each cell to the east. */
	private static final FallenLog.Ground SLOPE = (x, z) -> Math.floorDiv(x, 4);
	/** Ground that goes up and down, by more than a log is thick. */
	private static final FallenLog.Ground HILLS = (x, z) -> (int) Math.floor(7 * Math.sin(x / 13.0) * Math.cos(z / 15.0) + 3 * Math.sin((x - z) / 7.0) - 0.4);
	/** Level ground with a ditch all round the tree, two blocks deep. */
	private static final FallenLog.Ground DITCH = (x, z) -> {
		double away = Math.hypot(x - 2, z - 2);
		return away > 9 && away < 19 ? -8 : 0;
	};
	private static final FallenLog.Ground[] GROUNDS = { FLAT, SLOPE, HILLS, DITCH };

	private static Set<Cell> cells(Long2LongMap blocks) {
		Set<Cell> cells = new HashSet<>();
		for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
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

	private static FallenLog lay(TreeShape.Kind kind, long seed, FallenLog.Ground ground) {
		return FallenLog.lay(kind, seed, 7 + (int) (seed % 9), kind == TreeShape.Kind.OAK && seed % 4 == 0 ? 1 : 0, ground);
	}

	@Test
	void aLogIsOfAPieceAndLiesOnWhatIsUnderIt() {
		int laid = 0, tried = 0;
		for (TreeShape.Kind kind : TreeShape.Kind.values()) for (int terrain = 0; terrain < GROUNDS.length; terrain++) for (long seed = 0; seed < 120; seed++) {
			FallenLog.Ground ground = GROUNDS[terrain];
			FallenLog fallen = lay(kind, seed, ground);
			tried++;
			if (fallen == null) {
				continue;
			}
			laid++;
			String which = kind + " " + terrain + " " + seed;
			TreeShape shape = fallen.shape();
			assertTrue(shape.leaves().isEmpty(), which);
			Set<Cell> wood = cells(shape.wood()), stump = cells(shape.foot()), log = new HashSet<>(wood);
			assertTrue(wood.containsAll(stump), which);
			log.removeAll(stump);
			assertTrue(log.size() >= 30, which);

			// From any of the log to any other, cell by cell: through the stump, if it is on that. A stump that it
			// is not on is the one other piece that there may be.
			Set<Cell> left = new HashSet<>(wood);
			int pieces = 0, withLog = 0;
			while (!left.isEmpty()) {
				ArrayDeque<Cell> queue = new ArrayDeque<>();
				queue.add(left.iterator().next());
				left.remove(queue.peek());
				boolean ofLog = false;
				while (!queue.isEmpty()) {
					Cell cell = queue.poll();
					ofLog |= log.contains(cell);
					for (int side = 0; side < 6; side++) {
						int step = (side & 1) * 2 - 1;
						Cell next = new Cell(cell.x + (side >> 1 == 0 ? step : 0), cell.y + (side >> 1 == 1 ? step : 0), cell.z + (side >> 1 == 2 ? step : 0));
						if (left.remove(next)) {
							queue.add(next);
						}
					}
				}
				pieces++;
				withLog += ofLog ? 1 : 0;
			}
			assertTrue(withLog == 1 && pieces <= 2, which + " is in " + pieces + " pieces, " + withLog + " of them log");

			// It is on the ground or on its stump at two places that are well apart, and is not held by one alone.
			int least = Integer.MAX_VALUE, most = Integer.MIN_VALUE;
			double far = 0;
			Set<Cell> resting = new HashSet<>();
			for (Cell cell : log) {
				assertTrue(cell.y >= ground.top(cell.x, cell.z), which);
				// On the ground, or against it as a limb is that came down on a step of it.
				if (cell.y == ground.top(cell.x, cell.z) || stump.contains(new Cell(cell.x, cell.y - 1, cell.z)) || cell.y < ground.top(cell.x - 1, cell.z)
						|| cell.y < ground.top(cell.x + 1, cell.z) || cell.y < ground.top(cell.x, cell.z - 1) || cell.y < ground.top(cell.x, cell.z + 1)) {
					resting.add(cell);
				}
				// Within the chunks about the one that it is generated in, wherever in that one the tree stood.
				assertTrue(Math.abs(cell.x) <= 60 && Math.abs(cell.z) <= 60, which);
			}
			for (Cell one : log) {
				least = Math.min(least, one.x + one.z);
				most = Math.max(most, one.x + one.z);
			}
			for (Cell one : resting) for (Cell two : resting) {
				far = Math.max(far, Math.hypot(one.x - two.x, one.z - two.z));
			}
			assertTrue(far >= 6, which + " rests on places " + far + " apart");
			assertTrue(most > least, which);
		}
		assertTrue(laid > tried * 3 / 4, laid + " of " + tried);
	}

	/** How far the ground is under the log at the most, going by its cells. */
	private static int room(FallenLog fallen, FallenLog.Ground ground) {
		Set<Cell> wood = cells(fallen.shape().wood());
		int most = 0;
		for (Cell cell : wood) {
			int under = cell.y - 1;
			while (under >= ground.top(cell.x, cell.z) && !wood.contains(new Cell(cell.x, under, cell.z))) {
				under--;
			}
			if (under < ground.top(cell.x, cell.z)) {
				most = Math.max(most, cell.y - ground.top(cell.x, cell.z));
			}
		}
		return most;
	}

	@Test
	void overAHollowItIsClearOfTheGround() {
		int clear = 0, laid = 0;
		for (long seed = 0; seed < 200; seed++) {
			FallenLog fallen = lay(TreeShape.Kind.values()[(int) (seed % 3)], seed, DITCH);
			if (fallen == null) {
				continue;
			}
			laid++;
			int room = room(fallen, DITCH);
			// What it says is under it is under it. It says so of its underside, and the cells that have the most
			// under them may be at its side or of a limb.
			assertTrue(room >= fallen.gap() - 1.5 && room <= fallen.gap() + 10, seed + " has " + room + " under it and says " + fallen.gap());
			if (room >= 3) {
				clear++;
			}
		}
		assertTrue(laid > 150 && clear > laid * 3 / 4, clear + " clear of " + laid);
	}

	@Test
	void logsAreNotAlike() {
		int stumps = 0, flat = 0, clear = 0, laid = 0;
		for (long seed = 0; seed < 300; seed++) {
			FallenLog fallen = lay(TreeShape.Kind.OAK, seed, FLAT);
			if (fallen == null) {
				continue;
			}
			laid++;
			if (!fallen.shape().foot().isEmpty()) stumps++;
			if (fallen.gap() < 1) flat++; else if (fallen.gap() >= 3) clear++;
		}
		assertTrue(laid == 300, laid + " laid");
		// Some broke and some came up by the roots; some are flat on level ground, and more are held off it.
		assertTrue(stumps > laid / 2 && stumps < laid * 9 / 10, stumps + " stumps");
		assertTrue(flat > laid / 10 && clear > laid / 2, flat + " flat, " + clear + " clear");
	}

	@Test
	void theSameSeedLaysTheSameLog() {
		for (TreeShape.Kind kind : TreeShape.Kind.values()) {
			FallenLog log = lay(kind, 42, HILLS), again = lay(kind, 42, HILLS), other = lay(kind, 44, HILLS);
			assertEquals(log.shape().wood(), again.shape().wood());
			assertNotEquals(log.shape().wood(), other.shape().wood());
		}
	}

	@Test
	void whereThereIsNowhereToLieThereIsNoLog() {
		// Water all round.
		FallenLog.Ground island = (x, z) -> Math.hypot(x - 2, z - 2) < 7 ? 0 : FallenLog.Ground.NONE;
		// A pillar.
		FallenLog.Ground pillar = (x, z) -> Math.hypot(x - 2, z - 2) < 7 ? 0 : -30;
		for (long seed = 0; seed < 60; seed++) {
			assertNull(lay(TreeShape.Kind.OAK, seed, island));
			assertNull(lay(TreeShape.Kind.BIRCH, seed, pillar));
			assertNull(lay(TreeShape.Kind.SPRUCE, seed, (x, z) -> FallenLog.Ground.NONE));
		}
	}
}
