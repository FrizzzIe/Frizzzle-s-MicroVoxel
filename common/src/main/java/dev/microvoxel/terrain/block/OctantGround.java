package dev.microvoxel.terrain.block;

import dev.microvoxel.MinecraftAccess;
import java.util.function.Supplier;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSupport;
import dev.microvoxel.terrain.storage.TerrainReads;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CaveVinesBlock;
import net.minecraft.world.level.block.CaveVinesPlantBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.HangingRootsBlock;
import net.minecraft.world.level.block.MangrovePropaguleBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SporeBlossomBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** How the things that vanilla puts on top of whole blocks get along with ground made of octants. */
public final class OctantGround {
	// Some vanilla outlines consume getOffset and others do not. Build an unoffset outline once,
	// then apply the exact rendering offset; scoped state prevents recursion or double translation.
	private static final ThreadLocal<BlockState> OUTLINE_STATE = new ThreadLocal<>();

	private OctantGround() {
	}

	/** Whether a block lies or grows on the ground without weight, and so follows the ground's height. */
	private static boolean restsOnGround(BlockState state) {
		Block block = state.getBlock();
		return isPlant(state) || block instanceof SnowLayerBlock;
	}

	public static boolean isPlant(BlockState state) {
		return (state.getBlock() instanceof BushBlock || state.getBlock() instanceof SugarCaneBlock)
				&& !(state.getBlock() instanceof MangrovePropaguleBlock && state.getValue(MangrovePropaguleBlock.HANGING));
	}

	/** Whether a block hangs from the underside of what is over it, as the plants of a lush cave's roof do. */
	public static boolean hangs(BlockState state) {
		Block block = state.getBlock();
		return isVine(state) || block instanceof SporeBlossomBlock || block instanceof HangingRootsBlock;
	}

	private static boolean isVine(BlockState state) {
		return state.getBlock() instanceof CaveVinesBlock || state.getBlock() instanceof CaveVinesPlantBlock;
	}

	/** Where a hanging plant hangs from: the block over it, or over the whole of the vine it is a part of. */
	private static BlockPos ceilingPos(BlockState state, BlockGetter level, BlockPos pos) {
		BlockPos above = pos.above();
		if (isVine(state)) {
			while (above.getY() < MinecraftAccess.maxYExclusive(level) && isVine(TerrainReads.blockState(level, above))) above = above.above();
		}
		return above;
	}

	/** How far up into the block over it a hanging plant hangs from, or -1 if nothing of that block is over it. */
	private static double ceilingDepth(BlockGetter level, BlockPos ceiling, Vec3 offset) {
		long mask = TerrainStorage.mask(level, ceiling);
		return mask == 0 ? -1 : QuarterSupport.depthAt(mask, 0.5 + offset.x, 0.5 + offset.z);
	}

	/**
	 * Whether a block of ground made of cells has some over or under the middle of a side, though not all the side,
	 * which is enough for a vine to hang from or a plant to stand on.
	 */
	public static boolean holdsMiddle(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
		if (!(state.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.ground()) return false;
		long mask = TerrainStorage.mask(level, pos);
		return mask != 0 && QuarterSupport.reachesMiddle(mask, face.getAxis().ordinal());
	}

	/** Logical root of a double plant or cane stack; both halves/segments share its vertical translation. */
	private static BlockPos groundPos(BlockState state, BlockGetter level, BlockPos pos) {
		if (state.getBlock() instanceof DoublePlantBlock && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) return pos.below(2);
		BlockPos below = pos.below();
		if (state.getBlock() instanceof SugarCaneBlock) {
			while (below.getY() > MinecraftAccess.minY(level) && TerrainReads.blockState(level, below).is(state.getBlock())) below = below.below();
		}
		return below;
	}

	private static boolean isCutGround(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock;
	}

	public static boolean hasCutSupport(BlockState state, BlockGetter level, BlockPos pos) {
		if (hangs(state)) return TerrainReads.blockState(level, ceilingPos(state, level, pos)).getBlock() instanceof TerrainCarrierBlock;
		if (!isPlant(state)) return false;
		BlockState ground = TerrainReads.blockState(level, groundPos(state, level, pos));
		return isCutGround(ground) && !floatsOnWater(state, ground);
	}

	private static boolean floatsOnWater(BlockState plant, BlockState ground) {
		return ground.getValue(TerrainCarrierBlock.WATERLOGGED)
				&& (plant.getBlock() instanceof WaterlilyBlock || !plant.getFluidState().is(FluidTags.WATER));
	}

	private static double groundHeight(BlockState ground, BlockGetter level, BlockPos pos, Vec3 offset) {
		return QuarterSupport.heightAt(TerrainStorage.mask(level, pos), 0.5 + offset.x, 0.5 + offset.z);
	}

	/** Resolve soil rules against the original material, while support remains a position query. */
	public static BlockState soil(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base().defaultBlockState() : state;
	}

	/** And against what is to grow on it: nothing grows on a colony of coral but what lives on a reef. */
	public static BlockState soil(BlockState state, BlockState plant) {
		if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.coral() && !(plant.getBlock() instanceof SeaPickleBlock)) {
			return Blocks.AIR.defaultBlockState();
		}
		return soil(state);
	}

