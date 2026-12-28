package dev.microvoxel.terrain.geometry;

/** Position queries for the same occupied volume used by rendering and collision. */
public final class QuarterSupport {
	private QuarterSupport() {
	}

	/** Highest solid surface touching a root point; exact grid boundaries touch both adjoining columns. */
	public static double heightAt(long mask, double x, double z) {
		if (!Double.isFinite(x) || !Double.isFinite(z)) throw new IllegalArgumentException("Non-finite root position");
		int minX = dev.microvoxel.MathCompat.clamp((int) Math.ceil(x * 4) - 1, 0, 3);
		int maxX = dev.microvoxel.MathCompat.clamp((int) Math.floor(x * 4), 0, 3);
		int minZ = dev.microvoxel.MathCompat.clamp((int) Math.ceil(z * 4) - 1, 0, 3);
		int maxZ = dev.microvoxel.MathCompat.clamp((int) Math.floor(z * 4), 0, 3);
		int height = 0;
		for (int cellZ = minZ; cellZ <= maxZ; cellZ++) for (int cellX = minX; cellX <= maxX; cellX++) {
			height = Math.max(height, QuarterMask.height(mask, cellX, cellZ));
		}
		return height * 0.25;
	}

	/**
	 * Lowest solid underside over a hanging point, as {@link #heightAt} for what stands: how far up into the block
	 * the lowest cell of the columns touching it begins, or -1 if none of those columns has a cell.
	 */
	public static double depthAt(long mask, double x, double z) {
		if (!Double.isFinite(x) || !Double.isFinite(z)) throw new IllegalArgumentException("Non-finite root position");
		int minX = dev.microvoxel.MathCompat.clamp((int) Math.ceil(x * 4) - 1, 0, 3);
		int maxX = dev.microvoxel.MathCompat.clamp((int) Math.floor(x * 4), 0, 3);
		int minZ = dev.microvoxel.MathCompat.clamp((int) Math.ceil(z * 4) - 1, 0, 3);
		int maxZ = dev.microvoxel.MathCompat.clamp((int) Math.floor(z * 4), 0, 3);
		int low = 4;
		for (int cellZ = minZ; cellZ <= maxZ; cellZ++) for (int cellX = minX; cellX <= maxX; cellX++) {
			int column = QuarterMask.column(mask, cellX, cellZ);
			if (column != 0) low = Math.min(low, Integer.numberOfTrailingZeros(column));
		}
		return low == 4 ? -1 : low * 0.25;
	}

	/**
	 * Whether a block has cells anywhere along an axis through the middle of a side, so that what is put against the
	 * middle of that side finds something to stand on or hang from, however far in.
	 */
	public static boolean reachesMiddle(long mask, int axis) {
		int through = QuarterMask.plane(mask, axis, 0) | QuarterMask.plane(mask, axis, 1) | QuarterMask.plane(mask, axis, 2) | QuarterMask.plane(mask, axis, 3);
		// The four cells of a plane about its middle: u and v of one or two.
		return (through & 0x0660) != 0;
	}
}
