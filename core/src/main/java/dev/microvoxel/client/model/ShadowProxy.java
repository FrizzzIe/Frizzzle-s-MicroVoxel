package dev.microvoxel.client.model;

import java.util.Arrays;
import dev.microvoxel.terrain.geometry.QuarterMask;

/**
 * A coarser shape of the quarter terrain of a section that only the shadow map is drawn from. Its cells are half
 * blocks, of 2 x 2 x 2 quarters, and a cell is in it only where all eight of its quarters are solid: the shape
 * lies wholly within the fine one, so that it never shadows the surface it stands for. Where it was any larger,
 * the ground would be shadowed by what is drawn of itself in the shadow map. The faces between its cells and
 * what is solid around them are left out, and faces of a kind in a plane are merged into rectangles up to
 * {@link #MAX_SPAN} cells on a side. Keeping merged quads bounded is essential because shader packs distort shadow
 * coordinates nonlinearly at the vertices while depth is interpolated linearly across each triangle; an unbounded
 * quad bows towards the sun across its interior and casts phantom shadows onto unobstructed ground.
 */
public final class ShadowProxy {
	/** Cells to a side of a section. */
	public static final int CELLS = 32;
	/** Maximum merged quad span in half-block cells (2 blocks), keeping nonlinear shadow distortion error below shader bias. */
	public static final int MAX_SPAN = 4;
	/** The quarters of each of the eight cells of a block, by {@code x + 2 * z + 4 * y} of the cell. */
	private static final long[] CELL_QUARTERS = new long[8];

	static {
		for (int cell = 0; cell < 8; cell++) {
			int cx = cell & 1, cz = cell >> 1 & 1, cy = cell >> 2;
			long quarters = 0;
			for (int y = 0; y < 2; y++) {
				for (int z = 0; z < 2; z++) {
					for (int x = 0; x < 2; x++) {
						quarters |= 1L << QuarterMask.index(cx * 2 + x, cy * 2 + y, cz * 2 + z);
					}
				}
			}
			CELL_QUARTERS[cell] = quarters;
		}
	}

	/** The cells, a row along x in each int, by {@code y * CELLS + z}. */
	private final int[] rows = new int[CELLS * CELLS];
	/** Of what kind the cells of each block are, by {@code y << 8 | z << 4 | x} of the block. */
	private final int[] kinds = new int[16 * 16 * 16];
	/** The kinds of the faces of a plane that are yet to be merged, by {@code v * CELLS + u}; 0 is none. */
	private final int[] plane = new int[CELLS * CELLS];
	/** Bitmask of occupied u columns in each v row of {@link #plane}. */
	private final int[] planeRowBits = new int[CELLS];
	/** Scratch per-y mask of exposed x positions for the x-axis pass. */
	private final int[] yHasExp = new int[CELLS];
	/** Bitmasks of y layers and z columns that hold at least one cell. */
	private int occupiedY, occupiedZ;

	/** Whether the cell at the coordinates is solid; they are of cells of the section, from -1 to {@link #CELLS}. */
	public interface Surroundings {
		boolean solid(int x, int y, int z);
	}

	/** What a merged face is handed to. */
	public interface Faces {
		/**
		 * @param kind     as it was added
		 * @param axis     0, 1 or 2 for x, y and z
		 * @param positive whether the face looks along the axis or against it
		 * @param corners  the four corners, x, y and z of each in blocks of the section, in the order in which
		 *                 they go around counterclockwise seen from where the face looks
		 */
		void face(int kind, int axis, boolean positive, float[] corners);
	}

	public void clear() {
		for (int ym = occupiedY; ym != 0; ym &= ym - 1) {
			int base = Integer.numberOfTrailingZeros(ym) * CELLS;
			Arrays.fill(rows, base, base + CELLS, 0);
		}
		occupiedY = 0;
		occupiedZ = 0;
	}

	public boolean isEmpty() {
		return occupiedY == 0;
	}

	/** The quarters of the cell, from 0 to 7 as {@code x + 2 * z + 4 * y} of it in its block, as a quarter mask. */
	public static long quarters(int cell) {
		return CELL_QUARTERS[cell];
	}

	/** Adds those cells of a block that are wholly in its mask, for a block at the coordinates in the section. */
	public void add(int x, int y, int z, long mask, int kind) {
		add(x, y, z, mask, kind, 8);
	}

