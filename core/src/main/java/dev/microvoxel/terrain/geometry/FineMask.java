package dev.microvoxel.terrain.geometry;

import dev.microvoxel.terrain.storage.TerrainFine;

/**
 * The faces of a block of eighth cells, as {@link QuarterGeometry} has them of quarter cells. A plane of a side is
 * eight by eight of them, bit {@code u + 8 * v}, where u and v are the other two world axes in ascending order.
 */
public final class FineMask {
	private static final int SIZE = TerrainFine.SIZE;
	private static final long QUARTER_PACK = 0x0055_0055_0055_0055L;
	private static final long EVEN_X = 0x5555_5555_5555_5555L;
	private static final long COL_X0 = 0x0101_0101_0101_0101L;
	private static final long COL_X7 = 0x8080_8080_8080_8080L;
	private static final long ROW_Z0 = 0x0000_0000_0000_00FFL;
	private static final long ROW_Z7 = 0xFF00_0000_0000_0000L;
	/** Per-thread scratch for zero-allocation {@link #forEachFace}: all[8], some[8], planes[8], solid[8]. */
	private static final ThreadLocal<long[]> FACE_SCRATCH = ThreadLocal.withInitial(() -> new long[SIZE * 4]);

	private FineMask() {
	}

	/** The eighth cells at a coordinate along an axis, without heap allocation. */
	public static long plane(TerrainFine fine, int axis, int coordinate) {
		switch (axis) {
			case 0 -> {
				long result = 0L;
				for (int y = 0; y < SIZE; y++) {
					// The column of a layer at x is every eighth bit of it, and goes to the column of y.
					long column = (fine.layer(y) >>> coordinate) & COL_X0;
					result |= column << y;
				}
				return result;
			}
			case 1 -> {
				return fine.layer(coordinate);
			}
			case 2 -> {
				long result = 0L;
				int zShift = coordinate << 3;
				for (int y = 0; y < SIZE; y++) {
					result |= ((fine.layer(y) >>> zShift) & 0xFFL) << (y << 3);
				}
				return result;
			}
			default -> throw new IllegalArgumentException("Invalid axis: " + axis);
		}
	}

	/** The eighth cells at a coordinate along an axis from eight flat layers starting at {@code offset}. */
	public static long plane(long[] layers, int offset, int axis, int coordinate) {
		switch (axis) {
			case 0 -> {
				long result = 0L;
				for (int y = 0; y < SIZE; y++) {
					long column = (layers[offset + y] >>> coordinate) & COL_X0;
					result |= column << y;
				}
				return result;
			}
			case 1 -> {
				return layers[offset + coordinate];
			}
			case 2 -> {
				long result = 0L;
				int zShift = coordinate << 3;
				for (int y = 0; y < SIZE; y++) {
					result |= ((layers[offset + y] >>> zShift) & 0xFFL) << (y << 3);
				}
				return result;
			}
			default -> throw new IllegalArgumentException("Invalid axis: " + axis);
		}
	}

	public static long boundary(TerrainFine fine, int axis, boolean positive) {
		return plane(fine, axis, positive ? SIZE - 1 : 0);
	}

	public static long boundary(long[] layers, int offset, int axis, boolean positive) {
		return plane(layers, offset, axis, positive ? SIZE - 1 : 0);
	}

	/** Bitmask of the six outer block faces (Direction 3D order) that are completely solid in this 8 x 8 x 8 shape. */
	public static int solidFaces(TerrainFine fine) {
		long l0 = fine.layer(0), l7 = fine.layer(7);
		long allAnd = l0 & fine.layer(1) & fine.layer(2) & fine.layer(3)
				& fine.layer(4) & fine.layer(5) & fine.layer(6) & l7;
		return packSolidFaces(l0, l7, allAnd);
	}

	/** Bitmask of the six outer block faces (Direction 3D order) completely solid in eight flat layers at {@code offset}. */
	public static int solidFaces(long[] layers, int offset) {
		long l0 = layers[offset], l7 = layers[offset + 7];
		long allAnd = l0 & layers[offset + 1] & layers[offset + 2] & layers[offset + 3]
				& layers[offset + 4] & layers[offset + 5] & layers[offset + 6] & l7;
		return packSolidFaces(l0, l7, allAnd);
	}

	private static int packSolidFaces(long l0, long l7, long allAnd) {
		int faces = 0;
		if (l0 == -1L) faces |= QuarterMask.FACE_DOWN;
		if (l7 == -1L) faces |= QuarterMask.FACE_UP;
		if (allAnd != 0L) {
			if ((allAnd & ROW_Z0) == ROW_Z0) faces |= QuarterMask.FACE_NORTH;
			if ((allAnd & ROW_Z7) == ROW_Z7) faces |= QuarterMask.FACE_SOUTH;
			if ((allAnd & COL_X0) == COL_X0) faces |= QuarterMask.FACE_WEST;
			if ((allAnd & COL_X7) == COL_X7) faces |= QuarterMask.FACE_EAST;
		}
		return faces;
	}

