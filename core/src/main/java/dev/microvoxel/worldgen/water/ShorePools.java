package dev.microvoxel.worldgen.water;

/** Sparse world-space basins; the caller checks the original rocky rim before admitting any pool. */
public final class ShorePools {
	public static final int CELL = 24;
	public static final double REACH = 2.1;
	private ShorePools() { }

	public record Pool(double x, double z, double radiusX, double radiusZ, double cos, double sin) {
		/** Compact basin with a broad bottom and zero gradient at its edge. */
		public double weight(double worldX, double worldZ) {
			double dx = worldX - x, dz = worldZ - z;
			double u = (dx * cos + dz * sin) / radiusX;
			double v = (-dx * sin + dz * cos) / radiusZ;
			double squared = u * u + v * v;
			if (squared >= 1) return 0;
			double edge = 1 - squared * squared;
			return edge * edge;
		}

		/** Cuts a shallow basin below the retained water level without raising the surrounding rock. */
		public double height(double original, double worldX, double worldZ, int waterLevel) {
			double floor = waterLevel - 0.55;
			return original + Math.min(0, floor - original) * weight(worldX, worldZ);
		}
	}

	/** At most one basin per cell, well away from the cell edge, independent of chunk request order. */
	public static Pool candidate(long seed, int cellX, int cellZ) {
		long key = seed ^ (long) cellX * 0x9E3779B97F4A7C15L ^ (long) cellZ * 0xC2B2AE3D27D4EB4FL ^ 0x54394445504F4F4CL;
		if (unit(key) >= 0.38) return null;
		double x = cellX * (double) CELL + 6 + unit(key + 1) * 12;
		double z = cellZ * (double) CELL + 6 + unit(key + 2) * 12;
		double angle = unit(key + 3) * Math.PI * 2;
		return new Pool(x, z, 1.25 + unit(key + 4) * 0.85, 0.9 + unit(key + 5) * 0.8, Math.cos(angle), Math.sin(angle));
	}

	private static double unit(long value) {
		value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
		value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
		return ((value ^ value >>> 31) >>> 11) * 0x1.0p-53;
	}
}
