package dev.microvoxel.terrain.geometry;

import java.util.ArrayList;
import java.util.List;

/** Lossless rectangles and collision boxes for arbitrary quarter occupancy. */
public final class QuarterGeometry {
	public record Face(int axis, boolean positive, int plane, int u, int v, int width, int height) {
	}

	public record Box(int x, int y, int z, int width, int height, int depth) {
	}

	@FunctionalInterface
	public interface FaceConsumer {
		void accept(int axis, boolean positive, int plane, int u, int v, int width, int height);
	}

	// A 4x4 plane takes at most eight rectangles. Pack each as a nonzero byte, first one lowest.
	private static final long[] RECTANGLES = new long[1 << 16];
	private static final long[] PREFER_V = new long[1024];
	private static final long[] PREFER_OR_TIE_V = new long[1024];

	static {
		for (int mask = 1; mask <= 0xFFFF; mask++) {
			int first = Integer.numberOfTrailingZeros(mask), u = first & 3, v = first >> 2;
			int w = width(mask, u, v), h = depth(mask, u, v, w);
			int rest = mask & ~rectangle(u, v, w, h);
			int code = first | ((w - 1) << 4) | ((h - 1) << 6);
			// Removing the first rectangle always leaves a smaller, already decomposed mask.
			if ((RECTANGLES[rest] >>> 56) != 0) throw new AssertionError("Quarter plane overflow");
			RECTANGLES[mask] = (RECTANGLES[rest] << 8) | (code + 1);
		}
		for (int mask = 1; mask <= 0xFFFF; mask++) {
			int cu = 8 - (Long.numberOfLeadingZeros(RECTANGLES[mask]) >>> 3);
			int cv = 8 - (Long.numberOfLeadingZeros(RECTANGLES[transpose(mask)]) >>> 3);
			if (cv < cu) {
				PREFER_V[mask >>> 6] |= 1L << mask;
				PREFER_OR_TIE_V[mask >>> 6] |= 1L << mask;
			} else if (cv == cu) {
				PREFER_OR_TIE_V[mask >>> 6] |= 1L << mask;
			}
		}
	}

	private QuarterGeometry() {
	}

	public static List<Face> faces(long mask) {
		return faces(mask, null);
	}

	/** Neighbor masks are indexed axis*2 + side, expressed in the same world u/v axes. */
	public static List<Face> faces(long mask, int[] neighborBoundaries) {
		List<Face> faces = new ArrayList<>();
		forEachFace(mask, neighborBoundaries, (axis, positive, plane, u, v, width, height) ->
				faces.add(new Face(axis, positive, plane, u, v, width, height)));
		return List.copyOf(faces);
	}

	/** Same rectangles and order as {@link #faces}, without allocating a face list or rectangle records. */
	public static void forEachFace(long mask, int[] neighborBoundaries, FaceConsumer consumer) {
		forEachFace(mask, mask, neighborBoundaries, consumer);
	}

	/**
	 * The faces of a part of a block's cells, where they are not against the others: those of one of its two
	 * materials, of which the solid is both.
	 */
	public static void forEachFace(long mask, long solid, int[] neighborBoundaries, FaceConsumer consumer) {
		if (neighborBoundaries != null && neighborBoundaries.length != 6) {
			throw new IllegalArgumentException("Expected six neighbor boundaries");
		}
		for (int axis = 0; axis < 3; axis++) {
			long planes = axisPlanes(mask, axis);
			long all = solid == mask ? planes : axisPlanes(solid, axis);
			long below = all << 16, above = all >>> 16;
			if (neighborBoundaries != null) {
				below |= neighborBoundaries[axis * 2] & 0xFFFFL;
				above |= (long) neighborBoundaries[axis * 2 + 1] << 48;
			}
			emitPlanes(planes & ~below, axis, false, consumer);
			emitPlanes(planes & ~above, axis, true, consumer);
		}
	}

	/** Permute x + 4*z + 16*y into four consecutive 16-bit planes, preserving world U/V order. */
	private static long axisPlanes(long mask, int axis) {
		if (axis == 1) return mask;
		if (axis == 0) {
			// Exchange the two x index bits with the two y index bits.
			mask = swapBits(mask, 15, 0x0000_AAAA_0000_AAAAL);
			return swapBits(mask, 30, 0x0000_0000_CCCC_CCCCL);
		}
		// Exchange z and y.
		mask = swapBits(mask, 12, 0x0000_F0F0_0000_F0F0L);
		return swapBits(mask, 24, 0x0000_0000_FF00_FF00L);
	}

	private static long swapBits(long bits, int shift, long low) {
		long delta = (bits ^ (bits >>> shift)) & low;
		return bits ^ delta ^ (delta << shift);
	}

	private static void emitPlanes(long planes, int axis, boolean positive, FaceConsumer consumer) {
		while (planes != 0) {
			int shift = Long.numberOfTrailingZeros(planes) & ~15;
			int cells = (int) (planes >>> shift) & 0xFFFF;
			planes &= ~(0xFFFFL << shift);
			int plane = (shift >>> 4) + (positive ? 1 : 0);
			boolean vertical = axis == 2 ? preferOrTieVertical(cells) : preferVertical(cells);
			long rects = RECTANGLES[vertical ? transpose(cells) : cells];
			while (rects != 0) {
				int code = ((int) rects & 255) - 1;
				int u = code & 3, v = (code >>> 2) & 3;
				int w = ((code >>> 4) & 3) + 1, h = (code >>> 6) + 1;
				if (vertical) consumer.accept(axis, positive, plane, v, u, h, w);
				else consumer.accept(axis, positive, plane, u, v, w, h);
				rects >>>= 8;
			}
		}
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
				if (cells == 0) {
					continue;
				}
				if (preferVertical(cells)) {
					int t = transpose(cells);
					while (t != 0) {
						int tf = Integer.numberOfTrailingZeros(t), tz = tf & 3, tx = tf >> 2;
						int depth = width(t, tz, tx), width = depth(t, tz, tx, depth);
						boxes.add(new Box(tx, start, tz, width, end - start, depth));
						t &= ~rectangle(tz, tx, depth, width);
					}
				} else {
					while (cells != 0) {
						int first = Integer.numberOfTrailingZeros(cells), x = first & 3, z = first >> 2;
						int width = width(cells, x, z), depth = depth(cells, x, z, width);
						boxes.add(new Box(x, start, z, width, end - start, depth));
						cells &= ~rectangle(x, z, width, depth);
					}
				}
			}
		}
		return List.copyOf(boxes);
	}

	static boolean preferVertical(int cells) {
		return (PREFER_V[(cells & 0xFFFF) >>> 6] & (1L << cells)) != 0L;
	}

	static boolean preferOrTieVertical(int cells) {
		return (PREFER_OR_TIE_V[(cells & 0xFFFF) >>> 6] & (1L << cells)) != 0L;
	}

	static int transpose(int cells) {
		int t = (cells ^ (cells >>> 3)) & 0x0A0A;
		cells ^= t ^ (t << 3);
		t = (cells ^ (cells >>> 6)) & 0x00CC;
		return (cells ^ t ^ (t << 6)) & 0xFFFF;
	}

	static int countGreedy(int cells) {
		int count = 0;
		while (cells != 0) {
			int first = Integer.numberOfTrailingZeros(cells), u = first & 3, v = first >> 2;
			int width = width(cells, u, v), height = depth(cells, u, v, width);
			cells &= ~rectangle(u, v, width, height);
			count++;
		}
		return count;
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