	/** The eighth cells of a side that quarter cells of it fill, four of them to each (BMI2 PDEP). */
	public static long up(int quarters) {
		long e = dev.microvoxel.MathCompat.expand(quarters & 0xFFFFL, QUARTER_PACK);
		e |= e << 1;
		return e | (e << 8);
	}

	/** The quarter cells of a side of which eighth cells fill all four, which is as much as they can hide (BMI2 PEXT). */
	public static int down(long eighths) {
		long b = eighths & (eighths >>> 1) & EVEN_X;
		b = b & (b >>> 8) & QUARTER_PACK;
		return (int) dev.microvoxel.MathCompat.compress(b, QUARTER_PACK);
	}

	/**
	 * Each face of the cells that is not against another of them, nor against what a neighbour covers: those are
	 * indexed axis * 2 + side, in the same u and v as the planes. Rectangles are in eighths, as is the plane, which
	 * is the coordinate of the face itself, from 0 to 8.
	 */
	public static void forEachFace(TerrainFine fine, long[] neighborBoundaries, QuarterGeometry.FaceConsumer consumer) {
		forEachFace(fine, -1L, neighborBoundaries, consumer);
	}

	/**
	 * Those of the faces that are of the eighth cells in some of the quarter cells, as of a block of two materials:
	 * none is drawn between them and the rest. Zero heap allocations via thread-local scratch.
	 *
	 * @param part the quarter cells
	 */
	public static void forEachFace(TerrainFine fine, long part, long[] neighborBoundaries, QuarterGeometry.FaceConsumer consumer) {
		long[] scratch = FACE_SCRATCH.get();
		fine.copyTo(scratch, 0);
		forEachFaceFlat(scratch, 0, part, neighborBoundaries, consumer, scratch);
	}

	/** Zero-allocation face extraction directly from eight consecutive layers in {@code data} starting at {@code offset}. */
	public static void forEachFace(long[] data, int offset, long part, long[] neighborBoundaries, QuarterGeometry.FaceConsumer consumer) {
		long[] scratch = FACE_SCRATCH.get();
		forEachFaceFlat(data, offset, part, neighborBoundaries, consumer, scratch);
	}

	private static void forEachFaceFlat(long[] allData, int allOff, long part, long[] neighborBoundaries,
			QuarterGeometry.FaceConsumer consumer, long[] scratch) {
		if (neighborBoundaries != null && neighborBoundaries.length != 6) {
			throw new IllegalArgumentException("Expected six neighbor boundaries");
		}
		final int someOff = SIZE;
		final int planesOff = SIZE * 2;
		final int solidOff = SIZE * 3;
		boolean fullPart = part == -1L;
		if (!fullPart) {
			TerrainFine.whole(part, scratch, someOff);
			for (int y = 0; y < SIZE; y++) {
				scratch[someOff + y] &= allData[allOff + y];
			}
		}
		for (int axis = 0; axis < 3; axis++) {
			if (axis == 1) {
				if (fullPart) {
					for (int c = 0; c < SIZE; c++) {
						long layer = allData[allOff + c];
						scratch[planesOff + c] = layer;
						scratch[solidOff + c] = layer;
					}
				} else {
					for (int c = 0; c < SIZE; c++) {
						scratch[planesOff + c] = scratch[someOff + c];
						scratch[solidOff + c] = allData[allOff + c];
					}
				}
			} else {
				for (int c = 0; c < SIZE; c++) {
					long s = plane(allData, allOff, axis, c);
					scratch[solidOff + c] = s;
					scratch[planesOff + c] = fullPart ? s : plane(scratch, someOff, axis, c);
				}
			}
			for (int side = 0; side < 2; side++) {
				boolean positive = side == 1;
				long nbrCover = neighborBoundaries != null ? neighborBoundaries[axis * 2 + side] : 0L;
				for (int coordinate = 0; coordinate < SIZE; coordinate++) {
					long cells = scratch[planesOff + coordinate];
					if (cells == 0L) {
						continue;
					}
					int next = coordinate + (positive ? 1 : -1);
					if (next >= 0 && next < SIZE) {
						cells &= ~scratch[solidOff + next];
					} else if (neighborBoundaries != null) {
						cells &= ~nbrCover;
					}
					if (cells == 0L) {
						continue;
					}
					emitBestOrientation(cells, axis, positive, coordinate + side, consumer);
				}
			}
		}
	}

