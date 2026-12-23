package dev.microvoxel.worldgen.feature;

import dev.microvoxel.MinecraftAccess;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.worldgen.FeatureWriter;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.BushFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.foliageplacers.PineFoliagePlacer;
import net.minecraft.world.level.levelgen.feature.treedecorators.CocoaDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TrunkVineDecorator;
import net.minecraft.world.level.levelgen.feature.trunkplacers.BendingTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.CherryTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.DarkOakTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.FancyTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.ForkingTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.StraightTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.UpwardsBranchingTrunkPlacer;

/**
 * Grows the trees of the overworld as {@link TreeShape} has them, round and with limbs, in the place of vanilla's
 * posts: where the world is generated, where a sapling grows and where a tree is placed by command. Some of
 * those of a new world have come down, and lie as {@link FallenLog} has them.
 *
 * <p>Their wood is terrain that is finer than blocks, of a material of its own; their leaves are vanilla's, or
 * in quarter cells too where {@link TerrainSettings#fineLeaves} has them so.
 */
public final class QuarterTrees {
	/** How near another tree's trunk one may not be generated, in blocks, squared. */
	private static final int APART = 10;
	/** A cell that is not to be seen. A block that is all wood is without it, so as not to be a whole block. */
	private static final long HEART = 1L << QuarterMask.index(1, 1, 1);
	/** How much of a block is to be wood for whatever is hung on a trunk to take it for one. */
	private static final int TRUNK = 20;
	/** How many cells of a log may be in a block of ground and be ground. */
	private static final int SUNK = 6;
	/** The cells of a block that are on the block under it. */
	private static final long BOTTOM = 0xFFFFL;
	private static final LongAdder TRIED = new LongAdder(), LAID = new LongAdder(), CLEAR = new LongAdder();

	/**
	 * @param size  as for {@link TreeShape#grow}
	 * @param crown how much of a conifer's height has branches
	 */
	private record Plan(TreeShape.Kind kind, TerrainCarrierBlock wood, int size, int blocks, double crown) {
	}

	private QuarterTrees() {
	}

	/** @return whether a tree was grown, or null for a tree that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<TreeConfiguration> context) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		if (!settings.enabled() || !settings.trees()
				|| !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		TreeConfiguration config = context.config();
		BlockPos origin = context.origin();
		RandomSource random = context.random();
		Plan plan = plan(config, random, origin, settings.fineLeaves());
		if (plan == null) {
			return null;
		}
		FeatureWriter writer = new FeatureWriter(level);
		try {
			// A sapling grows to stand, and so does a tree that is asked for, and an azalea, which is there to be seen
			// over the cave that its roots go down to.
			if (writer.server == null && plan.size < 2 && plan.kind != TreeShape.Kind.AZALEA && random.nextDouble() < DevFlags.FALLEN_LOGS && fall(writer, plan, origin, random)) {
				return true;
			}
			return grow(writer, config, plan, origin, random, settings);
		} finally {
			writer.close();
		}
	}

	/** How many trees were to come down since the game started, how many did, and how many of those are clear of the ground somewhere. */
	public static long[] fallen() {
		return new long[] { TRIED.sum(), LAID.sum(), CLEAR.sum() };
	}

