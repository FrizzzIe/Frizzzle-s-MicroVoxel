package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

final class DirectQuadTest {

	@Test
	void directQuadMatchesQuadFaceCutAcrossAllDirectionsAndRectangles() {
		Random rng = new Random(0xD14EC7L);
		for (Direction dir : Direction.values()) {
			int normal = dir.getAxis().ordinal();
			boolean positive = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			int first = normal == 0 ? 1 : 0;
			int second = normal == 2 ? 1 : 2;
			float plane = positive ? 1.0f : 0.0f;

			// Test both ascending and descending edge orientations and non-trivial UVs
			for (int orient = 0; orient < 4; orient++) {
				float f0 = (orient & 1) == 0 ? 0.0f : 1.0f;
				float f1 = 1.0f - f0;
				float s0 = (orient & 2) == 0 ? 0.0f : 1.0f;
				float s1 = 1.0f - s0;
				float u0 = 0.125f, u1 = 0.25f, v0 = 0.5f, v1 = 0.75f;

				int[] verts = new int[4 * QuadFace.STRIDE];
				float[][] fCoords = { { f0, s0 }, { f1, s0 }, { f1, s1 }, { f0, s1 } };
				float[][] uvs = { { u0, v0 }, { u1, v0 }, { u1, v1 }, { u0, v1 } };
				for (int vi = 0; vi < 4; vi++) {
					int base = vi * QuadFace.STRIDE;
					float[] pos = new float[3];
					pos[normal] = plane;
					pos[first] = fCoords[vi][0];
					pos[second] = fCoords[vi][1];
					verts[base] = Float.floatToRawIntBits(pos[0]);
					verts[base + 1] = Float.floatToRawIntBits(pos[1]);
					verts[base + 2] = Float.floatToRawIntBits(pos[2]);
					verts[base + 3] = -1;
					verts[base + 4] = Float.floatToRawIntBits(uvs[vi][0]);
					verts[base + 5] = Float.floatToRawIntBits(uvs[vi][1]);
				}

				BakedQuad bq = QuadAccess.create(verts, 0, dir, null, true, 0);
				QuadFace qf = QuadFace.of(bq);
				assertNotNull(qf, "Expected valid axis-aligned QuadFace for " + dir);
				DirectQuad dq = new DirectQuad(qf);

				for (int trial = 0; trial < 32; trial++) {
					float step = trial < 16 ? 0.25f : 0.125f;
					int grid = trial < 16 ? 4 : 8;
					int pIdx = positive ? 1 + rng.nextInt(grid) : rng.nextInt(grid);
					int u = rng.nextInt(grid);
					int w = 1 + rng.nextInt(grid - u);
					int v = rng.nextInt(grid);
					int h = 1 + rng.nextInt(grid - v);

					float[] from = new float[3], to = new float[3], shift = new float[3];
					float at = pIdx * step;
					from[normal] = at - (positive ? step : 0.0f);
					to[normal] = from[normal] + step;
					from[first] = u * step;
					to[first] = (u + w) * step;
					from[second] = v * step;
					to[second] = (v + h) * step;
					shift[normal] = at - (positive ? 1.0f : 0.0f);
					if (normal != 1 && (trial & 1) == 1) {
						shift[1] = to[1] - 1.0f; // surfaceTexture shift
					}

					BakedQuad expected = qf.cut(shift, from, to);

					int fAxis = dq.firstAxis, sAxis = dq.secondAxis;
					float fShift = shift[fAxis], sShift = shift[sAxis];
					float fLow = Math.max(dq.firstMin + fShift, from[fAxis]);
					float fHigh = Math.min(dq.firstMax + fShift, to[fAxis]);
					float sLow = Math.max(dq.secondMin + sShift, from[sAxis]);
					float sHigh = Math.min(dq.secondMax + sShift, to[sAxis]);
					boolean empty = fHigh - fLow < DirectQuad.EPSILON || sHigh - sLow < DirectQuad.EPSILON;

					if (expected == null) {
						assertEquals(true, empty, "DirectQuad should reject empty intersection");
						continue;
					}
					assertEquals(false, empty, "DirectQuad should accept non-empty intersection");
					int[] ev = QuadAccess.vertices(expected);
					float qPlane = dq.plane + shift[normal];
					float fOrigin = dq.firstOrigin + fShift;
					float sOrigin = dq.secondOrigin + sShift;
					for (int vi = 0; vi < 4; vi++) {
						float fp = Math.clamp(dq.vertexFirst(vi) + fShift, fLow, fHigh);
						float sp = Math.clamp(dq.vertexSecond(vi) + sShift, sLow, sHigh);
						float alongF = (fp - fOrigin) * dq.invFirstEdge;
						float alongS = (sp - sOrigin) * dq.invSecondEdge;
						float eu = dq.uOrigin + alongF * dq.duFirst + alongS * dq.duSecond;
						float evCoord = dq.vOrigin + alongF * dq.dvFirst + alongS * dq.dvSecond;
						float[] pos = new float[3];
						pos[normal] = qPlane;
						pos[fAxis] = fp;
						pos[sAxis] = sp;

						int base = vi * QuadFace.STRIDE;
						assertEquals(Float.intBitsToFloat(ev[base]), pos[0], 1e-6f);
						assertEquals(Float.intBitsToFloat(ev[base + 1]), pos[1], 1e-6f);
						assertEquals(Float.intBitsToFloat(ev[base + 2]), pos[2], 1e-6f);
						assertEquals(Float.intBitsToFloat(ev[base + 4]), eu, 1e-6f);
						assertEquals(Float.intBitsToFloat(ev[base + 5]), evCoord, 1e-6f);
					}
				}
			}
		}
	}

