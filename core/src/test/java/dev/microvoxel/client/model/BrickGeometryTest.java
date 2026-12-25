package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import org.junit.jupiter.api.Test;

class BrickGeometryTest {
	@Test
	void tightQuarterBoundsMatchExactMinMax() {
		assertEquals(0, BrickGeometry.tightQuarterBounds(0L));
		assertEquals(BrickGeometry.packBounds(0, 8, 0, 8, 0, 8), BrickGeometry.tightQuarterBounds(QuarterMask.FULL));

		long single = 1L << QuarterMask.index(1, 2, 3);
		int b = BrickGeometry.tightQuarterBounds(single);
		assertEquals(2, BrickGeometry.minX(b));
		assertEquals(4, BrickGeometry.maxX(b));
		assertEquals(4, BrickGeometry.minY(b));
		assertEquals(6, BrickGeometry.maxY(b));
		assertEquals(6, BrickGeometry.minZ(b));
		assertEquals(8, BrickGeometry.maxZ(b));
		assertTrue(BrickGeometry.isSolidQuarterBox(single, b));

		long twoOpposite = (1L << QuarterMask.index(0, 0, 0)) | (1L << QuarterMask.index(3, 3, 3));
		int b2 = BrickGeometry.tightQuarterBounds(twoOpposite);
		assertEquals(BrickGeometry.packBounds(0, 8, 0, 8, 0, 8), b2);
		assertFalse(BrickGeometry.isSolidQuarterBox(twoOpposite, b2));
	}

	@Test
	void tightFineBoundsMatchExactMinMax() {
		long[] layers = new long[8];
		layers[1] = 1L << (2 + 8 * 5); // (2, 1, 5)
		layers[6] = 1L << (7 + 8 * 3); // (7, 6, 3)
		int b = BrickGeometry.tightFineBounds(layers, 0);
		assertEquals(2, BrickGeometry.minX(b));
		assertEquals(8, BrickGeometry.maxX(b));
		assertEquals(1, BrickGeometry.minY(b));
		assertEquals(7, BrickGeometry.maxY(b));
		assertEquals(3, BrickGeometry.minZ(b));
		assertEquals(6, BrickGeometry.maxZ(b));
		assertFalse(BrickGeometry.isSolidFineBox(layers, 0, b));

		long[] box = new long[8];
		long row = 0b0011_1100L; // x in 2..5
		long rect = (row << 8) | (row << 16); // z in 1..2
		box[2] = rect;
		box[3] = rect;
		box[4] = rect;
		int bb = BrickGeometry.tightFineBounds(box, 0);
		assertEquals(BrickGeometry.packBounds(2, 6, 2, 5, 1, 3), bb);
		assertTrue(BrickGeometry.isSolidFineBox(box, 0, bb));
	}

	@Test
	void exposedHullFaceCullingRespectsPartialNeighborCoverage() {
		// Quarter slab occupying y in 0..2 (bottom half, 1/8 units 0..4)
		int bounds = BrickGeometry.packBounds(0, 8, 0, 4, 0, 8);
		int[] fullCovers = { 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF };
		int exposed = BrickGeometry.exposedQuarterHullFaces(bounds, fullCovers);
		// +Y is at y=4 (interior of block, not touching outer boundary y=8), so neighbor above CANNOT cull +Y!
		assertEquals(1 << BrickGeometry.FACE_POS_Y, exposed);

		// Partial west cover that misses bit (0, 0) must keep -X exposed
		int[] partialCovers = { 0xFFFE, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF };
		int exposedPartial = BrickGeometry.exposedQuarterHullFaces(bounds, partialCovers);
		assertEquals((1 << BrickGeometry.FACE_POS_Y) | (1 << BrickGeometry.FACE_NEG_X), exposedPartial);
	}

	@Test
	void hullFaceCornersHaveExactOutwardCcwWinding() {
		int bounds = BrickGeometry.packBounds(1, 7, 2, 6, 1, 8);
		int[] c = new int[12];
		int[][] normals = {
				{ -1, 0, 0 }, { 1, 0, 0 },
				{ 0, -1, 0 }, { 0, 1, 0 },
				{ 0, 0, -1 }, { 0, 0, 1 }
		};
		for (int face = 0; face < 6; face++) {
			BrickGeometry.hullFaceCorners(3, 5, 7, bounds, face, c);
			// Triangle 1: (v1 - v0) x (v2 - v0)
			int e1x = c[3] - c[0], e1y = c[4] - c[1], e1z = c[5] - c[2];
			int e2x = c[6] - c[0], e2y = c[7] - c[1], e2z = c[8] - c[2];
			int nx = e1y * e2z - e1z * e2y;
			int ny = e1z * e2x - e1x * e2z;
			int nz = e1x * e2y - e1y * e2x;
			int dot = nx * normals[face][0] + ny * normals[face][1] + nz * normals[face][2];
			assertTrue(dot > 0, "Face " + face + " must have outward CCW winding, dot=" + dot);
		}
	}

