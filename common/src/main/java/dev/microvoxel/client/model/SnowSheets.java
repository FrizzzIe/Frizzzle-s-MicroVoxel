package dev.microvoxel.client.model;

import java.util.Arrays;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.geometry.SnowSurface;
import dev.microvoxel.terrain.snow.SnowColumns;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Snow terrain drawn as the surface that {@link SnowSurface} fits through its quarter columns: what of the snow
 * about a block is looked at for it, which of its cells' faces the surface is drawn in place of, and the quads of
 * the surface. See {@code docs/realistic-snow.md}.
 *
 * <p>A column is fitted where its topmost cell is in a block of snow terrain that is drawn so: of snow and no second
 * material, with or without a layer of snow on it, or a whole block of the game's own snow, which is what snow
 * terrain is kept as where its cells fill all of a block. Every block that is near such a column looks at the same columns about it, from two
 * blocks below it to two above, which is as far as the game's snapshot of the blocks about a section that is being
 * built goes; so each block draws its part of the surface as the blocks beside it expect.
 */
public final class SnowSheets {
	/** How many blocks below a block are looked at for its window. */
	private static final int BELOW = SnowColumns.BELOW;
	/** Where a vertex's normal is in a baked quad. */
	private static final int NORMAL = 7;

	private SnowSheets() {
	}

	/** Whether a block of snow terrain, with its state and at its place, is drawn as a fitted surface. */
	static boolean fitted(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		return SnowColumns.fitted(level, pos, state);
	}

	/**
	 * Whether blocks of a material are snow, that is drawn as a fitted surface: snow, and the powder snow that lies
	 * in patches in it, which is the same sheet of snow.
	 */
	public static boolean snow(Block material) {
		return SnowColumns.snow(material);
	}

	/**
	 * The sidecar model set to draw a non-carrier full block as part of the fitted snow surface, or null if the
	 * block is drawn as vanilla draws it.
	 */
	@Nullable
	public static SidecarModelSet fullSnowTerrain(SidecarModelSet.Cache cache, BlockAndTintGetter level, BlockPos pos, BlockState state) {
		if (!TerrainModel.isTerrainBuild(level) || !MicrovoxelConfig.view().smoothSnow()) return null;
		Block block = state.getBlock();
		if (SnowColumns.snow(block)) return cache.bare(block);
		if (SnowColumns.fullSnowLayer(state)) return cache.bare(Blocks.SNOW_BLOCK);
		return SnowColumns.snowCovered(level, pos, state) ? cache.snowed(block) : null;
	}

	/**
	 * Whether a thin layer of the game's own snow is left undrawn, as the fitted surface of the snow under it stands
	 * for it: which the game lays on every whole block of snow in the cold, and which would be a flat plate over the
	 * surface where that leans away.
	 */
	public static boolean hidesLayer(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		if (!TerrainModel.isTerrainBuild(level) || !MicrovoxelConfig.view().smoothSnow()) return false;
		if (!SnowColumns.snowLayer(state)) return false;
		BlockPos below = pos.below();
		return fitted(level, below, level.getBlockState(below));
	}

	/**
	 * The heights of the tops of the columns about a block, as {@link SnowSurface} has them, quantized to quarters
	 * so that they can be told apart in a key: or null if none of the block's own faces are drawn otherwise for them.
	 *
	 * @param mask     the block's own cells
	 * @param snowMask those of {@code mask} that belong to the fitted snow surface
	 */
	@Nullable
	static Window window(BlockAndTintGetter level, BlockPos pos, long mask, long snowMask) {
		SnowColumns columns = SnowColumns.aboutScratch(level, pos, mask, snowMask);
		float[] raw = columns.windowScratch();
		byte[] codes = new byte[SnowSurface.WINDOW * SnowSurface.WINDOW];
		boolean any = false;
		for (int z = -SnowSurface.PAD; z < 4 + SnowSurface.PAD; z++) {
			for (int x = -SnowSurface.PAD; x < 4 + SnowSurface.PAD; x++) {
				float top = raw[SnowSurface.window(x, z)];
				codes[SnowSurface.window(x, z)] = code(top);
				any |= x >= 0 && x < 4 && z >= 0 && z < 4 && Float.isFinite(top);
			}
		}
		if (!any) {
			return null;
		}
		Window window = new Window(codes, SnowTrenches.any() ? dips(pos, columns) : null);
		return window.changes(raw) ? window : null;
	}

	/** How many points of the trenches' grid there are to a column, and across the block with a ring about it. */
	private static final int PER = SnowTrenches.FINE / 4, DIPS = SnowTrenches.FINE + 3;
	/** How much a point of a trench is drawn down for each step of it, in blocks. */
	private static final float STEP = 1 / 128F;

