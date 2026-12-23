package dev.microvoxel.terrain.rock;

import java.util.Arrays;

/** The ground that stones come to lie on: how high it is in the middle of each column, and evenly in between. */
public final class StoneGround {
	/** How high the ground of a column is. */
	@FunctionalInterface
	public interface Columns {
		double height(int x, int z);
	}

	private final Columns columns;
	private final int minX, minZ, sizeX, sizeZ;
	private final double[] heights;

	/** @param columns asked once for each column that is come near, of those from the least to the size beyond it */
	public StoneGround(int minX, int minZ, int sizeX, int sizeZ, Columns columns) {
		if (sizeX < 2 || sizeZ < 2) {
			throw new IllegalArgumentException("Ground of less than two columns");
		}
		this.columns = columns;
		this.minX = minX;
		this.minZ = minZ;
		this.sizeX = sizeX;
		this.sizeZ = sizeZ;
		this.heights = new double[sizeX * sizeZ];
		Arrays.fill(heights, Double.NaN);
	}

	private double column(int x, int z) {
		int index = x + z * sizeX;
		double height = heights[index];
		if (height != height) {
			heights[index] = height = columns.height(minX + x, minZ + z);
		}
		return height;
	}

	public double height(double x, double z) {
		return slope(x, z, null);
	}

	/**
	 * How high the ground is at a place, which past the edge is as at the edge.
	 *
	 * @param slope if not null, is given how much it rises to the east and to the south for each block
	 */
	public double slope(double x, double z, double[] slope) {
		double u = x - 0.5 - minX, v = z - 0.5 - minZ;
		int fi = (int) u;
		if (u < fi) fi--;
		int fj = (int) v;
		if (v < fj) fj--;
		int i = Math.max(0, Math.min(sizeX - 2, fi)), j = Math.max(0, Math.min(sizeZ - 2, fj));
		double s = Math.max(0, Math.min(1, u - i)), t = Math.max(0, Math.min(1, v - j));
		double a = column(i, j), b = column(i + 1, j), c = column(i, j + 1), d = column(i + 1, j + 1);
		if (slope != null) {
			slope[0] = (b - a) * (1 - t) + (d - c) * t;
			slope[1] = (c - a) * (1 - s) + (d - b) * s;
		}
		return a + (b - a) * s + (c - a) * t + (a - b - c + d) * s * t;
	}

	/** Returns height - sink; writes slope only when y < height - sink. */
	double slopeIfBelow(double x, double y, double z, double sink, double[] slope) {
		double u = x - 0.5 - minX, v = z - 0.5 - minZ;
		int fi = (int) u;
		if (u < fi) fi--;
		int fj = (int) v;
		if (v < fj) fj--;
		int i = Math.max(0, Math.min(sizeX - 2, fi)), j = Math.max(0, Math.min(sizeZ - 2, fj));
		double s = Math.max(0, Math.min(1, u - i)), t = Math.max(0, Math.min(1, v - j));
		double a = column(i, j), b = column(i + 1, j), c = column(i, j + 1), d = column(i + 1, j + 1);
		double h = a + (b - a) * s + (c - a) * t + (a - b - c + d) * s * t - sink;
		if (y < h) {
			slope[0] = (b - a) * (1 - t) + (d - c) * t;
			slope[1] = (c - a) * (1 - s) + (d - b) * s;
		}
		return h;
	}
}
