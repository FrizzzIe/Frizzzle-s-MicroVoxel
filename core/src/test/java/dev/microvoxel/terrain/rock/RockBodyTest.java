package dev.microvoxel.terrain.rock;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;

class RockBodyTest {
	/** A box that has been turned about the three axes one after another. */
	static RockBody box(double x, double y, double z, double halfX, double halfY, double halfZ, double yaw, double pitch, double roll) {
		double[][] axes = { { 1, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 } };
		for (double[] axis : axes) {
			turn(axis, 2, 0, roll);
			turn(axis, 1, 2, pitch);
			turn(axis, 0, 2, yaw);
		}
		double[] half = { halfX, halfY, halfZ };
		float[] planes = new float[24];
		for (int side = 0; side < 6; side++) {
			double sign = side % 2 == 0 ? 1 : -1;
			for (int part = 0; part < 3; part++) {
				planes[side * 4 + part] = (float) (axes[side / 2][part] * sign);
			}
			planes[side * 4 + 3] = (float) half[side / 2];
		}
		return new RockBody(x, y, z, planes, 0);
	}

	private static void turn(double[] vector, int a, int b, double angle) {
		double cos = Math.cos(angle), sin = Math.sin(angle), first = vector[a], second = vector[b];
		vector[a] = first * cos - second * sin;
		vector[b] = first * sin + second * cos;
	}

	@Test
	void aBoxAlongTheWorldIsWornRoundAndItsMiddleIsItsCells() {
		RockBody body = box(10.5, 64.5, 10.5, 1.5, 1.5, 2, 0, 0, 0);
		assertEquals(6, body.faces().length);
		assertEquals(8, body.corners().length / 3);
		for (RockBody.Face face : body.faces()) {
			assertEquals(4, face.corners());
		}
		// The blocks about the middle are of the stone, and those at its corners not, as they are worn away.
		assertEquals(-1L, body.cells(10, 64, 10));
		assertEquals(-1L, body.cells(10, 64, 9));
		assertEquals(0, body.cells(9, 63, 8));
		assertEquals(0, body.cells(13, 63, 10));
		assertEquals(0, body.cells(100, 63, 10));
		// It is about as much worn on each side as on the one across from it, though not just as much, as it is hollowed here and there.
		long cells = 0, low = 0, high = 0;
		for (int y = body.minY(); y <= body.maxY(); y++) {
			for (int z = body.minZ(); z <= body.maxZ(); z++) {
				for (int x = body.minX(); x <= body.maxX(); x++) {
					cells += Long.bitCount(body.cells(x, y, z));
					low += x == 9 ? Long.bitCount(body.cells(x, y, z)) : 0;
					high += x == 11 ? Long.bitCount(body.cells(x, y, z)) : 0;
				}
			}
		}
		assertEquals(low, high, (low + high) * 0.1);
		assertTrue(cells < 12 * 12 * 16 && cells > 12 * 12 * 16 / 4, cells + " cells");
		// Its corners once worn are on the surface, and inside where they were.
		double[] worn = body.worn(), corners = body.corners();
		for (int i = 0; i < worn.length; i += 3) {
			assertEquals(0, body.depth(worn[i], worn[i + 1], worn[i + 2]), 1.0E-5);
			double in = Math.abs(worn[i] - corners[i]) + Math.abs(worn[i + 1] - corners[i + 1]) + Math.abs(worn[i + 2] - corners[i + 2]);
			assertTrue(in > body.round() * 0.5, "A corner is not worn");
		}
	}

	@Test
	void theCellsOfATiltedStoneAreThoseWhollyInsideIt() {
		Random random = new Random(0x51);
		for (int round = 0; round < 40; round++) {
			RockBody body = box(random.nextDouble() * 64 - 32, 70 + random.nextDouble() * 8, random.nextDouble() * 64 - 32, 1 + random.nextDouble() * 2,
					0.6 + random.nextDouble(), 1 + random.nextDouble() * 2, random.nextDouble() * 6, random.nextDouble() - 0.5, random.nextDouble() - 0.5);
			int count = 0;
			for (int y = body.minY() - 1; y <= body.maxY() + 1; y++) {
				for (int z = body.minZ() - 1; z <= body.maxZ() + 1; z++) {
					for (int x = body.minX() - 1; x <= body.maxX() + 1; x++) {
						long mask = body.cells(x, y, z);
						for (int cell = 0; cell < 64; cell++) {
							double least = Double.MAX_VALUE;
							for (int corner = 0; corner < 8; corner++) {
								least = Math.min(least, body.depth(x + ((cell & 3) + (corner & 1)) * 0.25, y + ((cell >> 4) + (corner >> 1 & 1)) * 0.25,
										z + ((cell >> 2 & 3) + (corner >> 2)) * 0.25));
							}
							boolean inside = (mask >>> cell & 1) != 0;
							if (inside) {
								count++;
								assertTrue(least > RockBody.INSET - 1.0E-6, "A cell of the stone reaches out of it");
							} else {
								assertTrue(least < RockBody.INSET + 1.0E-6, "A cell inside the stone is not of it");
							}
						}
					}
				}
			}
			// Only a shell is not of the cells: the diagonal of a cell, what the cells are inside by, and what is
			// worn away, which is no more than the round of the stone by how many sides meet.
			double shell = 0.44 + RockBody.INSET + body.round() * Math.log(6);
			double volume = 8 * Math.max(0, body.plane(0, 3) - shell) * Math.max(0, body.plane(2, 3) - shell) * Math.max(0, body.plane(4, 3) - shell);
			assertTrue(count / 64.0 >= volume, "The cells are less than the stone without its shell");
		}
	}

