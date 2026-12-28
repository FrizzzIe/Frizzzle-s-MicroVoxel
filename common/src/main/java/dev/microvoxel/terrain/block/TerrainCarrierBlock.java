package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Four carrier states per material. Geometry is owned by its chunk section, never by BlockState. */
public class TerrainCarrierBlock extends Block implements SimpleWaterloggedBlock {
	/**
	 * Whether the open quarters of the block are lava, as they are at the shores of the nether's lava seas. Only
	 * world generation puts it there, so that it never takes anything from vanilla's lava: none flows into a
	 * carrier, and a bucket of it replaces one as it would any block that holds no lava.
	 */
	public static final BooleanProperty LAVALOGGED = BooleanProperty.create("lavalogged");
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	/**
	 * Sub-block water surface level when {@link #WATERLOGGED} is true: {@code 0} is a full water source (8/9 height),
	 * while {@code 1..7} hold matching flowing river heights (7/9 .. 1/9) so sloping river surfaces meet microvoxel
	 * beds and banks continuously without source-height bulges.
	 */
	public static final IntegerProperty WATER_LEVEL = IntegerProperty.create("water_level", 0, 7);
	/** Whether snow lies on the block. Not vanilla's snowy property, which vanilla sets by what is in the block above. */
	public static final BooleanProperty SNOW = BooleanProperty.create("snow");

	private final Block base, item;
	private final boolean coral, ornament;
	/** What a coral is when it has died, which one does that is out of the water. */
	@Nullable
	private final TerrainCarrierBlock dead;

	public TerrainCarrierBlock(Block base) {
		this(base, true);
	}

	/** @param drops whether to explicitly use the base block's loot table */
	protected TerrainCarrierBlock(Block base, boolean drops) {
		this(base, base, false, false, null, drops);
	}

	/**
	 * @param base what it looks like and behaves as
	 * @param item what it is called, picked as and leaves when it is broken, where that is not the base: the
	 *             wood of a tree is bark all round, which a log is not, and is a log to whoever fells it
	 */
	public TerrainCarrierBlock(Block base, Block item) {
		this(base, item, false, false, null, true);
	}

	/** @param dead what it is when it has died, or nothing if it is dead */
	public static TerrainCarrierBlock coral(Block base, @Nullable TerrainCarrierBlock dead) {
		return new TerrainCarrierBlock(base, base, true, false, dead, true);
	}

	/**
	 * Something that grows out of the ground or hangs from it and is neither ground nor wood, as crystals of
	 * glowstone and the lights of a fungus are, which leaves what its base leaves.
	 */
	public static TerrainCarrierBlock ornament(Block base) {
		return new TerrainCarrierBlock(base, base, false, true, null, true);
	}

	private TerrainCarrierBlock(Block base, Block item, boolean coral, boolean ornament, @Nullable TerrainCarrierBlock dead, boolean drops) {
		super(properties(base, item, drops));
		this.base = base;
		this.item = item;
		this.coral = coral;
		this.ornament = ornament;
		this.dead = dead;
		registerDefaultState(defaultBlockState().setValue(TerrainCarrierBlock.WATERLOGGED, false).setValue(WATER_LEVEL, 0).setValue(TerrainCarrierBlock.SNOW, false).setValue(LAVALOGGED, false));
	}