	/** @param fineLeaves whether leaves are of quarter cells, without which vanilla's pines are round spruces */
	@Nullable
	private static Plan plan(TreeConfiguration config, RandomSource random, BlockPos origin, boolean fineLeaves) {
		Block log = config.trunkProvider.getState(random, origin).getBlock();
		TerrainCarrierBlock wood = OctantBlocks.woodOf(log);
		TrunkPlacer placer = config.trunkPlacer;
		boolean one = placer instanceof StraightTrunkPlacer, large = placer instanceof FancyTrunkPlacer, four = placer instanceof GiantTrunkPlacer;
		// Of each wood, the trees that vanilla has; anything else that is of it is left as it is. A bush of the jungle
		// is a log of its wood on the ground with leaves about it, and no tree. An azalea is of the wood of an oak.
		TreeShape.Kind kind;
		if (wood == null) {
			kind = null;
		} else if (log == Blocks.OAK_LOG) {
			kind = one || large ? TreeShape.Kind.OAK : placer instanceof BendingTrunkPlacer ? TreeShape.Kind.AZALEA : null;
		} else if (log == Blocks.BIRCH_LOG) {
			kind = one ? TreeShape.Kind.BIRCH : null;
		} else if (log == Blocks.SPRUCE_LOG) {
			// Vanilla's pines, which are of its wood, are the pines of the cold here, close and hanging, where leaves
			// are of quarter cells, which their needles are finer than; otherwise they are round spruces as the rest.
			boolean pine = one && config.foliagePlacer instanceof PineFoliagePlacer;
			kind = pine && fineLeaves ? TreeShape.Kind.PINE : one || four ? TreeShape.Kind.SPRUCE : null;
		} else if (log == Blocks.JUNGLE_LOG) {
			kind = (one || four) && !(config.foliagePlacer instanceof BushFoliagePlacer) ? TreeShape.Kind.JUNGLE : null;
		} else if (log == Blocks.ACACIA_LOG) {
			kind = placer instanceof ForkingTrunkPlacer ? TreeShape.Kind.ACACIA : null;
		} else if (log == Blocks.DARK_OAK_LOG) {
			kind = placer instanceof DarkOakTrunkPlacer ? TreeShape.Kind.DARK_OAK : null;
		} else if (log == Blocks.CHERRY_LOG) {
			kind = placer instanceof CherryTrunkPlacer ? TreeShape.Kind.CHERRY : null;
		} else {
			kind = log == Blocks.MANGROVE_LOG && placer instanceof UpwardsBranchingTrunkPlacer ? TreeShape.Kind.MANGROVE : null;
		}
		if (kind == null) {
			return null;
		}
		// A round trunk is thicker than a post, and a tree of its thickness is taller than vanilla's.
		int vanilla = placer.getTreeHeight(random);
		return switch (kind) {
			case OAK -> new Plan(kind, wood, large ? 1 : 0, large ? Math.clamp(vanilla + 5, 11, 17) : vanilla + 3 + random.nextInt(3), 0);
			case BIRCH -> new Plan(kind, wood, 0, Math.min(17, vanilla + 3 + random.nextInt(3)), 0);
			case JUNGLE -> new Plan(kind, wood, four ? 2 : 0, four ? Math.max(14, vanilla + random.nextInt(4)) : vanilla + 4 + random.nextInt(3), 0);
			case SPRUCE -> new Plan(kind, wood, four ? 2 : 0, vanilla + (four ? random.nextInt(4) : 4 + random.nextInt(3)),
					Math.clamp(config.foliagePlacer.foliageHeight(random, vanilla, config) / (double) vanilla, 0.25, 0.9));
			case ACACIA -> new Plan(kind, wood, 0, vanilla + 2 + random.nextInt(3), 0);
			// It stands on four blocks, as vanilla's does.
			case DARK_OAK -> new Plan(kind, wood, 2, vanilla + 2 + random.nextInt(3), 0);
			case CHERRY -> new Plan(kind, wood, 0, vanilla + 1 + random.nextInt(3), 0);
			// With the roots that vanilla's trunk is over, which are not of its height.
			case MANGROVE -> new Plan(kind, wood, 0, Math.max(6, vanilla + 2 + random.nextInt(2)
					+ config.rootPlacer.map(roots -> roots.getTrunkOrigin(origin, random).getY() - origin.getY()).orElse(2)), 0);
			case AZALEA -> new Plan(kind, wood, 0, vanilla + 1 + random.nextInt(2), 0);
			case PINE -> new Plan(kind, wood, 0, vanilla + 10 + random.nextInt(9), 0);
		};
	}