	/**
	 * Adds those cells of a block that at least some of the quarters of are in its mask. Leaves, which light comes
	 * through as it is and which are not the surface that is shadowed, need not lie within the fine shape.
	 *
	 * @param least of the eight quarters of a cell
	 */
	public void add(int x, int y, int z, long mask, int kind, int least) {
		kinds[y << 8 | z << 4 | x] = kind;
		for (int cell = 0; cell < 8; cell++) {
			if (Long.bitCount(mask & CELL_QUARTERS[cell]) >= least) {
				int cx = x * 2 + (cell & 1), cy = y * 2 + (cell >> 2), cz = z * 2 + (cell >> 1 & 1);
				rows[cy * CELLS + cz] |= 1 << cx;
				occupiedY |= 1 << cy;
				occupiedZ |= 1 << cz;
			}
		}
	}

	public boolean has(int x, int y, int z) {
		return x >= 0 && y >= 0 && z >= 0 && x < CELLS && y < CELLS && z < CELLS && (rows[y * CELLS + z] >>> x & 1) != 0;
	}

	/** Hands every face of the shape that is not against a solid cell to {@code faces}, merged up to {@link #MAX_SPAN}. */
	public void mesh(Surroundings around, Faces faces) {
		mesh(around, MAX_SPAN, faces);
	}

	/** Hands every face of the shape that is not against a solid cell to {@code faces}, merged up to {@code maxSpan} half-block cells. */
	public void mesh(Surroundings around, int maxSpan, Faces faces) {
		if (occupiedY == 0) {
			return;
		}
		int span = dev.microvoxel.MathCompat.clamp(maxSpan, 1, CELLS);
		float[] corners = new float[12];
		meshAxisX(false, around, span, corners, faces);
		meshAxisX(true, around, span, corners, faces);
		meshAxisY(false, around, span, corners, faces);
		meshAxisY(true, around, span, corners, faces);
		meshAxisZ(false, around, span, corners, faces);
		meshAxisZ(true, around, span, corners, faces);
	}

	private void meshAxisX(boolean positive, Surroundings around, int maxSpan, float[] corners, Faces faces) {
		int step = positive ? 1 : -1;
		int anyX = 0;
		for (int ym = occupiedY; ym != 0; ym &= ym - 1) {
			int y = Integer.numberOfTrailingZeros(ym);
			int rowBase = y * CELLS;
			int acc = 0;
			for (int zm = occupiedZ; zm != 0; zm &= zm - 1) {
				int z = Integer.numberOfTrailingZeros(zm);
				int row = rows[rowBase + z];
				if (row != 0) {
					acc |= positive ? (row & ~(row >>> 1)) : (row & ~(row << 1));
				}
			}
			yHasExp[y] = acc;
			anyX |= acc;
		}
		for (int xm = anyX; xm != 0; xm &= xm - 1) {
			int x = Integer.numberOfTrailingZeros(xm);
			int nx = x + step;
			int bitX = 1 << x;
			int bitNX = nx >= 0 && nx < CELLS ? 1 << nx : 0;
			int rowMask = 0;
			for (int ym = occupiedY; ym != 0; ym &= ym - 1) {
				int y = Integer.numberOfTrailingZeros(ym);
				if ((yHasExp[y] & bitX) == 0) {
					continue;
				}
				int rowBase = y * CELLS;
				int kindYX = (y >> 1) << 8 | (x >> 1);
				int bitY = 1 << y;
				for (int zm = occupiedZ; zm != 0; zm &= zm - 1) {
					int z = Integer.numberOfTrailingZeros(zm);
					int row = rows[rowBase + z];
					if ((row & bitX) != 0 && (row & bitNX) == 0 && !around.solid(nx, y, z)) {
						plane[z * CELLS + y] = kinds[kindYX | (z >> 1) << 4] + 1;
						planeRowBits[z] |= bitY;
						rowMask |= 1 << z;
					}
				}
			}
			if (rowMask != 0) {
				merge(0, 1, 2, positive, x, rowMask, maxSpan, corners, faces);
			}
		}
	}

	private void meshAxisY(boolean positive, Surroundings around, int maxSpan, float[] corners, Faces faces) {
		int step = positive ? 1 : -1;
		for (int ym = occupiedY; ym != 0; ym &= ym - 1) {
			int y = Integer.numberOfTrailingZeros(ym);
			int ny = y + step;
			int rowBase = y * CELLS;
			int nbrBase = ny >= 0 && ny < CELLS ? ny * CELLS : -1;
			int kindY = (y >> 1) << 8;
			int rowMask = 0;
			for (int zm = occupiedZ; zm != 0; zm &= zm - 1) {
				int z = Integer.numberOfTrailingZeros(zm);
				int row = rows[rowBase + z];
				if (row == 0) {
					continue;
				}
				int exp = nbrBase >= 0 ? row & ~rows[nbrBase + z] : row;
				if (exp == 0) {
					continue;
				}
				int kindYZ = kindY | (z >> 1) << 4;
				int bitZ = 1 << z;
				for (int xm = exp; xm != 0; xm &= xm - 1) {
					int x = Integer.numberOfTrailingZeros(xm);
					if (!around.solid(x, ny, z)) {
						plane[x * CELLS + z] = kinds[kindYZ | (x >> 1)] + 1;
						planeRowBits[x] |= bitZ;
						rowMask |= 1 << x;
					}
				}
			}
			if (rowMask != 0) {
				merge(1, 2, 0, positive, y, rowMask, maxSpan, corners, faces);
			}
		}
	}