	public static VoxelShape outline(BlockState state, BlockGetter level, BlockPos pos, Supplier<VoxelShape> original) {
		if (!hasCutSupport(state, level, pos)) return original.get();
		Vec3 offset = offset(state, level, pos);
		BlockState previous = OUTLINE_STATE.get();
		OUTLINE_STATE.set(state);
		try {
			return original.get().move(offset.x, offset.y, offset.z);
		} finally {
			if (previous == null) OUTLINE_STATE.remove(); else OUTLINE_STATE.set(previous);
		}
	}

	/** Lowers the rendering offset of a plant to the top of the cells it stands on, or raises a hanging one. */
	public static Vec3 settle(BlockState state, BlockGetter level, BlockPos pos, Vec3 offset) {
		if (hangs(state)) {
			if (OUTLINE_STATE.get() == state) return Vec3.ZERO;
			BlockPos ceiling = ceilingPos(state, level, pos);
			if (!(TerrainReads.blockState(level, ceiling).getBlock() instanceof TerrainCarrierBlock)) return offset;
			// Up to the underside of the lowest cells over it, which may be well within the block.
			double depth = ceilingDepth(level, ceiling, offset);
			return depth <= 0 ? offset : offset.add(0, depth, 0);
		}
		if (isPlant(state)) {
			if (OUTLINE_STATE.get() == state) return Vec3.ZERO;
			BlockPos below = groundPos(state, level, pos);
			BlockState ground = TerrainReads.blockState(level, below);
			if (!isCutGround(ground) || floatsOnWater(state, ground)) return offset;
			double height = groundHeight(ground, level, below, offset);
			return height == 0 || height == 1 ? offset : offset.add(0, height - 1, 0);
		}
		return offset;
	}

	/** Adjusts vanilla's verdict on whether a block can stay where it is for ground made of octants. */
	public static boolean canSurvive(BlockState state, BlockGetter level, BlockPos pos, boolean survives) {
		if (hangs(state)) {
			// Vanilla wants a whole underside, or the vine it is a part of. Cells over the middle are as good.
			if (survives) return true;
			BlockPos above = pos.above();
			if (!(TerrainReads.blockState(level, above).getBlock() instanceof TerrainCarrierBlock)) return false;
			if (state.getBlock() instanceof SporeBlossomBlock && level instanceof LevelReader reader && reader.isWaterAt(pos)) return false;
			return ceilingDepth(level, above, Vec3.ZERO) >= 0;
		}
		if (isPlant(state)) {
			BlockPos below = groundPos(state, level, pos);
			BlockState ground = TerrainReads.blockState(level, below);
			if (!isCutGround(ground)) return survives;
			if (floatsOnWater(state, ground)) return survives && state.getBlock() instanceof WaterlilyBlock;
			Vec3 offset = offset(state, level, pos);
			return survives && groundHeight(ground, level, below, offset) > 0;
		}
		if (!restsOnGround(state)) {
			return survives;
		}
		BlockState ground = TerrainReads.blockState(level, pos.below());
		if (state.getBlock() instanceof SnowLayerBlock && ground.getBlock() instanceof TerrainCarrierBlock) {
			return MicrovoxelConfig.terrain().snow() && holdsSnow(ground, level, pos.below());
		}
		return survives;
	}

