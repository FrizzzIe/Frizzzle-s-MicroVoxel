package dev.microvoxel.terrain.rock;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class RockCubesTest {
	/** Stones as the seas have them, and boxes, turned every way. */
	private static List<RockBody> stones() {
		Random random = new Random(0xC0BE5);
		List<RockBody> stones = new ArrayList<>();
		for (int round = 0; round < 24; round++) {
			double yaw = random.nextDouble() * 6, pitch = random.nextDouble() * 1.6 - 0.8, roll = random.nextDouble() * 1.6 - 0.8;
			double x = random.nextDouble() * 64 - 32, y = 70 + random.nextDouble() * 8, z = random.nextDouble() * 64 - 32;
			if (round % 3 == 0) {
				stones.add(RockBodyTest.box(x, y, z, 1.5 + random.nextDouble() * 1.5, 0.6 + random.nextDouble(), 1 + random.nextDouble() * 2, yaw, pitch, roll));
				continue;
			}
			double[] turn = { 1, 0, 0, 0, 1, 0, 0, 0, 1 };
			double cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch), cr = Math.cos(roll), sr = Math.sin(roll);
			double[] yawed = { cy, 0, sy, 0, 1, 0, -sy, 0, cy }, pitched = { 1, 0, 0, 0, cp, -sp, 0, sp, cp }, rolled = { cr, -sr, 0, sr, cr, 0, 0, 0, 1 };
			for (double[] next : new double[][] { rolled, pitched, yawed }) {
				double[] product = new double[9];
				for (int row = 0; row < 3; row++) {
					for (int column = 0; column < 3; column++) {
						for (int k = 0; k < 3; k++) {
							product[row * 3 + column] += next[row * 3 + k] * turn[k * 3 + column];
						}
					}
				}
				turn = product;
			}
			stones.add(StoneShape.cut(random.nextLong(), 3 + random.nextDouble() * 3).at(x, y, z, turn, 0));
		}
		return stones;
	}

	@Test
	void aBoxIsDrawnAsItselfWornHoweverItLies() {
		Random random = new Random(7);
		int count = -1;
		for (int round = 0; round < 12; round++) {
			RockBody body = RockBodyTest.box(random.nextDouble() * 16, 70 + random.nextDouble(), random.nextDouble() * 16, 2, 1, 1.5, random.nextDouble() * 6,
					random.nextDouble() - 0.5, random.nextDouble() - 0.5);
			RockCubes cubes = new RockCubes(body);
			// The cubes are along the box, so it is about the same cubes however it is turned; fewer than fill it, as it is worn.
			if (count < 0) {
				count = cubes.count();
			}
			assertEquals(count, cubes.count(), count * 0.01);
			assertTrue(count < 16 * 8 * 12 && count > 16 * 8 * 12 / 2, count + " cubes");
			for (RockSkin.Piece piece : cubes.pieces()) {
				for (int corner = 0; corner < 4; corner++) {
					double px = piece.positions()[corner * 3] - body.x(), py = piece.positions()[corner * 3 + 1] - body.y(), pz = piece.positions()[corner * 3 + 2] - body.z();
					// Its sides are the sides of its cells, so that none of it is out of the box.
					for (int plane = 0; plane < 6; plane++) {
						double out = px * body.plane(plane, 0) + py * body.plane(plane, 1) + pz * body.plane(plane, 2) - body.plane(plane, 3);
						assertTrue(out < 0.02, "A corner is out of the box by " + out);
					}
				}
			}
		}
	}

	@Test
	void theCubesHaveAllOfTheCellsOfTheStoneInTheWorld() {
		for (RockBody body : stones()) {
			RockCubes cubes = new RockCubes(body);
			int cells = 0;
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						for (long left = body.cells(x, y, z); left != 0; left &= left - 1) {
							int cell = Long.numberOfTrailingZeros(left);
							cells++;
							// Its corners and its middle, and the middles of its sides and edges.
							for (int point = 0; point < 27; point++) {
								double px = x + ((cell & 3) + 0.004 + point % 3 * 0.496) * 0.25, py = y + ((cell >> 4) + 0.004 + point / 9 * 0.496) * 0.25,
										pz = z + ((cell >> 2 & 3) + 0.004 + point / 3 % 3 * 0.496) * 0.25;
								assertTrue(cubes.has(px, py, pz), "A cell of the stone is not in its cubes");
							}
						}
					}
				}
			}
			// And not so much more that it is another stone: no more than a cell's width about it, worn as it is.
			assertTrue(cubes.count() >= cells, cubes.count() + " cubes of " + cells + " cells");
			double volume = cubes.count() / 64.0, within = 0, skin = 0;
			for (RockSkin.Piece piece : RockRound.pieces(body)) {
				double[] at = piece.positions();
				double ax = at[6] - at[0], ay = at[7] - at[1], az = at[8] - at[2], bx = at[9] - at[3], by = at[10] - at[4], bz = at[11] - at[5];
				double wx = (ay * bz - az * by) / 2, wy = (az * bx - ax * bz) / 2, wz = (ax * by - ay * bx) / 2;
				within += (wx * (at[0] - body.x()) + wy * (at[1] - body.y()) + wz * (at[2] - body.z())) / 3;
				skin += Math.sqrt(wx * wx + wy * wy + wz * wz);
			}
			assertTrue(volume > within * 0.85 && volume < within + skin * 0.3, volume + " of cubes for a stone of " + within);
		}
	}

	@Test
	void theSidesOfTheCubesCloseAboutThemAndAreDrawnWithTheBlocksOfTheStone() {
		for (RockBody body : stones()) {
			RockCubes cubes = new RockCubes(body);
			List<RockSkin.Piece> all = cubes.pieces();
			double sumX = 0, sumY = 0, sumZ = 0, volume = 0, area = 0;
			for (RockSkin.Piece piece : all) {
				double[] at = piece.positions();
				double size = RockBody.area(at);
				area += size;
				sumX += size * piece.nx();
				sumY += size * piece.ny();
				sumZ += size * piece.nz();
				volume += size * ((at[0] - body.x()) * piece.nx() + (at[1] - body.y()) * piece.ny() + (at[2] - body.z()) * piece.nz()) / 3;
				// Anticlockwise from outside: the way that its corners turn is the way it faces.
				double ax = at[3] - at[0], ay = at[4] - at[1], az = at[5] - at[2], bx = at[9] - at[0], by = at[10] - at[1], bz = at[11] - at[2];
				double facing = (ay * bz - az * by) * piece.nx() + (az * bx - ax * bz) * piece.ny() + (ax * by - ay * bx) * piece.nz();
				assertTrue(facing > size * 0.99, "A side of a cube is turned from the way it faces");
				float least = 2, most = -1, lower = 2, upper = -1;
				for (int corner = 0; corner < 4; corner++) {
					double px = at[corner * 3], py = at[corner * 3 + 1], pz = at[corner * 3 + 2];
					assertEquals(px, Math.rint(px * 4096) / 4096, 0);
					// No further out of the stone than a cell that has some of it reaches.
					assertTrue(body.depth(px, py, pz) > -0.45, "A cube is out of the stone by " + body.depth(px, py, pz));
					for (int other = 0; other < 4; other++) {
						double dx = px - at[other * 3], dy = py - at[other * 3 + 1], dz = pz - at[other * 3 + 2];
						assertTrue(Math.sqrt(dx * dx + dy * dy + dz * dz) < 1.43, "A piece is wider than a texture");
					}
					float u = piece.texture()[corner * 2], v = piece.texture()[corner * 2 + 1];
					assertTrue(u >= 0 && u <= 1 && v >= 0 && v <= 1);
					least = Math.min(least, u);
					most = Math.max(most, u);
					lower = Math.min(lower, v);
					upper = Math.max(upper, v);
				}
				// A cell's side has a cell's share of a block of the texture, and all of a piece is in one block of it.
				double wide = Math.sqrt(ax * ax + ay * ay + az * az), high = Math.sqrt(bx * bx + by * by + bz * bz);
				double mapped = (most - least) * (upper - lower) * RockSkin.SPAN * RockSkin.SPAN;
				assertEquals(wide * high, mapped, 0.02);
				assertEquals(Math.floor(least * RockSkin.SPAN + 1.0E-4), Math.floor(most * RockSkin.SPAN - 1.0E-4), "A piece is in two blocks of the texture");
				assertEquals(Math.floor(lower * RockSkin.SPAN + 1.0E-4), Math.floor(upper * RockSkin.SPAN - 1.0E-4), "A piece is in two blocks of the texture");
			}
			// What is closed faces every way as much as the other, and holds what its cells do: a little more, as
			// every piece is wider than its side by the lip.
			assertTrue(Math.abs(sumX) < area * 0.01 && Math.abs(sumY) < area * 0.01 && Math.abs(sumZ) < area * 0.01);
			assertTrue(volume > cubes.count() / 64.0 && volume < cubes.count() / 64.0 * 1.08, volume + " within the sides of " + cubes.count() + " cubes");

			RockSkin skin = body.skin(true);
			assertTrue(skin.cubes());
			assertSame(skin, body.skin(true));
			assertEquals(all.size(), skin.pieces(), "A side of a cube has no block to be drawn with");
			int drawn = 0;
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						RockSkin.Piece[] here = skin.at(body, x, y, z);
						drawn += here.length;
						if (here.length != 0) {
							assertNotEquals(0, body.cells(x, y, z), "A piece is drawn with a block that has nothing of the stone");
						}
						for (RockSkin.Piece piece : here) {
							for (int corner = 0; corner < 4; corner++) {
								assertTrue(Math.abs(piece.positions()[corner * 3] - (x + 0.5)) < 4.5 && Math.abs(piece.positions()[corner * 3 + 1] - (y + 0.5)) < 4.5
										&& Math.abs(piece.positions()[corner * 3 + 2] - (z + 0.5)) < 4.5);
							}
						}
					}
				}
			}
			assertEquals(skin.pieces(), drawn);
			assertFalse(body.skin(false).cubes());
		}
	}
}