	/**
	 * The columns about a block that are looked at for its trenches, from {@code -LOOKED} on each side: all of those
	 * of the blocks beside it.
	 */
	private static final int LOOKED = 4, LOOKS = 4 + 2 * LOOKED;
	/** The corners of columns that whether there are skirts about is looked at for, from {@code -FADED} on each side. */
	private static final int FADED = 3, FADES = 5 + 2 * FADED;

	/**
	 * How far the points of the trenches' grid over the block, and in a ring about it, are drawn down, in steps of
	 * {@link #STEP}, at {@code (x + 1) + DIPS * (z + 1)}: or null if none are.
	 *
	 * <p>Only the top of a column is drawn down, and never a skirt or the side of a cell. So a trench goes out where
	 * the snow is not all one sheet: where the columns about a corner are not all snow within {@link SnowSurface#CREASE}
	 * of each other, or a drop or a wall is there. It goes out over two columns, not to end in a wall of its own: not
	 * at all within a column of such a corner, which leaves every side of a column that may have a skirt as it is, and
	 * half as deep a column further on. Every block that draws a point sees the same columns about it, so they agree.
	 */
	@Nullable
	private static byte[] dips(BlockPos pos, SnowColumns columns) {
		if (!SnowTrenches.near(pos.getX(), pos.getZ())) return null;
		float[] tops = new float[LOOKS * LOOKS];
		for (int z = -LOOKED; z < 4 + LOOKED; z++) {
			for (int x = -LOOKED; x < 4 + LOOKED; x++) {
				tops[x + LOOKED + LOOKS * (z + LOOKED)] = columns.top(x, z);
			}
		}
		// Each corner, from -3 to 7, that the columns about are one sheet at.
		boolean[] smooth = new boolean[FADES * FADES];
		for (int gz = -FADED; gz <= 4 + FADED; gz++) {
			for (int gx = -FADED; gx <= 4 + FADED; gx++) {
				float least = Float.POSITIVE_INFINITY, most = Float.NEGATIVE_INFINITY;
				for (int dz = -1; dz <= 0; dz++) {
					for (int dx = -1; dx <= 0; dx++) {
						float top = tops[gx + dx + LOOKED + LOOKS * (gz + dz + LOOKED)];
						least = Math.min(least, top);
						most = Math.max(most, top);
					}
				}
				smooth[gx + FADED + FADES * (gz + FADED)] = Float.isFinite(least) && Float.isFinite(most) && most - least <= SnowSurface.CREASE;
			}
		}
		// How much of a trench is drawn at each corner from -1 to 5, for how near it is to one that is not smooth.
		float[] kept = new float[7 * 7];
		boolean anyKept = false;
		for (int gz = -1; gz <= 5; gz++) {
			for (int gx = -1; gx <= 5; gx++) {
				int nearest = 3;
				for (int dz = -2; dz <= 2; dz++) {
					for (int dx = -2; dx <= 2; dx++) {
						if (!smooth[gx + dx + FADED + FADES * (gz + dz + FADED)]) nearest = Math.min(nearest, Math.max(Math.abs(dx), Math.abs(dz)));
					}
				}
				float keeps = nearest <= 1 ? 0 : nearest == 2 ? 0.5F : 1;
				kept[gx + 1 + 7 * (gz + 1)] = keeps;
				anyKept |= keeps > 0;
			}
		}
		if (!anyKept) return null;
		byte[] dips = new byte[DIPS * DIPS];
		boolean any = false;
		int baseX = pos.getX() * SnowTrenches.FINE, baseZ = pos.getZ() * SnowTrenches.FINE;
		for (int z = -1; z <= SnowTrenches.FINE + 1; z++) {
			for (int x = -1; x <= SnowTrenches.FINE + 1; x++) {
				// The column that the point is in, or on the near side of, and how far across it the point is.
				int cx = Math.floorDiv(x, PER), cz = Math.floorDiv(z, PER);
				float u = (float) (x - cx * PER) / PER, w = (float) (z - cz * PER) / PER;
				float keeps = kept[cx + 1 + 7 * (cz + 1)] * (1 - u) * (1 - w) + kept[cx + 2 + 7 * (cz + 1)] * u * (1 - w)
						+ kept[cx + 2 + 7 * (cz + 2)] * u * w + kept[cx + 1 + 7 * (cz + 2)] * (1 - u) * w;
				if (keeps <= 0) continue;
				float top = tops[cx + LOOKED + LOOKS * (cz + LOOKED)];
				if (!Float.isFinite(top)) continue;
				float dip = SnowTrenches.dip(baseX + x, baseZ + z, pos.getY() + top) * keeps;
				int step = Math.round(dip / STEP);
				if (step == 0) continue;
				dips[x + 1 + DIPS * (z + 1)] = (byte) Math.clamp(step, -127, 127);
				any = true;
			}
		}
		return any ? dips : null;
	}