	private static boolean grow(FeatureWriter writer, TreeConfiguration config, Plan plan, BlockPos origin, RandomSource random, TerrainSettings settings) {
		WorldGenLevel level = writer.level;
		int blocks = plan.blocks, across = plan.size == 2 ? 2 : 1;
		if (origin.getY() <= MinecraftAccess.minY(level) || origin.getY() + blocks + 4 >= MinecraftAccess.maxYExclusive(level)) {
			return false;
		}
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int free = 0;
		rising: for (; free < blocks; free++) {
			for (int z = 0; z < across; z++) {
				for (int x = 0; x < across; x++) {
					if (!writer.within(pos.setWithOffset(origin, x, free, z)) || !open(level.getBlockState(pos))) {
						break rising;
					}
				}
			}
		}
		if (free < blocks) {
			// Under whatever is over it a tree grows to be smaller, if it grows.
			if (free < Math.max(5, blocks * 3 / 5)) {
				return false;
			}
			blocks = free;
		}
		if (writer.server == null) {
			// Forests are of as many trees as vanilla's, which are thin. A sapling grows wherever it is put. A log
			// with none over it or under it is a bush, which trees stand over.
			for (int z = -3; z < across + 3; z++) {
				for (int x = -3; x < across + 3; x++) {
					int farX = Math.max(0, Math.max(-x, x - across + 1)), farZ = Math.max(0, Math.max(-z, z - across + 1));
					for (int y = 0; y < 2 && farX * farX + farZ * farZ <= APART; y++) {
						if (writer.within(pos.setWithOffset(origin, x, y, z)) && level.getBlockState(pos).is(BlockTags.LOGS)
								&& (level.getBlockState(pos.move(Direction.UP)).is(BlockTags.LOGS) || level.getBlockState(pos.move(Direction.DOWN, 2)).is(BlockTags.LOGS))) {
							return false;
						}
					}
				}
			}
		}

		Heightmap.Types surface = writer.server == null ? Heightmap.Types.OCEAN_FLOOR_WG : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
		double slopeX = (writer.ground(surface, origin, 3, 0) - writer.ground(surface, origin, -3, 0)) / 6.0;
		double slopeZ = (writer.ground(surface, origin, 0, 3) - writer.ground(surface, origin, 0, -3)) / 6.0;
		TreeShape shape = TreeShape.grow(plan.kind, random.nextLong(), blocks, plan.size, plan.crown, slopeX, slopeZ);

		LongOpenHashSet wooden = new LongOpenHashSet();
		Set<BlockPos> trunk = new HashSet<>();
		wood(writer, plan, origin, shape, false, wooden, trunk);
		if (wooden.isEmpty()) {
			return false;
		}

		Set<BlockPos> leaves = new HashSet<>();
		if (settings.fineLeaves()) {
			fineLeaves(writer, config, shape, origin, random, wooden, trunk, leaves, settings.hybrids());
		} else {
			// Leaves stay where they are no more than six from wood, going from one to the next.
			LongOpenHashSet leafy = new LongOpenHashSet();
			for (long block : shape.leaves()) {
				pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
				if (writer.within(pos)) {
					BlockState old = level.getBlockState(pos);
					if (open(old) && !(old.getBlock() instanceof LeavesBlock)) {
						leafy.add(block);
					}
				}
			}
			Long2IntOpenHashMap distances = new Long2IntOpenHashMap();
			LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
			for (long block : wooden) {
				distances.put(block, 0);
				queue.enqueue(block);
			}
			while (!queue.isEmpty()) {
				long block = queue.dequeueLong();
				int distance = distances.get(block);
				if (distance > 0) {
					pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
					// Each for itself: an azalea is in flower here and there.
					BlockState old = level.getBlockState(pos), state = config.foliageProvider.getState(random, pos);
					if (state.hasProperty(LeavesBlock.DISTANCE)) {
						state = state.setValue(LeavesBlock.DISTANCE, distance);
					}
					if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
						state = state.setValue(BlockStateProperties.WATERLOGGED, old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource());
					}
					if (writer.set(pos, old, state, 0)) {
						leaves.add(pos.immutable());
					}
				}
				if (distance == 6) {
					continue;
				}
				for (Direction side : Direction.values()) {
					long next = TreeShape.block(TreeShape.blockX(block) + side.getStepX(), TreeShape.blockY(block) + side.getStepY(),
							TreeShape.blockZ(block) + side.getStepZ());
					if (leafy.contains(next) && !distances.containsKey(next)) {
						distances.put(next, distance + 1);
						queue.enqueue(next);
					}
				}
			}
		}

