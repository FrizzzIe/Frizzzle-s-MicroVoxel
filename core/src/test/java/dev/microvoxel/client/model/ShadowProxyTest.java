package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import dev.microvoxel.terrain.geometry.QuarterMask;
import org.junit.jupiter.api.Test;

class ShadowProxyTest {
	private record Face(int kind, int axis, boolean positive, float[] corners) {
		double area() {
			float[] a = edge(1), b = edge(3);
			double x = a[1] * b[2] - a[2] * b[1], y = a[2] * b[0] - a[0] * b[2], z = a[0] * b[1] - a[1] * b[0];
			return Math.sqrt(x * x + y * y + z * z);
		}

		/** Of the cross product of two edges, the part along the face's axis. */
		float facing() {
			float[] a = edge(1), b = edge(2);
			int u = (axis + 1) % 3, v = (axis + 2) % 3;
			return a[u] * b[v] - a[v] * b[u];
		}

		private float[] edge(int corner) {
			return new float[] {corners[corner * 3] - corners[0], corners[corner * 3 + 1] - corners[1], corners[corner * 3 + 2] - corners[2]};
		}
	}

	private static List<Face> mesh(ShadowProxy proxy, ShadowProxy.Surroundings around) {
		List<Face> faces = new ArrayList<>();
		proxy.mesh(around, (kind, axis, positive, corners) -> faces.add(new Face(kind, axis, positive, corners.clone())));
		return faces;
	}