	private static byte code(float top) {
		if (Float.isNaN(top)) return 0;
		if (top == Float.NEGATIVE_INFINITY) return 1;
		if (top == Float.POSITIVE_INFINITY) return 2;
		return (byte) (3 + 4 * BELOW + Math.round(top * 4));
	}

	private static float height(byte code) {
		return switch (code) {
			case 0 -> Float.NaN;
			case 1 -> Float.NEGATIVE_INFINITY;
			case 2 -> Float.POSITIVE_INFINITY;
			default -> (code - 3 - 4 * BELOW) * 0.25F;
		};
	}

	/** The columns about a block, as a key: two that are equal are drawn the same. */
	static final class Window {
		private final byte[] codes;
		@Nullable
		private final byte[] dips;
		private final int hash;

		private Window(byte[] codes, @Nullable byte[] dips) {
			this.codes = codes;
			this.dips = dips;
			this.hash = Arrays.hashCode(codes) * 31 + Arrays.hashCode(dips);
		}

		/** How far the snow is drawn down by trenches in it, as {@link SnowSheets#dips}: or null where it is not. */
		@Nullable
		byte[] dips() {
			return dips;
		}

		float[] tops() {
			float[] tops = new float[codes.length];
			for (int i = 0; i < codes.length; i++) tops[i] = height(codes[i]);
			return tops;
		}