	@Test
	void facesAreSeenFromOutside() {
		RockBody body = box(0.3, 80.2, -4.7, 2.5, 1.2, 1.8, 0.7, 0.3, -0.2);
		double area = 0;
		for (RockBody.Face face : body.faces()) {
			double[] ring = face.ring();
			double x = 0, y = 0, z = 0;
			for (int i = 3; i + 3 < ring.length; i += 3) {
				double ax = ring[i] - ring[0], ay = ring[i + 1] - ring[1], az = ring[i + 2] - ring[2];
				double bx = ring[i + 3] - ring[0], by = ring[i + 4] - ring[1], bz = ring[i + 5] - ring[2];
				x += ay * bz - az * by;
				y += az * bx - ax * bz;
				z += ax * by - ay * bx;
			}
			double size = Math.sqrt(x * x + y * y + z * z);
			assertEquals(face.nx(), x / size, 1.0E-5);
			assertEquals(face.ny(), y / size, 1.0E-5);
			assertEquals(face.nz(), z / size, 1.0E-5);
			area += size / 2;
		}
		assertEquals(8 * (2.5 * 1.2 + 2.5 * 1.8 + 1.2 * 1.8), area, 1.0E-3);
	}

	@Test
	void whatIsNotClosedIsNotAStone() {
		float[] open = { 1, 0, 0, 1, -1, 0, 0, 1, 0, 1, 0, 1, 0, -1, 0, 1, 0, 0, 1, 1 };
		assertThrows(IllegalArgumentException.class, () -> new RockBody(0, 0, 0, open, 0));
		assertThrows(IllegalArgumentException.class, () -> new RockBody(0, 0, 0, new float[12], 0));
		float[] long_ = { 2, 0, 0, 1, -1, 0, 0, 1, 0, 1, 0, 1, 0, -1, 0, 1, 0, 0, 1, 1, 0, 0, -1, 1 };
		assertThrows(IllegalArgumentException.class, () -> new RockBody(0, 0, 0, long_, 0));
		float[] far = { 1, 0, 0, 9, -1, 0, 0, 1, 0, 1, 0, 1, 0, -1, 0, 1, 0, 0, 1, 1, 0, 0, -1, 1 };
		assertThrows(IllegalArgumentException.class, () -> new RockBody(0, 0, 0, far, 0));
		assertThrows(IllegalArgumentException.class, () -> new RockBody(Double.NaN, 0, 0, far, 0));
	}

	@Test
	void stonesCutTheSameInTheSamePlaceAreOne() {
		RockBody first = box(4, 70, 4, 2, 1, 2, 0.4, 0.1, 0.2), second = box(4, 70, 4, 2, 1, 2, 0.4, 0.1, 0.2);
		assertEquals(first, second);
		assertEquals(first.hashCode(), second.hashCode());
		assertNotEquals(first, box(4, 70.25, 4, 2, 1, 2, 0.4, 0.1, 0.2));
		assertNotEquals(first, box(4, 70, 4, 2, 1, 2, 0.4, 0.1, 0.25));
	}

