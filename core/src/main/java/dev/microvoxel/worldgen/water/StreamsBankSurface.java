package dev.microvoxel.worldgen.water;

import dev.microvoxel.terrain.geometry.QuarterMask;

/** A shared river-bank height field, sampled in world coordinates before any replacements. */
public final class StreamsBankSurface {
	@FunctionalInterface public interface Heights { double at(int x, int z); }
	private StreamsBankSurface() { }

	/** Column heights live at block centres; this symmetric filter puts corners on block boundaries. */
	public static double corner(Heights heights, int x, int z, double width) {
		double narrow = 0, broad = 0;
		int[] weights = {1, 3, 3, 1};
		for (int dz = -2; dz <= 1; dz++) for (int dx = -2; dx <= 1; dx++) {
			double h = heights.at(x + dx, z + dz);
			if (!Double.isFinite(h)) return Double.NaN;
			broad += h * weights[dx + 2] * weights[dz + 2] / 64;
			if (dx >= -1 && dx <= 0 && dz >= -1 && dz <= 0) narrow += h / 4;
		}
		return narrow + dev.microvoxel.MathCompat.clamp(width, 0, 1) * (broad - narrow);
	}

	/** Only cut existing terrain: shared corner interpolation must never put solid in an open river cell. */
	static long mask(double[] corners, int y, int resolution, long source) {
		for (double corner : corners) if (!Double.isFinite(corner)) return source;
		long result = 0;
		for (int z = 0; z < resolution; z++) for (int x = 0; x < resolution; x++) {
			double fx = (x + 0.5) / resolution, fz = (z + 0.5) / resolution;
			double a = corners[0] + fx * (corners[1] - corners[0]);
			double b = corners[2] + fx * (corners[3] - corners[2]);
			double height = a + fz * (b - a);
			for (int sy = 0; sy < resolution; sy++) if (y + (sy + 0.5) / resolution < height)
				result |= 1L << (resolution == 4 ? QuarterMask.index(x, sy, z) : x | sy << 1 | z << 2);
		}
		return result & source;
	}
}
