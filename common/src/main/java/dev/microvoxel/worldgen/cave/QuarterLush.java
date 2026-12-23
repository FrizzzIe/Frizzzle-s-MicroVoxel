package dev.microvoxel.worldgen.cave;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSupport;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.feature.QuarterTrees;
import dev.microvoxel.worldgen.surface.HybridBoundaries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.VegetationPatchFeature;
import net.minecraft.world.level.levelgen.feature.WaterloggedVegetationPatchFeature;
import net.minecraft.world.level.levelgen.feature.configurations.VegetationPatchConfiguration;

/**
 * Has the moss and the clay of a lush cave lie on ground made of cells, where vanilla wants whole blocks and so
 * leaves such a cave all but bare: of its floor and roof hardly a block is whole.
 *
 * <p>A patch is laid as vanilla lays it, but on any ground that has cells to lie on, and of the shape that ground
 * is. It is no square with its corners cut off, but round, and its edge wanders in and out. Nor does it stop at a
 * line: at its edge the moss or the clay creeps over the rock in a few cells and then in none, as the rock's own
 * second material, where those may be had. A pool of a patch is round as well: its bed shelves down from the shore,
 * and the ground about it up to a low bank at the water's edge, which holds it in. What grows there
 * grows as in vanilla, from the middle of a block, and only where there are cells there for it to stand on or hang
 * from; what lies flat, as a carpet does, lies only where the ground is flat.
 */
