package dev.microvoxel.sim.impact;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.world.level.block.Block;

/**
 * What shots have spent on cells they could not take away, so that enough of them do. Kept for the blocks shot
 * at most lately, a while, and only while the block is still of what it was shot as. Of the server thread.
 */
final class ImpactChips {
	static final int BLOCKS = 4096;
	static final long LASTS = 2400;

	private static final class Chip {
		final Block material;
		final float[] spent = new float[64];
		long tick;

		Chip(Block material) {
			this.material = material;
		}
	}

	private final Map<Long, Chip> chips = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, Chip> eldest) {
			return size() > BLOCKS;
		}
	};

	float get(long block, int cell, Block material, long now) {
		Chip chip = chips.get(block);
		if (chip == null) return 0;
		if (chip.material != material || now - chip.tick > LASTS) {
			chips.remove(block);
			return 0;
		}
		return chip.spent[cell];
	}

	void put(long block, int cell, Block material, float spent, long now) {
		Chip chip = chips.get(block);
		if (chip == null || chip.material != material || now - chip.tick > LASTS) {
			chips.put(block, chip = new Chip(material));
		}
		chip.spent[cell] = spent;
		chip.tick = now;
	}

	/** Has the cells of a block that were taken away have nothing spent on them. */
	void forget(long block, long cells) {
		Chip chip = chips.get(block);
		if (chip == null) return;
		for (long left = cells; left != 0; left &= left - 1) {
			chip.spent[Long.numberOfTrailingZeros(left)] = 0;
		}
	}
}
