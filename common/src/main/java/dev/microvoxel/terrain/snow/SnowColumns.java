package dev.microvoxel.terrain.snow;

import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.SnowSurface;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The quarter columns of snow about a block, as the fitted snow surface is drawn through them and as what sort of
 * snow it is is told by: the cells of the blocks beside it, from {@link #BELOW} below to {@link #ABOVE} above, and
 * which of them are snow. What draws a block and what asks of the snow at a point look at the same blocks, and so see
 * the same columns.
 */
public final class SnowColumns {
	/** How many blocks below and above a block are looked at. */
	public static final int BELOW = 2, ABOVE = 2, SPAN = BELOW + 1 + ABOVE;
	/** The most layers of the game's own snow, on a fitted block, that the fitted surface stands for. */
	public static final int THIN = 2;
	/** Bitmask of all four vertical quarter layers in column (0, 0). */
	private static final long COLUMN_LAYERS = 1L | 1L << 16 | 1L << 32 | 1L << 48;
	/** Reused per worker thread to inspect the block directly above without allocating a {@link BlockPos}. */
	private static final ThreadLocal<BlockPos.MutableBlockPos> ABOVE_POS = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
	/** Reused per worker thread for scratch SnowColumns + BlockPos + window buffer in hot meshing paths. */
	private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

	private static final class Scratch {
		final SnowColumns columns = new SnowColumns();
		final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		final float[] window = new float[SnowSurface.WINDOW * SnowSurface.WINDOW];
	}

	/** The cells of each block looked at, and which of those cells belong to the fitted snow surface, at {@link #block}. */
	public final long[] masks = new long[9 * SPAN];
	public final long[] snow = new long[9 * SPAN];

	private SnowColumns() {
	}

	/**
	 * The columns about a block of snow whose cells are all part of the fitted snow surface.
	 *
	 * @param mask the block's own cells
	 */
	public static SnowColumns about(BlockGetter level, BlockPos pos, long mask) {
		return about(level, pos, mask, mask);
	}

	/**
	 * The columns about a block that has fitted snow cells.
	 *
	 * @param mask     the block's own cells
	 * @param snowMask those of {@code mask} that belong to the fitted snow surface
	 */
	public static SnowColumns about(BlockGetter level, BlockPos pos, long mask, long snowMask) {
		SnowColumns columns = new SnowColumns();
		fill(columns, level, pos, mask, snowMask, SCRATCH.get().pos);
		return columns;
	}

	/**
	 * Populates and returns a thread-local {@link SnowColumns} scratch instance for transient per-block meshing
	 * without allocating two {@code long[45]} arrays per snow block. Valid until the next call on the same thread.
	 */
	public static SnowColumns aboutScratch(BlockGetter level, BlockPos pos, long mask, long snowMask) {
		Scratch s = SCRATCH.get();
		fill(s.columns, level, pos, mask, snowMask, s.pos);
		return s.columns;
	}

	private static void fill(SnowColumns columns, BlockGetter level, BlockPos pos, long mask, long snowMask, BlockPos.MutableBlockPos at) {
		java.util.Arrays.fill(columns.masks, 0L);
		java.util.Arrays.fill(columns.snow, 0L);
		for (int bz = -1; bz <= 1; bz++) {
			for (int bx = -1; bx <= 1; bx++) {
				for (int dy = -BELOW; dy <= ABOVE; dy++) {
					int index = block(bx, dy, bz);
					if (bx == 0 && bz == 0 && dy == 0) {
						columns.masks[index] = mask;
						columns.snow[index] = snowMask;
						continue;
					}
					at.set(pos.getX() + bx, pos.getY() + dy, pos.getZ() + bz);
					BlockState state = level.getBlockState(at);
					if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
						// Leaves in quarter cells are foliage like vanilla leaves, not solid ground over snow.
						if (carrier.leaves()) continue;
						long cells = TerrainCarrierBlock.mask(level, at);
						columns.masks[index] = cells;
						columns.snow[index] = snowCells(level, at, state, cells);
					} else if (snow(state.getBlock()) || fullSnowLayer(state)) {
						columns.masks[index] = -1L;
						columns.snow[index] = -1L;
					} else if (TerrainFaceOcclusion.solidRender(state, level, at)) {
						columns.masks[index] = -1L;
						// At dy == ABOVE, layer 3 always returns POSITIVE_INFINITY before checking snow[].
						if (dy < ABOVE && snowCovered(level, at, state)) {
							columns.snow[index] = -1L;
						}
					}
				}
			}
		}
	}

	/**
	 * Whether a block's whole top is drawn as a fitted snow surface (so a thin vanilla snow layer above it should be
	 * hidden): pure snow, a full 8-layer snow block, a snow-covered carrier, a non-hybrid snow carrier, or a full
	 * ground block covered by thin snow.
	 */
	public static boolean fitted(BlockGetter level, BlockPos pos, BlockState state) {
		if (snow(state.getBlock()) || fullSnowLayer(state)) return true;
		if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
			if (carrier.leaves()) return false;
			if (state.getValue(TerrainCarrierBlock.SNOW)) return true;
			return snow(carrier.base()) && TerrainStorage.hybrid(level, pos) == null;
		}
		return snowCovered(level, pos, state);
	}

	/** Whether a state is a thin vanilla snow layer that the fitted surface below it stands in for. */
	public static boolean snowLayer(BlockState state) {
		return state.getBlock() instanceof SnowLayerBlock && state.getValue(SnowLayerBlock.LAYERS) <= THIN;
	}

	/** Whether a state is a full-height (8-layer) vanilla snow block. */
	public static boolean fullSnowLayer(BlockState state) {
		return state.getBlock() instanceof SnowLayerBlock && state.getValue(SnowLayerBlock.LAYERS) == SnowLayerBlock.MAX_HEIGHT;
	}

	/**
	 * Whether a full non-snow ground block at {@code pos} has thin snow lying on its top — either a thin vanilla snow
	 * layer above it, or a snow-covered terrain carrier above it whose open bottom columns expose this block's top.
	 */
	public static boolean snowCovered(BlockGetter level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof TerrainCarrierBlock || snow(state.getBlock())) return false;
		if (!OctantBlocks.isGround(state) || !TerrainFaceOcclusion.solidRender(state, level, pos)) return false;
		BlockPos.MutableBlockPos above = ABOVE_POS.get();
		above.set(pos.getX(), pos.getY() + 1, pos.getZ());
		BlockState over = level.getBlockState(above);
		return snowLayer(over) || over.getBlock() instanceof TerrainCarrierBlock && over.getValue(TerrainCarrierBlock.SNOW);
	}

	/** Which cells of {@code mask} at {@code pos} belong to the fitted snow surface. */
	public static long snowCells(BlockGetter level, BlockPos pos, BlockState state, long mask) {
		if (mask == 0) return 0L;
		if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
			if (carrier.leaves()) return 0L;
			if (state.getValue(TerrainCarrierBlock.SNOW)) return mask;
			boolean primary = snow(carrier.base());
			TerrainHybrid hybrid = TerrainStorage.hybrid(level, pos);
			if (hybrid == null) return primary ? mask : 0L;
			Block secondBlock = HybridMaterials.block(hybrid.material());
			boolean second = secondBlock != null && snow(secondBlock);
			if (!primary && !second) return 0L;
			long secondCells = hybrid.cells() & mask;
			return (primary ? mask & ~secondCells : 0L) | (second ? secondCells : 0L);
		}
		if (snow(state.getBlock()) || fullSnowLayer(state)) return mask;
		return snowCovered(level, pos, state) ? mask : 0L;
	}

	/**
	 * Whether blocks of a material are such snow: snow, the powder snow that lies in patches in it, and the slab and
	 * crust of {@link DeepSnow#WIND_SLAB} and {@link DeepSnow#SNOW_CRUST}, which are known only once tags are.
	 */
	public static boolean snow(Block material) {
		if (material == Blocks.SNOW_BLOCK || material == Blocks.POWDER_SNOW) return true;
		var holder = material.builtInRegistryHolder();
		return holder.is(DeepSnow.WIND_SLAB) || holder.is(DeepSnow.SNOW_CRUST);
	}

	public static int block(int bx, int dy, int bz) {
		return ((bz + 1) * 3 + bx + 1) * SPAN + dy + BELOW;
	}

	/**
	 * The top of a column, from {@code -4} to {@code 7} in the block's columns: where its highest cell that was looked
	 * at ends, in blocks from the bottom of the block. NaN if that cell is not snow, negative infinity if there is none,
	 * positive infinity if the column goes on up past what was looked at.
	 */
	public float top(int x, int z) {
		int bx = Math.floorDiv(x, 4), bz = Math.floorDiv(z, 4), column = (x & 3) + 4 * (z & 3);
		// Ignore a floating ceiling/branch at dy == ABOVE when the whole block at dy == ABOVE - 1 is open air in this
		// column, so this block and the block below it agree on the snow on the ground underneath.
		int start = (masks[block(bx, ABOVE - 1, bz)] & (COLUMN_LAYERS << column)) == 0 ? ABOVE - 1 : ABOVE;
		for (int dy = start; dy >= -BELOW; dy--) {
			int index = block(bx, dy, bz);
			long cells = masks[index];
			if (cells == 0) continue;
			long snowCells = snow[index];
			for (int layer = 3; layer >= 0; layer--) {
				int bit = column + 16 * layer;
				if ((cells >>> bit & 1) == 0) continue;
				if (dy == ABOVE && layer == 3) return Float.POSITIVE_INFINITY;
				return (snowCells >>> bit & 1) != 0 ? dy + (layer + 1) * 0.25F : Float.NaN;
			}
		}
		return Float.NEGATIVE_INFINITY;
	}

	/** The tops of the window of columns that {@link SnowSurface} fits through. */
	public float[] window() {
		float[] tops = new float[SnowSurface.WINDOW * SnowSurface.WINDOW];
		return windowInto(tops);
	}

	/** Writes the window of column tops into a thread-local scratch buffer without allocating. */
	public float[] windowScratch() {
		return windowInto(SCRATCH.get().window);
	}

	public float[] windowInto(float[] tops) {
		for (int z = -SnowSurface.PAD; z < 4 + SnowSurface.PAD; z++) {
			for (int x = -SnowSurface.PAD; x < 4 + SnowSurface.PAD; x++) {
				tops[SnowSurface.window(x, z)] = top(x, z);
			}
		}
		return tops;
	}
}