	@Test
	void theSmoothSkinIsClosedAboutTheCellsAndDrawnWithItsBlocks() {
		Random random = new Random(0x5c1);
		for (int round = 0; round < 30; round++) {
			RockBody body = box(random.nextDouble() * 64 - 32, 70 + random.nextDouble() * 8, random.nextDouble() * 64 - 32, 1.5 + random.nextDouble() * 1.5,
					0.6 + random.nextDouble(), 1 + random.nextDouble() * 2, random.nextDouble() * 6, random.nextDouble() - 0.5, random.nextDouble() - 0.5);
			RockSkin skin = body.skin(false);
			assertSame(skin, body.skin(false));
			assertFalse(skin.cubes());
			double whole = 0, area = 0, volume = 0, sumX = 0, sumY = 0, sumZ = 0;
			for (RockBody.Face face : body.faces()) {
				whole += RockBody.area(face.ring());
			}
			int pieces = 0;
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						RockSkin.Piece[] here = skin.at(body, x, y, z);
						if (here.length != 0) {
							assertNotEquals(0, body.cells(x, y, z), "A piece is drawn with a block that has nothing of the stone");
						}
						for (RockSkin.Piece piece : here) {
							pieces++;
							double[] at = piece.positions();
							// Half of the cross of the diagonals is how much and which way a piece faces, flat or not.
							double ax = at[6] - at[0], ay = at[7] - at[1], az = at[8] - at[2], bx = at[9] - at[3], by = at[10] - at[4], bz = at[11] - at[5];
							double wx = (ay * bz - az * by) / 2, wy = (az * bx - ax * bz) / 2, wz = (ax * by - ay * bx) / 2;
							double mx = 0, my = 0, mz = 0;
							for (int corner = 0; corner < 4; corner++) {
								mx += at[corner * 3] / 4;
								my += at[corner * 3 + 1] / 4;
								mz += at[corner * 3 + 2] / 4;
							}
							double size = Math.sqrt(wx * wx + wy * wy + wz * wz);
							area += size;
							sumX += wx;
							sumY += wy;
							sumZ += wz;
							volume += (wx * (mx - body.x()) + wy * (my - body.y()) + wz * (mz - body.z())) / 3;
							assertTrue(wx * (mx - body.x()) + wy * (my - body.y()) + wz * (mz - body.z()) > 0, "A piece is turned in");
							// Its middle is inside the surface, or a little outside where the stone is hollowed, and not so far in that a cell is out of it.
							double middle = body.depth(mx, my, mz);
							assertTrue(middle > -0.03 && middle < RockBody.INSET, "The middle of a piece is " + middle + " in");
							float least = 2, most = -1, lower = 2, upper = -1;
							for (int corner = 0; corner < 4; corner++) {
								double px = at[corner * 3], py = at[corner * 3 + 1], pz = at[corner * 3 + 2];
								assertEquals(0, body.depth(px, py, pz), 1.0E-3, "A corner of the skin is off the stone");
								assertEquals(px, Math.rint(px * 4096) / 4096, 0);
								assertTrue(Math.abs(px - (x + 0.5)) < 4.5 && Math.abs(py - (y + 0.5)) < 4.5 && Math.abs(pz - (z + 0.5)) < 4.5);
								// Shaded as round: the way out at a corner is not far from the way the piece faces, though a piece over a worn edge faces between its sides.
								float nx = piece.normals()[corner * 3], ny = piece.normals()[corner * 3 + 1], nz = piece.normals()[corner * 3 + 2];
								assertEquals(1, nx * nx + ny * ny + nz * nz, 1.0E-4);
								assertTrue((nx * wx + ny * wy + nz * wz) / size > 0.1, "A corner is shaded away from its piece");
								float u = piece.texture()[corner * 2], v = piece.texture()[corner * 2 + 1];
								assertTrue(u >= 0 && u <= 1 && v >= 0 && v <= 1);
								least = Math.min(least, u);
								most = Math.max(most, u);
								lower = Math.min(lower, v);
								upper = Math.max(upper, v);
							}
							assertTrue(most > least && upper > lower);
							// All of a piece is in one block of the texture.
							assertEquals(Math.floor(least * RockSkin.SPAN + 1.0E-4), Math.floor(most * RockSkin.SPAN - 1.0E-4));
							assertEquals(Math.floor(lower * RockSkin.SPAN + 1.0E-4), Math.floor(upper * RockSkin.SPAN - 1.0E-4));
						}
					}
				}
			}
			assertEquals(pieces, skin.pieces());
			// Closed, so that nothing is seen through it; and about the cells, and inside the planes.
			assertTrue(Math.abs(sumX) < area * 1.0E-3 && Math.abs(sumY) < area * 1.0E-3 && Math.abs(sumZ) < area * 1.0E-3, "The skin is not closed");
			int cells = 0;
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						cells += Long.bitCount(body.cells(x, y, z));
					}
				}
			}
			double planes = 8 * body.plane(0, 3) * body.plane(2, 3) * body.plane(4, 3);
			assertTrue(volume > cells / 64.0 && volume < planes, volume + " within the skin, of cells " + cells / 64.0 + " and planes " + planes);
			// As round as a stone that is about as broad as it is long can be, no less than a ball is of a box about it.
			assertTrue(area < whole && area > whole * 0.5, "The skin is " + area + " of a stone of " + whole);
		}
	}
}
