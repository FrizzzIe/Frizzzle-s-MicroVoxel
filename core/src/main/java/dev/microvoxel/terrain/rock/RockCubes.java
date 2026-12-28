package dev.microvoxel.terrain.rock;

import java.util.ArrayList;
import java.util.List;

/**
 * A tilted stone as small cubes: quarter cells of a grid of its own, which is turned as the stone is.
 *
 * <p>Terrain is of quarter cells that lie square to the world, and a stone that is drawn with flat faces is not
 * of a piece with it. Drawn as this it is: a block of the same cells, with the same steps where a side of it
 * does not follow them, only that all of it lies at an angle.
 *
 * <p>The grid lies along the stone's broadest side and then along the broadest of the others, so that those are
 * flat. A cell of it is stone if its middle is in the stone, and also if it has any of a cell that is of the
 * stone in the world, see {@link RockBody#cells}: those are not drawn, and nothing is to be seen through
 * where they are.
 */
final class RockCubes {
	static final double CELL = 0.25;
	/** How many cells a block of a texture is wide. */
	private static final int TILE = 4;
	private static final double EPSILON = 1.0E-6;
	/** Further than this inside the stone, a cell of the world has only cells of the grid about it that are stone. */
	private static final double DEEP = CELL * Math.sqrt(3) + 0.01;

	private final RockBody body;
	/** The three ways of the grid, three numbers each, and where along each of them from the middle of the stone it begins. */
	private final double[] axes = new double[9], origin = new double[3];
	/** The first cell of the grid that is kept along each of them, and how many are. */
	private final int[] base = new int[3], size = new int[3];
	private final boolean[] stone;

	RockCubes(RockBody body) {
		this.body = body;
		RockBody.Face[] faces = body.faces();
		double[] areas = new double[faces.length];
		int broadest = 0;
		for (int i = 0; i < faces.length; i++) {
			areas[i] = RockBody.area(faces[i].ring());
			if (areas[i] > areas[broadest]) {
				broadest = i;
			}
		}
		double ax = faces[broadest].nx(), ay = faces[broadest].ny(), az = faces[broadest].nz();
		double length = Math.sqrt(ax * ax + ay * ay + az * az);
		ax /= length;
		ay /= length;
		az /= length;
		// The broadest of the sides that are not along that one, as much as they are not.
		int next = -1;
		double most = 0;
		for (int i = 0; i < faces.length; i++) {
			double along = faces[i].nx() * ax + faces[i].ny() * ay + faces[i].nz() * az, across = areas[i] * (1 - along * along);
			if (across > most) {
				most = across;
				next = i;
			}
		}
		double along = faces[next].nx() * ax + faces[next].ny() * ay + faces[next].nz() * az;
		double bx = faces[next].nx() - along * ax, by = faces[next].ny() - along * ay, bz = faces[next].nz() - along * az;
		length = Math.sqrt(bx * bx + by * by + bz * bz);
		bx /= length;
		by /= length;
		bz /= length;
		axes[0] = ax;
		axes[1] = ay;
		axes[2] = az;
		axes[3] = bx;
		axes[4] = by;
		axes[5] = bz;
		axes[6] = ay * bz - az * by;
		axes[7] = az * bx - ax * bz;
		axes[8] = ax * by - ay * bx;
		double[] corners = body.corners();
		for (int axis = 0; axis < 3; axis++) {
			double ex = axes[axis * 3], ey = axes[axis * 3 + 1], ez = axes[axis * 3 + 2];
			// The grid begins at the side that is most across this way of it, so that the side is not a step.
			double best = 0, cut = 0;
			for (int i = 0; i < faces.length; i++) {
				double facing = faces[i].nx() * ex + faces[i].ny() * ey + faces[i].nz() * ez;
				if (Math.abs(facing) > 0.5 && areas[i] * Math.abs(facing) > best) {
					best = areas[i] * Math.abs(facing);
					double[] ring = faces[i].ring();
					cut = ((ring[0] - body.x()) * faces[i].nx() + (ring[1] - body.y()) * faces[i].ny() + (ring[2] - body.z()) * faces[i].nz()) / facing;
				}
			}
			origin[axis] = cut - Math.floor(cut / CELL) * CELL;
			double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
			for (int i = 0; i < corners.length; i += 3) {
				double at = (corners[i] - body.x()) * ex + (corners[i + 1] - body.y()) * ey + (corners[i + 2] - body.z()) * ez;
				low = Math.min(low, at);
				high = Math.max(high, at);
			}
			// And a cell more at each end that nothing is in.
			base[axis] = (int) Math.floor((low - origin[axis]) / CELL) - 1;
			size[axis] = (int) Math.floor((high - origin[axis]) / CELL) + 2 - base[axis];
		}
		stone = new boolean[size[0] * size[1] * size[2]];
		double[] middle = new double[3];
		for (int k = 0; k < size[2]; k++) {
			for (int j = 0; j < size[1]; j++) {
				for (int i = 0; i < size[0]; i++) {
					middle(i, j, k, middle);
					stone[i + size[0] * (j + size[1] * k)] = body.depth(body.x() + middle[0], body.y() + middle[1], body.z() + middle[2]) >= -EPSILON;
				}
			}
		}
		cover();
	}

