package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.RandomSource;

import org.junit.jupiter.api.Test;
import dev.microvoxel.worldgen.nether.CrystalShape;

class FungusShapeTest {
	@Test
	void aBlockIsOfOneMaterial() {
		for (int seed = 0; seed < 40; seed++) {
			FungusShape shape = shape(seed, 4 + seed % 10, seed % 7 == 0);
			for (long block : shape.cap.keySet()) {
				assertFalse(shape.stem.containsKey(block) || shape.lights.containsKey(block));
			}
			for (long block : shape.stem.keySet()) {
				assertFalse(shape.lights.containsKey(block));
			}
		}
	}

	@Test
	void aFungusHoldsTogether() {
		for (int seed = 0; seed < 40; seed++) {
			FungusShape shape = shape(seed, 4 + seed % 10, seed % 7 == 0);
			LongOpenHashSet cells = cells(shape);
			int largest = largest(cells);
			assertTrue(largest >= cells.size() * 0.97, "seed " + seed + ": only " + largest + " of " + cells.size() + " cells hold together");
		}
	}

	@Test
	void capsHaveLightsAndCrimsonOnesVines() {
		int lit = 0, vined = 0;
		for (int seed = 0; seed < 40; seed++) {
			FungusShape crimson = FungusShape.crimson(RandomSource.create(seed), 4 + seed % 10, false);
			if (!crimson.lights.isEmpty()) lit++;
			if (!crimson.vines.isEmpty()) vined++;
			assertTrue(FungusShape.warped(RandomSource.create(seed), 4 + seed % 10, false).vines.isEmpty());
		}
		assertTrue(lit >= 35 && vined >= 30, lit + " lit, " + vined + " with vines");
	}

	@Test
	void giantsAreLarger() {
		for (int seed = 0; seed < 10; seed++) {
			for (boolean crimson : new boolean[] { true, false }) {
				FungusShape small = crimson ? FungusShape.crimson(RandomSource.create(seed), 13, false) : FungusShape.warped(RandomSource.create(seed), 13, false);
				FungusShape giant = crimson ? FungusShape.crimson(RandomSource.create(seed), 24, true) : FungusShape.warped(RandomSource.create(seed), 24, true);
				String widths = (crimson ? "crimson " : "warped ") + seed + ": " + width(small.cap) + " and " + width(giant.cap);
				assertTrue(width(giant.cap) > width(small.cap) + 4, widths);
				assertTrue(width(small.cap) <= 10 && width(giant.cap) <= 24, widths);
			}
		}
	}

	@Test
	void manyStemsBend() {
		int bent = 0, upright = 0;
		for (int seed = 0; seed < 40; seed++) {
			FungusShape shape = shape(seed, 10, false);
			int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
			for (long block : shape.stem.keySet()) {
				if (TreeShape.blockY(block) < 2) continue;
				int across = Math.max(Math.abs(TreeShape.blockX(block)), Math.abs(TreeShape.blockZ(block)));
				min = Math.min(min, across);
				max = Math.max(max, across);
			}
			if (max >= 3) bent++;
			if (max <= 1) upright++;
		}
		assertTrue(bent >= 12 && upright >= 4, bent + " bent, " + upright + " upright");
	}

	@Test
	void mushroomsHoldTogetherUnderWideCaps() {
		for (int seed = 0; seed < 40; seed++) {
			int height = seed % 12 == 0 ? 10 : 4 + seed % 3;
			for (boolean red : new boolean[] { true, false }) {
				FungusShape shape = red ? FungusShape.red(RandomSource.create(seed), height) : FungusShape.brown(RandomSource.create(seed), height);
				String name = (red ? "red " : "brown ") + seed;
				assertTrue(shape.lights.isEmpty() && shape.vines.isEmpty(), name);
				for (long block : shape.cap.keySet()) {
					assertFalse(shape.stem.containsKey(block), name);
				}
				LongOpenHashSet cells = cells(shape);
				assertTrue(largest(cells) >= cells.size() * 0.97, name + " falls apart");
				assertTrue(width(shape.cap) >= 5 && width(shape.cap) <= 9, name + ": a cap " + width(shape.cap) + " wide");
				// A red one's cap comes down about its stem as a dome.
				int deep = deep(shape.cap);
				assertTrue(!red || deep >= 7, name + ": a cap " + deep + " cells deep");
				if (red) {
					// It is hollow: its shell fills little of what it spans.
					LongOpenHashSet capCells = cells(shape.cap);
					assertTrue(capCells.size() < Math.pow(width(shape.cap) * 4, 2) * deep * 0.5, name + " is solid");
				}
			}
		}
	}

