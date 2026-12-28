package dev.microvoxel.terrain.geometry;

/** Material-independent, exact 4 x 4 x 4 occupancy. Bits are x + 4*z + 16*y. */
public final class QuarterMask {
	public static final long FULL = -1L;
	/** Direction-bit flags matching {@code Direction.get3DDataValue()}: DOWN, UP, NORTH, SOUTH, WEST, EAST. */
	public static final int FACE_DOWN = 1 << 0, FACE_UP = 1 << 1, FACE_NORTH = 1 << 2,
			FACE_SOUTH = 1 << 3, FACE_WEST = 1 << 4, FACE_EAST = 1 << 5;
	private static final long LAYER_DOWN = 0x0000_0000_0000_FFFFL;
	private static final long LAYER_UP = 0xFFFF_0000_0000_0000L;
	private static final long LAYER_NORTH = 0x000F_000F_000F_000FL;
	private static final long LAYER_SOUTH = 0xF000_F000_F000_F000L;
	private static final long LAYER_WEST = 0x1111_1111_1111_1111L;
	private static final long LAYER_EAST = 0x8888_8888_8888_8888L;
	private static final int[] STRIDES = { 1, 16, 4 };
	private static final long[][] PLANES = new long[3][4];

	static {
		for (int axis = 0; axis < 3; axis++) {
			for (int plane = 0; plane < 4; plane++) {
				for (int v = 0; v < 4; v++) {
					for (int u = 0; u < 4; u++) {
						PLANES[axis][plane] |= 1L << planeIndex(axis, plane, u, v);
					}
				}
			}
		}
	}

	private QuarterMask() {
	}

	public static int index(int x, int y, int z) {
		return x + (z << 2) + (y << 4);
	}

	public static boolean occupied(long mask, int x, int y, int z) {
		return (mask & 1L << index(x, y, z)) != 0;
	}

	/** Coordinates outside the block are empty; useful for reference surface queries. */
	public static boolean occupiedOrEmpty(long mask, int x, int y, int z) {
		return (x | y | z) >= 0 && x < 4 && y < 4 && z < 4 && occupied(mask, x, y, z);
	}

	/** Plane u/v are the other two world axes, in ascending axis order. */
	public static int planeIndex(int axis, int coordinate, int u, int v) {
		return switch (axis) {
			case 0 -> index(coordinate, u, v);
			case 1 -> index(u, coordinate, v);
			case 2 -> index(u, v, coordinate);
			default -> throw new IllegalArgumentException("Invalid axis: " + axis);
		};
	}

	public static int plane(long mask, int axis, int coordinate) {
		switch (axis) {
			case 0 -> {
				// The one bit of each row that is at the coordinate: those of layer u are 16u + 4v and go to u + 4v.
				long cells = mask >>> coordinate & 0x1111111111111111L;
				return (int) (cells | cells >>> 15 | cells >>> 30 | cells >>> 45) & 0xFFFF;
			}
			case 1 -> {
				return (int) (mask >>> 16 * coordinate) & 0xFFFF;
			}
			case 2 -> {
				int result = 0;
				for (int v = 0; v < 4; v++) {
					result |= ((int) (mask >>> 16 * v + 4 * coordinate) & 15) << 4 * v;
				}
				return result;
			}
			default -> throw new IllegalArgumentException("Invalid axis: " + axis);
		}
	}

	public static int boundary(long mask, int axis, boolean positive) {
		return plane(mask, axis, positive ? 3 : 0);
	}

	/** Bitmask of the six outer block faces (in Direction 3D order) that are completely solid. */
	public static int solidFaces(long mask) {
		if (mask == 0L) {
			return 0;
		}
		if (mask == FULL) {
			return 0x3F;
		}
		int faces = 0;
		if ((mask & LAYER_DOWN) == LAYER_DOWN) faces |= FACE_DOWN;
		if ((mask & LAYER_UP) == LAYER_UP) faces |= FACE_UP;
		if ((mask & LAYER_NORTH) == LAYER_NORTH) faces |= FACE_NORTH;
		if ((mask & LAYER_SOUTH) == LAYER_SOUTH) faces |= FACE_SOUTH;
		if ((mask & LAYER_WEST) == LAYER_WEST) faces |= FACE_WEST;
		if ((mask & LAYER_EAST) == LAYER_EAST) faces |= FACE_EAST;
		return faces;
	}

	/** Only coverage touching this shape can hide a face: west, east, down and up in sixteen-bit lanes. */
	public static long coveredLow(long mask, long coverage) {
		long boundary = (long) boundary(mask, 0, false) | (long) boundary(mask, 0, true) << 16
				| (long) boundary(mask, 1, false) << 32 | (long) boundary(mask, 1, true) << 48;
		return coverage & boundary;
	}

