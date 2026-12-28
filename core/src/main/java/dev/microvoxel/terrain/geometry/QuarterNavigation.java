package dev.microvoxel.terrain.geometry;

import dev.microvoxel.terrain.storage.TerrainFine;

/** Zero-allocation bitwise surface queries used by mob pathfinding and movement control. */
public final class QuarterNavigation {
	public static final int CENTER_COLUMNS = 0x0660;
	private static final long LAYER_REPLICATE = 0x0001_0001_0001_0001L;
	private static final long LAYER_ZERO = 0x0000_0000_0000_FFFFL;
	private static final long UPPER_HALF = 0xFFFF_FFFF_0000_0000L;
	private static final long CENTER_VOLUME = CENTER_COLUMNS * LAYER_REPLICATE;

	private QuarterNavigation() {
	}

	/** Highest occupied quarter-layer in {@code 0..4} (0 when empty, 4 when layer 3 is occupied). */
	public static int maxHeightQuarters(long mask) {
		return mask == 0 ? 0 : (63 - Long.numberOfLeadingZeros(mask) >> 4) + 1;
	}

	/** 16-bit column mask of quarter cells intersecting local {@code [minX, maxX) x [minZ, maxZ)}. */
	public static int columnMask(double minX, double maxX, double minZ, double maxZ) {
		if (maxX <= 0.0 || minX >= 1.0 || maxZ <= 0.0 || minZ >= 1.0) {
			return 0;
		}
		int x0 = dev.microvoxel.MathCompat.clamp((int) Math.floor(Math.max(0.0, minX) * 4.0 + 1e-7), 0, 3);
		int x1 = dev.microvoxel.MathCompat.clamp((int) Math.ceil(Math.min(1.0, maxX) * 4.0 - 1e-7) - 1, 0, 3);
		int z0 = dev.microvoxel.MathCompat.clamp((int) Math.floor(Math.max(0.0, minZ) * 4.0 + 1e-7), 0, 3);
		int z1 = dev.microvoxel.MathCompat.clamp((int) Math.ceil(Math.min(1.0, maxZ) * 4.0 - 1e-7) - 1, 0, 3);
		if (x0 > x1 || z0 > z1) {
			return 0;
		}
		int xm = ((1 << (x1 - x0 + 1)) - 1) << x0;
		int zm = ((1 << (z1 - z0 + 1)) - 1) << z0;
		int zRows = (zm & 1) | ((zm & 2) << 3) | ((zm & 4) << 6) | ((zm & 8) << 9);
		return xm * zRows;
	}

	/** Highest occupied quarter-layer in {@code 0..4} within the selected 16-bit column mask. */
	public static int heightQuartersInColumns(long mask, int columns) {
		return maxHeightQuarters(mask & ((columns & 0xFFFFL) * LAYER_REPLICATE));
	}

	/**
	 * Highest solid surface in {@code [0.125, 1.125]} within local {@code [minX, maxX) x [minZ, maxZ)},
	 * or {@code -1} when no solid or snow floor exists in that footprint.
	 */
	public static double heightInRegion(long mask, boolean snow, int belowTop, TerrainFine fine,
			double minX, double maxX, double minZ, double maxZ) {
		if (!snow && fine != null && fine.fits(mask)) {
			return fineHeightInRegion(fine, minX, maxX, minZ, maxZ);
		}
		int columns = columnMask(minX, maxX, minZ, maxZ);
		if (columns == 0) {
			return -1.0;
		}
		int quarters = heightQuartersInColumns(mask, columns);
		if (quarters > 0) {
			return quarters * 0.25 + (snow ? 0.125 : 0.0);
		}
		if (snow && (QuarterSnow.floor(mask, belowTop) & columns) != 0) {
			return 0.125;
		}
		return -1.0;
	}