	private void meshAxisZ(boolean positive, Surroundings around, int maxSpan, float[] corners, Faces faces) {
		int step = positive ? 1 : -1;
		for (int zm = occupiedZ; zm != 0; zm &= zm - 1) {
			int z = Integer.numberOfTrailingZeros(zm);
			int nz = z + step;
			boolean inBounds = nz >= 0 && nz < CELLS;
			int kindZ = (z >> 1) << 4;
			int rowMask = 0;
			for (int ym = occupiedY; ym != 0; ym &= ym - 1) {
				int y = Integer.numberOfTrailingZeros(ym);
				int rowBase = y * CELLS;
				int row = rows[rowBase + z];
				if (row == 0) {
					continue;
				}
				int exp = inBounds ? row & ~rows[rowBase + nz] : row;
				if (exp == 0) {
					continue;
				}
				int kindYZ = (y >> 1) << 8 | kindZ;
				int rowBits = 0;
				for (int xm = exp; xm != 0; xm &= xm - 1) {
					int x = Integer.numberOfTrailingZeros(xm);
					if (!around.solid(x, y, nz)) {
						plane[rowBase + x] = kinds[kindYZ | (x >> 1)] + 1;
						rowBits |= 1 << x;
					}
				}
				if (rowBits != 0) {
					planeRowBits[y] |= rowBits;
					rowMask |= 1 << y;
				}
			}
			if (rowMask != 0) {
				merge(2, 0, 1, positive, z, rowMask, maxSpan, corners, faces);
			}
		}
	}

	private void merge(int axis, int u, int v, boolean positive, int layer, int rowMask, int maxSpan, float[] corners, Faces faces) {
		float depth = (positive ? layer + 1 : layer) * 0.5F;
		for (int bm = rowMask; bm != 0; bm &= bm - 1) {
			int b = Integer.numberOfTrailingZeros(bm);
			int bits = planeRowBits[b];
			while (bits != 0) {
				int a = Integer.numberOfTrailingZeros(bits);
				int rowOff = b * CELLS;
				int kind = plane[rowOff + a];
				int maxW = Math.min(CELLS - a, maxSpan);
				int width = 1;
				while (width < maxW && plane[rowOff + a + width] == kind) {
					width++;
				}
				int maxH = Math.min(CELLS - b, maxSpan);
				int spanBits = (-1 >>> (32 - width)) << a;
				int height = 1;
				grow:
				while (height < maxH && (planeRowBits[b + height] & spanBits) == spanBits) {
					int nextOff = (b + height) * CELLS + a;
					for (int i = 0; i < width; i++) {
						if (plane[nextOff + i] != kind) {
							break grow;
						}
					}
					height++;
				}
				for (int j = 0; j < height; j++) {
					planeRowBits[b + j] &= ~spanBits;
					int off = (b + j) * CELLS + a;
					for (int i = 0; i < width; i++) {
						plane[off + i] = 0;
					}
				}
				bits = planeRowBits[b];
				float u0 = a * 0.5F, u1 = (a + width) * 0.5F, v0 = b * 0.5F, v1 = (b + height) * 0.5F;
				// The u and v axes follow the axis around, so u, v and the axis are as x, y and z.
				if (positive) {
					corner(corners, 0, axis, u, v, depth, u0, v0);
					corner(corners, 1, axis, u, v, depth, u1, v0);
					corner(corners, 2, axis, u, v, depth, u1, v1);
					corner(corners, 3, axis, u, v, depth, u0, v1);
				} else {
					corner(corners, 0, axis, u, v, depth, u0, v0);
					corner(corners, 1, axis, u, v, depth, u0, v1);
					corner(corners, 2, axis, u, v, depth, u1, v1);
					corner(corners, 3, axis, u, v, depth, u1, v0);
				}
				faces.face(kind - 1, axis, positive, corners);
			}
		}
	}

	private static void corner(float[] corners, int corner, int axis, int u, int v, float depth, float atU, float atV) {
		corners[corner * 3 + axis] = depth;
		corners[corner * 3 + u] = atU;
		corners[corner * 3 + v] = atV;
	}
}