	@Test
	void quarterDdaMatchesBruteForceVoxelIntersection() {
		Random rng = new Random(0xC0FFEE1234L);
		for (int shapeIdx = 0; shapeIdx < 25; shapeIdx++) {
			long mask = rng.nextLong();
			if (mask == 0L) continue;
			int bounds = BrickGeometry.tightQuarterBounds(mask);
			for (int rayIdx = 0; rayIdx < 80; rayIdx++) {
				// Pick an external ray origin aiming through the block
				float ox = rng.nextFloat() * 4.0f - 1.5f;
				float oy = rng.nextFloat() * 4.0f - 1.5f;
				float oz = rng.nextFloat() * 4.0f - 1.5f;
				if (ox >= 0 && ox <= 1 && oy >= 0 && oy <= 1 && oz >= 0 && oz <= 1) {
					ox += 2.0f;
				}
				float tx = rng.nextFloat();
				float ty = rng.nextFloat();
				float tz = rng.nextFloat();
				float dx = tx - ox, dy = ty - oy, dz = tz - oz;
				float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
				dx /= len; dy /= len; dz /= len;

				BrickGeometry.RayHit dda = BrickGeometry.raycastQuarter(mask, bounds, ox, oy, oz, dx, dy, dz);
				BrickGeometry.RayHit ref = bruteForceQuarter(mask, ox, oy, oz, dx, dy, dz);

				assertEquals(ref.hit(), dda.hit(), "Hit mismatch on shape " + shapeIdx + " ray " + rayIdx);
				if (ref.hit()) {
					assertEquals(ref.t(), dda.t(), 2e-3f, "Hit t mismatch");
					assertTrue(QuarterMask.occupied(mask, dda.cellX(), dda.cellY(), dda.cellZ()), "DDA hit empty cell");
				}
			}
		}
	}

	@Test
	void fineTwoLevelDdaMatchesBruteForceVoxelIntersection() {
		Random rng = new Random(0xF1AE5678L);
		long[] layers = new long[TerrainFine.SIZE];
		for (int shapeIdx = 0; shapeIdx < 15; shapeIdx++) {
			for (int y = 0; y < 8; y++) {
				// Sparse pine-needle-like pattern (~25% density)
				layers[y] = rng.nextLong() & rng.nextLong();
			}
			long coarse = TerrainFine.coarse(layers, 0);
			if (coarse == 0L) continue;
			int bounds = BrickGeometry.tightFineBounds(layers, 0);

			for (int rayIdx = 0; rayIdx < 60; rayIdx++) {
				float ox = rng.nextFloat() * 4.0f - 1.5f;
				float oy = rng.nextFloat() * 4.0f - 1.5f;
				float oz = rng.nextFloat() * 4.0f - 1.5f;
				if (ox >= 0 && ox <= 1 && oy >= 0 && oy <= 1 && oz >= 0 && oz <= 1) {
					oy += 2.0f;
				}
				float dx = rng.nextFloat() - ox, dy = rng.nextFloat() - oy, dz = rng.nextFloat() - oz;
				float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
				dx /= len; dy /= len; dz /= len;

				BrickGeometry.RayHit dda = BrickGeometry.raycastFine(coarse, layers, 0, bounds, ox, oy, oz, dx, dy, dz);
				BrickGeometry.RayHit ref = bruteForceFine(layers, ox, oy, oz, dx, dy, dz);

				assertEquals(ref.hit(), dda.hit(), "Fine hit mismatch on shape " + shapeIdx + " ray " + rayIdx);
				if (ref.hit()) {
					assertEquals(ref.t(), dda.t(), 2e-3f, "Fine hit t mismatch");
					assertTrue((layers[dda.cellY()] & (1L << (dda.cellX() + (dda.cellZ() << 3)))) != 0L);
				}
			}
		}
	}

