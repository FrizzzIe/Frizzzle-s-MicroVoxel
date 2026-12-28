package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;


class QuarterGeometryTest {
	@Test
	void normalizedNeighborCoverageKeepsEveryVisibleFace() {
		Random random = new Random(20261012);
		for (int trial = 0; trial < 3000; trial++) {
			long mask = trial == 0 ? 0 : trial == 1 ? -1L : trial == 2 ? Long.MIN_VALUE : random.nextLong();
			long low = random.nextLong();
			int high = random.nextInt();
			long reducedLow = QuarterMask.coveredLow(mask, low);
			int reducedHigh = QuarterMask.coveredHigh(mask, high);
			int[] original = new int[6], reduced = new int[6];
			for (int face = 0; face < 6; face++) {
				original[face] = face < 4 ? (int) (low >>> (face * 16)) & 0xFFFF : high >>> ((face - 4) * 16) & 0xFFFF;
				reduced[face] = face < 4 ? (int) (reducedLow >>> (face * 16)) & 0xFFFF : reducedHigh >>> ((face - 4) * 16) & 0xFFFF;
				assertEquals(original[face] & QuarterMask.boundary(mask, face / 2, face % 2 == 1), reduced[face]);
			}
			assertEquals(QuarterGeometry.faces(mask, original), QuarterGeometry.faces(mask, reduced));
			assertEquals(reducedLow, QuarterMask.coveredLow(mask, reducedLow));
			assertEquals(reducedHigh, QuarterMask.coveredHigh(mask, reducedHigh));
		}
	}

	@Test
	void everyLegacyMaskAndColumnTerrainKeepsItsExactVolume() {
		for (int legacy = 0; legacy < 256; legacy++) {
			long mask = QuarterMask.fromLegacyOctants(legacy);
			assertEquals(Integer.bitCount(legacy) * 8, Long.bitCount(mask));
			for (int y = 0; y < 4; y++) {
				for (int z = 0; z < 4; z++) {
					for (int x = 0; x < 4; x++) {
						assertEquals((legacy & 1 << (x / 2 | y / 2 << 1 | z / 2 << 2)) != 0,
								QuarterMask.occupied(mask, x, y, z));
					}
				}
			}
		}
		Random random = new Random(42);
		for (int i = 0; i < 2_000; i++) {
			byte[] heights = new byte[16];
			for (int cell = 0; cell < 16; cell++) {
				heights[cell] = (byte) random.nextInt(5);
			}
			TerrainTemplate template = new TerrainTemplate(4, heights);
			long mask = QuarterMask.fromColumns(heights);
			assertTrue(QuarterMask.isHeightField(mask));
			for (int bit = 0; bit < 64; bit++) {
				assertEquals(template.occupied(bit & 3, bit >> 4, bit >> 2 & 3), (mask & 1L << bit) != 0);
			}
		}
	}

	@Test
	void allBoundaryMasksUseTheSameWorldAxesOnBothSides() {
		for (int axis = 0; axis < 3; axis++) {
			for (int coordinate : new int[] { 0, 3 }) {
				for (int face = 0; face <= 0xFFFF; face++) {
					long mask = 0;
					for (int v = 0; v < 4; v++) {
						for (int u = 0; u < 4; u++) {
							if ((face & 1 << (u + 4 * v)) != 0) {
								int x = axis == 0 ? coordinate : u;
								int y = axis == 1 ? coordinate : axis == 0 ? u : v;
								int z = axis == 2 ? coordinate : v;
								mask |= 1L << (x + 4 * z + 16 * y);
							}
						}
					}
					assertEquals(face, QuarterMask.boundary(mask, axis, coordinate == 3));
				}
			}
		}
	}

	@Test
	void everyPlaneIsReadOffItsOwnCellsAlone() {
		Random random = new Random(7);
		for (int trial = 0; trial < 20_000; trial++) {
			long mask = trial == 0 ? QuarterMask.FULL : random.nextLong() & random.nextLong() >> random.nextInt(64);
			for (int axis = 0; axis < 3; axis++) {
				for (int coordinate = 0; coordinate < 4; coordinate++) {
					int expected = 0;
					for (int v = 0; v < 4; v++) {
						for (int u = 0; u < 4; u++) {
							if ((mask & 1L << QuarterMask.planeIndex(axis, coordinate, u, v)) != 0) {
								expected |= 1 << (u + 4 * v);
							}
						}
					}
					assertEquals(expected, QuarterMask.plane(mask, axis, coordinate));
				}
			}
		}
	}

