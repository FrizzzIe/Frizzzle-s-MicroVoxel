package dev.microvoxel.terrain.geometry;

/**
 * Snow drawn as a surface fitted through the tops of its quarter columns, and not as the steps that they make. See
 * {@code docs/realistic-snow.md}.
 *
 * <p>Each column is drawn as a quad whose four corners are on the quarter grid. A corner is as high as the mean of
 * the columns that meet there, of those that are near enough in height to the column being drawn to be the same
 * sheet of snow: within {@link #CREASE}. So a step of a quarter between two columns becomes a slope from the
 * middle of one to the middle of the other, and two columns of the same sheet always agree on the corners they
 * share, which leaves no crack between them.
 *
 * <p>As that is every step short of a whole block, two columns side by side are the same sheet unless one of them
 * is a wall or a drop. Where one of the columns at a corner is apart from the column being drawn but not from
 * another column there, the two do not agree on the corner: the gap between them is closed by a {@link Skirt} from
 * the higher one. Where any of the columns at a corner is not snow at all
 * (rock, something over it), or is higher or lower than the column by {@link #DROP} or more, the corner stays at
 * the column's own height, so that the surface meets everything else exactly where the cells do: the side of a
 * column over a drop, or under a wall, is drawn as its cells are, and has no skirt.
 *
 * <p>Heights are in blocks from the bottom of the block being drawn, and may be outside it for the columns of
 * blocks above or below. They are given for a window of {@link #WINDOW} by {@link #WINDOW} columns: the block's
 * four by four and two rings of its neighbours' about them, the second of which is only for the corners of the
 * first, which skirts need. {@link Float#NaN} where a column has no snow surface to fit; negative infinity where it
 * goes down further than was looked, and positive infinity where it goes up further. As what is a drop or a wall
 * from a column of the block is so from the columns beside it, what is fitted does not depend on how far was looked,
 * so long as it is from two blocks below the block to three above.
 */
public final class SnowSurface {
	/** Columns about a block that are looked at on each side of it, and so how wide the window is. */
	public static final int PAD = 2, WINDOW = 4 + 2 * PAD;
	/** The highest step between two columns, in blocks, that is fitted over and not drawn upright. */
	public static final float CREASE = 0.75f;
	/** How much higher or lower a column beside one is, in blocks, at which it is a wall or a drop and not the same snow. */
	public static final float DROP = 1f;
	/** The width of a column, in blocks. */
	public static final float COLUMN = 0.25f;
	/** Heights closer than this are the same. */
	private static final float EPSILON = 1.0E-4f;

	private SnowSurface() {
	}

	/** Where a column is in the window, for x and z from {@code -PAD} to {@code 3 + PAD}, in the block's columns. */
	public static int window(int x, int z) {
		return x + PAD + WINDOW * (z + PAD);
	}

	/** The x and z offsets of the corners of a column, in order: (x, z), (x + 1, z), (x + 1, z + 1), (x, z + 1). */
	private static final int[] CORNER_X = { 0, 1, 1, 0 }, CORNER_Z = { 0, 0, 1, 1 };

	/**
	 * How high a corner of a column is drawn, or NaN if the column has no snow surface, or none that was seen.
	 *
	 * @param x      the column, from {@code 1 - PAD} to {@code 2 + PAD}
	 * @param corner 0 to 3, in the order of {@link #corners}
	 */
	public static float corner(float[] tops, int x, int z, int corner) {
		check(tops);
		float own = tops[window(x, z)];
		if (!Float.isFinite(own)) {
			return Float.NaN;
		}
		// The four columns that meet at the corner are those about the grid point (gx, gz).
		int gx = x + CORNER_X[corner], gz = z + CORNER_Z[corner];
		float sum = 0;
		int count = 0;
		for (int dz = -1; dz <= 0; dz++) {
			for (int dx = -1; dx <= 0; dx++) {
				float top = tops[window(gx + dx, gz + dz)];
				if (apart(top, own)) {
					return own;
				}
				if (Math.abs(top - own) <= CREASE + EPSILON) {
					sum += top;
					count++;
				}
			}
		}
		return sum / count;
	}

