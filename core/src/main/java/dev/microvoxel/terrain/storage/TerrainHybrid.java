package dev.microvoxel.terrain.storage;

/**
 * The cells of a block of terrain that are of a second material, see {@code HybridMaterials}. The block's mask
 * is all its cells, of both materials; its own material is that of the others, which are never fewer.
 *
 * @param cells    a part of the block's mask, at most half of it
 * @param material the second material's number
 */
public record TerrainHybrid(long cells, int material) {
	public static final int MATERIALS = 256;

	public TerrainHybrid {
		if (cells == 0 || material < 0 || material >= MATERIALS) {
			throw new IllegalArgumentException("Invalid hybrid terrain: " + Long.toHexString(cells) + " of " + material);
		}
	}

	/** Whether the cells can be a second material in a block of that mask. */
	public static boolean fits(long mask, long cells) {
		return cells != 0 && (cells & ~mask) == 0 && Long.bitCount(cells) * 2 <= Long.bitCount(mask);
	}

	/** What is left of these cells in a block that now has that mask, or null if that is no longer a second material. */
	public TerrainHybrid within(long mask) {
		long rest = cells & mask;
		if (rest == cells && fits(mask, rest)) {
			return this;
		}
		return fits(mask, rest) ? new TerrainHybrid(rest, material) : null;
	}
}