	/**
	 * Decomposes an 8 x 8 exposed plane choosing the orientation (horizontal-first vs vertical-first) that yields
	 * fewer rectangles, breaking ties toward vertical-first on axis 2 (north/south) for symmetry with axis 0.
	 */
	private static void emitBestOrientation(long cells, int axis, boolean positive, int plane,
			QuarterGeometry.FaceConsumer consumer) {
		int f0 = Long.numberOfTrailingZeros(cells), u0 = f0 & 7, v0 = f0 >> 3;
		int w0 = width(cells, u0, v0), h0 = depth(cells, u0, v0, w0);
		long rem1 = cells & ~rectangle(u0, v0, w0, h0);
		if (rem1 == 0L) {
			consumer.accept(axis, positive, plane, u0, v0, w0, h0);
			return;
		}
		int f1 = Long.numberOfTrailingZeros(rem1), u1 = f1 & 7, v1 = f1 >> 3;
		int w1 = width(rem1, u1, v1), h1 = depth(rem1, u1, v1, w1);
		long rem2 = rem1 & ~rectangle(u1, v1, w1, h1);
		if (rem2 == 0L) {
			if (axis == 2) {
				long t = transpose(cells);
				if (countGreedyCapped(t, 2) <= 2) {
					emitTransposed(t, axis, positive, plane, consumer);
					return;
				}
			}
			consumer.accept(axis, positive, plane, u0, v0, w0, h0);
			consumer.accept(axis, positive, plane, u1, v1, w1, h1);
			return;
		}
		int countU = 2 + countGreedy(rem2);
		int limit = axis == 2 ? countU : countU - 1;
		long t = transpose(cells);
		if (countGreedyCapped(t, limit) <= limit) {
			emitTransposed(t, axis, positive, plane, consumer);
			return;
		}
		consumer.accept(axis, positive, plane, u0, v0, w0, h0);
		consumer.accept(axis, positive, plane, u1, v1, w1, h1);
		while (rem2 != 0L) {
			int first = Long.numberOfTrailingZeros(rem2), u = first & 7, v = first >> 3;
			int width = width(rem2, u, v), height = depth(rem2, u, v, width);
			consumer.accept(axis, positive, plane, u, v, width, height);
			rem2 &= ~rectangle(u, v, width, height);
		}
	}

	private static void emitTransposed(long t, int axis, boolean positive, int plane,
			QuarterGeometry.FaceConsumer consumer) {
		while (t != 0L) {
			int tf = Long.numberOfTrailingZeros(t), tv = tf & 7, tu = tf >> 3;
			int th = width(t, tv, tu), tw = depth(t, tv, tu, th);
			consumer.accept(axis, positive, plane, tu, tv, tw, th);
			t &= ~rectangle(tv, tu, th, tw);
		}
	}

	static long transpose(long x) {
		long t = (x ^ (x >>> 7)) & 0x00AA_00AA_00AA_00AAL;
		x ^= t ^ (t << 7);
		t = (x ^ (x >>> 14)) & 0x0000_CCCC_0000_CCCCL;
		x ^= t ^ (t << 14);
		t = (x ^ (x >>> 28)) & 0x0000_0000_F0F0_F0F0L;
		return x ^ t ^ (t << 28);
	}

	static int countGreedy(long cells) {
		int count = 0;
		while (cells != 0L) {
			int first = Long.numberOfTrailingZeros(cells), u = first & 7, v = first >> 3;
			int width = width(cells, u, v), height = depth(cells, u, v, width);
			cells &= ~rectangle(u, v, width, height);
			count++;
		}
		return count;
	}

	private static int countGreedyCapped(long cells, int maxCount) {
		int count = 0;
		while (cells != 0L) {
			if (++count > maxCount) {
				return count;
			}
			int first = Long.numberOfTrailingZeros(cells), u = first & 7, v = first >> 3;
			int width = width(cells, u, v), height = depth(cells, u, v, width);
			cells &= ~rectangle(u, v, width, height);
		}
		return count;
	}

	private static int width(long cells, int u, int v) {
		int shift = u + (v << 3);
		int zeros = Long.numberOfTrailingZeros(~(cells >>> shift));
		int max = SIZE - u;
		return zeros < max ? zeros : max;
	}

	private static int depth(long cells, int u, int v, int width) {
		long row = ((1L << width) - 1L) << u;
		int depth = 1;
		while (v + depth < SIZE && ((cells >>> ((v + depth) << 3)) & row) == row) {
			depth++;
		}
		return depth;
	}

	static long rectangle(int u, int v, int width, int height) {
		long row = ((1L << width) - 1L) << u;
		long mask = (0x0101_0101_0101_0101L >>> ((8 - height) << 3)) << (v << 3);
		// Multiply row by vertical bit-stride 0x0101... to replicate across `height` rows in one IMUL!
		return row * mask;
	}
}