	@Test
	void optimizedSurfacesMatchTheSixNeighborReferenceWithoutOverlaps() {
		Random random = new Random(20261009);
		for (int trial = 0; trial < 3000; trial++) {
			long mask = trial == 0 ? 0 : trial == 1 ? -1 : trial == 2 ? Long.MIN_VALUE : random.nextLong();
			int[] neighbors = new int[6];
			for (int i = 0; i < 6; i++) {
				neighbors[i] = random.nextInt(1 << 16);
			}
			boolean[] actual = new boolean[6 * 5 * 16];
			int area = 0;
			for (var face : QuarterGeometry.faces(mask, neighbors)) {
				for (int v = face.v(); v < face.v() + face.height(); v++) {
					for (int u = face.u(); u < face.u() + face.width(); u++) {
						int i = ((face.axis() * 2 + (face.positive() ? 1 : 0)) * 5 + face.plane()) * 16 + u + 4 * v;
						assertFalse(actual[i], "Duplicate surface");
						actual[i] = true;
						area++;
					}
				}
			}
			int expectedArea = 0;
			for (int bit = 0; bit < 64; bit++) {
				int x = bit & 3, y = bit >> 4, z = bit >> 2 & 3;
				if ((mask & 1L << bit) == 0) {
					continue;
				}
				for (int axis = 0; axis < 3; axis++) {
					int coordinate = axis == 0 ? x : axis == 1 ? y : z;
					int u = axis == 0 ? y : x, v = axis == 2 ? y : z;
					for (int side = 0; side < 2; side++) {
						int offset = side == 0 ? -1 : 1;
						boolean present = QuarterMask.occupiedOrEmpty(mask, x + (axis == 0 ? offset : 0),
								y + (axis == 1 ? offset : 0), z + (axis == 2 ? offset : 0));
						if (coordinate == (side == 0 ? 0 : 3)) {
							present = (neighbors[axis * 2 + side] & 1 << (u + 4 * v)) != 0;
						}
						int i = ((axis * 2 + side) * 5 + coordinate + side) * 16 + u + 4 * v;
						assertEquals(!present, actual[i]);
						expectedArea += present ? 0 : 1;
					}
				}
			}
			assertEquals(expectedArea, area);
		}
	}

	@Test
	void packedPlanesCullAgainstBothMaterialsAndKeepWorldAxes() {
		Random random = new Random(38177);
		for (int trial = 0; trial < 2000; trial++) {
			long solid = random.nextLong(), part = solid & random.nextLong();
			int[] neighbors = random.ints(6, 0, 65536).toArray();
			int[] expected = new int[30];
			for (int face = 0; face < 6; face++) {
				int side = face & 1, axis = face >> 1;
				long exposed = QuarterMask.exposed(part, solid, axis, side != 0);
				for (int c = 0; c < 4; c++) {
					int cover = c == 3 * side ? neighbors[face] : 0;
					expected[face * 5 + c + side] = QuarterMask.plane(exposed, axis, c) & ~cover;
				}
			}
			int[] actual = new int[30];
			QuarterGeometry.forEachFace(part, solid, neighbors, (axis, positive, plane, u, v, w, h) -> {
				int index = (axis * 2 + (positive ? 1 : 0)) * 5 + plane;
				int rect = QuarterGeometry.rectangle(u, v, w, h);
				assertEquals(0, actual[index] & rect);
				actual[index] |= rect;
			});
			assertArrayEquals(expected, actual);
		}
	}

	@Test
	void boxesCoverEveryOccupiedCellExactlyOnceAndPreserveHoles() {
		Random random = new Random(42);
		for (int trial = 0; trial < 10000; trial++) {
			long mask = trial == 0 ? 0 : trial == 1 ? -1 : trial == 2 ? Long.MIN_VALUE : random.nextLong();
			long actual = 0;
			var boxes = QuarterGeometry.boxes(mask);
			assertTrue(boxes.size() <= 32);
			for (var box : boxes) {
				for (int y = box.y(); y < box.y() + box.height(); y++) {
					for (int z = box.z(); z < box.z() + box.depth(); z++) {
						for (int x = box.x(); x < box.x() + box.width(); x++) {
							long bit = 1L << (x + 4 * z + 16 * y);
							assertEquals(0, actual & bit);
							actual |= bit;
						}
					}
				}
			}
			assertEquals(mask, actual);
		}
	}

