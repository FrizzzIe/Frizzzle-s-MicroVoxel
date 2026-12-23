package dev.microvoxel.terrain.snow;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.api.MicrovoxelSnow;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.PowderSnowTerrainBlock;
import dev.microvoxel.terrain.block.SnowTerrainBlock;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Deep snow: the snow of the terrain is powder, which skis sink into, but where it is a block of {@link #WIND_SLAB}
 * it is slab, and where it is of {@link #SNOW_CRUST} a crust over the snow under it. Microvoxel lays neither: those
 * tags are empty here, and a mod that makes the terrain fills them with blocks of its own, laid where its land has
 * them. See {@link MicrovoxelSnow}, {@code docs/realistic-snow.md} and {@code docs/snow-cover.md}. The trench that
 * they leave is only drawn, by each client, see {@link #drawn}: nothing of the world is changed for it.
 *
 * <p>Snow is the game's whole blocks of it and the snow carrier without a second material in it; a thin layer of
 * the game's snow is no depth to speak of, and is looked through. Snow that is {@link SnowTerrainBlock#PACKED} was
 * pressed by a version that changed the blocks of a trench: it is no powder, and holds things up as if the trench
 * in it had not been dug, see {@link #held}.
 */
public final class DeepSnow implements MicrovoxelSnow {
	/** How far above and below a block the top of the ground is looked for. */
	private static final int REACH_UP = 1, REACH_DOWN = 2;
	/** The most that counts of powder, in quarter cells: a block. */
	static final int MOST = 4;
	/**
	 * How far to either side of a column of packed snow the snow is looked for that a trench was dug out of, in
	 * quarter cells: a block, which is wider than a trench was, of two quarter cells, or three on the slant.
	 */
	private static final int ACROSS = 4;
	/** The ways across a column that its sides are looked for in: along x, along z, and on both slants. */
	private static final int[][] WAYS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

	private static final int OTHER = 0, FRESH = 1, PACKED = 2, SLAB = 3, CRUSTED = 4;

	/** Blocks of snow that the wind has pressed hard: no powder, and skis ride on them. Carriers of them belong too. */
	public static final TagKey<Block> WIND_SLAB = TagKey.create(Registries.BLOCK, Microvoxel.id("wind_slab"));
	/** Blocks of frozen crust over snow: their depth counts with the snow under them, as crust. Carriers too. */
	public static final TagKey<Block> SNOW_CRUST = TagKey.create(Registries.BLOCK, Microvoxel.id("snow_crust"));

	/** What draws trenches on a client, as {@link MicrovoxelSnow#trench}; none on a server. */
	@FunctionalInterface
	public interface Drawn {
		boolean trench(Level level, double fromX, double fromZ, double toX, double toZ, double y, double width, double depth);
	}

	/** Set by the client as it starts. */
	public static volatile Drawn drawn;

	@Override
	public boolean trench(Level level, double fromX, double fromZ, double toX, double toZ, double y, double width, double depth) {
		Drawn drawn = DeepSnow.drawn;
		return drawn != null && level.isClientSide() && drawn.trench(level, fromX, fromZ, toX, toZ, y, width, depth);
	}

	@Override
	public double fresh(BlockGetter level, double x, double y, double z) {
		if (!MicrovoxelConfig.terrain().deepSnow() || !Double.isFinite(x + y + z)) return 0;
		int blockX = Mth.floor(x), blockZ = Mth.floor(z);
		int qx = Mth.clamp(Mth.floor((x - blockX) * 4), 0, 3), qz = Mth.clamp(Mth.floor((z - blockZ) * 4), 0, 3);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		boolean packedAbove = false;
		for (int blockY = Mth.floor(y) + REACH_UP, bottom = Mth.floor(y) - REACH_DOWN; blockY >= bottom; blockY--) {
			pos.set(blockX, blockY, blockZ);
			BlockState state = level.getBlockState(pos);
			long cells = cells(level, pos, state);
			int top = top(cells, qx, qz);
			if (top < 0) {
				packedAbove = SnowTerrainBlock.packed(state);
				continue;
			}
			int material = packedAbove ? OTHER : material(level, pos, state);
			if (material != FRESH && material != CRUSTED) return 0;
			int depth = 0;
			while (true) {
				for (int cell = top; cell >= 0; cell--) {
					if ((cells & bit(qx, cell, qz)) == 0) return depth / 4.0;
					if (++depth >= MOST) return MOST / 4.0;
				}
				pos.move(0, -1, 0);
				state = level.getBlockState(pos);
				// A crust is over snow, and snow may be over a crust that a thaw left in it: both are as deep.
				material = material(level, pos, state);
				if (material != FRESH && material != CRUSTED) return depth / 4.0;
				cells = cells(level, pos, state);
				top = 3;
			}
		}
		return 0;
	}

	@Override
	public int kind(BlockGetter level, double x, double y, double z) {
		if (!MicrovoxelConfig.terrain().deepSnow() || !Double.isFinite(x + y + z)) return NONE;
		int blockX = Mth.floor(x), blockZ = Mth.floor(z);
		int qx = Mth.clamp(Mth.floor((x - blockX) * 4), 0, 3), qz = Mth.clamp(Mth.floor((z - blockZ) * 4), 0, 3);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		boolean packedAbove = false;
		for (int blockY = Mth.floor(y) + REACH_UP, bottom = Mth.floor(y) - REACH_DOWN; blockY >= bottom; blockY--) {
			pos.set(blockX, blockY, blockZ);
			BlockState state = level.getBlockState(pos);
			long cells = cells(level, pos, state);
			if (top(cells, qx, qz) < 0) {
				packedAbove = SnowTerrainBlock.packed(state);
				continue;
			}
			int material = packedAbove ? OTHER : material(level, pos, state);
			return material == FRESH ? POWDER : material == SLAB ? WIND : material == CRUSTED ? CRUST : NONE;
		}
		return NONE;
	}

	static long bit(int qx, int y, int qz) {
		return 1L << (qx + 4 * qz + 16 * y);
	}

	/** The highest cell of a column of a block that is solid, or -1 if none is. */
	static int top(long cells, int qx, int qz) {
		for (int y = 3; y >= 0; y--) if ((cells & bit(qx, y, qz)) != 0) return y;
		return -1;
	}

	private static int material(BlockGetter level, BlockPos pos, BlockState state) {
		if (state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)) return FRESH;
		boolean slab = state.is(WIND_SLAB);
		if (slab || state.is(SNOW_CRUST)) {
			if (state.getBlock() instanceof TerrainCarrierBlock && TerrainStorage.hybrid(level, pos) != null) return OTHER;
			return slab ? SLAB : CRUSTED;
		}
		if (state.getBlock() instanceof PowderSnowTerrainBlock) return TerrainStorage.hybrid(level, pos) == null ? FRESH : OTHER;
		if (!(state.getBlock() instanceof SnowTerrainBlock) || TerrainStorage.hybrid(level, pos) != null) return OTHER;
		return state.getValue(SnowTerrainBlock.PACKED) ? PACKED : FRESH;
	}

	/** The cells of a block that are in the way: of terrain, its own, and of anything else all or none. */
	private static long cells(BlockGetter level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof TerrainCarrierBlock) return TerrainCarrierBlock.mask(level, pos);
		if (state.isAir() || state.getBlock() instanceof SnowLayerBlock) return 0;
		// Powder snow holds nobody up whom it does not know, but is all there as far as snow goes.
		if (state.is(Blocks.POWDER_SNOW)) return QuarterMask.FULL;
		return state.getCollisionShape(level, pos).isEmpty() ? 0 : QuarterMask.FULL;
	}

	/**
	 * The cells that a block of packed snow holds things up with: its own, and those of any trench in it, filled
	 * back up to the snow at either side, so that nobody is caught in a trench left by an older version. A column is
	 * filled to the lower of the highest snow within {@link #ACROSS} columns of it on one side and on the other, the
	 * most of that in any of four ways: so a trench, which is narrower than that, is filled, and a slope, which is
	 * higher only one way, is not.
	 */
	public static long held(BlockGetter level, BlockPos pos, long mask) {
		int size = 4 + 2 * ACROSS;
		int[] heights = new int[size * size];
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int bx = -1; bx <= 1; bx++) {
			for (int bz = -1; bz <= 1; bz++) {
				long cells = mask;
				if (bx != 0 || bz != 0) {
					BlockState state = level.getBlockState(at.set(pos.getX() + bx, pos.getY(), pos.getZ() + bz));
					// Only snow is the side of a trench: a stone beside one is not what it was dug out of.
					cells = state.is(Blocks.SNOW_BLOCK) ? QuarterMask.FULL
							: state.getBlock() instanceof SnowTerrainBlock ? TerrainCarrierBlock.mask(level, at) : 0;
				}
				for (int qx = 0; qx < 4; qx++) {
					for (int qz = 0; qz < 4; qz++) {
						heights[(ACROSS + 4 * bx + qx) * size + ACROSS + 4 * bz + qz] = top(cells, qx, qz) + 1;
					}
				}
			}
		}
		long held = mask;
		for (int qx = 0; qx < 4; qx++) {
			for (int qz = 0; qz < 4; qz++) {
				int x = ACROSS + qx, z = ACROSS + qz, own = heights[x * size + z], fill = own;
				if (own >= MOST) continue;
				for (int[] way : WAYS) {
					int one = 0, other = 0;
					for (int k = 1; k <= ACROSS; k++) {
						one = Math.max(one, heights[(x + k * way[0]) * size + z + k * way[1]]);
						other = Math.max(other, heights[(x - k * way[0]) * size + z - k * way[1]]);
					}
					fill = Math.max(fill, Math.min(one, other));
				}
				for (int y = own; y < fill; y++) held |= bit(qx, y, qz);
			}
		}
		return held;
	}
}
