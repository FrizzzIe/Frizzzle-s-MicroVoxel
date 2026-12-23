package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.RandomSource;

import org.junit.jupiter.api.Test;

class IceSpikeShapeTest {
	@Test
	void aSpikeHoldsTogetherAndComesToItsHeight() {
		for (int seed = 0; seed < 40; seed++) {
			boolean huge = seed % 8 == 0;
			int height = huge ? 20 + seed : 7 + seed % 7, width = 1 + seed % 3;
			LongOpenHashSet cells = cells(IceSpikeShape.spike(RandomSource.create(seed), height, width, huge));
			String name = "seed " + seed;
			assertTrue(FungusShapeTest.largest(cells) >= cells.size() * 0.97, name + " falls apart");
			int top = Integer.MIN_VALUE;
			for (long cell : cells) top = Math.max(top, TreeShape.blockY(cell));
			// Its point may be broken off, as much as three tenths of the way down.
			assertTrue(top <= height * 4 + 2 && top >= height * 4 * 0.6 - 2, name + ": its point is at " + top + " for " + height * 4);
		}
	}

	@Test
	void hugeOnesAreSlender() {
		for (int seed = 0; seed < 20; seed++) {
			LongOpenHashSet huge = cells(IceSpikeShape.spike(RandomSource.create(seed), 40, 3, true));
			// Halfway up, a huge one is still a column, and narrower than at its foot.
			int across = across(huge, 80);
			assertTrue(across >= 6 && across <= 20, "seed " + seed + ": " + across + " cells across halfway up");
			assertTrue(across(huge, 6) > across, "seed " + seed);
		}
	}

	@Test
	void noTwoAreAlike() {
		// Of spikes as tall and as wide, the widths of their layers differ.
		Set<String> profiles = new HashSet<>();
		for (int seed = 0; seed < 20; seed++) {
			LongOpenHashSet cells = cells(IceSpikeShape.spike(RandomSource.create(seed), 9, 2, false));
			StringBuilder profile = new StringBuilder();
			for (int y = 4; y < 36; y += 4) profile.append(across(cells, y)).append(',');
			profiles.add(profile.toString());
		}
		assertTrue(profiles.size() >= 18, profiles.size() + " kinds of 20");
	}

	/** How many cells across, from west to east, a layer of cells is. */
	private static int across(LongOpenHashSet cells, int y) {
		int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
		for (long cell : cells) {
			if (TreeShape.blockY(cell) != y) continue;
			min = Math.min(min, TreeShape.blockX(cell));
			max = Math.max(max, TreeShape.blockX(cell));
		}
		return max - min + 1;
	}

	private static LongOpenHashSet cells(Long2LongOpenHashMap blocks) {
		LongOpenHashSet cells = new LongOpenHashSet();
		for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
			long block = entry.getLongKey(), mask = entry.getLongValue();
			for (int i = 0; i < 64; i++) {
				if ((mask >>> i & 1) == 0) continue;
				cells.add(TreeShape.block(TreeShape.blockX(block) * 4 + (i & 3), TreeShape.blockY(block) * 4 + (i >> 4), TreeShape.blockZ(block) * 4 + (i >> 2 & 3)));
			}
		}
		return cells;
	}
}