public final class QuarterLush {
	/** A whole block that is to have a second material, as {@link HybridBoundaries} has it. */
	private static final long WHOLE = QuarterMask.FULL & ~(1L << QuarterMask.index(1, 1, 1));
	/** How far in or out the edge of a patch wanders, as a part of its radius. */
	private static final double WANDER = 0.2;
	/** How wide the edge of a patch is, as a part of its radius: in it the patch's cells and the rock's are mixed. */
	private static final double FRINGE = 0.25;
	/** How much further out a patch's edge is than vanilla's radius, in blocks: so that it has about as many whole blocks of its ground. */
	private static final double WIDER = 1.5;
	/** How many columns of cells a block is to have under or over the cave for a patch to lie on it. */
	private static final int LIES = 4;
	/** How many cells of its side a block is to have against a pool for the rest to be filled to hold it in. */
	private static final int RIM = 8;
	/** How large the blots of the patch's cells at its edge are, in cells. */
	private static final double BLOTS = 6;
	private static final long CELLS = 0x4C55534845444745L, SHORES = 0x504F4F4C53484F52L;
	/** How far about a column of cells a pool is felt, in cells: its bed shelves down and its banks up over as far. */
	private static final int SHORE = 4;
	/** How far the shore of a pool wanders in from where its blocks end, as a part of how much of the pool is about a column. */
	private static final double INLETS = 0.25;
	/**
	 * For each column of cells of a block, how much of the disc of {@link #SHORE} about it lies in each of the nine
	 * blocks about that block, which are numbered {@code 1 + dx + 3 * (1 + dz)}.
	 */
	private static final double[][] REACH = reach();
	/** The sides of a pool that water could run out of, as vanilla has them. */
	private static final Direction[] SIDES = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN };

	private QuarterLush() {
	}

	private static boolean ours(WorldGenLevel level) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		return settings.enabled() && (level instanceof ServerLevel || level instanceof WorldGenRegion);
	}

	/**
	 * A patch of moss or of clay, with or without a pool, and what grows on it.
	 *
	 * @return whether any of it is there, or null for one that is vanilla's to lay
	 */
	@Nullable
	public static Boolean patch(VegetationPatchFeature feature, FeaturePlaceContext<VegetationPatchConfiguration> context) {
		WorldGenLevel level = context.level();
		if (!ours(level)) {
			return null;
		}
		VegetationPatchConfiguration config = context.config();
		RandomSource random = context.random();
		int radiusX = config.xzRadius.sample(random) + 1, radiusZ = config.xzRadius.sample(random) + 1;
		boolean pool = feature instanceof WaterloggedVegetationPatchFeature;
		FeatureWriter writer = new FeatureWriter(level);
		try {
			Set<BlockPos> laid = lay(writer, config, random, context.origin(), radiusX, radiusZ);
			if (pool) {
				laid = pool(writer, laid, random.nextLong());
			}
			for (BlockPos pos : laid) {
				if (config.vegetationChance > 0 && random.nextFloat() < config.vegetationChance) {
					grow(writer, context, pos, pool);
				}
			}
			return !laid.isEmpty();
		} finally {
			writer.close();
		}
	}

	/** Lays the ground of a patch, and its edge. The blocks that it is on the surface of are given back. */
	private static Set<BlockPos> lay(FeatureWriter writer, VegetationPatchConfiguration config, RandomSource random, BlockPos origin, int radiusX, int radiusZ) {
		WorldGenLevel level = writer.level;
		Direction in = config.surface.getDirection(), out = in.getOpposite();
		long seed = random.nextLong();
		int material = HybridMaterials.id(config.groundState.getState(random, origin).getBlock());
		boolean edges = MicrovoxelConfig.terrain().hybrids() && writer.server == null && material >= 0;
		Set<BlockPos> laid = new LinkedHashSet<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		double farX = radiusX + WIDER, farZ = radiusZ + WIDER;
		int spanX = (int) Math.ceil(farX * (1 + WANDER)), spanZ = (int) Math.ceil(farZ * (1 + WANDER));
		for (int dx = -spanX; dx <= spanX; dx++) for (int dz = -spanZ; dz <= spanZ; dz++) {
			double edge = edge(seed, origin.getX() + dx, origin.getZ() + dz, dx / farX, dz / farZ);
			if (edge >= 1) {
				continue;
			}
			pos.setWithOffset(origin, dx, 0, dz);
			if (!writer.within(pos)) {
				continue;
			}
			for (int i = 0; i < config.verticalRange && level.isStateAtPosition(pos, BlockState::isAir); i++) pos.move(in);
			for (int i = 0; i < config.verticalRange && level.isStateAtPosition(pos, state -> !state.isAir()); i++) pos.move(out);
			BlockPos ground = pos.relative(in);
			if (!level.isEmptyBlock(pos) || !writer.within(ground)) {
				continue;
			}
			BlockState state = level.getBlockState(ground);
			if (!supports(writer, ground, state, out)) {
				continue;
			}
			if (edge < 1 - FRINGE) {
				if (ground(writer, config, random, ground, in)) {
					laid.add(ground);
				}
			} else if (edges) {
				fringe(writer, ground, state, material, out, (1 - edge) / FRINGE, seed);
			}
		}
		return laid;
	}

	/**
	 * How far out a column is in a patch: under one is in it, and from {@code 1 - FRINGE} to one is its edge.
	 *
	 * @param u how far out it is along x, as a part of the patch's radius that way
	 * @param v and along z
	 */
	static double edge(long seed, int x, int z, double u, double v) {
		return Math.sqrt(u * u + v * v) + 2 * WANDER * (HybridBoundaries.noise(seed, x / 3.0, 0, z / 3.0) - 0.5);
	}

	/** Whether a block has enough of a side toward the cave for a patch to lie on it. */
	private static boolean supports(FeatureWriter writer, BlockPos pos, BlockState state, Direction face) {
		if (state.isFaceSturdy(writer.level, pos, face)) {
			return true;
		}
		return state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground()
				&& Integer.bitCount(QuarterMask.occupiedColumns(writer.mask(pos))) >= LIES;
	}

	/**
	 * Has the blocks of a column be of the patch's ground, each of the shape that it was, as many deep as vanilla has
	 * them. Where the first does not cover the column the block behind it shows through, and that is one more.
	 *
	 * @return whether the first is of it
	 */
	private static boolean ground(FeatureWriter writer, VegetationPatchConfiguration config, RandomSource random, BlockPos surface, Direction in) {
		WorldGenLevel level = writer.level;
		int depth = config.depth.sample(random) + (config.extraBottomBlockChance > 0 && random.nextFloat() < config.extraBottomBlockChance ? 1 : 0);
		long mask = level.getBlockState(surface).getBlock() instanceof TerrainCarrierBlock ? writer.mask(surface) : 0;
		if (mask != 0 && QuarterMask.occupiedColumns(mask) != 0xFFFF) {
			depth++;
		}
		BlockPos.MutableBlockPos pos = surface.mutable();
		for (int i = 0; i < depth && writer.within(pos); i++) {
			BlockState ground = config.groundState.getState(random, pos);
			BlockState old = level.getBlockState(pos);
			// As vanilla, which goes no deeper where it is already.
			if (ground.is(base(old))) {
				continue;
			}
			if (!old.is(config.replaceable)) {
				return i != 0;
			}
			level.setBlock(pos, OctantBlocks.withShapeOf(old, ground), 2);
			pos.move(in);
		}
		return true;
	}

	/** Has the patch's material creep over the side of a block toward the cave, as its second, as much as the edge has it there. */
	private static void fringe(FeatureWriter writer, BlockPos pos, BlockState state, int material, Direction out, double coverage, long seed) {
		int own = HybridBoundaries.material(state);
		if (own < 0 || own == material || !HybridMaterials.pairs(own, material)) {
			return;
		}
		ChunkAccess chunk = writer.level.getChunk(pos);
		if (chunk instanceof ImposterProtoChunk) {
			return;
		}
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		boolean carrier = state.getBlock() instanceof TerrainCarrierBlock;
		long mask = carrier ? writer.mask(pos) : WHOLE;
		if (mask == 0 || mask == QuarterMask.FULL) {
			return;
		}
		if (carrier && (TerrainStorage.hybrid(chunk, x, y, z) != null || TerrainStorage.bodyCells(chunk, x, y, z) != 0)) {
			return;
		}
		long cells = cover(mask, out == Direction.UP, x, y, z, coverage, seed);
		if (cells == 0) {
			return;
		}
		if (!carrier && !writer.set(pos, state, OctantBlocks.carrierOf(state.getBlock()).state(false), WHOLE)) {
			return;
		}
		TerrainStorage.setHybrid(chunk, x, y, z, new TerrainHybrid(cells, material));
	}

	/**
	 * The cells of a block at the edge of a patch that are to be of it: of those open toward the cave, those where
	 * blots of the noise are under how much of the edge is the patch's there, and as many as a second material can be.
	 *
	 * @param up       whether the cave is over the block, and the patch on its floor
	 * @param coverage how much of the edge is the patch's there, from none to all
	 */
	static long cover(long mask, boolean up, int x, int y, int z, double coverage, long seed) {
		long open = QuarterMask.exposed(mask, 1, up);
		long[] chosen = new long[Long.bitCount(open)];
		int count = 0;
		for (long rest = open; rest != 0; rest &= rest - 1) {
			int bit = Long.numberOfTrailingZeros(rest);
			double t = HybridBoundaries.noise(seed ^ CELLS, (x * 4 + (bit & 3) + 0.5) / BLOTS, (y * 4 + (bit >> 4) + 0.5) / BLOTS,
					(z * 4 + (bit >> 2 & 3) + 0.5) / BLOTS);
			if (t < coverage) {
				// Those most surely of the patch first: the noise in the high bits, and the cell in the low.
				chosen[count++] = (long) (t * 0x1p40) << 6 | bit;
			}
		}
		Arrays.sort(chosen, 0, count);
		long cells = 0;
		for (int i = 0; i < Math.min(count, Long.bitCount(mask) / 2); i++) {
			cells |= 1L << (chosen[i] & 63);
		}
		return cells;
	}

	/**
	 * Has those blocks of a patch that water can be held in be a pool, as vanilla has them. A block is held in on a
	 * side by water, by a whole side or by enough of one to be filled up, or by a block that is to be water as well.
	 *
	 * <p>The pool is not of whole blocks. How much of it there is about each column of cells, as if it were blurred,
	 * gives its shape: where there is less than half, it is land, so that its corners are round; and its bed shelves
	 * down from the shore, as the ground about it shelves up to a low bank at the water's edge. The shore wanders in a
	 * little from where its blocks end, but never out, for water held there would run out of the block it is in.
	 */
	private static Set<BlockPos> pool(FeatureWriter writer, Set<BlockPos> laid, long seed) {
		WorldGenLevel level = writer.level;
		Set<BlockPos> water = new LinkedHashSet<>(laid);
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Iterator<BlockPos> blocks = water.iterator(); blocks.hasNext();) {
				BlockPos pos = blocks.next();
				for (Direction side : SIDES) {
					BlockPos beside = pos.relative(side);
					if (!water.contains(beside) && !holds(writer, beside, side.getOpposite())) {
						blocks.remove();
						changed = true;
						break;
					}
				}
			}
		}
		// The cells that each block of the pool and of its banks is to have, all of them from the ground as it was.
		Map<BlockPos, Long> shaped = new LinkedHashMap<>();
		for (BlockPos pos : water) {
			shaped.put(pos, basin(shore(water, pos, seed)));
		}
		for (BlockPos pos : water) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
			BlockPos beside = pos.offset(dx, 0, dz);
			if (shaped.containsKey(beside) || !writer.within(beside)) {
				continue;
			}
			BlockState state = level.getBlockState(beside);
			long mask = state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground() && !state.getFluidState().is(FluidTags.WATER) ? writer.mask(beside) : 0;
			if (mask != 0) {
				shaped.put(beside, bank(mask, under(writer, beside), shore(water, beside, seed)));
			}
		}
		// Where neither a block of the pool nor the bank beside it closes the side between them, the bank does.
		for (BlockPos pos : water) for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos beside = pos.relative(side);
			if (!water.contains(beside) && shaped.containsKey(beside)) {
				shaped.put(beside, seal(shaped.get(beside), shaped.get(pos), side.getOpposite()));
			}
		}
		for (Map.Entry<BlockPos, Long> entry : shaped.entrySet()) {
			BlockPos pos = entry.getKey();
			long cells = entry.getValue();
			BlockState old = level.getBlockState(pos);
			if (water.contains(pos)) {
				TerrainCarrierBlock carrier = OctantBlocks.carrierOf(base(old));
				writer.set(pos, old, cells == 0 || carrier == null ? Blocks.WATER.defaultBlockState() : carrier.state(true), cells);
			} else if (cells != writer.mask(pos)) {
				writer.set(pos, old, old, cells);
			}
		}
		for (BlockPos pos : water) {
			rim(writer, pos.below(), Direction.UP);
		}
		return water;
	}

	/**
	 * How much of a pool there is about each column of cells of a block, from none to all, the shore wandering in a
	 * little from where the pool's blocks end.
	 */
	private static double[] shore(Set<BlockPos> water, BlockPos pos, long seed) {
		int pools = 0;
		for (int block = 0; block < 9; block++) {
			if (water.contains(pos.offset(block % 3 - 1, 0, block / 3 - 1))) {
				pools |= 1 << block;
			}
		}
		double[] shore = new double[16];
		for (int column = 0; column < 16; column++) {
			double near = near(pools, column);
			double wander = HybridBoundaries.noise(seed ^ SHORES, (pos.getX() * 4 + (column & 3) + 0.5) / SHORE, pos.getY(),
					(pos.getZ() * 4 + (column >> 2) + 0.5) / SHORE);
			// Most at the shore, and nothing far in or out of it.
			shore[column] = near - INLETS * wander * 4 * near * (1 - near);
		}
		return shore;
	}

	/**
	 * How much of the disc about a column of cells of a block is pool.
	 *
	 * @param pools a bit for each of the nine blocks about it that is of the pool, as {@link #REACH} has them
	 */
	static double near(int pools, int column) {
		double near = 0;
		for (int block = 0; block < 9; block++) {
			if ((pools >> block & 1) != 0) {
				near += REACH[column][block];
			}
		}
		return near;
	}

	/** The cells of a block of a pool: land where there is less than half of the pool about a column, and below the water a bed shelving down from it. */
	static long basin(double[] shore) {
		long cells = 0;
		for (int column = 0; column < 16; column++) {
			int x = column & 3, z = column >> 2;
			// The middle of a block of a pool is always water, so that a block alone is a puddle and not filled in.
			boolean middle = (x == 1 || x == 2) && (z == 1 || z == 2);
			cells |= fill(column, shore[column] < 0.5 && !middle ? 4 : Math.min(3, (int) ((1 - shore[column]) * 8)));
		}
		return cells;
	}

	/**
	 * The cells of a block beside a pool, with a bank shelving up to the water's edge where it was lower. Columns are
	 * only filled where there is something under them.
	 *
	 * @param under the columns that the block under it has cells at the top of
	 */
	static long bank(long mask, int under, double[] shore) {
		for (int column = 0; column < 16; column++) {
			int height = shore[column] >= 0.5 ? 4 : Math.min(4, (int) Math.ceil(shore[column] * 8));
			if (height > 0 && (QuarterMask.column(mask, column & 3, column >> 2) != 0 || (under >> column & 1) != 0)) {
				mask |= fill(column, height);
			}
		}
		return mask;
	}

	/**
	 * The cells of a bank with those columns filled up where neither it nor the block of the pool beside it closes
	 * the side between them, so that no water runs out there.
	 *
	 * @param toward the side of the bank that the pool is on
	 */
	static long seal(long mask, long pool, Direction toward) {
		int axis = toward.getAxis().ordinal();
		boolean positive = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		int open = ~(QuarterMask.boundary(mask, axis, positive) | QuarterMask.boundary(pool, axis, !positive)) & 0xFFFF;
		for (; open != 0; open &= open - 1) {
			int bit = Integer.numberOfTrailingZeros(open), side = positive ? 3 : 0;
			// Across x a side's cells go by y and then z, and across z by x and then y.
			mask |= fill(axis == 0 ? side + 4 * (bit >> 2) : (bit & 3) + 4 * side, 4);
		}
		return mask;
	}

	/** The columns that a block has cells at the top of, all of them for one that is whole, and none for one that is not ground. */
	private static int under(FeatureWriter writer, BlockPos pos) {
		BlockPos below = pos.below();
		if (!writer.within(below)) {
			return 0;
		}
		BlockState state = writer.level.getBlockState(below);
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			long mask = writer.mask(below);
			return mask == 0 ? 0xFFFF : QuarterMask.boundary(mask, 1, true);
		}
		return state.isFaceSturdy(writer.level, below, Direction.UP) ? 0xFFFF : 0;
	}

	/** The lowest cells of a column of a block, as many as are given. */
	private static long fill(int column, int height) {
		long cells = 0;
		for (int y = 0; y < height; y++) cells |= 1L << column + 16 * y;
		return cells;
	}

	/** {@link #REACH}, from as many points of each cell as there are steps squared. */
	private static double[][] reach() {
		int steps = 16;
		double[][] reach = new double[16][9];
		for (int column = 0; column < 16; column++) {
			double x = (column & 3) + 0.5, z = (column >> 2) + 0.5;
			int total = 0;
			for (int i = 0; i < 12 * steps; i++) for (int k = 0; k < 12 * steps; k++) {
				double u = -4 + (i + 0.5) / steps, v = -4 + (k + 0.5) / steps;
				if ((u - x) * (u - x) + (v - z) * (v - z) < SHORE * SHORE) {
					reach[column][(int) Math.floor(u / 4) + 1 + 3 * ((int) Math.floor(v / 4) + 1)]++;
					total++;
				}
			}
			for (int block = 0; block < 9; block++) reach[column][block] /= total;
		}
		return reach;
	}

	/** Whether a block holds water in on a side of it, as it is or with that side filled up. */
	private static boolean holds(FeatureWriter writer, BlockPos pos, Direction face) {
		if (!writer.within(pos)) {
			return false;
		}
		BlockState state = writer.level.getBlockState(pos);
		if (state.getFluidState().is(FluidTags.WATER) || state.isFaceSturdy(writer.level, pos, face)) {
			return true;
		}
		return state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground()
				&& Integer.bitCount(QuarterMask.boundary(writer.mask(pos), face.getAxis().ordinal(), face.getAxisDirection() == Direction.AxisDirection.POSITIVE)) >= RIM;
	}

	/** Fills up the side of a block that a pool is against, if it is of cells and not whole. */
	private static void rim(FeatureWriter writer, BlockPos pos, Direction face) {
		BlockState state = writer.level.getBlockState(pos);
		if (!(state.getBlock() instanceof TerrainCarrierBlock) || state.getFluidState().is(FluidTags.WATER) || state.isFaceSturdy(writer.level, pos, face)) {
			return;
		}
		long mask = writer.mask(pos);
		writer.set(pos, state, state, mask | side(face));
	}

	/** All the cells of a block along one of its sides. */
	static long side(Direction face) {
		int axis = face.getAxis().ordinal(), plane = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 3 : 0;
		long cells = 0;
		for (int u = 0; u < 4; u++) for (int v = 0; v < 4; v++) cells |= 1L << QuarterMask.planeIndex(axis, plane, u, v);
		return cells;
	}

	/** What grows on a block of a patch, or in its pool. */
	private static void grow(FeatureWriter writer, FeaturePlaceContext<VegetationPatchConfiguration> context, BlockPos surface, boolean pool) {
		WorldGenLevel level = writer.level;
		VegetationPatchConfiguration config = context.config();
		BlockPos at = pool ? surface : surface.relative(config.surface.getDirection().getOpposite());
		BlockPos ground = pool ? surface.below() : surface;
		// Nothing grows in the land at a pool's rounded edge, nor where its bed is not all water.
		if (pool && !level.getBlockState(at).is(Blocks.WATER)) {
			return;
		}
		BlockState before = level.getBlockState(ground);
		boolean cut = before.getBlock() instanceof TerrainCarrierBlock;
		long mask = cut ? writer.mask(ground) : 0;
		// It grows from the middle of the block, and is to have cells there to stand on or hang from.
		if (cut && mask != 0 && !QuarterSupport.reachesMiddle(mask, 1)) {
			return;
		}
		if (!config.vegetationFeature.value().place(level, context.chunkGenerator(), context.random(), at)) {
			return;
		}
		BlockState grown = level.getBlockState(at);
		if (pool) {
			if (grown.hasProperty(BlockStateProperties.WATERLOGGED) && !grown.getValue(BlockStateProperties.WATERLOGGED)) {
				level.setBlock(at, grown.setValue(BlockStateProperties.WATERLOGGED, true), 2);
			}
		} else if (cut && mask != 0 && grown.getBlock() instanceof CarpetBlock) {
			// A carpet lies flat, and does not follow the cells under it as a plant does. Where the ground under it
			// was not flat and has been made so for it, it is taken up again and the ground left as it was.
			BlockState now = level.getBlockState(ground);
			if (now != before || QuarterMask.boundary(mask, 1, true) != 0xFFFF) {
				level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
				if (now != before) {
					writer.set(ground, now, before, mask);
				}
			}
		}
	}

	private static Block base(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock();
	}
}
