package dev.microvoxel.terrain.block;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The leaves of a round tree grown in quarter cells, see {@code QuarterTrees}. They are drawn as solid as fast
 * leaves are, as a clump of them is hollow to whoever looks into it otherwise, and let light through as leaves do.
 *
 * <p>As vanilla's, they are held up by the wood of their tree, which they are no more than six blocks from going
 * from leaves to leaves; where that is no longer so, they wither away. None is ever placed by a player.
 */
public final class LeafTerrainBlock extends TerrainCarrierBlock {
	/** How far from wood leaves stay, going from one block of leaves to the next. */
	private static final int REACH = 6;
	/** How many blocks of leaves are looked through for wood at most, so that no one tick is long. */
	private static final int LOOKED = 1024;

	public LeafTerrainBlock(Block base) {
		super(base, true);
	}

	@Override
	public boolean leaves() {
		return true;
	}

	@Override
	protected boolean useShapeForLightOcclusion(BlockState state) {
		return false;
	}

	@Override
	//? if >=1.21.2 {
	/*	protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
	*///?} else {
	protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
	//?}
		// Only where the world is, not while it is generated, which would have every leaf look for its tree.
		if (level instanceof ServerLevel && !held(neighbor)) {
	//? if >=1.21.2 {
	/*			ticks.scheduleTick(pos, this, 4 + random.nextInt(16));
	*///?} else {
			level.scheduleTick(pos, this, 4 + level.getRandom().nextInt(16));
	//?}
		}
	//? if >=1.21.2 {
	/*		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
	*///?} else {
		return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
	//?}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		super.tick(state, level, pos, random);
		if (!heldUp(level, pos)) {
			dropResources(state, level, pos);
			level.removeBlock(pos, false);
		}
	}

	/** Whether a block is what leaves next to it are held up by, and they need look no further. */
	private static boolean held(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.wood() : state.is(BlockTags.LOGS);
	}

	/** Whether leaves pass on what holds them up, as their own and vanilla's do. */
	private static boolean passes(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.leaves() : state.getBlock() instanceof LeavesBlock;
	}

	/** Whether there is wood no more than {@link #REACH} from these leaves, going from leaves to leaves. */
	private static boolean heldUp(ServerLevel level, BlockPos start) {
		LongOpenHashSet seen = new LongOpenHashSet();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		seen.add(start.asLong());
		queue.enqueue(start.asLong());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), next = new BlockPos.MutableBlockPos();
		for (int distance = 0; distance < REACH && !queue.isEmpty(); distance++) {
			for (int left = queue.size(); left > 0; left--) {
				pos.set(queue.dequeueLong());
				for (Direction side : Direction.values()) {
					next.setWithOffset(pos, side);
					if (!level.isLoaded(next)) {
						// What is not there now may well be the wood.
						return true;
					}
					if (!seen.add(next.asLong())) {
						continue;
					}
					BlockState state = level.getBlockState(next);
					if (held(state)) {
						return true;
					}
					if (passes(state) && distance + 1 < REACH) {
						if (seen.size() > LOOKED) {
							// So many leaves are a tree's, whose wood is somewhere in them.
							return true;
						}
						queue.enqueue(next.asLong());
					}
				}
			}
		}
		return false;
	}
}