	/** Where the middle of a cell of the grid is, from the middle of the stone. */
	private void middle(int i, int j, int k, double[] to) {
		double a = origin[0] + (base[0] + i + 0.5) * CELL, b = origin[1] + (base[1] + j + 0.5) * CELL, c = origin[2] + (base[2] + k + 0.5) * CELL;
		to[0] = axes[0] * a + axes[3] * b + axes[6] * c;
		to[1] = axes[1] * a + axes[4] * b + axes[7] * c;
		to[2] = axes[2] * a + axes[5] * b + axes[8] * c;
	}

	/** Has every cell of the grid be stone that has any of a cell that is of the stone in the world. */
	private void cover() {
		// How far a cell of the world reaches along each way of the grid, and one of the grid along each of the world.
		double[] reach = new double[3], back = new double[3], middle = new double[3];
		for (int axis = 0; axis < 3; axis++) {
			reach[axis] = CELL / 2 * (Math.abs(axes[axis * 3]) + Math.abs(axes[axis * 3 + 1]) + Math.abs(axes[axis * 3 + 2]));
			back[axis] = CELL / 2 * (Math.abs(axes[axis]) + Math.abs(axes[3 + axis]) + Math.abs(axes[6 + axis]));
		}
		int[] from = new int[3], to = new int[3];
		for (int y = body.minY(); y <= body.maxY(); y++) {
			for (int z = body.minZ(); z <= body.maxZ(); z++) {
				for (int x = body.minX(); x <= body.maxX(); x++) {
					long cells = body.cells(x, y, z);
					for (; cells != 0; cells &= cells - 1) {
						int cell = Long.numberOfTrailingZeros(cells);
						double wx = x + ((cell & 3) + 0.5) * CELL, wy = y + ((cell >> 4) + 0.5) * CELL, wz = z + ((cell >> 2 & 3) + 0.5) * CELL;
						if (body.depth(wx, wy, wz) > DEEP) {
							continue;
						}
						wx -= body.x();
						wy -= body.y();
						wz -= body.z();
						for (int axis = 0; axis < 3; axis++) {
							double at = wx * axes[axis * 3] + wy * axes[axis * 3 + 1] + wz * axes[axis * 3 + 2] - origin[axis];
							from[axis] = Math.max(0, (int) Math.floor((at - reach[axis] + EPSILON) / CELL) - base[axis]);
							to[axis] = Math.min(size[axis] - 1, (int) Math.floor((at + reach[axis] - EPSILON) / CELL) - base[axis]);
						}
						for (int k = from[2]; k <= to[2]; k++) {
							for (int j = from[1]; j <= to[1]; j++) {
								for (int i = from[0]; i <= to[0]; i++) {
									int index = i + size[0] * (j + size[1] * k);
									if (stone[index]) {
										continue;
									}
									// Two cubes that are apart along a side of either have nothing of each other.
									middle(i, j, k, middle);
									stone[index] = Math.abs(middle[0] - wx) < CELL / 2 + back[0] - EPSILON && Math.abs(middle[1] - wy) < CELL / 2 + back[1] - EPSILON
											&& Math.abs(middle[2] - wz) < CELL / 2 + back[2] - EPSILON;
								}
							}
						}
					}
				}
			}
		}
	}

	private boolean stone(int i, int j, int k) {
		return i >= 0 && j >= 0 && k >= 0 && i < size[0] && j < size[1] && k < size[2] && stone[i + size[0] * (j + size[1] * k)];
	}

	/** Whether a place in the world is in a cell that is stone. */
	boolean has(double x, double y, double z) {
		x -= body.x();
		y -= body.y();
		z -= body.z();
		int[] at = new int[3];
		for (int axis = 0; axis < 3; axis++) {
			at[axis] = (int) Math.floor((x * axes[axis * 3] + y * axes[axis * 3 + 1] + z * axes[axis * 3 + 2] - origin[axis]) / CELL) - base[axis];
		}
		return stone(at[0], at[1], at[2]);
	}

	/** How many cells are stone. */
	int count() {
		int count = 0;
		for (boolean cell : stone) {
			count += cell ? 1 : 0;
		}
		return count;
	}

