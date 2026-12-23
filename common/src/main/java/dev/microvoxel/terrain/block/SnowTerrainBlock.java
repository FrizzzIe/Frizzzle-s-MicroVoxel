package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.snow.DeepSnow;
import dev.microvoxel.terrain.storage.TerrainEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The carrier of snow terrain, which can have been packed: skied on, so that skis go over it and not into it. All
 * the snow of a world is powder until then, which is what makes deep snow there to ski as soon as a world is made:
 * see {@link dev.microvoxel.terrain.snow.DeepSnow}.
 */
public final class SnowTerrainBlock extends TerrainCarrierBlock {
	/**
	 * Whether the block has been packed. It is all of the block or none of it, which is finer than the trench a
	 * pair of skis leave by a little, and costs nothing to keep: a block of snow with its state is all there is.
	 */
	public static final BooleanProperty PACKED = BooleanProperty.create("packed");

	public SnowTerrainBlock() {
		super(Blocks.SNOW_BLOCK);
		registerDefaultState(defaultBlockState().setValue(PACKED, false));
	}

	public static boolean packed(BlockState state) {
		return state.getBlock() instanceof SnowTerrainBlock && state.getValue(PACKED);
	}

	/**
	 * Packed snow holds up what is on it as if the trench in it had not been dug: it is only to be seen, until it is
	 * {@link #heal healed}.
	 */
	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (!state.getValue(PACKED) || state.getValue(TerrainCarrierBlock.SNOW) || !(level instanceof Level)) {
			return super.getCollisionShape(state, level, pos, context);
		}
		long mask = mask(level, pos), held = DeepSnow.held(level, pos, mask);
		return held == mask ? super.getCollisionShape(state, level, pos, context) : QuarterVoxelShapes.of(held);
	}

	/** Packed snow is healed in time, as any other block is ticked at random; and once one is, the rest of its trench. */
	@Override
	protected boolean isRandomlyTicking(BlockState state) {
		return state.getValue(PACKED) || super.isRandomlyTicking(state);
	}

	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (state.getValue(PACKED)) heal(state, level, pos);
		else super.randomTick(state, level, pos, random);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (state.getValue(PACKED)) heal(state, level, pos);
		else super.tick(state, level, pos, random);
	}

	@Override
	//? if >=1.21.2 {
	/*	protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
	*///?} else {
	protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
	//?}
		// A block of the same trench beside it was healed, or something else changed: either way it is to be healed.
	//? if >=1.21.2 {
	/*		if (state.getValue(PACKED) && level instanceof ServerLevel) ticks.scheduleTick(pos, this, 2);
	*///?} else {
		if (state.getValue(PACKED) && level instanceof ServerLevel) level.scheduleTick(pos, this, 2);
	//?}
	//? if >=1.21.2 {
	/*		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
	*///?} else {
		return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
	//?}
	}

	/**
	 * Fills a trench dug into the blocks of the snow by a version that did, up to the snow beside it, as far as it
	 * holds things up already ({@link DeepSnow#held}), and leaves it powder again: so that what is seen of it is what
	 * holds things up, and the trench that is drawn now is the only one there is.
	 */
	private static void heal(BlockState state, ServerLevel level, BlockPos pos) {
		long held = DeepSnow.held(level, pos, mask(level, pos));
		BlockState fresh = state.setValue(PACKED, false);
		boolean layer = held == QuarterMask.FULL && fresh.getValue(TerrainCarrierBlock.SNOW);
		// A whole block of snow is the game's own, which has its snow as a layer over it.
		if (layer) fresh = fresh.setValue(TerrainCarrierBlock.SNOW, false);
		if (!TerrainEdits.set(level, pos, fresh, held)) return;
		BlockPos above = pos.above();
		if (layer && level.getBlockState(above).isAir()) level.setBlockAndUpdate(above, Blocks.SNOW.defaultBlockState());
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(PACKED);
	}
}
