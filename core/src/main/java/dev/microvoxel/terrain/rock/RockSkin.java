package dev.microvoxel.terrain.rock;

import java.util.ArrayList;
import java.util.List;

/**
 * The surface of a tilted stone, cut up to be drawn.
 *
 * <p>A stone is drawn in one of two ways. As small cubes it is quarter cells of a grid that is turned as the
 * stone is, see {@link RockCubes}, and is of a piece with the terrain about it. Otherwise it is drawn smooth, as
 * it is worn, see {@link RockRound}.
 *
 * <p>Either is of pieces of four corners, which is what blocks are drawn of. A texture cannot be repeated across
 * a piece, so each is in one square of a texture that is {@link #SPAN} blocks wide, see {@link #place}.
 *
 * <p>The game draws the world block by block, so every piece is given to a block to be drawn with: the nearest
 * one that has cells of the stone, which is one that will be there for as long as the stone is.
 */
public final class RockSkin {
	/** How far a side of a cube is drawn past its own edges, so that nothing shows between it and the side it meets there. */
	static final double LIP = 1.0 / 256;
	/** Corners are put on a grid this fine, which a block can be told its place on without rounding. */
	static final double GRID = 4096;
	/** How many blocks wide the texture of a stone is, which is laid over a face as a whole and not block by block. */
	public static final int SPAN = 4;
	private static final Piece[] NOTHING = {};

	/**
	 * A piece of the surface.
	 *
	 * @param positions the four corners in the world, anticlockwise as seen from outside the stone
	 * @param texture   where in the texture each corner is, across and down, from nought to one; all of a piece is
	 *                  in one block of it, see {@link #SPAN}
	 * @param normals   the way out of the stone at each corner, of length one
	 */
	public record Piece(double[] positions, float[] texture, float[] normals) {
		/** A flat piece, which is the same way out all over. */
		Piece(double[] positions, float[] texture, float nx, float ny, float nz) {
			this(positions, texture, new float[] { nx, ny, nz, nx, ny, nz, nx, ny, nz, nx, ny, nz });
		}

		/** Of the way out of it in the middle, about. */
		public float nx() {
			return (normals[0] + normals[3] + normals[6] + normals[9]) / 4;
		}

		public float ny() {
			return (normals[1] + normals[4] + normals[7] + normals[10]) / 4;
		}

		public float nz() {
			return (normals[2] + normals[5] + normals[8] + normals[11]) / 4;
		}
	}

	private final Piece[][] byBlock;
	private final int pieces;
	private final boolean cubes;

	RockSkin(RockBody body, boolean cubes) {
		this.cubes = cubes;
		List<List<Piece>> sorted = new ArrayList<>();
		for (int i = 0; i < body.blocks(); i++) {
			sorted.add(null);
		}
		int count = 0;
		List<Piece> all = cubes ? new RockCubes(body).pieces() : RockRound.pieces(body);
		for (Piece piece : all) {
			int owner = owner(body, piece);
			if (owner < 0) {
				continue;
			}
			if (sorted.get(owner) == null) {
				sorted.set(owner, new ArrayList<>());
			}
			sorted.get(owner).add(piece);
			count++;
		}
		byBlock = new Piece[sorted.size()][];
		for (int i = 0; i < byBlock.length; i++) {
			byBlock[i] = sorted.get(i) == null ? NOTHING : sorted.get(i).toArray(Piece[]::new);
		}
		pieces = count;
	}

	/** The pieces that are drawn with a block. Not to be changed. */
	public Piece[] at(RockBody body, int blockX, int blockY, int blockZ) {
		int index = body.index(blockX, blockY, blockZ);
		return index < 0 ? NOTHING : byBlock[index];
	}

	public int pieces() {
		return pieces;
	}

	/** Whether this is the stone as small cubes. */
	public boolean cubes() {
		return cubes;
	}

	/**
	 * Takes a place in a square of a block to its place in the texture of a stone, which is {@link #SPAN} squares
	 * wide and repeats: the square that is so many across it and down it, and all of it turned by the three bits of
	 * {@code turn}, of mirroring it, of turning it half round and of turning it a quarter round and mirroring it.
	 * A turned square is still a square of it, so a piece that is in one square stays in one.
	 */
	static void place(float[] texture, int at, int across, int down, int turn) {
		place(texture, at, across, down, turn, SPAN);
	}

	/** As the other, for squares that are so many to the texture across, which is to be a number of blocks of it. */
	static void place(float[] texture, int at, int across, int down, int turn, int squares) {
		float u = (Math.floorMod(across, squares) + texture[at]) / squares, v = (Math.floorMod(down, squares) + texture[at + 1]) / squares;
		if ((turn & 1) != 0) {
			u = 1 - u;
		}
		if ((turn & 2) != 0) {
			u = 1 - u;
			v = 1 - v;
		}
		if ((turn & 4) != 0) {
			float swap = u;
			u = v;
			v = swap;
		}
		texture[at] = u;
		texture[at + 1] = v;
	}

	/** The block a piece is drawn with: the nearest that has cells of the stone. */
	private static int owner(RockBody body, Piece piece) {
		double[] at = piece.positions();
		double x = (at[0] + at[3] + at[6] + at[9]) / 4, y = (at[1] + at[4] + at[7] + at[10]) / 4, z = (at[2] + at[5] + at[8] + at[11]) / 4;
		// From a little inside the stone, where its cells are.
		int blockX = (int) Math.floor(x - piece.nx() * 0.25), blockY = (int) Math.floor(y - piece.ny() * 0.25), blockZ = (int) Math.floor(z - piece.nz() * 0.25);
		for (int reach = 1; reach <= 4; reach++) {
			int best = -1;
			double least = Double.MAX_VALUE;
			for (int dy = -reach; dy <= reach; dy++) {
				for (int dz = -reach; dz <= reach; dz++) {
					for (int dx = -reach; dx <= reach; dx++) {
						if (body.cells(blockX + dx, blockY + dy, blockZ + dz) == 0) {
							continue;
						}
						double ex = blockX + dx + 0.5 - x, ey = blockY + dy + 0.5 - y, ez = blockZ + dz + 0.5 - z;
						double distance = ex * ex + ey * ey + ez * ez;
						if (distance < least) {
							least = distance;
							best = body.index(blockX + dx, blockY + dy, blockZ + dz);
						}
					}
				}
			}
			if (best >= 0) {
				return best;
			}
		}
		return -1;
	}
}
