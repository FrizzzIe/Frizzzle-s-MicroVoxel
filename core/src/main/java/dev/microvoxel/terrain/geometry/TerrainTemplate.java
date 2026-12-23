package dev.microvoxel.terrain.geometry;

import java.util.ArrayList;
import java.util.List;

/** Immutable column terrain with merged collision boxes and exterior rectangles. */
public final class TerrainTemplate {
	public record Box(int x, int z, int width, int depth, int height) {
	}

	/** u/v follow the two axes other than axis, in ascending order. */
	public record Face(int axis, boolean positive, int plane, int u, int v, int width, int height) {
	}

	private final int resolution;
	private final byte[] heights;
	private final List<Box> boxes;
	private final List<Face> faces;
	private final int top;
	private final boolean exposing;

	public TerrainTemplate(int resolution, byte[] heights) {
		if (resolution < 2 || resolution > 8 || heights.length != resolution * resolution) {
			throw new IllegalArgumentException("Invalid terrain dimensions");
		}
		this.resolution = resolution;
		this.heights = heights.clone();
		int top = 0;
		boolean exposing = false;
		for (int i = 0; i < heights.length; i++) {
			if (heights[i] < 0 || heights[i] > resolution) {
				throw new IllegalArgumentException("Invalid column height");
			}
			if (heights[i] == resolution && resolution <= 4) {
				top |= 1 << i;
			}
			exposing |= heights[i] == 0;
		}
		this.top = top;
		this.exposing = exposing;
		this.boxes = mergeBoxes();
		this.faces = mergeFaces();
	}

	public int resolution() {
		return resolution;
	}

	public int height(int x, int z) {
		return heights[z * resolution + x];
	}

	public int top() {
		return top;
	}

	public boolean exposesBelow() {
		return exposing;
	}

	public List<Box> boxes() {
		return boxes;
	}

	public List<Face> faces() {
		return faces;
	}

	public boolean occupied(int x, int y, int z) {
		return x >= 0 && x < resolution && z >= 0 && z < resolution && y >= 0 && y < height(x, z);
	}

	public String key() {
		return java.util.Arrays.toString(heights);
	}

	private List<Box> mergeBoxes() {
		List<Box> result = new ArrayList<>();
		byte[] remaining = heights.clone();
		for (int z = 0; z < resolution; z++) {
			for (int x = 0; x < resolution; x++) {
				int height = remaining[z * resolution + x];
				if (height == 0) {
					continue;
				}
				int width = 1;
				while (x + width < resolution && remaining[z * resolution + x + width] == height) {
					width++;
				}
				int depth = 1;
				while (z + depth < resolution && same(remaining, x, z + depth, width, height)) {
					depth++;
				}
				for (int dz = 0; dz < depth; dz++) {
					for (int dx = 0; dx < width; dx++) {
						remaining[(z + dz) * resolution + x + dx] = 0;
					}
				}
				result.add(new Box(x, z, width, depth, height));
			}
		}
		return List.copyOf(result);
	}

	private boolean same(byte[] values, int x, int z, int width, int height) {
		for (int dx = 0; dx < width; dx++) {
			if (values[z * resolution + x + dx] != height) {
				return false;
			}
		}
		return true;
	}

	private List<Face> mergeFaces() {
		List<Face> result = new ArrayList<>();
		boolean[] grid = new boolean[resolution * resolution];
		for (int axis = 0; axis < 3; axis++) {
			int first = axis == 0 ? 1 : 0, second = axis == 2 ? 1 : 2;
			for (boolean positive : new boolean[] { false, true }) {
				for (int plane = 0; plane <= resolution; plane++) {
					for (int v = 0; v < resolution; v++) {
						for (int u = 0; u < resolution; u++) {
							int[] at = new int[3];
							at[first] = u;
							at[second] = v;
							at[axis] = positive ? plane - 1 : plane;
							boolean solid = occupied(at[0], at[1], at[2]);
							at[axis] += positive ? 1 : -1;
							grid[v * resolution + u] = solid && !occupied(at[0], at[1], at[2]);
						}
					}
					for (int v = 0; v < resolution; v++) {
						for (int u = 0; u < resolution; u++) {
							if (!grid[v * resolution + u]) {
								continue;
							}
							int width = 1;
							while (u + width < resolution && grid[v * resolution + u + width]) {
								width++;
							}
							int height = 1;
							while (v + height < resolution && fullRow(grid, u, v + height, width)) {
								height++;
							}
							for (int dv = 0; dv < height; dv++) {
								for (int du = 0; du < width; du++) {
									grid[(v + dv) * resolution + u + du] = false;
								}
							}
							result.add(new Face(axis, positive, plane, u, v, width, height));
						}
					}
				}
			}
		}
		return List.copyOf(result);
	}

	private boolean fullRow(boolean[] grid, int u, int v, int width) {
		for (int du = 0; du < width; du++) {
			if (!grid[v * resolution + u + du]) {
				return false;
			}
		}
		return true;
	}
}