	private static long quarters(int fromY, int toY) {
		long mask = 0;
		for (int y = fromY; y < toY; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					mask |= 1L << QuarterMask.index(x, y, z);
				}
			}
		}
		return mask;
	}

	@Test
	void aWholeBlockIsSixFacesTurnedOutward() {
		ShadowProxy proxy = new ShadowProxy();
		proxy.add(3, 4, 5, QuarterMask.FULL, 0);
		List<Face> faces = mesh(proxy, (x, y, z) -> false);
		assertEquals(6, faces.size());
		for (Face face : faces) {
			assertEquals(1, face.area(), 1e-6);
			assertEquals(face.positive() ? 1 : -1, Math.signum(face.facing()));
			float depth = face.corners()[face.axis()];
			int block = new int[] {3, 4, 5}[face.axis()];
			assertEquals(face.positive() ? block + 1 : block, depth);
		}
	}

	@Test
	void onlyCellsWhollySolidAreKept() {
		ShadowProxy proxy = new ShadowProxy();
		// The lower half and one quarter above it: the cells above are not whole.
		proxy.add(0, 0, 0, quarters(0, 2) | 1L << QuarterMask.index(0, 2, 0), 0);
		assertTrue(proxy.has(0, 0, 0) && proxy.has(1, 0, 1));
		assertFalse(proxy.has(0, 1, 0) || proxy.has(1, 1, 1));
		double top = mesh(proxy, (x, y, z) -> false).stream().filter(f -> f.axis() == 1 && f.positive()).mapToDouble(Face::area).sum();
		assertEquals(1, top, 1e-6);

		ShadowProxy none = new ShadowProxy();
		none.add(0, 0, 0, quarters(0, 1), 0);
		assertTrue(none.isEmpty());
	}

	@Test
	void aLayerOfGroundIsMergedAndHidesWhatIsAgainstTheSolid() {
		ShadowProxy proxy = new ShadowProxy();
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				proxy.add(x, 0, z, QuarterMask.FULL, 0);
			}
		}
		// Solid below, and on the sides other than toward -x.
		List<Face> faces = mesh(proxy, (x, y, z) -> y < 0 || x >= ShadowProxy.CELLS || z < 0 || z >= ShadowProxy.CELLS);
		int chunks = ShadowProxy.CELLS / ShadowProxy.MAX_SPAN;
		List<Face> tops = faces.stream().filter(f -> f.axis() == 1).toList();
		List<Face> sides = faces.stream().filter(f -> f.axis() == 0).toList();
		assertEquals(faces.size(), tops.size() + sides.size());
		assertEquals(chunks * chunks, tops.size());
		assertEquals(chunks, sides.size());
		assertEquals(256, tops.stream().mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(16, sides.stream().mapToDouble(Face::area).sum(), 1e-6);
		float maxEdge = ShadowProxy.MAX_SPAN * 0.5F;
		for (Face face : faces) {
			assertTrue(face.area() <= maxEdge * maxEdge + 1e-6);
			assertEquals(face.axis() == 1 ? 1 : -1, Math.signum(face.facing()));
		}
	}

	@Test
	void multiBlockShapeEmitsConsistentOutwardFacesOnAllAxes() {
		ShadowProxy proxy = new ShadowProxy();
		for (int y = 0; y < 3; y++) {
			for (int z = 2; z < 7; z++) {
				for (int x = 1; x < 6; x++) {
					proxy.add(x, y, z, QuarterMask.FULL, (x + y) & 1);
				}
			}
		}
		List<Face> faces = mesh(proxy, (x, y, z) -> false);
		assertFalse(faces.isEmpty());
		float maxEdge = ShadowProxy.MAX_SPAN * 0.5F;
		for (Face face : faces) {
			assertEquals(face.positive() ? 1 : -1, Math.signum(face.facing()));
			assertTrue(face.area() <= maxEdge * maxEdge + 1e-6);
		}
		// Every unit surface area on +/-Y is 5*5=25, +/-X is 3*5=15, +/-Z is 3*5=15.
		assertEquals(25, faces.stream().filter(f -> f.axis() == 1 && f.positive()).mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(25, faces.stream().filter(f -> f.axis() == 1 && !f.positive()).mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(15, faces.stream().filter(f -> f.axis() == 0 && f.positive()).mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(15, faces.stream().filter(f -> f.axis() == 0 && !f.positive()).mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(15, faces.stream().filter(f -> f.axis() == 2 && f.positive()).mapToDouble(Face::area).sum(), 1e-6);
		assertEquals(15, faces.stream().filter(f -> f.axis() == 2 && !f.positive()).mapToDouble(Face::area).sum(), 1e-6);
	}

	@Test
	void kindsAreNotMergedTogether() {
		ShadowProxy proxy = new ShadowProxy();
		proxy.add(0, 0, 0, QuarterMask.FULL, 0);
		proxy.add(1, 0, 0, QuarterMask.FULL, 1);
		List<Face> tops = mesh(proxy, (x, y, z) -> false).stream().filter(f -> f.axis() == 1 && f.positive()).toList();
		assertEquals(2, tops.size());
		assertNotEquals(tops.get(0).kind(), tops.get(1).kind());
		// Between them there is no face.
		assertEquals(0, mesh(proxy, (x, y, z) -> false).stream().filter(f -> f.axis() == 0 && f.corners()[0] == 1).count());
	}

	@Test
	void farSpanMergesLargerQuadsForDistantShadowTier() {
		ShadowProxy proxy = new ShadowProxy();
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				proxy.add(x, 0, z, QuarterMask.FULL, 0);
			}
		}
		List<Face> midFaces = new ArrayList<>();
		proxy.mesh((x, y, z) -> y < 0, ShadowProxy.MAX_SPAN, (k, a, p, c) -> midFaces.add(new Face(k, a, p, c.clone())));
		List<Face> farFaces = new ArrayList<>();
		proxy.mesh((x, y, z) -> y < 0, 16, (k, a, p, c) -> farFaces.add(new Face(k, a, p, c.clone())));
		long midTops = midFaces.stream().filter(f -> f.axis() == 1 && f.positive()).count();
		long farTops = farFaces.stream().filter(f -> f.axis() == 1 && f.positive()).count();
		assertEquals(64, midTops);
		assertEquals(4, farTops);
		double farArea = farFaces.stream().filter(f -> f.axis() == 1 && f.positive()).mapToDouble(Face::area).sum();
		assertEquals(256.0, farArea, 1e-6);
	}

	@Test
	void clearingEmptiesIt() {
		ShadowProxy proxy = new ShadowProxy();
		proxy.add(15, 15, 15, QuarterMask.FULL, 0);
		assertTrue(proxy.has(31, 31, 31));
		proxy.clear();
		assertTrue(proxy.isEmpty());
		assertFalse(proxy.has(31, 31, 31));
		assertTrue(mesh(proxy, (x, y, z) -> false).isEmpty());
	}

	@Test
	void bitmaskMeshMatchesCellOracleAcrossRandomSectionsAndReuse() {
		ShadowProxy proxy = new ShadowProxy();
		Random random = new Random(0x5EED1234L);
		for (int trial = 0; trial < 5; trial++) {
			proxy.clear();
			boolean[][][] cells = new boolean[ShadowProxy.CELLS][ShadowProxy.CELLS][ShadowProxy.CELLS];
			int[][][] blockKinds = new int[16][16][16];
			boolean[][][] outsideSolid = new boolean[ShadowProxy.CELLS + 2][ShadowProxy.CELLS + 2][ShadowProxy.CELLS + 2];
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						if (random.nextInt(4) != 0) continue;
						long mask = 0;
						for (int c = 0; c < 8; c++) {
							if (random.nextBoolean()) {
								mask |= ShadowProxy.quarters(c);
								cells[x * 2 + (c & 1)][y * 2 + (c >> 2)][z * 2 + (c >> 1 & 1)] = true;
							}
						}
						int kind = random.nextInt(4);
						blockKinds[x][y][z] = kind;
						proxy.add(x, y, z, mask, kind);
					}
				}
			}
			for (int y = 0; y < outsideSolid.length; y++) {
				for (int z = 0; z < outsideSolid.length; z++) {
					for (int x = 0; x < outsideSolid.length; x++) {
						outsideSolid[x][z][y] = random.nextInt(5) == 0;
					}
				}
			}
			ShadowProxy.Surroundings around = (x, y, z) -> outsideSolid[x + 1][z + 1][y + 1];
			List<Face> faces = mesh(proxy, around);

			Map<Long, Integer> expected = new HashMap<>();
			for (int axis = 0; axis < 3; axis++) {
				for (int side = 0; side < 2; side++) {
					int step = side == 1 ? 1 : -1;
					for (int x = 0; x < ShadowProxy.CELLS; x++) {
						for (int y = 0; y < ShadowProxy.CELLS; y++) {
							for (int z = 0; z < ShadowProxy.CELLS; z++) {
								if (!cells[x][y][z]) continue;
								int nx = x + (axis == 0 ? step : 0);
								int ny = y + (axis == 1 ? step : 0);
								int nz = z + (axis == 2 ? step : 0);
								boolean inBounds = nx >= 0 && ny >= 0 && nz >= 0
										&& nx < ShadowProxy.CELLS && ny < ShadowProxy.CELLS && nz < ShadowProxy.CELLS;
								if ((inBounds && cells[nx][ny][nz]) || around.solid(nx, ny, nz)) continue;
								long key = cellFaceKey(axis, side, x, y, z);
								expected.put(key, blockKinds[x >> 1][y >> 1][z >> 1]);
							}
						}
					}
				}
			}

			Map<Long, Integer> actual = new HashMap<>();
			float maxEdge = ShadowProxy.MAX_SPAN * 0.5F;
			for (Face face : faces) {
				assertEquals(face.positive() ? 1 : -1, Math.signum(face.facing()));
				int axis = face.axis();
				int u = (axis + 1) % 3, v = (axis + 2) % 3;
				float minU = Float.POSITIVE_INFINITY, maxU = Float.NEGATIVE_INFINITY;
				float minV = Float.POSITIVE_INFINITY, maxV = Float.NEGATIVE_INFINITY;
				for (int c = 0; c < 4; c++) {
					minU = Math.min(minU, face.corners()[c * 3 + u]);
					maxU = Math.max(maxU, face.corners()[c * 3 + u]);
					minV = Math.min(minV, face.corners()[c * 3 + v]);
					maxV = Math.max(maxV, face.corners()[c * 3 + v]);
				}
				assertTrue(maxU - minU <= maxEdge + 1e-6);
				assertTrue(maxV - minV <= maxEdge + 1e-6);
				int layer = Math.round(face.corners()[axis] * 2) - (face.positive() ? 1 : 0);
				int u0 = Math.round(minU * 2), u1 = Math.round(maxU * 2);
				int v0 = Math.round(minV * 2), v1 = Math.round(maxV * 2);
				int[] pos = new int[3];
				pos[axis] = layer;
				for (int b = v0; b < v1; b++) {
					pos[v] = b;
					for (int a = u0; a < u1; a++) {
						pos[u] = a;
						long key = cellFaceKey(axis, face.positive() ? 1 : 0, pos[0], pos[1], pos[2]);
						assertNull(actual.put(key, face.kind()), "Duplicate face cell");
					}
				}
			}
			assertEquals(expected, actual);
		}
	}

	private static long cellFaceKey(int axis, int side, int x, int y, int z) {
		return (((((long) axis << 1 | side) << 6 | x) << 6 | y) << 6) | z;
	}
}