	/** Highest occupied eighth-layer surface in {@code [0.125, 1.0]} within a local region, or {@code -1}. */
	public static double fineHeightInRegion(TerrainFine fine, double minX, double maxX, double minZ, double maxZ) {
		if (maxX <= 0.0 || minX >= 1.0 || maxZ <= 0.0 || minZ >= 1.0) {
			return -1.0;
		}
		int x0 = dev.microvoxel.MathCompat.clamp((int) Math.floor(Math.max(0.0, minX) * 8.0 + 1e-7), 0, 7);
		int x1 = dev.microvoxel.MathCompat.clamp((int) Math.ceil(Math.min(1.0, maxX) * 8.0 - 1e-7) - 1, 0, 7);
		int z0 = dev.microvoxel.MathCompat.clamp((int) Math.floor(Math.max(0.0, minZ) * 8.0 + 1e-7), 0, 7);
		int z1 = dev.microvoxel.MathCompat.clamp((int) Math.ceil(Math.min(1.0, maxZ) * 8.0 - 1e-7) - 1, 0, 7);
		if (x0 > x1 || z0 > z1) {
			return -1.0;
		}
		long xm = ((1L << (x1 - x0 + 1)) - 1L) << x0;
		long columns = 0;
		for (int z = z0; z <= z1; z++) {
			columns |= xm << (z << 3);
		}
		for (int y = TerrainFine.SIZE - 1; y >= 0; y--) {
			if ((fine.layer(y) & columns) != 0) {
				return (y + 1) * 0.125;
			}
		}
		return -1.0;
	}

	/**
	 * Representative floor height for block-grid A* evaluation: uses the central 2x2 footprint where mobs
	 * walk through a node, avoiding false spikes from isolated corner voxels, and falls back to the
	 * block maximum only when the center is empty.
	 */
	public static double representativeFloorHeight(long mask, boolean snow, int belowTop, TerrainFine fine, boolean fallbackToZeroWhenCenterEmpty) {
		if (!snow && fine != null && fine.fits(mask)) {
			double center = fineHeightInRegion(fine, 0.25, 0.75, 0.25, 0.75);
			if (center > 0.0) {
				return center;
			}
			if (fallbackToZeroWhenCenterEmpty) {
				return 0.0;
			}
			double full = fineHeightInRegion(fine, 0.0, 1.0, 0.0, 1.0);
			return full > 0.0 ? full : 0.0;
		}
		int centerQuarters = maxHeightQuarters(mask & CENTER_VOLUME);
		if (centerQuarters > 0) {
			return centerQuarters * 0.25 + (snow ? 0.125 : 0.0);
		}
		if (snow && (QuarterSnow.floor(mask, belowTop) & CENTER_COLUMNS) != 0) {
			return 0.125;
		}
		if (fallbackToZeroWhenCenterEmpty) {
			return 0.0;
		}
		int fullQuarters = maxHeightQuarters(mask);
		if (fullQuarters > 0) {
			return fullQuarters * 0.25 + (snow ? 0.125 : 0.0);
		}
		return snow && QuarterSnow.floor(mask, belowTop) != 0 ? 0.125 : 0.0;
	}

	/**
	 * Whether every occupied surface in this block sits strictly below half a block ({@code < 0.5}),
	 * matching vanilla's {@code floor(y + 0.5)} node boundary (as thin snow layers do).
	 */
	public static boolean isLowTerrain(long mask, boolean snow, TerrainFine fine) {
		if (mask == 0) {
			return false;
		}
		if (!snow && fine != null && fine.fits(mask)) {
			long upper = fine.layer(3) | fine.layer(4) | fine.layer(5) | fine.layer(6) | fine.layer(7);
			return upper == 0 && (fine.layer(0) | fine.layer(1) | fine.layer(2)) != 0;
		}
		// Layer 0 alone is 0.25 high, or 0.375 with snow — both strictly below 0.5.
		return (mask & ~LAYER_ZERO) == 0;
	}

	/** Whether a waterlogged carrier leaves at least its upper half open for wading or swimming. */
	public static boolean isShallowWaterTerrain(long mask) {
		return (mask & UPPER_HALF) == 0;
	}

	/** Whether the carrier offers enough horizontal support to be a stable random-stroll destination. */
	public static boolean hasStableSupport(long mask) {
		if (mask == 0) {
			return false;
		}
		int columns = QuarterMask.occupiedColumns(mask);
		return (columns & CENTER_COLUMNS) != 0 || Integer.bitCount(columns) >= 4;
	}
}
