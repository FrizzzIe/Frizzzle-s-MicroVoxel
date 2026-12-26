package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;

import it.unimi.dsi.fastutil.longs.Long2LongMap;

class CoralShapeTest {
	private record Cell(int x, int y, int z) {
	}

	private static Set<Cell> cells(CoralShape coral) {
		Set<Cell> cells = new HashSet<>();
		for (Long2LongMap.Entry entry : coral.cells().long2LongEntrySet()) {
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

	private static int room(long seed) {
		return 8 + (int) (seed * 5 % 50);
	}

	@Test
	void aColonyIsOfAPieceAndStandsOnItsFoot() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			int grown = 0;
			for (long seed = 0; seed < 150; seed++) {
				int room = room(seed);
				CoralShape coral = CoralShape.grow(form, seed, room, seed * 0.37);
				if (coral == null) {
					continue;
				}
				grown++;
				String which = form + " " + seed;
				Set<Cell> cells = cells(coral), left = new HashSet<>(cells);
				ArrayDeque<Cell> queue = new ArrayDeque<>();
				int over = 0;
				for (Cell cell : cells) {
					// Under the water, down to as far as its foot goes into the ground, and within the chunks about the
					// one that it is generated in, wherever in that one it stands.
					assertTrue(cell.y < Math.min(room, CoralShape.TALLEST) && cell.y >= -CoralShape.UNDER, which + " at " + cell);
					assertTrue(Math.abs(cell.x - 2) <= CoralShape.REACH + 1 && Math.abs(cell.z - 2) <= CoralShape.REACH + 1, which + " at " + cell);
					over += cell.y >= 0 ? 1 : 0;
					// Its foot is what of it is under the ground, which is next to where it stands.
					if (cell.y < 0 && left.remove(cell)) {
						queue.add(cell);
					}
				}
				assertTrue(over >= 12, which + " is of " + over + " cells");
				assertFalse(queue.isEmpty(), which + " has no foot");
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
			assertTrue(grown > 140, grown + " of " + form);
		}
	}

	@Test
	void aColonyIsTheSameLowerDown() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			for (int sunk = 1; sunk <= 4; sunk++) {
				Set<Cell> lowered = new HashSet<>();
				for (Cell cell : cells(CoralShape.grow(form, 7, 40, 1))) {
					lowered.add(new Cell(cell.x, cell.y - sunk, cell.z));
				}
				assertEquals(lowered, cells(CoralShape.grow(form, 7, 40, 1, sunk)), form + " " + sunk);
			}
		}
	}

	@Test
	void theSameSeedGrowsTheSameColony() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			CoralShape coral = CoralShape.grow(form, 42, 40, 1), again = CoralShape.grow(form, 42, 40, 1), other = CoralShape.grow(form, 43, 40, 1);
			assertEquals(coral.cells(), again.cells(), form.toString());
			assertNotEquals(coral.cells(), other.cells(), form.toString());
		}
	}

	@Test
	void coloniesAreNotAlike() {
		// Of one shape there are small ones and large, and no two shapes fill their room alike.
		Set<Integer> sizes = new HashSet<>();
		for (CoralShape.Form form : CoralShape.Form.values()) {
			int least = Integer.MAX_VALUE, most = 0;
			for (long seed = 0; seed < 80; seed++) {
				int size = cells(CoralShape.grow(form, seed, 48, 0.5)).size();
				least = Math.min(least, size);
				most = Math.max(most, size);
			}
			assertTrue(most >= least * 2, form + " is of " + least + " to " + most + " cells");
			assertTrue(sizes.add(cells(CoralShape.grow(form, 11, 48, 0.5)).size()), form.toString());
		}
	}

	@Test
	void aMoundIsOfManyCoralsAndAColonyOfOne() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			for (long seed = 0; seed < 20; seed++) {
				CoralShape coral = CoralShape.grow(form, seed, 60, 0.5);
				Set<Integer> corals = new HashSet<>();
				for (long block : coral.cells().keySet()) {
					int of = coral.coral(block);
					assertTrue(of < CoralShape.CORALS && of >= (form == CoralShape.Form.MOUND ? 0 : -1), form + " " + seed + " is of " + of);
					corals.add(of);
				}
				// The one that the colony is of is told as less than nothing, and is for whoever puts it to say.
				assertTrue(form == CoralShape.Form.MOUND ? corals.size() > 1 : corals.equals(Set.of(-1)), form + " " + seed + " is of " + corals);
			}
		}
	}

	@Test
	void aMoundStandsOverAllThatIsAboutIt() {
		// In deep water it is a hill, and has more on it than the hill itself is of.
		int high = 0;
		for (long seed = 0; seed < 20; seed++) {
			int top = 0;
			for (Cell cell : cells(CoralShape.grow(CoralShape.Form.MOUND, seed, 72, 0.5))) {
				top = Math.max(top, cell.y);
			}
			assertTrue(top >= 20, seed + " is " + top + " high");
			high += top >= 40 ? 1 : 0;
		}
		assertTrue(high >= 8, high + " of them are high");
	}

	@Test
	void anyColonyGrowsInWaterOfAnyDepth() {
		// However little room there is over it, of quarters or of eighths.
		for (CoralShape.Form form : CoralShape.Form.values()) {
			for (int room = CoralShape.LEAST; room <= 30; room++) {
				for (long seed = 0; seed < 12; seed++) {
					for (boolean fine : new boolean[] { false, true }) {
						int deep = room;
						long grown = seed;
						assertDoesNotThrow(() -> CoralShape.grow(form, grown, deep, grown * 0.37, 0, fine), form + " " + seed + " in " + room + (fine ? " of eighths" : ""));
					}
				}
			}
		}
	}

	@Test
	void inShallowWaterThereIsNoColony() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			for (long seed = 0; seed < 20; seed++) {
				assertNull(CoralShape.grow(form, seed, CoralShape.LEAST - 1, 0));
			}
		}
	}

	@Test
	void aFineFanIsSmallAndItsQuartersAreThoseItsEighthsAreIn() {
		int grown = 0, blocks = 0, finer = 0;
		long eighths = 0, quarters = 0;
		for (long seed = 0; seed < 150; seed++) {
			CoralShape coarse = CoralShape.grow(CoralShape.Form.FAN, seed, room(seed), seed * 0.37, 0, false);
			CoralShape fine = CoralShape.grow(CoralShape.Form.FAN, seed, room(seed), seed * 0.37, 0, true);
			if (fine == null) {
				continue;
			}
			grown++;
			assertNotNull(coarse);
			assertTrue(coarse.fine().isEmpty());
			int top = Integer.MIN_VALUE;
			for (Long2LongMap.Entry entry : fine.cells().long2LongEntrySet()) {
				long block = entry.getLongKey();
				long[] layers = fine.fine().get(block);
				assertNotNull(layers, "fan " + seed);
				assertEquals(entry.getLongValue(), coarse(layers), "fan " + seed);
				TerrainFine looks = fine.fine(block);
				finer += looks != null ? 1 : 0;
				blocks++;
				for (long layer : layers) {
					eighths += Long.bitCount(layer);
				}
				quarters += Long.bitCount(entry.getLongValue());
				top = Math.max(top, TreeShape.blockY(block));
			}
			assertEquals(fine.fine().size(), fine.cells().size());
			// A block or two high, three at the most.
			assertTrue(top <= 3, "fan " + seed + " is " + top + " high");
			// It grows as it did.
			assertEquals(fine.cells(), CoralShape.grow(CoralShape.Form.FAN, seed, room(seed), seed * 0.37, 0, true).cells());
		}
		assertTrue(grown > 140, grown + " grown");
		assertTrue(finer * 2 > blocks, finer + " of " + blocks + " finer");
		System.out.printf("fine fans: %d grown, %d blocks, %d finer than quarters, %.1f eighths and %.1f quarters a block%n",
				grown, blocks, finer, eighths / (double) blocks, quarters / (double) blocks);
	}

	@Test
	void eachColonyButAMoundGrowsOfEighthsAsLargeAsOfQuarters() {
		for (CoralShape.Form form : CoralShape.Form.values()) {
			int grown = 0, blocks = 0, coarseBlocks = 0, finer = 0;
			long eighths = 0, nanos = 0;
			for (long seed = 0; seed < 60; seed++) {
				CoralShape coarse = CoralShape.grow(form, seed, room(seed), seed * 0.37, 0, false);
				long start = System.nanoTime();
				CoralShape fine = CoralShape.grow(form, seed, room(seed), seed * 0.37, 0, true);
				nanos += System.nanoTime() - start;
				if (fine == null) {
					continue;
				}
				grown++;
				coarseBlocks += coarse == null ? 0 : coarse.cells().size();
				if (form == CoralShape.Form.MOUND) {
					// Too large for its eighths to be seen, and what grows on it is of its quarters.
					assertTrue(fine.fine().isEmpty());
					assertEquals(coarse.cells(), fine.cells());
					continue;
				}
				assertEquals(fine.fine().size(), fine.cells().size(), form + " " + seed);
				for (Long2LongMap.Entry entry : fine.cells().long2LongEntrySet()) {
					long[] layers = fine.fine().get(entry.getLongKey());
					assertEquals(entry.getLongValue(), coarse(layers), form + " " + seed);
					finer += fine.fine(entry.getLongKey()) != null ? 1 : 0;
					blocks++;
					for (long layer : layers) {
						eighths += Long.bitCount(layer);
					}
				}
				assertEquals(fine.cells(), CoralShape.grow(form, seed, room(seed), seed * 0.37, 0, true).cells(), form + " " + seed);
			}
			assertTrue(grown > 50, form + ": " + grown + " grown");
			if (form != CoralShape.Form.MOUND && form != CoralShape.Form.FAN) {
				// About as large as of quarters: the same lengths, in cells half as long.
				assertTrue(blocks > coarseBlocks * 0.6 && blocks < coarseBlocks * 1.6, form + ": " + blocks + " blocks, " + coarseBlocks + " of quarters");
			}
			System.out.printf("fine %s: %d grown, %.1f blocks each (%.1f of quarters), %d%% finer, %.1f eighths a block, %.2f ms each%n", form, grown,
					blocks / (double) grown, coarseBlocks / (double) grown, blocks == 0 ? 0 : finer * 100 / blocks, blocks == 0 ? 0 : eighths / (double) blocks,
					nanos / 1e6 / grown);
		}
	}

	@Test
	void aFanIsSmallInQuartersToo() {
		for (long seed = 0; seed < 150; seed++) {
			CoralShape coral = CoralShape.grow(CoralShape.Form.FAN, seed, room(seed), seed * 0.37);
			if (coral == null) {
				continue;
			}
			for (Cell cell : cells(coral)) {
				assertTrue(cell.y < 12 && Math.abs(cell.x - 2) <= 16 && Math.abs(cell.z - 2) <= 16, "fan " + seed + " at " + cell);
			}
		}
	}

	@Test
	void smallCoralFormsAllocateCompactBitmapsInsteadOfFullReach() {
		int maxFineLongs = CoralShape.bitmapLongs(CoralShape.Form.PIPES, CoralShape.TALLEST, CoralShape.REACH, true);
		int mushroomFineLongs = CoralShape.bitmapLongs(CoralShape.Form.MUSHROOM, CoralShape.TALLEST, CoralShape.REACH, true);
		int fanFineLongs = CoralShape.bitmapLongs(CoralShape.Form.FAN, CoralShape.TALLEST, CoralShape.REACH, true);
		int hammersFineLongs = CoralShape.bitmapLongs(CoralShape.Form.HAMMERS, CoralShape.TALLEST, CoralShape.REACH, true);
		assertTrue(mushroomFineLongs < 2_500, "MUSHROOM fine bitmap should be tiny, got " + mushroomFineLongs + " longs");
		assertTrue(mushroomFineLongs * 50 < maxFineLongs, "MUSHROOM should be >50x smaller than full PIPES bitmap");
		assertTrue(fanFineLongs * 10 < maxFineLongs, "FAN should be >10x smaller than full PIPES bitmap");
		assertTrue(hammersFineLongs * 10 < maxFineLongs, "HAMMERS should be >10x smaller than full PIPES bitmap");

		// Reusing thread-local scratch across alternating large (MOUND/PIPES) and small (MUSHROOM) colonies stays deterministic.
		CoralShape m1 = CoralShape.grow(CoralShape.Form.MUSHROOM, 99, 60, 0.3, 0, true);
		CoralShape mound = CoralShape.grow(CoralShape.Form.MOUND, 99, 60, 0.3, 0, false);
		CoralShape m2 = CoralShape.grow(CoralShape.Form.MUSHROOM, 99, 60, 0.3, 0, true);
		assertNotNull(m1);
		assertNotNull(mound);
		assertEquals(m1.cells(), m2.cells());
		assertEquals(m1.fine().keySet(), m2.fine().keySet());
	}

	private static long coarse(long[] layers) {
		long mask = 0;
		for (int y = 0; y < TerrainFine.SIZE; y++) {
			for (int z = 0; z < TerrainFine.SIZE; z++) {
				for (int x = 0; x < TerrainFine.SIZE; x++) {
					if ((layers[y] >>> TerrainFine.index(x, z) & 1) != 0) {
						mask |= 1L << QuarterMask.index(x / 2, y / 2, z / 2);
					}
				}
			}
		}
		return mask;
	}
}