		/** Whether any face of the block is drawn otherwise for it: a top of its in it, or a side cut away. */
		private boolean changes(float[] tops) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					float top = tops[SnowSurface.window(x, z)];
					if (!Float.isFinite(top)) continue;
					if (top > 0 && top <= 1) return true;
					for (int side = 0; side < 4; side++) {
						int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
						float near = tops[SnowSurface.window(nx, nz)];
						if (SnowSurface.joins(tops, x, z, nx, nz) && near < top && near < 1 - QuadFace.EPSILON) return true;
					}
				}
			}
			return false;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Window window && window.hash == hash && Arrays.equals(window.codes, codes) && Arrays.equals(window.dips, dips);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	/** The column beside one across each side, in the order of {@link SnowSurface.Skirt#side}. */
	private static final int[] SIDE_X = { 0, 1, 0, -1 }, SIDE_Z = { -1, 0, 1, 0 };
	private static final int[] CORNER_X = { 0, 1, 1, 0 }, CORNER_Z = { 0, 0, 1, 1 };
	/** The face of a column down each side, in the order of {@link SnowSurface.Skirt#side}. */
	private static final Direction[] SIDE_FACES = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST };

	/**
	 * Whether the face of a cell of a block is drawn by the surface in place of it: the top of a column, which the
	 * surface is drawn over, or its side where it rises above a column beside it of the same snow, which the surface
	 * and skirts close.
	 */
	static boolean dropped(float[] tops, int axis, boolean positive, int x, int y, int z) {
		float own = tops[SnowSurface.window(x, z)];
		if (!Float.isFinite(own)) return false;
		if (axis == 1) {
			return positive && Math.abs(own - (y + 1) * 0.25F) < QuadFace.EPSILON;
		}
		int nx = x + (axis == 0 ? positive ? 1 : -1 : 0), nz = z + (axis == 2 ? positive ? 1 : -1 : 0);
		return SnowSurface.joins(tops, x, z, nx, nz) && y * 0.25F >= tops[SnowSurface.window(nx, nz)] - QuadFace.EPSILON;
	}

	/**
	 * The quads of the surface of those of the block's columns whose tops are in it, and of their skirts.
	 *
	 * @param faces the faces of the snow's model, by direction
	 */
	static void append(float[] tops, @Nullable byte[] dips, List<QuadFace>[] faces, List<BakedQuad> out) {
		float[] corners = SnowSurface.corners(tops), normals = SnowSurface.normals(tops);
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				float top = tops[SnowSurface.window(x, z)];
				if (!mine(top)) continue;
				if (dips != null && dug(dips, x, z)) dug(x, z, top, corners, normals, dips, faces, out);
				else top(x, z, top, corners, normals, faces, out);
			}
		}
		for (SnowSurface.Skirt skirt : SnowSurface.skirts(tops)) {
			if (mine(tops[SnowSurface.window(skirt.x(), skirt.z())])) skirt(skirt, faces, out);
		}
	}

	/** Whether a column's top is in the block, and so drawn by it. */
	private static boolean mine(float top) {
		return top > QuadFace.EPSILON && top <= 1 + QuadFace.EPSILON;
	}

	private static void top(int x, int z, float top, float[] corners, float[] normals, List<QuadFace>[] faces, List<BakedQuad> out) {
		float[] from = { x * 0.25F, top - 0.25F, z * 0.25F }, to = { (x + 1) * 0.25F, top, (z + 1) * 0.25F }, shift = { 0, top - 1, 0 };
		int column = 4 * (x + 4 * z);
		for (QuadFace face : faces[Direction.UP.get3DDataValue()]) {
			float plane = face.plane() + shift[1], depth = to[1] - plane;
			if (depth < -QuadFace.EPSILON || depth >= 0.25F - QuadFace.EPSILON) continue;
			BakedQuad quad = face.cut(shift, from, to);
			if (quad == null) continue;
			// The cut is a copy, which is the quad's own until it is handed on.
			int[] vertices = QuadAccess.vertices(quad);
			for (int vertex = 0; vertex < 4; vertex++) {
				int corner = corner(QuadFace.position(vertices, vertex, 0) > from[0] + 0.125F, QuadFace.position(vertices, vertex, 2) > from[2] + 0.125F);
				float y = corners[column + corner] + QuadFace.position(vertices, vertex, 1) - top;
				vertices[vertex * QuadFace.STRIDE + 1] = Float.floatToRawIntBits(y);
				int normal = 3 * (column + corner);
				vertices[vertex * QuadFace.STRIDE + NORMAL] = normal(normals[normal], normals[normal + 1], normals[normal + 2]);
			}
			out.add(quad);
		}
	}

	/** Whether any point of the trenches' grid on a column is drawn down. */
	private static boolean dug(byte[] dips, int x, int z) {
		for (int pz = z * PER; pz <= (z + 1) * PER; pz++) {
			for (int px = x * PER; px <= (x + 1) * PER; px++) {
				if (dips[px + 1 + DIPS * (pz + 1)] != 0) return true;
			}
		}
		return false;
	}

	/**
	 * The top of a column that a trench is in: cut into a quad for each square of the trenches' grid, each corner of
	 * which is where the column's own quad would be there, drawn down as far as the trench is at that point, and lit
	 * as the column is there, leant as the trench leans.
	 */
	private static void dug(int x, int z, float top, float[] corners, float[] normals, byte[] dips, List<QuadFace>[] faces, List<BakedQuad> out) {
		int column = 4 * (x + 4 * z);
		float c0 = corners[column], c1 = corners[column + 1], c2 = corners[column + 2], c3 = corners[column + 3];
		float square = 1F / SnowTrenches.FINE;
		float[] from = new float[3], to = new float[3], shift = { 0, top - 1, 0 };
		from[1] = top - 0.25F;
		to[1] = top;
		for (int sz = 0; sz < PER; sz++) {
			for (int sx = 0; sx < PER; sx++) {
				from[0] = x * 0.25F + sx * square;
				from[2] = z * 0.25F + sz * square;
				to[0] = from[0] + square;
				to[2] = from[2] + square;
				for (QuadFace face : faces[Direction.UP.get3DDataValue()]) {
					float plane = face.plane() + shift[1], depth = to[1] - plane;
					if (depth < -QuadFace.EPSILON || depth >= 0.25F - QuadFace.EPSILON) continue;
					BakedQuad quad = face.cut(shift, from, to);
					if (quad == null) continue;
					int[] vertices = QuadAccess.vertices(quad);
					for (int vertex = 0; vertex < 4; vertex++) {
						float vx = QuadFace.position(vertices, vertex, 0), vz = QuadFace.position(vertices, vertex, 2);
						int px = Math.round(vx * SnowTrenches.FINE), pz = Math.round(vz * SnowTrenches.FINE);
						float u = Math.clamp((vx - x * 0.25F) * 4, 0, 1), w = Math.clamp((vz - z * 0.25F) * 4, 0, 1);
						float base = c0 * (1 - u) * (1 - w) + c1 * u * (1 - w) + c2 * u * w + c3 * (1 - u) * w;
						float y = base + QuadFace.position(vertices, vertex, 1) - top - dip(dips, px, pz);
						vertices[vertex * QuadFace.STRIDE + 1] = Float.floatToRawIntBits(y);
						float nx = 0, ny = 0, nz = 0;
						for (int corner = 0; corner < 4; corner++) {
							float weight = (CORNER_X[corner] == 1 ? u : 1 - u) * (CORNER_Z[corner] == 1 ? w : 1 - w);
							int at = 3 * (column + corner);
							nx += normals[at] * weight;
							ny += normals[at + 1] * weight;
							nz += normals[at + 2] * weight;
						}
						// The column's slope, and that of the trench, which goes down as the surface goes up.
						float slopeX = (dip(dips, px + 1, pz) - dip(dips, px - 1, pz)) * SnowTrenches.FINE / 2;
						float slopeZ = (dip(dips, px, pz + 1) - dip(dips, px, pz - 1)) * SnowTrenches.FINE / 2;
						float leanX = nx / Math.max(ny, 0.05F) + slopeX, leanZ = nz / Math.max(ny, 0.05F) + slopeZ;
						float length = (float) Math.sqrt(leanX * leanX + 1 + leanZ * leanZ);
						vertices[vertex * QuadFace.STRIDE + NORMAL] = normal(leanX / length, 1 / length, leanZ / length);
					}
					out.add(quad);
				}
			}
		}
	}

	/** How far a point of the trenches' grid of the block is drawn down, in blocks, from -1 to one past its far side. */
	private static float dip(byte[] dips, int x, int z) {
		return dips[Math.clamp(x, -1, SnowTrenches.FINE + 1) + 1 + DIPS * (Math.clamp(z, -1, SnowTrenches.FINE + 1) + 1)] * STEP;
	}

	private static void skirt(SnowSurface.Skirt skirt, List<QuadFace>[] faces, List<BakedQuad> out) {
		Direction direction = SIDE_FACES[skirt.side()];
		int axis = direction.getAxis().ordinal(), along = axis == 0 ? 2 : 0;
		boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		int column = axis == 0 ? skirt.x() : skirt.z(), alongColumn = axis == 0 ? skirt.z() : skirt.x();
		float edge = (column + (positive ? 1 : 0)) * 0.25F;
		float low = Math.min(skirt.bottom0(), skirt.bottom1()), high = Math.max(skirt.top0(), skirt.top1());
		// The texture is cut from within the block, however far past it the skirt goes.
		float cutLow = Math.clamp(low, 0, 0.75F), cutHigh = Math.clamp(high, cutLow + 0.25F, 1);
		float[] from = new float[3], to = new float[3], shift = new float[3];
		from[axis] = positive ? edge - 0.25F : edge;
		to[axis] = from[axis] + 0.25F;
		from[along] = alongColumn * 0.25F;
		to[along] = from[along] + 0.25F;
		from[1] = cutLow;
		to[1] = cutHigh;
		shift[axis] = edge - (positive ? 1 : 0);
		// The first end of the skirt is at the side's first corner, and is at this end of it.
		int first = skirt.side();
		boolean firstHigh = (along == 0 ? CORNER_X[first] : CORNER_Z[first]) == 1;
		for (QuadFace face : faces[direction.get3DDataValue()]) {
			float plane = face.plane() + shift[axis], depth = positive ? to[axis] - plane : plane - from[axis];
			if (depth < -QuadFace.EPSILON || depth >= 0.25F - QuadFace.EPSILON) continue;
			BakedQuad quad = face.cut(shift, from, to);
			if (quad == null) continue;
			int[] vertices = QuadAccess.vertices(quad);
			for (int vertex = 0; vertex < 4; vertex++) {
				boolean far = QuadFace.position(vertices, vertex, along) > from[along] + 0.125F;
				boolean up = QuadFace.position(vertices, vertex, 1) > (cutLow + cutHigh) * 0.5F;
				boolean atFirst = far == firstHigh;
				float y = up ? atFirst ? skirt.top0() : skirt.top1() : atFirst ? skirt.bottom0() : skirt.bottom1();
				vertices[vertex * QuadFace.STRIDE + 1] = Float.floatToRawIntBits(y);
			}
			out.add(quad);
		}
	}

	/** The corner of a column at its far side in x or not, and in z. */
	private static int corner(boolean farX, boolean farZ) {
		for (int corner = 0; corner < 4; corner++) {
			if ((CORNER_X[corner] == 1) == farX && (CORNER_Z[corner] == 1) == farZ) return corner;
		}
		throw new AssertionError();
	}

	/** A normal packed as the game packs one into a vertex. */
	private static int normal(float x, float y, float z) {
		return (Math.round(x * 127) & 0xFF) | (Math.round(y * 127) & 0xFF) << 8 | (Math.round(z * 127) & 0xFF) << 16;
	}
}