		if (!trunk.isEmpty() && !config.decorators.isEmpty()) {
			// Bees' nests, the vines of a swamp and the podzol under great trees. They are whole blocks, and go by
			// the blocks that are mostly trunk.
			BiConsumer<BlockPos, BlockState> setter = (at, state) -> {
				if (writer.within(at)) {
					level.setBlock(at, OctantBlocks.withShapeOf(level.getBlockState(at), state), 19);
				}
			};
			TreeDecorator.Context decoration = new TreeDecorator.Context(level, setter, random, trunk, leaves, new HashSet<>());
			for (TreeDecorator decorator : config.decorators) {
				// These go up the sides of a trunk, which a round one has none of.
				if (!(decorator instanceof TrunkVineDecorator) && !(decorator instanceof CocoaDecorator)) {
					decorator.place(decoration);
				}
			}
		}
		return true;
	}

	/**
	 * The leaves of a tree in quarter cells, as {@link TreeShape#leafCells} has them, where they are no more than six
	 * blocks from its wood, going from one block of them to the next. A block that has a twig in a clump is a block
	 * of leaves with the twig as its second material, and one of a limb that leaves are about is a block of wood
	 * with the leaves as its second, where blocks may be of two materials; the wood holds the leaves up only where it
	 * is a block's own material.
	 *
	 * @param wooden  the blocks of wood
	 * @param trunk   those of them that whatever is hung on a trunk takes for one, which a block of leaves is not
	 * @param leaves  takes the blocks of leaves
	 * @param hybrids whether blocks may be of two materials
	 */
	private static void fineLeaves(FeatureWriter writer, TreeConfiguration config, TreeShape shape, BlockPos origin, RandomSource random,
			LongOpenHashSet wooden, Set<BlockPos> trunk, Set<BlockPos> leaves, boolean hybrids) {
		WorldGenLevel level = writer.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		// Blocks of two materials are only made where the chunk is being generated.
		hybrids &= writer.server == null;
		// The cells of leaves of each block that is to be of them.
		Long2LongOpenHashMap leafy = new Long2LongOpenHashMap();
		LongOpenHashSet anchors = new LongOpenHashSet(wooden);
		for (Long2LongMap.Entry entry : shape.leafCells().long2LongEntrySet()) {
			long block = entry.getLongKey(), leaf = entry.getLongValue();
			pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
			if (!writer.within(pos)) {
				continue;
			}
			BlockState old = level.getBlockState(pos);
			if (wooden.contains(block)) {
				if (!(old.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.wood()) {
					continue;
				}
				long wood = writer.mask(pos);
				leaf &= ~wood;
				TerrainCarrierBlock kind = OctantBlocks.leavesOf(config.foliageProvider.getState(random, pos).getBlock());
				if (leaf == 0 || kind == null) {
					continue;
				}
				if (Long.bitCount(leaf) > Long.bitCount(wood)) {
					// A twig in a clump: the block is of leaves, which the twig holds up no longer.
					anchors.remove(block);
					trunk.remove(pos.immutable());
					leafy.put(block, leaf);
				} else if (hybrids) {
					// A limb that leaves are about.
					int material = HybridMaterials.id(kind.base());
					long mask = wood | leaf;
					if (mask == QuarterMask.FULL) {
						mask &= ~HEART;
						leaf &= mask;
					}
					if (HybridMaterials.pairs(carrier.base(), material) && TerrainHybrid.fits(mask, leaf) && writer.set(pos, old, old, mask)
							&& writer.hybrid(pos, new TerrainHybrid(leaf, material))) {
						needles(writer, pos, shape, block, mask, wood);
					}
				}
			} else if (open(old) && !(old.getBlock() instanceof LeavesBlock) && !(old.getBlock() instanceof TerrainCarrierBlock)) {
				leafy.put(block, leaf);
			}
		}
		Long2IntOpenHashMap distances = new Long2IntOpenHashMap();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		for (long block : anchors) {
			distances.put(block, 0);
			queue.enqueue(block);
		}
		while (!queue.isEmpty()) {
			long block = queue.dequeueLong();
			int distance = distances.get(block);
			if (distance > 0) {
				pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
				BlockState old = level.getBlockState(pos), foliage = config.foliageProvider.getState(random, pos);
				boolean water = old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource();
				// Each for itself: an azalea is in flower here and there.
				TerrainCarrierBlock kind = OctantBlocks.leavesOf(foliage.getBlock());
				boolean placed = false;
				if (kind != null) {
					boolean twig = old.getBlock() instanceof TerrainCarrierBlock carrier && carrier.wood();
					long wood = twig ? writer.mask(pos) : 0, mask = leafy.get(block) | wood;
					if (mask == QuarterMask.FULL) {
						mask &= ~HEART;
					}
					placed = writer.set(pos, old, kind.state(twig ? old.getValue(TerrainCarrierBlock.WATERLOGGED) : water), mask);
					wood &= mask;
					boolean both = false;
					if (placed && twig && hybrids) {
						int material = HybridMaterials.id(((TerrainCarrierBlock) old.getBlock()).base());
						both = HybridMaterials.pairs(kind.base(), material) && TerrainHybrid.fits(mask, wood) && writer.hybrid(pos, new TerrainHybrid(wood, material));
					}
					if (placed) {
						// What wood there is not of a second material is leaves, and whole.
						needles(writer, pos, shape, block, mask, both ? wood : mask & ~leafy.get(block));
					}
				} else if (!wooden.contains(block)) {
					// Leaves of another kind are whole blocks, as vanilla's.
					if (foliage.hasProperty(LeavesBlock.DISTANCE)) {
						foliage = foliage.setValue(LeavesBlock.DISTANCE, distance);
					}
					if (foliage.hasProperty(BlockStateProperties.WATERLOGGED)) {
						foliage = foliage.setValue(BlockStateProperties.WATERLOGGED, water);
					}
					placed = writer.set(pos, old, foliage, 0);
				}
				if (placed) {
					leaves.add(pos.immutable());
				}
			}
			if (distance == 6) {
				continue;
			}
			for (Direction side : Direction.values()) {
				long next = TreeShape.block(TreeShape.blockX(block) + side.getStepX(), TreeShape.blockY(block) + side.getStepY(),
						TreeShape.blockZ(block) + side.getStepZ());
				if (leafy.containsKey(next) && !distances.containsKey(next)) {
					distances.put(next, distance + 1);
					queue.enqueue(next);
				}
			}
		}
	}

	/**
	 * Has a block that a pine's needles are in look as they are, in eighth cells: the rest of it, which is wood or
	 * other leaves, as its quarter cells are.
	 *
	 * @param mask  the block's cells
	 * @param whole those of them that are not needles
	 */
	private static void needles(FeatureWriter writer, BlockPos pos, TreeShape shape, long block, long mask, long whole) {
		long[] eighths = shape.needles().get(block);
		if (eighths == null) {
			return;
		}
		// The quarter cells of needles, and those that a clump of leaves has but no needle is in, which are whole.
		long needled = TerrainFine.coarse(eighths) & mask & ~whole;
		long[] layers = TerrainFine.whole(mask & ~needled), within = TerrainFine.whole(needled);
		for (int layer = 0; layer < TerrainFine.SIZE; layer++) {
			layers[layer] |= eighths[layer] & within[layer];
		}
		writer.fine(pos, TerrainFine.of(layers));
	}

	/**
	 * A tree that has come down, in the place of one that stands.
	 *
	 * @return whether there is one now. Where there was nowhere for it to lie, the tree stands yet
	 */
	private static boolean fall(FeatureWriter writer, Plan plan, BlockPos origin, RandomSource random) {
		WorldGenLevel level = writer.level;
		if (origin.getY() - 3 <= MinecraftAccess.minY(level) || origin.getY() + 8 >= MinecraftAccess.maxYExclusive(level)) {
			return false;
		}
		TRIED.increment();
		FallenLog log = FallenLog.lay(plan.kind, random.nextLong(), plan.blocks, plan.size, new Lie(writer, origin));
		if (log == null) {
			return false;
		}
		LongOpenHashSet wooden = new LongOpenHashSet();
		wood(writer, plan, origin, log.shape(), true, wooden, new HashSet<>());
		if (wooden.isEmpty()) {
			return false;
		}
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long block : wooden) {
			// What grew on the ground where the log is now is not on the log.
			long over = TreeShape.block(TreeShape.blockX(block), TreeShape.blockY(block) + 1, TreeShape.blockZ(block));
			pos.setWithOffset(origin, TreeShape.blockX(over), TreeShape.blockY(over), TreeShape.blockZ(over));
			if (!wooden.contains(over) && writer.within(pos)) {
				BlockState plant = level.getBlockState(pos);
				if (!plant.isAir() && small(plant)) {
					writer.set(pos, plant, Blocks.AIR.defaultBlockState(), 0);
				}
			}
		}
		LAID.increment();
		if (log.gap() >= 3) {
			CLEAR.increment();
		}
		return true;
	}

	/**
	 * Puts the wood of a tree into the world, where it may go.
	 *
	 * @param lying  whether it is a log, which is on the ground, and not a tree, which is in it
	 * @param wooden takes the blocks that are wood now, as the shape has them
	 * @param trunk  and where those of them are that are mostly wood and over the ground
	 */
	private static void wood(FeatureWriter writer, Plan plan, BlockPos origin, TreeShape shape, boolean lying, LongOpenHashSet wooden, Set<BlockPos> trunk) {
		WorldGenLevel level = writer.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (Long2LongMap.Entry entry : shape.wood().long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue();
			pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
			if (!writer.within(pos)) {
				continue;
			}
			BlockState old = level.getBlockState(pos), state;
			long mask;
			if (old.getBlock() instanceof TerrainCarrierBlock leafy && leafy.leaves()) {
				// Another tree's leaves give way to wood, as vanilla's do.
				mask = cells;
				state = plan.wood.state(old.getValue(TerrainCarrierBlock.WATERLOGGED));
			} else if (old.getBlock() instanceof TerrainCarrierBlock carrier) {
				long before = writer.mask(pos);
				if (carrier.wood()) {
					// Another tree's. The two are of a piece there, and of that one's wood.
					mask = before | cells;
					state = old;
				} else {
					long foot = shape.foot().get(block), log = lying ? cells & ~foot & ~before : 0;
					boolean deep = (log & BOTTOM) != log && (log & BOTTOM << 16) != log && (log & BOTTOM << 32) != log && (log & BOTTOM << 48) != log;
					if (Long.bitCount(log) > SUNK && (deep || (log & ~BOTTOM & ~((before | cells) << 16)) != 0)) {
						// A log is on the ground and not of it. A block has one material, and the ground that is in a
						// block with this much of the log is under it or beside it, and is wood as bark is that has
						// come off.
						mask = before | cells;
						state = plan.wood.state(false);
					} else {
						// The ground that a tree stands in is heaped about its foot; the rest of it stops at the ground.
						// What little of a log is down in the ground is ground too.
						mask = before | foot | log;
						if (mask == before) {
							continue;
						}
						state = mask == QuarterMask.FULL ? carrier.base().defaultBlockState() : old;
					}
				}
			} else if (open(old) || lying && small(old)) {
				mask = cells;
				state = plan.wood.state(old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource());
			} else {
				continue;
			}
			boolean wood = state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.wood();
			if (wood && mask == QuarterMask.FULL) {
				mask &= ~HEART;
			}
			if (writer.set(pos, old, state, mask) && wood) {
				wooden.add(block);
				if (TreeShape.blockY(block) >= 0 && Long.bitCount(mask) >= TRUNK) {
					trunk.add(pos.immutable());
				}
			}
		}
	}

	/** Whether a tree may grow through a block. */
	private static boolean open(BlockState state) {
		return state.isAir() || state.is(BlockTags.REPLACEABLE_BY_TREES);
	}

	/** Whether a block is a flower or the like, which a log comes down on. */
	private static boolean small(BlockState state) {
		return !state.blocksMotion() && state.getFluidState().isEmpty() && !(state.getBlock() instanceof TerrainCarrierBlock);
	}

	/** The ground about a tree as a log would lie on it. */
	private static final class Lie implements FallenLog.Ground {
		/** How far under the tree's foot the ground may be, in blocks. */
		private static final int UNDER = 6;
		private static final int[] NOWHERE = new int[0];
		private final FeatureWriter writer;
		private final BlockPos origin;
		private final Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
		private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		Lie(FeatureWriter writer, BlockPos origin) {
			this.writer = writer;
			this.origin = origin;
		}

		@Override
		public int top(int x, int z) {
			long column = ChunkPos.asLong(x >> 2, z >> 2);
			int[] tops = columns.get(column);
			if (tops == null) {
				columns.put(column, tops = column(x >> 2, z >> 2));
			}
			return tops == NOWHERE ? NONE : tops[(x & 3) + (z & 3) * 4];
		}

		/** The tops of the sixteen columns of cells of a column of blocks. */
		private int[] column(int x, int z) {
			WorldGenLevel level = writer.level;
			pos.setWithOffset(origin, x, 0, z);
			if (!writer.within(pos) || level.getChunk(pos) instanceof ImposterProtoChunk) {
				return NOWHERE;
			}
			int[] tops = new int[16];
			Arrays.fill(tops, NONE);
			int left = 16;
			for (int y = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, pos.getX(), pos.getZ()) - 1; left > 0; y--) {
				if (y < origin.getY() - UNDER || y < MinecraftAccess.minY(level)) {
					return NOWHERE;
				}
				BlockState state = level.getBlockState(pos.setY(y));
				int over = (y + 1 - origin.getY()) * 4;
				if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.leaves()) {
					// Leaves are gone through, as vanilla's are.
					continue;
				}
				if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
					if (carrier.wood() || !state.getFluidState().isEmpty()) {
						return NOWHERE;
					}
					long mask = writer.mask(pos);
					for (int cell = 0; cell < 16; cell++) {
						// The cells of a column are sixteen apart, the lowest first.
						long standing = (mask == 0 ? QuarterMask.FULL : mask) >>> cell & 0x0001000100010001L;
						if (tops[cell] == NONE && standing != 0) {
							tops[cell] = over - Long.numberOfLeadingZeros(standing) / 16;
							left--;
						}
					}
				} else if (state.is(BlockTags.LOGS) || !state.getFluidState().isEmpty()) {
					return NOWHERE;
				} else if (state.blocksMotion() && !(state.getBlock() instanceof LeavesBlock)) {
					for (int cell = 0; cell < 16; cell++) {
						if (tops[cell] == NONE) {
							tops[cell] = over;
						}
					}
					left = 0;
				}
			}
			return tops;
		}
	}

}