	@Test
	void steepSurfacesAreExactAndVerticallyConsistentAtNegativeHeights() {
		long cliff = QuarterMask.fromCorners(0, 8, 0, 8);
		for (int z = 0; z < 4; z++) {
			assertEquals(1, QuarterMask.height(cliff, 0, z));
			assertEquals(3, QuarterMask.height(cliff, 1, z));
			assertEquals(4, QuarterMask.height(cliff, 2, z));
			assertEquals(4, QuarterMask.height(cliff, 3, z));
		}
		Random random = new Random(1);
		for (int trial = 0; trial < 5000; trial++) {
			int[] h = { random.nextInt(-64, 65), random.nextInt(-64, 65), random.nextInt(-64, 65), random.nextInt(-64, 65) };
			int by = random.nextInt(-20, 21);
			long mask = QuarterMask.fromCorners(h[0] - 4 * by, h[1] - 4 * by, h[2] - 4 * by, h[3] - 4 * by);
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					int u = 2 * x + 1, v = 2 * z + 1;
					int q = Math.floorDiv((8 - u) * (8 - v) * h[0] + u * (8 - v) * h[1]
							+ (8 - u) * v * h[2] + u * v * h[3] + 32, 64);
					for (int y = 0; y < 4; y++) {
						assertEquals(4 * by + y < q, QuarterMask.occupied(mask, x, y, z));
					}
				}
			}
		}
		assertEquals(0, QuarterMask.fromCorners(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE));
		assertEquals(-1L, QuarterMask.fromCorners(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
	}

	@Test
	void rotationsMirrorsAndHeightFieldClassificationPreserveAllBits() {
		Random random = new Random(1);
		for (int i = 0; i < 10000; i++) {
			long mask = random.nextLong();
			assertEquals(mask, QuarterMask.rotateY(QuarterMask.rotateY(QuarterMask.rotateY(QuarterMask.rotateY(mask)))));
			assertEquals(mask, QuarterMask.mirrorX(QuarterMask.mirrorX(mask)));
			assertEquals(Long.bitCount(mask), Long.bitCount(QuarterMask.rotateY(mask)));
		}
		for (int column = 0; column < 16; column++) {
			long mask = 0;
			for (int y = 0; y < 4; y++) {
				if ((column & 1 << y) != 0) {
					mask |= 1L << (16 * y);
				}
			}
			assertEquals(column == 0 || column == 1 || column == 3 || column == 7 || column == 15,
					QuarterMask.isHeightField(mask));
		}
	}

	@Test
	void dualOrientationChoosesStrictlyFewerRectanglesAndSymmetrizesSideFaces() {
		// Verify 4x4 transpose involution on every single bit and random masks
		for (int bit = 0; bit < 16; bit++) {
			int u = bit & 3, v = bit >> 2;
			assertEquals(1 << (v + 4 * u), QuarterGeometry.transpose(1 << bit));
		}
		// Verify lookup tables against direct greedy counts for every 4x4 plane mask
		for (int m = 1; m <= 0xFFFF; m++) {
			assertEquals(m, QuarterGeometry.transpose(QuarterGeometry.transpose(m)));
			int cu = QuarterGeometry.countGreedy(m);
			int cv = QuarterGeometry.countGreedy(QuarterGeometry.transpose(m));
			assertEquals(cv < cu, QuarterGeometry.preferVertical(m));
			assertEquals(cv <= cu, QuarterGeometry.preferOrTieVertical(m));
		}

		// Concrete 4x4 shape where horizontal-first produces 6 rects while vertical-first produces 4:
		// v=0: . . # .
		// v=1: # # # #
		// v=2: . # # .
		// v=3: # # # #
		int vWins = 0xF6F4;
		assertEquals(6, QuarterGeometry.countGreedy(vWins));
		assertEquals(4, QuarterGeometry.countGreedy(QuarterGeometry.transpose(vWins)));
		assertTrue(QuarterGeometry.preferVertical(vWins));

		// Build a 1-quarter-thick slab on y=0 whose UP face has vWins -> UP face must emit 4 rects (not 6)
		long slabMask = vWins & 0xFFFFL;
		long upCount = QuarterGeometry.faces(slabMask).stream()
				.filter(f -> f.axis() == 1 && f.positive())
				.count();
		assertEquals(4, upCount, "Dual-orientation should emit 4 rects instead of 6");
		assertEquals(4, QuarterGeometry.boxes(slabMask).size(), "Dual-orientation should emit 4 boxes instead of 6");

		// Axis 2 (south) staircase ties 4 vs 4 and breaks ties toward vertical strips (matching axis 0)
		long staircase = QuarterMask.fromColumns(new byte[] {
				4, 3, 2, 1,
				4, 3, 2, 1,
				4, 3, 2, 1,
				4, 3, 2, 1
		});
		var southFaces = QuarterGeometry.faces(staircase).stream()
				.filter(f -> f.axis() == 2 && f.positive() && f.plane() == 4)
				.toList();
		assertEquals(4, southFaces.size());
		for (var f : southFaces) {
			assertEquals(1, f.width(), "South staircase should decompose into vertical columns");
			assertEquals(0, f.v(), "Each vertical column should start at y=0");
		}
	}
}