	@Test
	void spriteAlphaBoundsSkipsTransparentSlicesWhileKeepingCoplanarOverlayGeometryIdentical() {
		// Simulate vanilla 16x16 grass_block_side_overlay: top 4 rows (y = 0..3) opaque, bottom 12 rows transparent.
		boolean[] grassPixels = new boolean[16 * 16];
		for (int y = 0; y < 4; y++) {
			for (int x = 0; x < 16; x++) {
				grassPixels[y * 16 + x] = true;
			}
		}
		SpriteAlphaBounds grassAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, grassPixels);
		assertFalse(grassAlpha.empty);
		assertFalse(grassAlpha.isFullOpaque());
		assertTrue(grassAlpha.hasTightBounds());
		assertFalse(grassAlpha.hasInteriorHoles);
		assertEquals(0.0f, grassAlpha.minU, 1e-6f);
		assertEquals(1.0f, grassAlpha.maxU, 1e-6f);
		assertEquals(0.0f, grassAlpha.minV, 1e-6f);
		assertEquals(0.25f, grassAlpha.maxV, 1e-6f);

		// Completely empty sprite -> EMPTY
		SpriteAlphaBounds emptyAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, new boolean[256]);
		assertTrue(emptyAlpha.empty);

		// Completely opaque sprite -> FULL
		boolean[] fullPixels = new boolean[256];
		java.util.Arrays.fill(fullPixels, true);
		SpriteAlphaBounds fullAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, fullPixels);
		assertTrue(fullAlpha.isFullOpaque());

		// Build a NORTH side overlay quad with atlas sprite UVs [0.25, 0.50] x [0.125, 0.375]
		// (matching vanilla grass_block.json where v=v0 is at y=1.0 and v=v1 is at y=0.0)
		float su0 = 0.25f, su1 = 0.50f, sv0 = 0.125f, sv1 = 0.375f;
		// Test both exact sprite UVs and FaceBakery uvShrinkRatio-inset UVs
		for (float shrink : new float[] { 0.0f, 0.004f }) {
			float qu0 = su0 + shrink * 0.5f * (su1 - su0);
			float qu1 = su1 - shrink * 0.5f * (su1 - su0);
			float qv0 = sv0 + shrink * 0.5f * (sv1 - sv0);
			float qv1 = sv1 - shrink * 0.5f * (sv1 - sv0);

			int[] verts = new int[4 * QuadFace.STRIDE];
			// v0=(1,1,0), v1=(1,0,0), v2=(0,0,0), v3=(0,1,0) -> firstAxis=Y, secondAxis=X
			float[][] pos = { { 1, 1, 0 }, { 1, 0, 0 }, { 0, 0, 0 }, { 0, 1, 0 } };
			float[][] uvs = { { qu0, qv0 }, { qu0, qv1 }, { qu1, qv1 }, { qu1, qv0 } };
			for (int vi = 0; vi < 4; vi++) {
				int base = vi * QuadFace.STRIDE;
				verts[base] = Float.floatToRawIntBits(pos[vi][0]);
				verts[base + 1] = Float.floatToRawIntBits(pos[vi][1]);
				verts[base + 2] = Float.floatToRawIntBits(pos[vi][2]);
				verts[base + 3] = -1;
				verts[base + 4] = Float.floatToRawIntBits(uvs[vi][0]);
				verts[base + 5] = Float.floatToRawIntBits(uvs[vi][1]);
			}
			BakedQuad bq = QuadAccess.create(verts, 0, Direction.NORTH, null, true, 0);
			QuadFace baseQf = QuadFace.of(bq, SpriteAlphaBounds.FULL, su0, su1, sv0, sv1);
			QuadFace qf = QuadFace.of(bq, grassAlpha, su0, su1, sv0, sv1);
			assertNotNull(baseQf);
			assertNotNull(qf);
			assertFalse(qf.empty());
			DirectQuad dq = new DirectQuad(qf);

			// Geometric bounds stay full [0.0, 1.0] to preserve exact OpenGL depth invariance with the base quad
			assertEquals(0.0f, dq.firstMin, 1e-6f);
			assertEquals(1.0f, dq.firstMax, 1e-6f);
			assertEquals(0.0f, dq.secondMin, 1e-6f);
			assertEquals(1.0f, dq.secondMax, 1e-6f);
			// Separate alpha culling bounds still track the opaque fringe near [0.75, 1.0]
			assertTrue(dq.hasTightAlpha);
			assertEquals(1.0f, dq.alphaFirstMax, 1e-6f);
			assertEquals(0.75f, dq.alphaFirstMin, 0.002f);
			assertEquals(0.0f, dq.alphaSecondMin, 1e-6f);
			assertEquals(1.0f, dq.alphaSecondMax, 1e-6f);

			// 1) Lower sub-rect y in [0.0, 0.75] with shift = 0 -> completely transparent -> SKIPPED!
			float[] shift0 = { 0, 0, 0 };
			assertNull(qf.cut(shift0, new float[] { 0, 0, 0 }, new float[] { 1, 0.75f, 0.25f }));
			assertFalse(dq.intersectsAlphaBounds(0.0f, 0.0f, 0.0f, 0.75f, 0.0f, 1.0f),
					"DirectQuad must skip transparent lower slice");

			// 2) Full wall y in [0.0, 1.0] and half wall y in [0.5, 1.0] -> bit-identical vertices to coplanar base quad!
			for (float lowY : new float[] { 0.0f, 0.25f, 0.5f, 0.75f }) {
				assertTrue(dq.intersectsAlphaBounds(0.0f, 0.0f, lowY, 1.0f, 0.0f, 1.0f));
				BakedQuad baseCut = baseQf.cut(shift0, new float[] { 0, lowY, 0 }, new float[] { 1, 1.0f, 0.25f });
				BakedQuad overlayCut = qf.cut(shift0, new float[] { 0, lowY, 0 }, new float[] { 1, 1.0f, 0.25f });
				assertNotNull(baseCut);
				assertNotNull(overlayCut);
				int[] bv = QuadAccess.vertices(baseCut);
				int[] ov = QuadAccess.vertices(overlayCut);
				for (int vi = 0; vi < 4; vi++) {
					int base = vi * QuadFace.STRIDE;
					assertEquals(bv[base], ov[base], "X must match base quad bit-for-bit");
					assertEquals(bv[base + 1], ov[base + 1], "Y must match base quad bit-for-bit");
					assertEquals(bv[base + 2], ov[base + 2], "Z must match base quad bit-for-bit");
				}
			}

			// 3) Exposed step top y in [0.0, 0.25] with shift[1] = -0.75 -> kept AND bit-identical to base quad!
			float[] stepShift = { 0, -0.75f, 0 };
			assertTrue(dq.intersectsAlphaBounds(-0.75f, 0.0f, 0.0f, 0.25f, 0.0f, 1.0f));
			BakedQuad baseStep = baseQf.cut(stepShift, new float[] { 0, 0, 0 }, new float[] { 1, 0.25f, 0.25f });
			BakedQuad overlayStep = qf.cut(stepShift, new float[] { 0, 0, 0 }, new float[] { 1, 0.25f, 0.25f });
			assertNotNull(baseStep);
			assertNotNull(overlayStep);
			int[] bsv = QuadAccess.vertices(baseStep);
			int[] osv = QuadAccess.vertices(overlayStep);
			for (int vi = 0; vi < 4; vi++) {
				int base = vi * QuadFace.STRIDE;
				assertEquals(bsv[base], osv[base]);
				assertEquals(bsv[base + 1], osv[base + 1]);
				assertEquals(bsv[base + 2], osv[base + 2]);
			}

			// 4) Empty alpha sprite marks QuadFace empty and skips all cuts
			QuadFace emptyFace = QuadFace.of(bq, emptyAlpha, su0, su1, sv0, sv1);
			assertNotNull(emptyFace);
			assertTrue(emptyFace.empty());
			assertNull(emptyFace.cut(shift0, new float[] { 0, 0, 0 }, new float[] { 1, 1, 0.25f }));
		}
	}

	@Test
	void interiorHoleAlphaGridCullsTransparentCenterOfHollowOverlay() {
		// 16x16 frame texture: outer 2px border opaque, inner 12x12 completely transparent
		boolean[] framePixels = new boolean[16 * 16];
		for (int y = 0; y < 16; y++) {
			for (int x = 0; x < 16; x++) {
				if (x < 2 || x >= 14 || y < 2 || y >= 14) {
					framePixels[y * 16 + x] = true;
				}
			}
		}
		SpriteAlphaBounds frameAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, framePixels);
		assertFalse(frameAlpha.empty);
		assertFalse(frameAlpha.hasTightBounds());
		assertTrue(frameAlpha.hasInteriorHoles);

		float su0 = 0.0f, su1 = 0.5f, sv0 = 0.0f, sv1 = 0.5f;
		int[] verts = new int[4 * QuadFace.STRIDE];
		float[][] pos = { { 0, 1, 0 }, { 1, 1, 0 }, { 1, 0, 0 }, { 0, 0, 0 } };
		float[][] uvs = { { su0, sv0 }, { su1, sv0 }, { su1, sv1 }, { su0, sv1 } };
		for (int vi = 0; vi < 4; vi++) {
			int base = vi * QuadFace.STRIDE;
			verts[base] = Float.floatToRawIntBits(pos[vi][0]);
			verts[base + 1] = Float.floatToRawIntBits(pos[vi][1]);
			verts[base + 2] = Float.floatToRawIntBits(pos[vi][2]);
			verts[base + 3] = -1;
			verts[base + 4] = Float.floatToRawIntBits(uvs[vi][0]);
			verts[base + 5] = Float.floatToRawIntBits(uvs[vi][1]);
		}
		BakedQuad bq = QuadAccess.create(verts, 0, Direction.NORTH, null, true, 0);
		QuadFace qf = QuadFace.of(bq, frameAlpha, su0, su1, sv0, sv1);
		assertNotNull(qf);
		DirectQuad dq = new DirectQuad(qf);
		assertTrue(dq.hasInteriorHoles);

		// Center sub-rect [0.25, 0.75] x [0.25, 0.75] falls strictly inside transparent hole -> culled!
		assertNull(qf.cut(new float[] { 0, 0, 0 }, new float[] { 0.25f, 0.25f, 0 }, new float[] { 0.75f, 0.75f, 0.25f }));
		float[] vuCenter = { 0.125f, 0.375f, 0.375f, 0.125f };
		float[] vvCenter = { 0.125f, 0.125f, 0.375f, 0.375f };
		assertFalse(dq.intersectsAlphaGrid(vuCenter, vvCenter));

		// Left-border sub-rect [0.0, 0.25] x [0.25, 0.75] touches opaque left rim -> kept!
		assertNotNull(qf.cut(new float[] { 0, 0, 0 }, new float[] { 0.0f, 0.25f, 0 }, new float[] { 0.25f, 0.75f, 0.25f }));
		float[] vuLeft = { 0.0f, 0.125f, 0.125f, 0.0f };
		assertTrue(dq.intersectsAlphaGrid(vuLeft, vvCenter));
	}

	@Test
	void surfaceTopAdvancesOnlyWhenTopRowIsFullyCappedBySameBlock() {
		// Full block (all 4 layers solid): lower side face y=0..1 on EAST (plane=4) has y=2,3 solid above -> capY = 4
		assertEquals(4, SidecarModelSet.surfaceTopQuarter(QuarterMask.FULL, 0, true, 4, 0, 0, 2, 4));
		// Full block: lower side face y=0..1 on SOUTH (plane=4) -> capY = 4
		assertEquals(4, SidecarModelSet.surfaceTopQuarter(QuarterMask.FULL, 2, true, 4, 0, 0, 4, 2));

		// Half-height slab (y=0..1 solid, y=2..3 empty): top edge yEnd=2 has air above -> stays 2
		long halfSlab = 0x0000_0000_FFFF_FFFFL;
		assertEquals(2, SidecarModelSet.surfaceTopQuarter(halfSlab, 0, true, 4, 0, 0, 2, 4));
		assertEquals(2, SidecarModelSet.surfaceTopQuarter(halfSlab, 2, true, 4, 0, 0, 4, 2));

		// Partially capped top row (x=0..1 reach y=4, x=2..3 reach y=2): rect spanning x=0..3, y=0..1 stays at 2
		long stepped = QuarterMask.fromColumns(new byte[] {
				4, 4, 2, 2,
				4, 4, 2, 2,
				4, 4, 2, 2,
				4, 4, 2, 2
		});
		assertEquals(2, SidecarModelSet.surfaceTopQuarter(stepped, 2, true, 4, 0, 0, 4, 2));
		// Sub-rect solely under the tall side x=0..1, y=0..1 advances to 4
		assertEquals(4, SidecarModelSet.surfaceTopQuarter(stepped, 2, true, 4, 0, 0, 2, 2));

		// Fine 8x8 layers: full 8 layers -> y=0..1 advances to 8; 3 layers -> y=0..1 advances to 3
		long[] fineLayers = new long[8];
		fineLayers[0] = -1L;
		fineLayers[1] = -1L;
		fineLayers[2] = -1L;
		assertEquals(3, SidecarModelSet.surfaceTopFine(fineLayers, 0, 0, true, 8, 0, 0, 2, 8));
		assertEquals(3, SidecarModelSet.surfaceTopFine(fineLayers, 0, 2, false, 0, 0, 0, 8, 2));
	}

	@Test
	void crossMergeFlagsRespectAlphaTrimSurfaceTextureInteriorHolesAndInsetQuads() {
		// 1) Grass overlay on NORTH (axis=2, u=X, v=Y): Y alpha-trimmed [0.75, 1.0], X full [0, 1] -> ALLOW_U only!
		boolean[] grassPixels = new boolean[256];
		for (int i = 0; i < 64; i++) grassPixels[i] = true;
		SpriteAlphaBounds grassAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, grassPixels);

		DirectQuad[][] grassBuilt = new DirectQuad[6][];
		for (int d = 0; d < 6; d++) grassBuilt[d] = new DirectQuad[0];
		grassBuilt[Direction.UP.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.UP, 1.0f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, 0, 0) };
		grassBuilt[Direction.NORTH.get3DDataValue()] = new DirectQuad[] {
				makeDirectQuad(Direction.NORTH, 0.0f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, -1, 0),
				makeDirectQuad(Direction.NORTH, 0.0f, 0, 1, 0, 1, grassAlpha, 0, 0)
		};
		grassBuilt[Direction.EAST.get3DDataValue()] = new DirectQuad[] {
				makeDirectQuad(Direction.EAST, 1.0f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, -1, 0),
				makeDirectQuad(Direction.EAST, 1.0f, 0, 1, 0, 1, grassAlpha, 0, 0)
		};
		byte[] grassFlags = SidecarModelSet.computeCrossMergeFlags(grassBuilt, true);
		assertEquals(SectionPlaneMerger.ALLOW_U | SectionPlaneMerger.ALLOW_V, grassFlags[Direction.UP.get3DDataValue()]);
		assertEquals(SectionPlaneMerger.ALLOW_U, grassFlags[Direction.NORTH.get3DDataValue()], "NORTH grass side merges X only, locks Y");
		assertEquals(SectionPlaneMerger.ALLOW_V, grassFlags[Direction.EAST.get3DDataValue()], "EAST grass side merges Z only, locks Y");

		// 2) Hollow interior-hole sprite disables cross-block merging completely
		boolean[] framePixels = new boolean[256];
		for (int y = 0; y < 16; y++) {
			for (int x = 0; x < 16; x++) {
				if (x < 2 || x >= 14 || y < 2 || y >= 14) framePixels[y * 16 + x] = true;
			}
		}
		SpriteAlphaBounds frameAlpha = SpriteAlphaBounds.fromOpacityMask(16, 16, framePixels);
		DirectQuad[][] holeBuilt = new DirectQuad[6][];
		for (int d = 0; d < 6; d++) holeBuilt[d] = new DirectQuad[0];
		holeBuilt[Direction.UP.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.UP, 1.0f, 0, 1, 0, 1, frameAlpha, -1, 0) };
		assertEquals(0, SidecarModelSet.computeCrossMergeFlags(holeBuilt, false)[Direction.UP.get3DDataValue()]);

		// 3) Inset (non-flush) quad, partial quad, tintIndex > 0, and emissive quad all disable cross-block merging
		DirectQuad[][] specialBuilt = new DirectQuad[6][];
		for (int d = 0; d < 6; d++) specialBuilt[d] = new DirectQuad[0];
		specialBuilt[Direction.UP.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.UP, 0.75f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, -1, 0) };
		specialBuilt[Direction.DOWN.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.DOWN, 0.0f, 0.25f, 0.75f, 0, 1, SpriteAlphaBounds.FULL, -1, 0) };
		specialBuilt[Direction.NORTH.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.NORTH, 0.0f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, 1, 0) };
		specialBuilt[Direction.SOUTH.get3DDataValue()] = new DirectQuad[] { makeDirectQuad(Direction.SOUTH, 1.0f, 0, 1, 0, 1, SpriteAlphaBounds.FULL, -1, 15) };
		byte[] specialFlags = SidecarModelSet.computeCrossMergeFlags(specialBuilt, false);
		assertEquals(0, specialFlags[Direction.UP.get3DDataValue()]);
		assertEquals(0, specialFlags[Direction.DOWN.get3DDataValue()]);
		assertEquals(0, specialFlags[Direction.NORTH.get3DDataValue()]);
		if (specialBuilt[Direction.SOUTH.get3DDataValue()][0].lightEmission > 0) {
			assertEquals(0, specialFlags[Direction.SOUTH.get3DDataValue()]);
		}
	}

	@Test
	void crossBlockUvMappingStaysStrictlyWithinSpriteBoundsWithExactTexelDensity() {
		float su0 = 0.25f, su1 = 0.50f, sv0 = 0.125f, sv1 = 0.375f;
		float uSpan = su1 - su0, vSpan = sv1 - sv0;
		for (Direction dir : Direction.values()) {
			int normal = dir.getAxis().ordinal();
			boolean positive = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			int first = normal == 0 ? 1 : 0;
			int second = normal == 2 ? 1 : 2;
			float plane = positive ? 1.0f : 0.0f;

			for (int orient = 0; orient < 4; orient++) {
				float f0 = (orient & 1) == 0 ? 0.0f : 1.0f;
				float f1 = 1.0f - f0;
				float s0 = (orient & 2) == 0 ? 0.0f : 1.0f;
				float s1 = 1.0f - s0;
				int[] verts = new int[4 * QuadFace.STRIDE];
				float[][] fCoords = { { f0, s0 }, { f1, s0 }, { f1, s1 }, { f0, s1 } };
				float[][] uvs = { { su0, sv0 }, { su1, sv0 }, { su1, sv1 }, { su0, sv1 } };
				for (int vi = 0; vi < 4; vi++) {
					int base = vi * QuadFace.STRIDE;
					float[] pos = new float[3];
					pos[normal] = plane;
					pos[first] = fCoords[vi][0];
					pos[second] = fCoords[vi][1];
					verts[base] = Float.floatToRawIntBits(pos[0]);
					verts[base + 1] = Float.floatToRawIntBits(pos[1]);
					verts[base + 2] = Float.floatToRawIntBits(pos[2]);
					verts[base + 3] = -1;
					verts[base + 4] = Float.floatToRawIntBits(uvs[vi][0]);
					verts[base + 5] = Float.floatToRawIntBits(uvs[vi][1]);
				}
				QuadFace qf = QuadFace.of(QuadAccess.create(verts, -1, dir, null, true, 0), SpriteAlphaBounds.FULL, su0, su1, sv0, sv1);
				assertNotNull(qf);
				DirectQuad dq = new DirectQuad(qf);

				// Cross-block rectangle: [2.75, 3.50] x [4.50, 5.50] (width 0.75 <= 1.0, height 1.0 <= 1.0)
				float wFLow = 2.75f, wFHigh = 3.50f, wSLow = 4.50f, wSHigh = 5.50f;
				float uvFLow = 0.0f, uvFHigh = wFHigh - wFLow;
				float uvSLow = 0.0f, uvSHigh = wSHigh - wSLow;

				float[] pf = new float[4], ps = new float[4], vu = new float[4], vv = new float[4];
				for (int vi = 0; vi < 4; vi++) {
					float fpUv = Math.clamp(dq.vertexFirst(vi), uvFLow, uvFHigh);
					float spUv = Math.clamp(dq.vertexSecond(vi), uvSLow, uvSHigh);
					float alongF = (fpUv - dq.firstOrigin) * dq.invFirstEdge;
					float alongS = (spUv - dq.secondOrigin) * dq.invSecondEdge;
					vu[vi] = dq.uOrigin + alongF * dq.duFirst + alongS * dq.duSecond;
					vv[vi] = dq.vOrigin + alongF * dq.dvFirst + alongS * dq.dvSecond;
					pf[vi] = fpUv + wFLow;
					ps[vi] = spUv + wSLow;
					assertTrue(vu[vi] >= su0 - 1e-6f && vu[vi] <= su1 + 1e-6f, "U out of sprite bounds: " + vu[vi]);
					assertTrue(vv[vi] >= sv0 - 1e-6f && vv[vi] <= sv1 + 1e-6f, "V out of sprite bounds: " + vv[vi]);
				}
				// Verify exact world span and exact 1:1 texel density along both edges
				assertEquals(0.75f, Math.abs(pf[1] - pf[0]), 1e-6f);
				assertEquals(1.00f, Math.abs(ps[3] - ps[0]), 1e-6f);
				assertEquals(0.75f * uSpan, Math.abs(vu[1] - vu[0]), 1e-6f);
				assertEquals(1.00f * vSpan, Math.abs(vv[3] - vv[0]), 1e-6f);
				// Verify winding direction (edge sign matches original DirectQuad)
				assertEquals(Math.signum(dq.firstEdge), Math.signum(pf[1] - pf[0]), 1e-6f);
				assertEquals(Math.signum(dq.secondEdge), Math.signum(ps[3] - ps[0]), 1e-6f);
			}
		}
	}

	private static DirectQuad makeDirectQuad(Direction dir, float plane, float uMin, float uMax, float vMin, float vMax,
			SpriteAlphaBounds alpha, int tintIndex, int lightEmission) {
		int normal = dir.getAxis().ordinal();
		int first = normal == 0 ? 1 : 0;
		int second = normal == 2 ? 1 : 2;
		// For NORTH/SOUTH (axis=2), put Y on firstAxis descending (v=v0 at y=1, v=v1 at y=0) like vanilla grass_block
		boolean sideFace = normal != 1;
		int fAxis = sideFace ? 1 : first;
		int sAxis = sideFace ? (normal == 0 ? 2 : 0) : second;
		float[][] coords = sideFace
				? new float[][] { { vMax, uMin }, { vMin, uMin }, { vMin, uMax }, { vMax, uMax } }
				: new float[][] { { uMin, vMin }, { uMax, vMin }, { uMax, vMax }, { uMin, vMax } };
		float su0 = 0.25f, su1 = 0.50f, sv0 = 0.125f, sv1 = 0.375f;
		float[][] uvs = sideFace
				? new float[][] { { su0, sv0 }, { su0, sv1 }, { su1, sv1 }, { su1, sv0 } }
				: new float[][] { { su0, sv0 }, { su1, sv0 }, { su1, sv1 }, { su0, sv1 } };
		int[] verts = new int[4 * QuadFace.STRIDE];
		for (int vi = 0; vi < 4; vi++) {
			int base = vi * QuadFace.STRIDE;
			float[] pos = new float[3];
			pos[normal] = plane;
			pos[fAxis] = coords[vi][0];
			pos[sAxis] = coords[vi][1];
			verts[base] = Float.floatToRawIntBits(pos[0]);
			verts[base + 1] = Float.floatToRawIntBits(pos[1]);
			verts[base + 2] = Float.floatToRawIntBits(pos[2]);
			verts[base + 3] = -1;
			verts[base + 4] = Float.floatToRawIntBits(uvs[vi][0]);
			verts[base + 5] = Float.floatToRawIntBits(uvs[vi][1]);
		}
		QuadFace qf = QuadFace.of(QuadAccess.create(verts, tintIndex, dir, null, true, lightEmission), alpha, su0, su1, sv0, sv1);
		assertNotNull(qf);
		return new DirectQuad(qf);
	}
}