	/** North and south coverage, in the same world axes and order as {@link #coveredLow}. */
	public static int coveredHigh(long mask, int coverage) {
		return coverage & (boundary(mask, 2, false) | boundary(mask, 2, true) << 16);
	}

	/**
	 * The mask at half the resolution: each of the block's eight corners of 2 x 2 x 2 cells is full if any cell of
	 * it is occupied, and empty otherwise. It has all the cells of the mask, and others.
	 */
	public static long halved(long mask) {
		// Gather each corner into its lowest cell, x then z then y, and spread that back over the corner.
		long corners = (mask | mask >>> 1) & 0x5555555555555555L;
		corners = (corners | corners >>> 4) & 0x0505050505050505L;
		corners = (corners | corners >>> 16) & 0x0000050500000505L;
		corners |= corners << 1;
		corners |= corners << 4;
		return corners | corners << 16;
	}

	/** Occupied cells whose given side borders empty space, including the block boundary. */
	public static long exposed(long mask, int axis, boolean positive) {
		return exposed(mask, mask, axis, positive);
	}

	/** The cells of a mask whose side is not against a cell of the solid, which the mask is a part of. */
	public static long exposed(long mask, long solid, int axis, boolean positive) {
		int shift = STRIDES[axis];
		long neighbors = positive ? solid >>> shift : solid << shift;
		// Row/layer wraps are not neighbors. In particular the highest bit is valid occupancy.
		neighbors &= ~PLANES[axis][positive ? 3 : 0];
		return mask & ~neighbors;
	}

	/** All four vertical occupancy bits of a horizontal microcolumn, from bottom to top. */
	public static int column(long mask, int x, int z) {
		int i = x + 4 * z;
		return (int) (mask >>> i & 1) | (int) (mask >>> (i + 16) & 1) << 1
				| (int) (mask >>> (i + 32) & 1) << 2 | (int) (mask >>> (i + 48) & 1) << 3;
	}

	public static int height(long mask, int x, int z) {
		return 32 - Integer.numberOfLeadingZeros(column(mask, x, z));
	}

	public static int occupiedColumns(long mask) {
		return (int) ((mask | mask >>> 16 | mask >>> 32 | mask >>> 48) & 0xFFFF);
	}

	public static boolean isHeightField(long mask) {
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				int column = column(mask, x, z);
				if ((column & (column + 1)) != 0) {
					return false;
				}
			}
		}
		return true;
	}

	public static long fromColumns(byte[] heights) {
		if (heights.length != 16) {
			throw new IllegalArgumentException("Expected sixteen heights");
		}
		long result = 0;
		for (int cell = 0; cell < 16; cell++) {
			int height = heights[cell];
			if (height < 0 || height > 4) {
				throw new IllegalArgumentException("Invalid quarter height: " + height);
			}
			for (int y = 0; y < height; y++) {
				result |= 1L << (cell + 16 * y);
			}
		}
		return result;
	}

	/** Exact quarter raster of shared corner heights; no catalog or slope limit. */
	public static long fromCorners(int h00, int h10, int h01, int h11) {
		long result = 0;
		for (int z = 0; z < 4; z++) {
			int v = 2 * z + 1;
			for (int x = 0; x < 4; x++) {
				int u = 2 * x + 1;
				long numerator = (long) (8 - u) * (8 - v) * h00 + (long) u * (8 - v) * h10
						+ (long) (8 - u) * v * h01 + (long) u * v * h11;
				int height = (int) dev.microvoxel.MathCompat.clamp(Math.floorDiv(numerator + 32, 64), 0, 4);
				for (int y = 0; y < height; y++) {
					result |= 1L << index(x, y, z);
				}
			}
		}
		return result;
	}

	public static long fromLegacyOctants(int octants) {
		if ((octants & ~255) != 0) {
			throw new IllegalArgumentException("Invalid legacy octants");
		}
		long result = 0;
		for (int y = 0; y < 4; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					if ((octants & 1 << (x / 2 | y / 2 << 1 | z / 2 << 2)) != 0) {
						result |= 1L << index(x, y, z);
					}
				}
			}
		}
		return result;
	}

	public static long rotateY(long mask) {
		long result = 0;
		while (mask != 0) {
			int bit = Long.numberOfTrailingZeros(mask);
			result |= 1L << index(3 - (bit >> 2 & 3), bit >> 4, bit & 3);
			mask &= mask - 1;
		}
		return result;
	}

	public static long mirrorX(long mask) {
		long result = 0;
		while (mask != 0) {
			int bit = Long.numberOfTrailingZeros(mask);
			result |= 1L << index(3 - (bit & 3), bit >> 4, bit >> 2 & 3);
			mask &= mask - 1;
		}
		return result;
	}
}
