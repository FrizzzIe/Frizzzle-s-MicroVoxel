package dev.microvoxel.client.model;

import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;

/**
 * Pure-Java geometry utilities and CPU reference 3D DDA raycaster for Tight-AABB Brick Proxy rendering.
 *
 * <p>Coordinates of tight bounds are packed into 24 bits in 1/8-block units ({@code 0..8}):
 * {@code minX | (maxX << 4) | (minY << 8) | (maxY << 12) | (minZ << 16) | (maxZ << 20)}.
 * Face indices follow {@code axis * 2 + (positive ? 1 : 0)}: {@code 0=-X, 1=+X, 2=-Y, 3=+Y, 4=-Z, 5=+Z}.
 */
public final class BrickGeometry {
	public static final int FACE_NEG_X = 0;
	public static final int FACE_POS_X = 1;
	public static final int FACE_NEG_Y = 2;
	public static final int FACE_POS_Y = 3;
	public static final int FACE_NEG_Z = 4;
	public static final int FACE_POS_Z = 5;

	private static final long F_COL_X0 = 0x0101_0101_0101_0101L;
	private static final ThreadLocal<int[]> FACE_COUNT_SCRATCH = ThreadLocal.withInitial(() -> new int[1]);

	private BrickGeometry() {}

	/** Packs 1/8-block AABB bounds ({@code 0..8}) into a 24-bit integer. */
	public static int packBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
		return (minX & 0xF) | ((maxX & 0xF) << 4)
				| ((minY & 0xF) << 8) | ((maxY & 0xF) << 12)
				| ((minZ & 0xF) << 16) | ((maxZ & 0xF) << 20);
	}

	public static int minX(int bounds) { return bounds & 0xF; }
	public static int maxX(int bounds) { return (bounds >>> 4) & 0xF; }
	public static int minY(int bounds) { return (bounds >>> 8) & 0xF; }
	public static int maxY(int bounds) { return (bounds >>> 12) & 0xF; }
	public static int minZ(int bounds) { return (bounds >>> 16) & 0xF; }
	public static int maxZ(int bounds) { return (bounds >>> 20) & 0xF; }

	/** Computes tight 1/8-block AABB bounds for a 4 x 4 x 4 {@link QuarterMask}, or 0 if empty. */
	public static int tightQuarterBounds(long mask) {
		if (mask == 0L) {
			return 0;
		}
		int minY = Long.numberOfTrailingZeros(mask) >>> 4;
		int maxY = ((63 - Long.numberOfLeadingZeros(mask)) >>> 4) + 1;

		int xz = QuarterMask.occupiedColumns(mask);
		int zBits = 0;
		if ((xz & 0x000F) != 0) zBits |= 1;
		if ((xz & 0x00F0) != 0) zBits |= 2;
		if ((xz & 0x0F00) != 0) zBits |= 4;
		if ((xz & 0xF000) != 0) zBits |= 8;
		int minZ = Integer.numberOfTrailingZeros(zBits);
		int maxZ = 32 - Integer.numberOfLeadingZeros(zBits);

		int xBits = (xz | (xz >>> 4) | (xz >>> 8) | (xz >>> 12)) & 0xF;
		int minX = Integer.numberOfTrailingZeros(xBits);
		int maxX = 32 - Integer.numberOfLeadingZeros(xBits);

		return packBounds(minX << 1, maxX << 1, minY << 1, maxY << 1, minZ << 1, maxZ << 1);
	}

	/** Computes tight 1/8-block AABB bounds for eight flat 8 x 8 layers starting at {@code offset}, or 0 if empty. */
	public static int tightFineBounds(long[] layers, int offset) {
		int minY = 8, maxY = 0;
		long orAll = 0L;
		for (int y = 0; y < TerrainFine.SIZE; y++) {
			long layer = layers[offset + y];
			if (layer != 0L) {
				if (minY == 8) minY = y;
				maxY = y + 1;
				orAll |= layer;
			}
		}
		if (orAll == 0L) {
			return 0;
		}
		int minZ = Long.numberOfTrailingZeros(orAll) >>> 3;
		int maxZ = ((63 - Long.numberOfLeadingZeros(orAll)) >>> 3) + 1;

		long xOr = orAll | (orAll >>> 32);
		xOr |= xOr >>> 16;
		xOr |= xOr >>> 8;
		int xBits = (int) (xOr & 0xFFL);
		int minX = Integer.numberOfTrailingZeros(xBits);
		int maxX = 32 - Integer.numberOfLeadingZeros(xBits);

		return packBounds(minX, maxX, minY, maxY, minZ, maxZ);
	}

	/** Returns true iff the occupied 1/4 cells completely fill their tight AABB (a simple solid box, 0 DDA needed). */
	public static boolean isSolidQuarterBox(long mask, int bounds) {
		if (mask == 0L || bounds == 0) return false;
		int dx = (maxX(bounds) - minX(bounds)) >> 1;
		int dy = (maxY(bounds) - minY(bounds)) >> 1;
		int dz = (maxZ(bounds) - minZ(bounds)) >> 1;
		return Long.bitCount(mask) == dx * dy * dz;
	}

	/** Returns true iff the occupied 1/8 cells completely fill their tight AABB (a simple solid box, 0 DDA needed). */
	public static boolean isSolidFineBox(long[] layers, int offset, int bounds) {
		if (bounds == 0) return false;
		int expected = (maxX(bounds) - minX(bounds)) * (maxY(bounds) - minY(bounds)) * (maxZ(bounds) - minZ(bounds));
		int count = 0;
		for (int y = minY(bounds); y < maxY(bounds); y++) {
			count += Long.bitCount(layers[offset + y]);
		}
		return count == expected;
	}

	/**
	 * Counts exposed greedy rectangles of a 1/4 mask (matching {@link QuarterGeometry#forEachFace}) zero-alloc.
	 */
	public static int countExposedQuarterFaces(long mask, int[] qCovers, int limit) {
		if (mask == 0L || limit <= 0) return 0;
		int[] count = FACE_COUNT_SCRATCH.get();
		count[0] = 0;
		QuarterGeometry.forEachFace(mask, mask, qCovers, (axis, positive, plane, u, v, w, h) -> count[0]++);
		return count[0];
	}

	/**
	 * Counts exposed greedy rectangles of an 8 x 8 x 8 fine shape zero-alloc.
	 */
	public static int countExposedFineFaces(long[] layers, int offset, long[] fCovers) {
		int[] count = FACE_COUNT_SCRATCH.get();
		count[0] = 0;
		FineMask.forEachFace(layers, offset, -1L, fCovers, (axis, positive, plane, u, v, w, h) -> count[0]++);
		return count[0];
	}

	/**
	 * Returns a 6-bit mask of Tight AABB hull faces ({@code 1 << face}) that are NOT completely occluded by a neighbor
	 * for a 1/4 quarter brick.
	 */
	public static int exposedQuarterHullFaces(int bounds, int[] qCovers) {
		if (bounds == 0) return 0;
		int x0 = minX(bounds) >> 1, x1 = maxX(bounds) >> 1;
		int y0 = minY(bounds) >> 1, y1 = maxY(bounds) >> 1;
		int z0 = minZ(bounds) >> 1, z1 = maxZ(bounds) >> 1;
		int faces = 0x3F;
		if (qCovers == null) return faces;

		int yzRect = QuarterGeometry.rectangle(y0, z0, y1 - y0, z1 - z0);
		if (x0 == 0 && (qCovers[FACE_NEG_X] & yzRect) == yzRect) faces &= ~(1 << FACE_NEG_X);
		if (x1 == 4 && (qCovers[FACE_POS_X] & yzRect) == yzRect) faces &= ~(1 << FACE_POS_X);

		int xzRect = QuarterGeometry.rectangle(x0, z0, x1 - x0, z1 - z0);
		if (y0 == 0 && (qCovers[FACE_NEG_Y] & xzRect) == xzRect) faces &= ~(1 << FACE_NEG_Y);
		if (y1 == 4 && (qCovers[FACE_POS_Y] & xzRect) == xzRect) faces &= ~(1 << FACE_POS_Y);

		int xyRect = QuarterGeometry.rectangle(x0, y0, x1 - x0, y1 - y0);
		if (z0 == 0 && (qCovers[FACE_NEG_Z] & xyRect) == xyRect) faces &= ~(1 << FACE_NEG_Z);
		if (z1 == 4 && (qCovers[FACE_POS_Z] & xyRect) == xyRect) faces &= ~(1 << FACE_POS_Z);

		return faces;
	}

	/**
	 * Returns a 6-bit mask of Tight AABB hull faces ({@code 1 << face}) that are NOT completely occluded by a neighbor
	 * for an 8 x 8 x 8 fine brick.
	 */
	public static int exposedFineHullFaces(int bounds, long[] fCovers) {
		if (bounds == 0) return 0;
		int x0 = minX(bounds), x1 = maxX(bounds);
		int y0 = minY(bounds), y1 = maxY(bounds);
		int z0 = minZ(bounds), z1 = maxZ(bounds);
		int faces = 0x3F;
		if (fCovers == null) return faces;

		long yzRect = fineRect(y0, z0, y1 - y0, z1 - z0);
		if (x0 == 0 && (fCovers[FACE_NEG_X] & yzRect) == yzRect) faces &= ~(1 << FACE_NEG_X);
		if (x1 == 8 && (fCovers[FACE_POS_X] & yzRect) == yzRect) faces &= ~(1 << FACE_POS_X);

		long xzRect = fineRect(x0, z0, x1 - x0, z1 - z0);
		if (y0 == 0 && (fCovers[FACE_NEG_Y] & xzRect) == xzRect) faces &= ~(1 << FACE_NEG_Y);
		if (y1 == 8 && (fCovers[FACE_POS_Y] & xzRect) == xzRect) faces &= ~(1 << FACE_POS_Y);

		long xyRect = fineRect(x0, y0, x1 - x0, y1 - y0);
		if (z0 == 0 && (fCovers[FACE_NEG_Z] & xyRect) == xyRect) faces &= ~(1 << FACE_NEG_Z);
		if (z1 == 8 && (fCovers[FACE_POS_Z] & xyRect) == xyRect) faces &= ~(1 << FACE_POS_Z);

		return faces;
	}

	private static long fineRect(int u, int v, int width, int height) {
		long row = ((1L << width) - 1L) << u;
		long mask = (F_COL_X0 >>> ((8 - height) << 3)) << (v << 3);
		return row * mask;
	}

	/**
	 * Writes the 4 CCW outward-facing vertices of Tight AABB face {@code face} ({@code 0..5}) in section-local 1/8-block
	 * coordinates ({@code 0..128}) into {@code out[0..11]} as {@code (x0,y0,z0, x1,y1,z1, x2,y2,z2, x3,y3,z3)}.
	 */
	public static void hullFaceCorners(int bx, int by, int bz, int bounds, int face, int[] out) {
		int x0 = (bx << 3) + minX(bounds), x1 = (bx << 3) + maxX(bounds);
		int y0 = (by << 3) + minY(bounds), y1 = (by << 3) + maxY(bounds);
		int z0 = (bz << 3) + minZ(bounds), z1 = (bz << 3) + maxZ(bounds);
		switch (face) {
			case FACE_NEG_X -> { // Normal (-1, 0, 0)
				out[0] = x0; out[1] = y0; out[2] = z0;
				out[3] = x0; out[4] = y0; out[5] = z1;
				out[6] = x0; out[7] = y1; out[8] = z1;
				out[9] = x0; out[10] = y1; out[11] = z0;
			}
			case FACE_POS_X -> { // Normal (+1, 0, 0)
				out[0] = x1; out[1] = y0; out[2] = z1;
				out[3] = x1; out[4] = y0; out[5] = z0;
				out[6] = x1; out[7] = y1; out[8] = z0;
				out[9] = x1; out[10] = y1; out[11] = z1;
			}
			case FACE_NEG_Y -> { // Normal (0, -1, 0)
				out[0] = x0; out[1] = y0; out[2] = z0;
				out[3] = x1; out[4] = y0; out[5] = z0;
				out[6] = x1; out[7] = y0; out[8] = z1;
				out[9] = x0; out[10] = y0; out[11] = z1;
			}
			case FACE_POS_Y -> { // Normal (0, +1, 0)
				out[0] = x0; out[1] = y1; out[2] = z1;
				out[3] = x1; out[4] = y1; out[5] = z1;
				out[6] = x1; out[7] = y1; out[8] = z0;
				out[9] = x0; out[10] = y1; out[11] = z0;
			}
			case FACE_NEG_Z -> { // Normal (0, 0, -1)
				out[0] = x1; out[1] = y0; out[2] = z0;
				out[3] = x0; out[4] = y0; out[5] = z0;
				out[6] = x0; out[7] = y1; out[8] = z0;
				out[9] = x1; out[10] = y1; out[11] = z0;
			}
			case FACE_POS_Z -> { // Normal (0, 0, +1)
				out[0] = x0; out[1] = y0; out[2] = z1;
				out[3] = x1; out[4] = y0; out[5] = z1;
				out[6] = x1; out[7] = y1; out[8] = z1;
				out[9] = x0; out[10] = y1; out[11] = z1;
			}
			default -> throw new IllegalArgumentException("Invalid face: " + face);
		}
	}

	/** Result of a CPU reference DDA raycast against a single brick in block-local [0, 1]^3 space. */
	public record RayHit(boolean hit, float t, int cellX, int cellY, int cellZ, int face) {
		public static final RayHit MISS = new RayHit(false, Float.POSITIVE_INFINITY, -1, -1, -1, -1);
	}

	/**
	 * Exact CPU reference 3D DDA matching {@code brick_dda.fsh} for a 4 x 4 x 4 {@link QuarterMask}.
	 *
	 * @param roX,roY,roZ ray origin in block-local [0, 1]^3 coordinates
	 * @param rdX,rdY,rdZ normalized ray direction
	 */
	public static RayHit raycastQuarter(long quarterMask, int bounds,
			float roX, float roY, float roZ, float rdX, float rdY, float rdZ) {
		return raycastGrid(quarterMask, null, 0, false, bounds, roX, roY, roZ, rdX, rdY, rdZ);
	}

	/**
	 * Exact CPU reference two-level 3D DDA matching {@code brick_dda.fsh} for an 8 x 8 x 8 {@link TerrainFine}.
	 */
	public static RayHit raycastFine(long coarseQuarterMask, long[] fineLayers, int offset, int bounds,
			float roX, float roY, float roZ, float rdX, float rdY, float rdZ) {
		return raycastGrid(coarseQuarterMask, fineLayers, offset, true, bounds, roX, roY, roZ, rdX, rdY, rdZ);
	}

	private static RayHit raycastGrid(long coarseMask, long[] fineLayers, int offset, boolean isFine, int bounds,
			float roX, float roY, float roZ, float rdX, float rdY, float rdZ) {
		if (bounds == 0 || coarseMask == 0L) return RayHit.MISS;
		int res = isFine ? 8 : 4;
		float invRes = 1.0f / res;
		int bMinX = isFine ? minX(bounds) : (minX(bounds) >> 1);
		int bMaxX = isFine ? maxX(bounds) : (maxX(bounds) >> 1);
		int bMinY = isFine ? minY(bounds) : (minY(bounds) >> 1);
		int bMaxY = isFine ? maxY(bounds) : (maxY(bounds) >> 1);
		int bMinZ = isFine ? minZ(bounds) : (minZ(bounds) >> 1);
		int bMaxZ = isFine ? maxZ(bounds) : (maxZ(bounds) >> 1);

		float invX = Math.abs(rdX) > 1e-8f ? 1.0f / rdX : (rdX >= 0 ? 1e8f : -1e8f);
		float invY = Math.abs(rdY) > 1e-8f ? 1.0f / rdY : (rdY >= 0 ? 1e8f : -1e8f);
		float invZ = Math.abs(rdZ) > 1e-8f ? 1.0f / rdZ : (rdZ >= 0 ? 1e8f : -1e8f);

		float t0x = (bMinX * invRes - roX) * invX, t1x = (bMaxX * invRes - roX) * invX;
		float t0y = (bMinY * invRes - roY) * invY, t1y = (bMaxY * invRes - roY) * invY;
		float t0z = (bMinZ * invRes - roZ) * invZ, t1z = (bMaxZ * invRes - roZ) * invZ;

		float tNearX = Math.min(t0x, t1x), tFarX = Math.max(t0x, t1x);
		float tNearY = Math.min(t0y, t1y), tFarY = Math.max(t0y, t1y);
		float tNearZ = Math.min(t0z, t1z), tFarZ = Math.max(t0z, t1z);

		float tEnter = Math.max(tNearX, Math.max(tNearY, tNearZ));
		float tExit = Math.min(tFarX, Math.min(tFarY, tFarZ));
		if (tExit < Math.max(tEnter, 0.0f)) {
			return RayHit.MISS;
		}

		int hitAxis;
		if (tNearX >= tNearY && tNearX >= tNearZ) hitAxis = 0;
		else if (tNearY >= tNearZ) hitAxis = 1;
		else hitAxis = 2;

		float tStart = Math.max(tEnter, 0.0f);
		// Nudge strictly inside the AABB on entry without crossing a cell boundary.
		float eps = Math.min(1e-4f, (tExit - tStart) * 0.25f);
		float pX = (roX + rdX * (tStart + eps)) * res;
		float pY = (roY + rdY * (tStart + eps)) * res;
		float pZ = (roZ + rdZ * (tStart + eps)) * res;

		int cx = dev.microvoxel.MathCompat.clamp((int) Math.floor(pX), bMinX, bMaxX - 1);
		int cy = dev.microvoxel.MathCompat.clamp((int) Math.floor(pY), bMinY, bMaxY - 1);
		int cz = dev.microvoxel.MathCompat.clamp((int) Math.floor(pZ), bMinZ, bMaxZ - 1);

		int stepX = rdX >= 0 ? 1 : -1;
		int stepY = rdY >= 0 ? 1 : -1;
		int stepZ = rdZ >= 0 ? 1 : -1;

		float tDeltaX = Math.abs(invX) * invRes;
		float tDeltaY = Math.abs(invY) * invRes;
		float tDeltaZ = Math.abs(invZ) * invRes;

		float nextX = (cx + (stepX > 0 ? 1 : 0)) * invRes;
		float nextY = (cy + (stepY > 0 ? 1 : 0)) * invRes;
		float nextZ = (cz + (stepZ > 0 ? 1 : 0)) * invRes;

		float tMaxX = Math.abs(rdX) > 1e-8f ? (nextX - roX) * invX : Float.POSITIVE_INFINITY;
		float tMaxY = Math.abs(rdY) > 1e-8f ? (nextY - roY) * invY : Float.POSITIVE_INFINITY;
		float tMaxZ = Math.abs(rdZ) > 1e-8f ? (nextZ - roZ) * invZ : Float.POSITIVE_INFINITY;

		float curT = tStart;
		int maxSteps = res * 3;
		for (int i = 0; i < maxSteps; i++) {
			boolean occupied;
			if (!isFine) {
				occupied = QuarterMask.occupied(coarseMask, cx, cy, cz);
			} else {
				// Level-1 coarse skip via QuarterMask
				if (QuarterMask.occupied(coarseMask, cx >> 1, cy >> 1, cz >> 1)) {
					occupied = (fineLayers[offset + cy] & (1L << (cx + (cz << 3)))) != 0L;
				} else {
					occupied = false;
				}
			}
			if (occupied) {
				int hitStep = hitAxis == 0 ? stepX : (hitAxis == 1 ? stepY : stepZ);
				int face = hitAxis * 2 + (hitStep < 0 ? 1 : 0);
				return new RayHit(true, curT, cx, cy, cz, face);
			}
			if (tMaxX < tMaxY) {
				if (tMaxX < tMaxZ) {
					curT = tMaxX;
					cx += stepX;
					tMaxX += tDeltaX;
					hitAxis = 0;
				} else {
					curT = tMaxZ;
					cz += stepZ;
					tMaxZ += tDeltaZ;
					hitAxis = 2;
				}
			} else {
				if (tMaxY < tMaxZ) {
					curT = tMaxY;
					cy += stepY;
					tMaxY += tDeltaY;
					hitAxis = 1;
				} else {
					curT = tMaxZ;
					cz += stepZ;
					tMaxZ += tDeltaZ;
					hitAxis = 2;
				}
			}
			if (cx < bMinX || cx >= bMaxX || cy < bMinY || cy >= bMaxY || cz < bMinZ || cz >= bMaxZ) {
				break;
			}
		}
		return RayHit.MISS;
	}
}
