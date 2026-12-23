package dev.microvoxel.client.model;

import dev.microvoxel.terrain.geometry.QuarterMask;

import java.util.ArrayList;
import java.util.List;

/** Lossless rectangles and collision boxes for arbitrary quarter occupancy. */
public final class ReferenceQuarterGeometry {
	public record Face(int axis, boolean positive, int plane, int u, int v, int width, int height) {
	}

	public record Box(int x, int y, int z, int width, int height, int depth) {
	}

	private ReferenceQuarterGeometry() {
	}

	public static List<Face> faces(long mask) {
		return faces(mask, null);
	}

	/** Neighbor masks are indexed axis*2 + side, expressed in the same world u/v axes. */
	public static List<Face> faces(long mask, int[] neighborBoundaries) {
		if (neighborBoundaries != null && neighborBoundaries.length != 6) {
			throw new IllegalArgumentException("Expected six neighbor boundaries");
		}
		List<Face> faces = new ArrayList<>();
		for (int axis = 0; axis < 3; axis++) {
			for (int side = 0; side < 2; side++) {
				boolean positive = side == 1;
				long exposed = QuarterMask.exposed(mask, axis, positive);
				for (int coordinate = 0; coordinate < 4; coordinate++) {
					int cells = QuarterMask.plane(exposed, axis, coordinate);
					if (neighborBoundaries != null && coordinate == (positive ? 3 : 0)) {
						cells &= ~neighborBoundaries[axis * 2 + side];
					}
					while (cells != 0) {
						int first = Integer.numberOfTrailingZeros(cells), u = first & 3, v = first >> 2;
						int width = width(cells, u, v), height = depth(cells, u, v, width);
						faces.add(new Face(axis, positive, coordinate + side, u, v, width, height));
						cells &= ~rectangle(u, v, width, height);
					}
				}
			}
		}
		return List.copyOf(faces);
	}

	/** Each column has at most two runs, giving at most 32 input boxes before horizontal merging. */
	public static List<Box> boxes(long mask) {
		int[] runs = new int[20];
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				int column = QuarterMask.column(mask, x, z);
				for (int y = 0; y < 4;) {
					if ((column & 1 << y) == 0) {
						y++;
						continue;
					}
					int start = y++;
					while (y < 4 && (column & 1 << y) != 0) {
						y++;
					}
					runs[start * 5 + y] |= 1 << (x + 4 * z);
				}
			}
		}
		List<Box> boxes = new ArrayList<>();
		for (int start = 0; start < 4; start++) {
			for (int end = start + 1; end <= 4; end++) {
				int cells = runs[start * 5 + end];
				while (cells != 0) {
					int first = Integer.numberOfTrailingZeros(cells), x = first & 3, z = first >> 2;
					int width = width(cells, x, z), depth = depth(cells, x, z, width);
					boxes.add(new Box(x, start, z, width, end - start, depth));
					cells &= ~rectangle(x, z, width, depth);
				}
			}
		}
		return List.copyOf(boxes);
	}

	private static int width(int cells, int u, int v) {
		int width = 1;
		while (u + width < 4 && (cells & 1 << (u + width + 4 * v)) != 0) {
			width++;
		}
		return width;
	}

	private static int depth(int cells, int u, int v, int width) {
		int row = ((1 << width) - 1) << u, depth = 1;
		while (v + depth < 4 && (cells >>> (4 * (v + depth)) & row) == row) {
			depth++;
		}
		return depth;
	}

	public static int rectangle(int u, int v, int width, int height) {
		int row = ((1 << width) - 1) << u, result = 0;
		for (int i = 0; i < height; i++) {
			result |= row << (4 * (v + i));
		}
		return result;
	}
}