	@Test
	void brickSectionDataPacksVerticesAndSsboCompactly() {
		BrickSectionData.Builder builder = new BrickSectionData.Builder();
		builder.reset(42);
		int[] lights = {
				BrickSectionData.packLight16(0, 15, 1.0f),
				BrickSectionData.packLight16(12, 14, 0.8f),
				BrickSectionData.packLight16(3, 10, 0.9f),
				BrickSectionData.packLight16(5, 15, 1.0f),
				BrickSectionData.packLight16(7, 11, 0.7f),
				BrickSectionData.packLight16(15, 0, 0.6f)
		};
		long[] fineLayers = new long[8];
		fineLayers[0] = 0x55AA_55AA_55AA_55AAL;
		fineLayers[3] = 0xAA55_AA55_AA55_AA55L;
		long coarse = TerrainFine.coarse(fineLayers, 0);
		int fineBounds = BrickGeometry.tightFineBounds(fineLayers, 0);
		int fineFaceCount = BrickGeometry.countExposedFineFaces(fineLayers, 0, null);
		assertTrue(fineFaceCount > 40, "Checkerboard fine layer should explode into many faces: " + fineFaceCount);

		builder.addFineBrick(3, 4, 5, coarse, fineLayers, 0, fineBounds, 0x3F, 7,
				BrickSectionData.FLAG_USE_MIPS | BrickSectionData.FLAG_SHADE, 0xFF33AA55, lights,
				BrickSectionData.packLight16(4, 12, 0.85f));
		builder.addQuarterBrick(8, 9, 10, 0x55AA_33CC_0F0F_F0F0L,
				BrickGeometry.tightQuarterBounds(0x55AA_33CC_0F0F_F0F0L), 0b001011, 2,
				BrickSectionData.FLAG_USE_MIPS, -1, lights,
				BrickSectionData.packLight16(0, 15, 1.0f));

		BrickSectionData data = builder.build();
		assertNotNull(data);
		assertEquals(2, data.brickCount());
		assertEquals(1, data.fineBrickCount());
		assertEquals(1, data.quarterBrickCount());
		// 6 hull quads for fine + 3 hull quads for quarter = 9 quads = 36 vertices!
		assertEquals(36, data.totalVertices());
		assertEquals(BrickSectionData.FINE_BRICK_WORDS + BrickSectionData.QUARTER_BRICK_WORDS, data.brickWords().length);
		assertTrue(data.hasBrickAt(3, 4, 5));
		assertTrue(data.hasBrickAt(8, 9, 10));
		assertFalse(data.hasBrickAt(0, 0, 0));
	}

	private static BrickGeometry.RayHit bruteForceQuarter(long mask, float ox, float oy, float oz, float dx, float dy, float dz) {
		float bestT = Float.POSITIVE_INFINITY;
		int bx = -1, by = -1, bz = -1;
		for (int y = 0; y < 4; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					if (!QuarterMask.occupied(mask, x, y, z)) continue;
					float t = rayBox(ox, oy, oz, dx, dy, dz, x * 0.25f, y * 0.25f, z * 0.25f, (x + 1) * 0.25f, (y + 1) * 0.25f, (z + 1) * 0.25f);
					if (t < bestT) {
						bestT = t; bx = x; by = y; bz = z;
					}
				}
			}
		}
		return Float.isFinite(bestT) ? new BrickGeometry.RayHit(true, bestT, bx, by, bz, 0) : BrickGeometry.RayHit.MISS;
	}

	private static BrickGeometry.RayHit bruteForceFine(long[] layers, float ox, float oy, float oz, float dx, float dy, float dz) {
		float bestT = Float.POSITIVE_INFINITY;
		int bx = -1, by = -1, bz = -1;
		for (int y = 0; y < 8; y++) {
			long layer = layers[y];
			if (layer == 0L) continue;
			for (int z = 0; z < 8; z++) {
				for (int x = 0; x < 8; x++) {
					if ((layer & (1L << (x + (z << 3)))) == 0L) continue;
					float t = rayBox(ox, oy, oz, dx, dy, dz, x * 0.125f, y * 0.125f, z * 0.125f, (x + 1) * 0.125f, (y + 1) * 0.125f, (z + 1) * 0.125f);
					if (t < bestT) {
						bestT = t; bx = x; by = y; bz = z;
					}
				}
			}
		}
		return Float.isFinite(bestT) ? new BrickGeometry.RayHit(true, bestT, bx, by, bz, 0) : BrickGeometry.RayHit.MISS;
	}

	private static float rayBox(float ox, float oy, float oz, float dx, float dy, float dz,
			float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
		float ix = Math.abs(dx) > 1e-8f ? 1f / dx : (dx >= 0 ? 1e8f : -1e8f);
		float iy = Math.abs(dy) > 1e-8f ? 1f / dy : (dy >= 0 ? 1e8f : -1e8f);
		float iz = Math.abs(dz) > 1e-8f ? 1f / dz : (dz >= 0 ? 1e8f : -1e8f);
		float t0x = (minX - ox) * ix, t1x = (maxX - ox) * ix;
		float t0y = (minY - oy) * iy, t1y = (maxY - oy) * iy;
		float t0z = (minZ - oz) * iz, t1z = (maxZ - oz) * iz;
		float tEnter = Math.max(Math.min(t0x, t1x), Math.max(Math.min(t0y, t1y), Math.min(t0z, t1z)));
		float tExit = Math.min(Math.max(t0x, t1x), Math.min(Math.max(t0y, t1y), Math.max(t0z, t1z)));
		if (tExit < Math.max(tEnter, 0f)) return Float.POSITIVE_INFINITY;
		return Math.max(tEnter, 0f);
	}
}
