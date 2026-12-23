package dev.microvoxel.worldgen.surface;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Where two kinds of ground meet at the surface, the line between them wanders through the blocks rather than
 * following their sides: a block takes cells of its neighbour's material, up to half a block in from their common
 * side, as a smooth noise has it there.
 *
 * <p>The noise is of the world and of the two materials, and which of them gives way at a point is told by it alone,
 * so the blocks on either side of a side agree whichever of them is looked at first, and in whatever chunk. A block
 * never takes more than half of itself from its neighbours, so it keeps its own material and every block keeps its
 * own: nothing that another block is told by changes.
 */
public final class HybridBoundaries {
	/** How far down from the ground of a column, and of those beside it, sides are looked at. */
	private static final int BELOW = 2;
	private static final int DEEPEST = 96;
	private static final long WHOLE = QuarterMask.FULL & ~(1L << QuarterMask.index(1, 1, 1));
	private static final int[][] STEPS = { { -1, 0, 0 }, { 1, 0, 0 }, { 0, -1, 0 }, { 0, 1, 0 }, { 0, 0, -1 }, { 0, 0, 1 } };

	private HybridBoundaries() {
	}

	public static void apply(WorldGenLevel level, ChunkAccess chunk) {
		if (chunk instanceof ImposterProtoChunk) {
			return;
		}
		int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
		int[] ground = new int[256];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			ground[x + z * 16] = ground(chunk, pos, startX + x, startZ + z);
		}
		long seed = level.getSeed();
		BlockPos.MutableBlockPos beside = new BlockPos.MutableBlockPos();
		TerrainStorage.beginBatch(chunk);
		try {
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int top = ground[x + z * 16], low = top;
				if (x > 0) low = Math.min(low, ground[x - 1 + z * 16]);
				if (x < 15) low = Math.min(low, ground[x + 1 + z * 16]);
				if (z > 0) low = Math.min(low, ground[x + (z - 1) * 16]);
				if (z < 15) low = Math.min(low, ground[x + (z + 1) * 16]);
				low = Math.max(low - BELOW, MinecraftAccess.minY(chunk));
				for (int y = low; y <= top; y++) {
					block(level, chunk, seed, pos.set(startX + x, y, startZ + z), beside);
				}
			}
		} finally {
			TerrainStorage.endBatch(chunk);
		}
	}

	/** The highest block of a column that is ground, or under which nothing need be looked at. */
	private static int ground(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int z) {
		int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
		int bottom = Math.max(MinecraftAccess.minY(chunk), top - DEEPEST);
		for (int y = top; y > bottom; y--) {
			BlockState state = chunk.getBlockState(pos.set(x, y, z));
			if (material(state) >= 0) {
				return y;
			}
			// Under trees, whatever they are drawn as, lies the ground.
			boolean tree = state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.wood() : state.is(BlockTags.LOGS);
			if (!tree && state.canOcclude()) {
				return y;
			}
		}
		return bottom;
	}

	private static void block(WorldGenLevel level, ChunkAccess chunk, long seed, BlockPos.MutableBlockPos pos, BlockPos.MutableBlockPos beside) {
		BlockState state = chunk.getBlockState(pos);
		int own = material(state);
		if (own < 0) {
			return;
		}
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		boolean carrier = state.getBlock() instanceof TerrainCarrierBlock;
		// A block of terrain is never whole, which a whole block is drawn and sent as. One that is to be of two
		// materials is all but a cell inside it that nothing can see.
		long mask = carrier ? TerrainStorage.mask(chunk, x, y, z) : WHOLE;
		if (mask == 0 || mask == QuarterMask.FULL) {
			return;
		}
		if (carrier && (TerrainStorage.hybrid(chunk, x, y, z) != null || TerrainStorage.bodyCells(chunk, x, y, z) != 0)) {
			return;
		}
		if (!carrier && state.hasProperty(BlockStateProperties.SNOWY) && state.getValue(BlockStateProperties.SNOWY)) {
			// Its top is drawn as under snow, which a block of terrain has its own way of.
			return;
		}
		// What each material that a neighbour is of would take of this block.
		long[] taken = new long[6];
		int[] materials = new int[6];
		boolean exposed = false;
		int count = 0;
		for (int side = 0; side < 6; side++) {
			int[] step = STEPS[side];
			beside.set(x + step[0], y + step[1], z + step[2]);
			if (level.isOutsideBuildHeight(beside)) {
				continue;
			}
			BlockState neighbor = level.getBlockState(beside);
			long neighborMask = volume(level, beside, neighbor);
			int axis = side >> 1;
			boolean positive = (side & 1) != 0;
			if (QuarterMask.boundary(neighborMask, axis, !positive) != 0xFFFF) {
				exposed = true;
			}
			int other = material(neighbor);
			if (other < 0 || other == own || !HybridMaterials.pairs(own, other)) {
				continue;
			}
			// Grass and its like lie on the ground, and do not reach down into what is under them.
			if (side == 3 && HybridMaterials.surface(other)) {
				continue;
			}
			// Nor does a material reach out of a neighbour from where it has no side against this block.
			if (QuarterMask.boundary(mask, axis, positive) == 0 || QuarterMask.boundary(neighborMask, axis, !positive) == 0) {
				continue;
			}
			long cells = reach(seed, own, other, x, y, z, axis, positive) & mask;
			if (cells == 0) {
				continue;
			}
			int slot = 0;
			while (slot < count && materials[slot] != other) slot++;
			if (slot == count) {
				materials[count++] = other;
			}
			taken[slot] |= cells;
		}
		if (!exposed || count == 0) {
			return;
		}
		int best = -1;
		for (int slot = 0; slot < count; slot++) {
			if (TerrainHybrid.fits(mask, taken[slot]) && (best < 0 || Long.bitCount(taken[slot]) > Long.bitCount(taken[best]))) {
				best = slot;
			}
		}
		if (best < 0) {
			return;
		}
		if (!carrier) {
			TerrainCarrierBlock block = OctantBlocks.carrierOf(state.getBlock());
			TerrainStorage.set(chunk, x, y, z, WHOLE);
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, block.state(false));
		}
		TerrainStorage.setHybrid(chunk, x, y, z, new TerrainHybrid(taken[best], materials[best]));
	}

	/**
	 * The cells of a block that its neighbour's material takes from it across their common side: for each column of
	 * cells in from that side, none, one or two, as the noise has it at the side. Where it is the other way about,
	 * this block's material takes as many from its neighbour, and none are taken from this.
	 */
	static long reach(long seed, int own, int other, int x, int y, int z, int axis, boolean positive) {
		int u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2;
		int[] block = { x, y, z };
		double[] point = new double[3];
		point[axis] = block[axis] + (positive ? 1 : 0);
		long pair = seed ^ (Math.min(own, other) * 0x9E3779B97F4A7C15L + Math.max(own, other) * 0xC2B2AE3D27D4EB4FL);
		long cells = 0;
		int[] cell = new int[3];
		for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) {
			point[u] = block[u] + a * 0.25 + 0.125;
			point[v] = block[v] + b * 0.25 + 0.125;
			double t = 0.65 * noise(pair, point[0] / 2.3, point[1] / 2.3, point[2] / 2.3)
					+ 0.35 * noise(pair ^ 0x4859425249445321L, point[0] / 0.9, point[1] / 0.9, point[2] / 0.9) - 0.5;
			// Toward the block of the material with the greater number where it is more than the middle.
			if ((t > 0) != (own > other)) {
				continue;
			}
			int depth = Math.min(2, (int) Math.round(Math.abs(t) * 6));
			cell[u] = a;
			cell[v] = b;
			for (int d = 0; d < depth; d++) {
				cell[axis] = positive ? 3 - d : d;
				cells |= 1L << QuarterMask.index(cell[0], cell[1], cell[2]);
			}
		}
		return cells;
	}

	/** The number of the material of a block of ground, or -1 if it is not one that can be part of another. */
	public static int material(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof TerrainCarrierBlock carrier) {
			if (carrier.wood() || carrier.coral()) {
				return -1;
			}
			block = carrier.base();
		}
		int material = HybridMaterials.id(block);
		return material >= 0 && OctantBlocks.carrierOf(block) != null ? material : -1;
	}

	/** The cells of a block that hide what is behind them. */
	private static long volume(WorldGenLevel level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			long mask = TerrainStorage.mask(level.getChunk(pos), pos.getX(), pos.getY(), pos.getZ());
			return mask == 0 ? QuarterMask.FULL : mask;
		}
		return state.canOcclude() ? QuarterMask.FULL : 0;
	}

	public static double noise(long seed, double x, double y, double z) {
		int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
		double tx = smooth(x - ix), ty = smooth(y - iy), tz = smooth(z - iz);
		double result = 0;
		for (int corner = 0; corner < 8; corner++) {
			int dx = corner & 1, dy = corner >> 1 & 1, dz = corner >> 2;
			result += sample(seed, ix + dx, iy + dy, iz + dz) * (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty) * (dz == 0 ? 1 - tz : tz);
		}
		return result;
	}

	private static double sample(long seed, long x, long y, long z) {
		long value = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xD6E8FEB86659FD93L ^ z * 0xC2B2AE3D27D4EB4FL;
		value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
		value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
		return ((value ^ value >>> 31) >>> 11) * 0x1.0p-53;
	}

	private static double smooth(double t) {
		return t * t * (3 - 2 * t);
	}
}