	/** The sides of the cells that nothing is in front of, those that lie together in the square of one texture as one where they can be. */
	List<RockSkin.Piece> pieces() {
		List<RockSkin.Piece> pieces = new ArrayList<>();
		long seed = Double.doubleToLongBits(body.x()) * 0x9E3779B97F4A7C15L ^ Double.doubleToLongBits(body.z()) * 0xC2B2AE3D27D4EB4FL;
		int[] at = new int[3];
		for (int out = 0; out < 3; out++) {
			// Across the side and up it, which turn to the way out of it as a screw does.
			int across = (out + 1) % 3, up = (out + 2) % 3;
			for (int sign = -1; sign <= 1; sign += 2) {
				float nx = (float) (axes[out * 3] * sign), ny = (float) (axes[out * 3 + 1] * sign), nz = (float) (axes[out * 3 + 2] * sign);
				// The texture is laid over all the sides that face one way as a whole, steps and all, somewhere else on each way.
				long mixed = (seed ^ (out * 2 + (sign + 1) / 2 + 1) * 0x165667B19E3779F9L) * 0xff51afd7ed558ccdL;
				mixed ^= mixed >>> 29;
				int turn = (int) (mixed >>> 61), offsetS = (int) (mixed >>> 32 & 3), offsetT = (int) (mixed >>> 34 & 3);
				for (int layer = 0; layer < size[out]; layer++) {
					int firstS = Math.floorDiv(base[across], TILE), lastS = Math.floorDiv(base[across] + size[across] - 1, TILE);
					int firstT = Math.floorDiv(base[up], TILE), lastT = Math.floorDiv(base[up] + size[up] - 1, TILE);
					for (int tileT = firstT; tileT <= lastT; tileT++) {
						for (int tileS = firstS; tileS <= lastS; tileS++) {
							int open = 0;
							for (int bit = 0; bit < TILE * TILE; bit++) {
								at[out] = layer;
								at[across] = tileS * TILE + bit % TILE - base[across];
								at[up] = tileT * TILE + bit / TILE - base[up];
								if (!stone(at[0], at[1], at[2])) {
									continue;
								}
								at[out] += sign;
								if (!stone(at[0], at[1], at[2])) {
									open |= 1 << bit;
								}
							}
							if (open == 0) {
								continue;
							}
							double depth = origin[out] + (base[out] + layer + (sign > 0 ? 1 : 0)) * CELL;
							while (open != 0) {
								// As wide as it can be from the first that is left, and then as high as it can be that wide.
								int bit = Integer.numberOfTrailingZeros(open), s = bit % TILE, t = bit / TILE, wide = 1, high = 1;
								while (s + wide < TILE && (open >> bit + wide & 1) != 0) {
									wide++;
								}
								int row = (1 << wide) - 1 << s;
								while (t + high < TILE && (open >> (t + high) * TILE & row) == row) {
									high++;
								}
								for (int i = 0; i < high; i++) {
									open &= ~(row << (t + i) * TILE);
								}
								pieces.add(piece(out, across, up, sign, depth, tileS, tileT, s, t, wide, high, tileS + offsetS, offsetT - tileT - 1, turn, nx, ny, nz));
							}
						}
					}
				}
			}
		}
		return pieces;
	}

	/** A rectangle of the sides of cells in a tile, of the block of the texture that is so many across and down, see {@link RockSkin#place}. */
	private RockSkin.Piece piece(int out, int across, int up, int sign, double depth, int tileS, int tileT, int s, int t, int wide, int high, int square,
			int down, int turn, float nx, float ny, float nz) {
		double[] positions = new double[12];
		float[] texture = new float[8];
		for (int corner = 0; corner < 4; corner++) {
			// Anticlockwise as seen from outside, which is the other way round from behind.
			boolean far = corner == 1 || corner == 2, top = corner >= 2;
			if (sign < 0) {
				far = corner >= 2;
				top = corner == 1 || corner == 2;
			}
			// Past its own edges by the lip, as the flat faces of a stone are, and not past those of the texture.
			double inS = (s + (far ? wide : 0)) / (double) TILE + (far ? RockSkin.LIP : -RockSkin.LIP), inT = (t + (top ? high : 0)) / (double) TILE + (top ? RockSkin.LIP : -RockSkin.LIP);
			double a = origin[across] + tileS * TILE * CELL + inS, b = origin[up] + tileT * TILE * CELL + inT;
			for (int axis = 0; axis < 3; axis++) {
				double place = axes[out * 3 + axis] * depth + axes[across * 3 + axis] * a + axes[up * 3 + axis] * b;
				positions[corner * 3 + axis] = Math.rint(((axis == 0 ? body.x() : axis == 1 ? body.y() : body.z()) + place) * RockSkin.GRID) / RockSkin.GRID;
			}
			texture[corner * 2] = (float) dev.microvoxel.MathCompat.clamp(inS, 0, 1);
			texture[corner * 2 + 1] = (float) dev.microvoxel.MathCompat.clamp(1 - inT, 0, 1);
			RockSkin.place(texture, corner * 2, square, down, turn);
		}
		return new RockSkin.Piece(positions, texture, nx, ny, nz);
	}
}