	/**
	 * The four corners of each of the block's sixteen columns, at {@code 4 * (x + 4 * z) + corner}: NaN for all four
	 * of a column with no snow surface.
	 */
	public static float[] corners(float[] tops) {
		check(tops);
		float[] corners = new float[64];
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				for (int corner = 0; corner < 4; corner++) {
					corners[4 * (x + 4 * z) + corner] = corner(tops, x, z, corner);
				}
			}
		}
		return corners;
	}

	/**
	 * An upright quad down one side of a column, from its own edge to that of the column beside it, where that is
	 * lower: what closes a bank. Its ends are the two corners of that side, in the order that the column's corners
	 * go round; the bottom of an end is never above its top.
	 *
	 * @param x    the column, in the block
	 * @param side 0 for the side towards negative z (corners 0 to 1), then 1 towards positive x, 2 positive z, 3
	 *             negative x, going round as the corners do
	 */
	public record Skirt(int x, int z, int side, float top0, float top1, float bottom0, float bottom1) {
	}

	/** Each side of a column that is beside the next column across, at that offset in x and z. */
	private static final int[] SIDE_X = { 0, 1, 0, -1 }, SIDE_Z = { -1, 0, 1, 0 };

	/**
	 * The skirts of the block's columns: one down each side of a column that is higher, at either end, than the
	 * column beside it is there. A column beside one that is not snow, or over a drop, has none on that side, as the
	 * cells there are drawn as they are.
	 */
	public static java.util.List<Skirt> skirts(float[] tops) {
		check(tops);
		java.util.List<Skirt> skirts = new java.util.ArrayList<>();
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				if (!Float.isFinite(tops[window(x, z)])) {
					continue;
				}
				for (int side = 0; side < 4; side++) {
					int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
					if (!joins(tops, x, z, nx, nz)) {
						continue;
					}
					// This side's corners, and the same two points as corners of the column beside it, which has them
					// on its opposite side the other way round.
					int a = side, b = (side + 1) & 3;
					float top0 = corner(tops, x, z, a), top1 = corner(tops, x, z, b);
					float near0 = corner(tops, nx, nz, opposite(a, side)), near1 = corner(tops, nx, nz, opposite(b, side));
					if (top0 > near0 + EPSILON || top1 > near1 + EPSILON) {
						skirts.add(new Skirt(x, z, side, top0, top1, Math.min(top0, near0), Math.min(top1, near1)));
					}
				}
			}
		}
		return skirts;
	}

	/**
	 * Whether a column of snow and the one beside it are the same snow, as far as its side between them goes: the
	 * other is snow and neither a drop nor a wall. Its side there is then drawn by the fitted surface and skirts, and
	 * not as its cells are.
	 */
	public static boolean joins(float[] tops, int x, int z, int nx, int nz) {
		float own = tops[window(x, z)], near = tops[window(nx, nz)];
		return Float.isFinite(own) && !apart(near, own);
	}

	/** Whether two columns are too far apart in height to be the same snow, or one of them is not snow at all. */
	private static boolean apart(float a, float b) {
		return !(Math.abs(a - b) < DROP - EPSILON);
	}

	/** Which corner of the column across a side is the same point as a corner of this one. */
	private static int opposite(int corner, int side) {
		// Across x (sides 1 and 3) the x offset flips; across z (sides 0 and 2) the z offset does.
		int cx = CORNER_X[corner], cz = CORNER_Z[corner];
		if ((side & 1) == 1) {
			cx = 1 - cx;
		} else {
			cz = 1 - cz;
		}
		for (int other = 0; other < 4; other++) {
			if (CORNER_X[other] == cx && CORNER_Z[other] == cz) {
				return other;
			}
		}
		throw new AssertionError();
	}

	/** Per-thread scratch for computing column corners and facet normals without per-corner heap allocations. */
	private static final ThreadLocal<float[]> NORMAL_SCRATCH = ThreadLocal.withInitial(() -> new float[6 * 6 * 4 + 6 * 6 * 3]);

	/**
	 * The normals to draw the corners of the block's columns with, at {@code 3 * (4 * (x + 4 * z) + corner)}, each of
	 * unit length: the mean of those of the quads that meet at the corner and are drawn through it, so that the
	 * light goes smoothly over the sheet and not by facets. Zero for a column with no snow surface.
	 */
	public static float[] normals(float[] tops) {
		check(tops);
		float[] normals = new float[192];
		normalsInto(tops, normals);
		return normals;
	}

	/** Writes the 192 corner-normal floats into {@code normals} without allocating intermediate arrays. */
	public static void normalsInto(float[] tops, float[] normals) {
		check(tops);
		// Precompute the 4 corners and facet normal for every column in [-1..4] x [-1..4] (6 x 6 = 36 columns).
		float[] scratch = NORMAL_SCRATCH.get();
		final int facetBase = 6 * 6 * 4;
		for (int oz = -1; oz <= 4; oz++) {
			for (int ox = -1; ox <= 4; ox++) {
				int colIdx = (ox + 1) + 6 * (oz + 1);
				int cOff = colIdx << 2;
				float c0 = cornerUnchecked(tops, ox, oz, 0);
				scratch[cOff] = c0;
				if (Float.isNaN(c0)) {
					scratch[cOff + 1] = Float.NaN;
					scratch[cOff + 2] = Float.NaN;
					scratch[cOff + 3] = Float.NaN;
					continue;
				}
				float c1 = cornerUnchecked(tops, ox, oz, 1);
				float c2 = cornerUnchecked(tops, ox, oz, 2);
				float c3 = cornerUnchecked(tops, ox, oz, 3);
				scratch[cOff + 1] = c1;
				scratch[cOff + 2] = c2;
				scratch[cOff + 3] = c3;
				float slopeX = ((c1 + c2) - (c0 + c3)) * (0.5f / COLUMN);
				float slopeZ = ((c2 + c3) - (c0 + c1)) * (0.5f / COLUMN);
				float invLen = (float) (1.0 / Math.sqrt(slopeX * slopeX + 1.0f + slopeZ * slopeZ));
				int fOff = facetBase + colIdx * 3;
				scratch[fOff] = -slopeX * invLen;
				scratch[fOff + 1] = invLen;
				scratch[fOff + 2] = -slopeZ * invLen;
			}
		}
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				int ownOff = ((x + 1) + 6 * (z + 1)) << 2;
				if (Float.isNaN(scratch[ownOff])) {
					int base = 3 * (4 * (x + 4 * z));
					for (int i = 0; i < 12; i++) normals[base + i] = 0;
					continue;
				}
				for (int corner = 0; corner < 4; corner++) {
					float height = scratch[ownOff + corner];
					int gx = x + CORNER_X[corner], gz = z + CORNER_Z[corner];
					float nx = 0, ny = 0, nz = 0;
					for (int dz = -1; dz <= 0; dz++) {
						for (int dx = -1; dx <= 0; dx++) {
							int ox = gx + dx, oz = gz + dz;
							int colIdx = (ox + 1) + 6 * (oz + 1);
							// Corner index of grid point (gx, gz) in column (ox, oz): (dx==0?0:1, dz==0?0:1) -> corner
							int at = dz == 0 ? (dx == 0 ? 0 : 1) : (dx == 0 ? 3 : 2);
							float there = scratch[(colIdx << 2) + at];
							if (Float.isNaN(there) || Math.abs(there - height) > EPSILON) {
								continue;
							}
							int fOff = facetBase + colIdx * 3;
							nx += scratch[fOff];
							ny += scratch[fOff + 1];
							nz += scratch[fOff + 2];
						}
					}
					float invLen = (float) (1.0 / Math.sqrt(nx * nx + ny * ny + nz * nz));
					int at = 3 * (4 * (x + 4 * z) + corner);
					normals[at] = nx * invLen;
					normals[at + 1] = ny * invLen;
					normals[at + 2] = nz * invLen;
				}
			}
		}
	}

	private static float cornerUnchecked(float[] tops, int x, int z, int corner) {
		float own = tops[window(x, z)];
		if (!Float.isFinite(own)) {
			return Float.NaN;
		}
		int gx = x + CORNER_X[corner], gz = z + CORNER_Z[corner];
		float sum = 0;
		int count = 0;
		for (int dz = -1; dz <= 0; dz++) {
			for (int dx = -1; dx <= 0; dx++) {
				float top = tops[window(gx + dx, gz + dz)];
				if (apart(top, own)) {
					return own;
				}
				if (Math.abs(top - own) <= CREASE + EPSILON) {
					sum += top;
					count++;
				}
			}
		}
		return sum / count;
	}

	private static void check(float[] tops) {
		if (tops.length != WINDOW * WINDOW) {
			throw new IllegalArgumentException("A window is " + WINDOW + " by " + WINDOW + " columns, not " + tops.length);
		}
	}
}