	private static FungusShape shape(int seed, int height, boolean giant) {
		RandomSource random = RandomSource.create(seed);
		return seed % 2 == 0 ? FungusShape.crimson(random, giant ? 24 : height, giant) : FungusShape.warped(random, giant ? 24 : height, giant);
	}

	private static int width(Long2LongOpenHashMap blocks) {
		int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
		for (long block : blocks.keySet()) {
			min = Math.min(min, TreeShape.blockX(block));
			max = Math.max(max, TreeShape.blockX(block));
		}
		return max - min + 1;
	}

	/** How many layers of cells it goes down through. */
	private static int deep(Long2LongOpenHashMap blocks) {
		int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
		for (long cell : cells(blocks)) {
			min = Math.min(min, TreeShape.blockY(cell));
			max = Math.max(max, TreeShape.blockY(cell));
		}
		return max - min + 1;
	}

	private static LongOpenHashSet cells(FungusShape shape) {
		return cells(shape.stem, shape.cap, shape.lights);
	}

	private static LongOpenHashSet cells(Long2LongOpenHashMap... all) {
		LongOpenHashSet cells = new LongOpenHashSet();
		for (Long2LongOpenHashMap blocks : all) {
			for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
				long block = entry.getLongKey(), mask = entry.getLongValue();
				for (int i = 0; i < 64; i++) {
					if ((mask >>> i & 1) == 0) continue;
					cells.add(cell(TreeShape.blockX(block) * 4 + (i & 3), TreeShape.blockY(block) * 4 + (i >> 4), TreeShape.blockZ(block) * 4 + (i >> 2 & 3)));
				}
			}
		}
		return cells;
	}

	private static long cell(int x, int y, int z) {
		return TreeShape.block(x, y, z);
	}

	/** How many cells the largest group of cells that touch one another face to face has. */
	static int largest(LongOpenHashSet cells) {
		LongOpenHashSet seen = new LongOpenHashSet();
		int largest = 0;
		for (long start : cells) {
			if (!seen.add(start)) continue;
			int size = 0;
			LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
			queue.enqueue(start);
			while (!queue.isEmpty()) {
				long c = queue.dequeueLong();
				size++;
				int x = TreeShape.blockX(c), y = TreeShape.blockY(c), z = TreeShape.blockZ(c);
				for (long next : new long[] { cell(x + 1, y, z), cell(x - 1, y, z), cell(x, y + 1, z), cell(x, y - 1, z), cell(x, y, z + 1), cell(x, y, z - 1) }) {
					if (cells.contains(next) && seen.add(next)) queue.enqueue(next);
				}
			}
			largest = Math.max(largest, size);
		}
		return largest;
	}

	@Test
	void crystalsHangFromTheRoof() {
		for (int seed = 0; seed < 40; seed++) {
			Long2LongOpenHashMap blocks = CrystalShape.cluster(RandomSource.create(seed), (x, z) -> 1);
			assertFalse(blocks.isEmpty());
			int lowest = 0;
			for (long block : blocks.keySet()) {
				int y = TreeShape.blockY(block);
				assertTrue(y <= 1, "a crystal goes up through the roof");
				lowest = Math.min(lowest, y);
				assertNotEquals(0, blocks.get(block));
			}
			assertTrue(lowest <= -1, "the longest crystal is short: " + lowest);
			LongOpenHashSet cells = new LongOpenHashSet();
			for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
				for (int i = 0; i < 64; i++) {
					if ((entry.getLongValue() >>> i & 1) == 0) continue;
					long block = entry.getLongKey();
					cells.add(cell(TreeShape.blockX(block) * 4 + (i & 3), TreeShape.blockY(block) * 4 + (i >> 4), TreeShape.blockZ(block) * 4 + (i >> 2 & 3)));
				}
			}
			assertTrue(cells.size() > 200, "too little glowstone");
		}
	}
}
