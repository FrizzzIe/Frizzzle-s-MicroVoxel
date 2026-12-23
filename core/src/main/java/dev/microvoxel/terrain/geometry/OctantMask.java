package dev.microvoxel.terrain.geometry;

/**
 * Half-block terrain as eight bits, one to an octant: octant {@code (x, y, z)} with each coordinate 0 or 1 is
 * bit {@code x | y << 1 | z << 2}. The four columns of a block are told apart by the bits of their lower
 * octants, {@code x | z << 2}.
 */
public final class OctantMask {
	public static final int FULL = 0xFF;
	/** The four octants touching the bottom face, and so a bit for each column. */
	public static final int LOWER = 0x33;
	/** The four octants touching the top face. */
	public static final int UPPER = 0xCC;

	private OctantMask() {
	}

	/** The bit of octant {@code (x, y, z)}, each coordinate 0 or 1. */
	public static int bit(int x, int y, int z) {
		return x | y << 1 | z << 2;
	}

	public static int octantX(int bit) {
		return bit & 1;
	}

	public static int octantY(int bit) {
		return bit >> 1 & 1;
	}

	public static int octantZ(int bit) {
		return bit >> 2 & 1;
	}

	/** Whether no octant has open space under it within the block. */
	public static boolean isHeightField(int mask) {
		return (mask >> 2 & ~mask & LOWER) == 0;
	}

	/** The columns that reach the top of the block, as the bits of their lower octants. */
	public static int whole(int mask) {
		return mask >> 2 & LOWER;
	}

	/** The columns that have anything in them, as the bits of their lower octants. */
	public static int occupied(int mask) {
		return (mask | mask >> 2) & LOWER;
	}

	/**
	 * A shape without the half-height columns that nothing holds up, which is what is left of it when the ground
	 * under it has been taken away. Whole columns stay as the roof they are, and shapes that are not height
	 * fields are left alone.
	 *
	 * @param support the columns that the block underneath reaches up to, as of {@link #whole}
	 * @return the shape, which is 0 if nothing is left of it
	 */
	public static int resting(int mask, int support) {
		if (mask == 0 || mask == FULL || !isHeightField(mask)) {
			return mask;
		}
		return mask & ~(mask & LOWER & ~whole(mask) & ~support);
	}
}