	/**
	 * Lays snow on ground made of cells, where vanilla is about to put a layer of snow at {@code pos}: on the
	 * cells themselves, as the carrier's snow, rather than as one sheet across the block above them. Where the
	 * ground leaves the block under it open to the sky, the snow falls through to that too.
	 *
	 * @return false if the ground is such that vanilla's own snow fits
	 */
	public static boolean snow(LevelAccessor level, BlockPos pos, int flags) {
		BlockPos.MutableBlockPos cursor = pos.below().mutable();
		BlockState ground = level.getBlockState(cursor);
		if (!(ground.getBlock() instanceof TerrainCarrierBlock)) return false;
		if (!MicrovoxelConfig.terrain().snow() || !holdsSnow(ground, level, cursor)) return false;
		long mask = TerrainStorage.mask(level, cursor);
		if (QuarterMask.boundary(mask, 1, true) == 0xFFFF) return false;
		// Both generation and precipitation call this before placing their single vanilla layer.
		if (!level.getBlockState(pos).isAir()) return false;
		boolean snowAbove = false;
		for (int depth = 0; depth < 4; depth++) {
			if (!isCutGround(ground)) {
				if (snowAbove && ground.hasProperty(SnowyDirtBlock.SNOWY)) {
					level.setBlock(cursor, ground.setValue(SnowyDirtBlock.SNOWY, true), flags);
				}
				break;
			}
			snowAbove = holdsSnow(ground, level, cursor) && !CliffSnow.rejectsLayer(level, cursor.above());
			if (snowAbove && !ground.getValue(TerrainCarrierBlock.SNOW)) {
				level.setBlock(cursor, ground.setValue(TerrainCarrierBlock.SNOW, true), flags);
			}
			if (!exposesBelow(ground, level, cursor)) break;
			ground = level.getBlockState(cursor.move(Direction.DOWN));
		}
		return true;
	}

	public static boolean holdsSnow(BlockState state, BlockGetter level, BlockPos pos) {
		// Keep the thin drifts seeded on shaped sea ice; ordinary bare ice still follows vanilla's snow tag.
		if (!(state.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.ground()
				|| state.getValue(TerrainCarrierBlock.WATERLOGGED)
				|| carrier.base().defaultBlockState().is(BlockTags.SNOW_LAYER_CANNOT_SURVIVE_ON)
						&& !(carrier.base() == Blocks.ICE && state.getValue(TerrainCarrierBlock.SNOW))) return false;
		long mask = TerrainStorage.mask(level, pos);
		return mask != 0;
	}

	/** Quarter cells of a supporting top face, independent of whether the neighbor can occlude. */
	public static int snowSupport(BlockGetter level, BlockPos belowPos) {
		BlockState below = TerrainReads.blockState(level, belowPos);
		return below.getBlock() instanceof TerrainCarrierBlock
				? QuarterMask.boundary(TerrainStorage.mask(level, belowPos), 1, true)
				: below.isFaceSturdy(level, belowPos, Direction.UP) ? 0xFFFF : 0;
	}

	public static boolean exposesBelow(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getBlock() instanceof TerrainCarrierBlock && QuarterMask.occupiedColumns(TerrainStorage.mask(level, pos)) != 0xFFFF;
	}

	/**
	 * Completes the ground of cells underneath when world generation puts something solid where there was open
	 * space, such as a tree trunk or a building, so it does not hang over the lower ground.
	 */
	public static void fillUnder(ChunkAccess chunk, BlockPos pos, BlockState replaced, BlockState placed) {
		if (placed.isAir() || placed.getBlock() instanceof TerrainCarrierBlock || placed.getCollisionShape(chunk, pos).isEmpty()) {
			return;
		}
		if (!replaced.getFluidState().isEmpty() || !replaced.isAir() && !replaced.canBeReplaced()) {
			return;
		}
		BlockPos below = pos.below();
		BlockState ground = chunk.getBlockState(below);
		if (ground.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground()
				&& QuarterMask.boundary(TerrainStorage.mask(chunk, below), 1, true) != 0xFFFF
				// A tilted stone is not ground that gives: what is put over it is over it.
				&& TerrainStorage.bodyCells(chunk, below.getX(), below.getY(), below.getZ()) == 0) {
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, below, carrier.base().defaultBlockState());
		}
	}
	public static Vec3 outlineOffset(BlockState state, Vec3 original) {
		return OUTLINE_STATE.get() == state ? Vec3.ZERO : original;
	}

	private static Vec3 offset(BlockState state, BlockGetter level, BlockPos pos) {
		//? if >=1.21.2 {
		/*return settle(state, level, pos, state.getOffset(pos));
		*///?} else {
		return state.getOffset(level, pos);
		//?}
	}

}