	private static BlockBehaviour.Properties properties(Block base, Block item, boolean drops) {
		//? if >=1.21 {
		BlockBehaviour.Properties properties = BlockBehaviour.Properties.ofFullCopy(base)
		//?} else {
		/*BlockBehaviour.Properties properties = BlockBehaviour.Properties.copy(base)
		*///?}
				.forceSolidOn().dynamicShape().pushReaction(PushReaction.BLOCK)
				.isValidSpawn((state, level, pos, type) -> TerrainMobRules.canSpawn(state, base.defaultBlockState(), level, pos, type))
				.isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false);
		int light = base.defaultBlockState().getLightEmission();
		properties.lightLevel(state -> state.getValue(LAVALOGGED) ? Math.max(light, 15) : light);
		//? if >=1.21.2 {
		/*		properties.setId(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BLOCK,
				dev.microvoxel.Microvoxel.id("terrain_" + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(base).getPath())));
		return drops ? properties.overrideLootTable(item.getLootTable()) : properties;
		*///?} else {
		return drops ? properties.dropsLike(item) : properties;
		//?}
	}

	public Block base() {
		return base;
	}

	/** Whether it is the wood of a tree rather than ground. */
	public boolean wood() {
		return item != base;
	}

	/** Whether it is a colony of coral, alive or dead. */
	public boolean coral() {
		return coral;
	}

	/** Whether it is the leaves of a tree grown finer than blocks, which are held up by the tree's wood. */
	public boolean leaves() {
		return false;
	}

	/** Whether it is ground, which holds nothing up of itself and is held up by what is under it. */
	public boolean ground() {
		return !coral && !ornament && !wood() && !leaves();
	}

	public BlockState state(boolean waterlogged) {
		return defaultBlockState().setValue(TerrainCarrierBlock.WATERLOGGED, waterlogged);
	}

	/** Waterlogged with the given vanilla liquid level ({@code 0} source, {@code 1..7} sloping flowing surface). */
	public BlockState water(int level) {
		int clamped = Math.max(0, Math.min(7, level));
		return defaultBlockState().setValue(TerrainCarrierBlock.WATERLOGGED, true).setValue(WATER_LEVEL, clamped);
	}

	/** As it is, with lava in its open quarters or not. */
	public BlockState lava(boolean lavalogged) {
		return defaultBlockState().setValue(LAVALOGGED, lavalogged);
	}

	/** The state of this carrier that holds what {@code other}, a state of any carrier, holds. */
	public BlockState holding(BlockState other) {
		int wl = other.hasProperty(WATER_LEVEL) ? other.getValue(WATER_LEVEL) : 0;
		return state(other.getValue(TerrainCarrierBlock.WATERLOGGED)).setValue(WATER_LEVEL, wl).setValue(LAVALOGGED, other.getValue(LAVALOGGED));
	}

	public static long mask(BlockGetter level, BlockPos pos) {
		long mask = TerrainStorage.mask(level, pos);
		// Non-world displays have no position-owned data. Their representative is a full cube.
		return mask == 0 ? QuarterMask.FULL : mask;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TerrainCarrierBlock.WATERLOGGED, WATER_LEVEL, TerrainCarrierBlock.SNOW, LAVALOGGED);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		long mask = mask(level, pos);
		if (state.getValue(TerrainCarrierBlock.SNOW)) return QuarterVoxelShapes.withSnow(mask, OctantGround.snowSupport(level, pos.below()));
		// One that looks finer than its cells is as solid as it looks.
		TerrainFine fine = level == EmptyBlockGetter.INSTANCE ? null : TerrainStorage.fine(level, pos);
		return fine != null && fine.fits(mask) ? QuarterVoxelShapes.of(fine) : QuarterVoxelShapes.of(mask);
	}

	//? if >=1.21.2 {
	/*	@Override
	public VoxelShape getOcclusionShape(BlockState state) {
		return Shapes.empty();
	}
	*///?} else {
	@Override
	public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
		// A state-only cache cannot know this carrier's shape. Claim no coverage,
		// rather than cache the full-cube representative used for item displays.
		if (level == EmptyBlockGetter.INSTANCE) return Shapes.empty();
		return getShape(state, level, pos, CollisionContext.empty());
	}

	//?}
	@Override
	public boolean isCollisionShapeFullBlock(BlockState state, BlockGetter level, BlockPos pos) {
		// Light/AO queries need only this verdict, not the union of every quarter collision box.
		return state.getValue(TerrainCarrierBlock.SNOW) ? super.isCollisionShapeFullBlock(state, level, pos)
				: hasCollision && mask(level, pos) == QuarterMask.FULL;
	}

	@Override
	public boolean useShapeForLightOcclusion(BlockState state) {
		return true;
	}

	static FluidState waterFluid(int level) {
		int clamped = Math.max(0, Math.min(7, level));
		return clamped == 0 ? Fluids.WATER.getSource(false) : Fluids.WATER.getFlowing(8 - clamped, false);
	}

	@Override
	public FluidState getFluidState(BlockState state) {
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
			return waterFluid(state.getValue(WATER_LEVEL));
		}
		return state.getValue(LAVALOGGED) ? Fluids.LAVA.getSource(false) : super.getFluidState(state);
	}

	//? if <1.21 {
	/*@Override
	public boolean canPlaceLiquid(BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
		if (state.getValue(LAVALOGGED)) return false;
		if (fluid == Fluids.WATER && state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) > 0) return true;
		return SimpleWaterloggedBlock.super.canPlaceLiquid(level, pos, state, fluid);
	}
	*///?} else {
	@Override
	public boolean canPlaceLiquid(//? if >=1.21.5 {
/*@Nullable net.minecraft.world.entity.LivingEntity player, BlockGetter level
*///?} else {
@Nullable Player player, BlockGetter level
//?}
, BlockPos pos, BlockState state, Fluid fluid) {
		if (state.getValue(LAVALOGGED)) return false;
		if (fluid == Fluids.WATER && state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) > 0) return true;
		return SimpleWaterloggedBlock.super.canPlaceLiquid(player, level, pos, state, fluid);
	}
	//?}

	@Override
	public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
		if (state.getValue(LAVALOGGED)) return false;
		if (fluid.getType() == Fluids.WATER && state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) > 0) {
			if (!level.isClientSide()) {
				level.setBlock(pos, state.setValue(WATER_LEVEL, 0), Block.UPDATE_ALL);
				level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
			}
			return true;
		}
		return SimpleWaterloggedBlock.super.placeLiquid(level, pos, state, fluid);
	}

	//? if <1.21 {
	/*@Override
	public ItemStack pickupBlock(LevelAccessor level, BlockPos pos, BlockState state) {
		if (!state.getValue(LAVALOGGED)) {
			if (state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) > 0) return ItemStack.EMPTY;
			return SimpleWaterloggedBlock.super.pickupBlock(level, pos, state);
		}
		level.setBlock(pos, state.setValue(LAVALOGGED, false), Block.UPDATE_ALL);
		return new ItemStack(Items.LAVA_BUCKET);
	}
	*///?} else {
	@Override
	public ItemStack pickupBlock(//? if >=1.21.5 {
/*@Nullable net.minecraft.world.entity.LivingEntity player, LevelAccessor level
*///?} else {
@Nullable Player player, LevelAccessor level
//?}
, BlockPos pos, BlockState state) {
		if (!state.getValue(LAVALOGGED)) {
			if (state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) > 0) return ItemStack.EMPTY;
			return SimpleWaterloggedBlock.super.pickupBlock(player, level, pos, state);
		}
		level.setBlock(pos, state.setValue(LAVALOGGED, false), Block.UPDATE_ALL);
		return new ItemStack(Items.LAVA_BUCKET);
	}
	//?}

	@Override
	//? if >=1.21.2 {
	/*	public BlockState updateShape(BlockState state, LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
	*///?} else {
	public BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
	//?}
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED) && state.getValue(WATER_LEVEL) == 0) {
		//? if >=1.21.2 {
		/*			ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		*///?} else {
			level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		//?}
		}
		if (state.getValue(LAVALOGGED)) {
			if (neighbor.getFluidState().is(FluidTags.WATER)) {
				// Quenched, as lava is where water reaches it, but what is left of it is the block it was in.
		//? if >=1.21.2 {
		/*				if (level instanceof Level live) live.levelEvent(1501, pos, 0);
		*///?} else {
				level.levelEvent(1501, pos, 0);
		//?}
				state = state.setValue(LAVALOGGED, false);
			} else {
		//? if >=1.21.2 {
		/*				ticks.scheduleTick(pos, Fluids.LAVA, Fluids.LAVA.getTickDelay(level));
		*///?} else {
				level.scheduleTick(pos, Fluids.LAVA, Fluids.LAVA.getTickDelay(level));
		//?}
			}
		}
		if (state.getValue(TerrainCarrierBlock.SNOW) && (state.getValue(TerrainCarrierBlock.WATERLOGGED)
				|| direction == Direction.DOWN && !OctantGround.holdsSnow(state, level, pos)
				|| direction == Direction.UP && neighbor.isFaceSturdy(level, neighborPos, Direction.DOWN))) {
			state = state.setValue(TerrainCarrierBlock.SNOW, false);
		}
		if (dead != null && dry(state, level, pos)) {
		//? if >=1.21.2 {
		/*			ticks.scheduleTick(pos, this, 60 + random.nextInt(40));
		*///?} else {
			level.scheduleTick(pos, this, 60 + level.getRandom().nextInt(40));
		//?}
		}
		//? if >=1.21.2 {
		/*		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
		*///?} else {
		return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
		//?}
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
		// The water may have been taken from it and nothing next to it have changed.
		if (dead != null && dry(state, level, pos)) {
			level.scheduleTick(pos, this, 60 + level.getRandom().nextInt(40));
		}
	}

	@Override
	public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (dead != null && dry(state, level, pos)) {
			// As it was, but dead.
			TerrainEdits.set(level, pos, dead.state(false), TerrainStorage.mask(level, pos));
		}
	}

	/** Whether a coral has no water in it or next to it, as vanilla's has to have to live. */
	private static boolean dry(BlockState state, BlockGetter level, BlockPos pos) {
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
			return false;
		}
		for (Direction side : Direction.values()) {
			if (level.getFluidState(pos.relative(side)).is(FluidTags.WATER)) {
				return false;
			}
		}
		return true;
	}

	@Override
	public boolean isRandomlyTicking(BlockState state) {
		return state.getValue(TerrainCarrierBlock.SNOW);
	}

	@Override
	public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		// With enough light from blocks, as vanilla's snow melts.
		if (state.getValue(TerrainCarrierBlock.SNOW) && level.getBrightness(LightLayer.BLOCK, pos) > 11) {
			level.setBlockAndUpdate(pos, state.setValue(TerrainCarrierBlock.SNOW, false));
		}
	}

	@Override
	public MutableComponent getName() {
		return item.getName();
	}

	@Override
	//? if <1.21 {
	/*public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
	*///?} else {
	public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state
//? if >=1.21.4 {
/*, boolean includeData
*///?} else {

//?}
) {
	//?}
		return new ItemStack(item);
	}
}
