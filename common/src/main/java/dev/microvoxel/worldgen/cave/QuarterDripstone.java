package dev.microvoxel.worldgen.cave;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.LongAdder;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.feature.QuarterCorals;
import dev.microvoxel.worldgen.feature.TreeShape;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Column;
import net.minecraft.world.level.levelgen.feature.DripstoneUtils;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.DripstoneClusterConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.LargeDripstoneConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.PointedDripstoneConfiguration;

/**
 * Has the dripstone of a cave be of the shapes of {@link DripstoneShape}, where vanilla would have put its pointed
 * blocks and its cones of whole ones. It is to be looked at, and is rock all through: nothing drips from it, and it
 * neither falls nor fills a cauldron.
 *
 * <p>Each of vanilla's three is taken up. Where it would have a great cone there is a great stone, or a pair of them
 * with one over the other, or a pillar where the two would have met, and lesser ones stand about it and are grown
 * into its sides. Where it would have a cluster, the rock is dripstone and has pools in it as vanilla's has, and
 * stones of all sizes hang and stand there, few of them great and most of them straws. Where it would have a single
 * point there is a small stone or a few.
 *
 * <p>A cave is more than its stones one by one. Water comes through rock along its cracks, which go one way for
 * some distance, so most stones are in rows along those, and a thick one is longest that way, and the curtains hang
 * along them. Under a stone that hangs is the one that its water has made, as often as not. Rock is wet in some
 * places and dry in others, and where it is dry there is little: a cave that is hung with stone from end to end
 * has nothing in it to be looked at. And what most of the stones are like is the same for some way, as it is where
 * the water has come through at one rate.
 */
public final class QuarterDripstone {
	/** How far over and under a place the roof and the floor are looked for, in cells, where the feature does not say. */
	private static final int FAR = 48;
	/** As far, for a single point: its stone is small, and has the other of its pair only where that is near. */
	private static final int NEAR = 24;
	/** The lowest cave that has a great stone in it, in cells, which is vanilla's. */
	private static final int LOW = 16;
	/** How thick the greatest of the great stones is where it is grown out of the rock, as half of that, in cells. */
	private static final double GREATEST = 24;
	/** How far from where it is to be the furthest of a great stone's lesser ones may stand, in cells, with all of it in the chunks that may be written to. */
	private static final int REACH = 54;
	/** How far apart the cracks of the rock are, in cells, at the least, and how many more there are of how far. */
	private static final int APART = 9, WIDER = 8;
	/** How likely a stone is to be on a crack, of a hundred. */
	private static final int CRACKED = 75;
	/** How likely a stone is to be like most are about it, of a hundred. */
	private static final int KIN = 60;
	/** How likely a stone that hangs is to have one under it, of a hundred, where both may be. */
	private static final int PAIRED = 65;
	/** How many drips there are to a block of a cluster, where it is as dense as can be and the rock as wet. */
	private static final double DRIPS = 0.6;
	/** How likely a cluster is to have curtains, of a hundred. */
	private static final int CURTAINS = 30;
	/** How likely a single point is to be there where the rock is dry, and how much more where it is wet. */
	private static final double SPARSE = 0.25, WETTER = 0.65;
	/** How many cells of a stone there are to be in a block of rock for that to be dripstone. */
	private static final int DEPOSIT = 4;
	/** No roof or no floor. */
	private static final int NONE = Integer.MIN_VALUE;
	private static final DripstoneShape.Hang[] HANGS = DripstoneShape.Hang.values();
	private static final DripstoneShape.Stand[] STANDS = DripstoneShape.Stand.values();
	/** For each of vanilla's three: how many were to be there since the game started, and how many are. */
	private static final LongAdder[] TRIED = { new LongAdder(), new LongAdder(), new LongAdder() }, GROWN = { new LongAdder(), new LongAdder(), new LongAdder() };
	private static final LongAdder BLOCKS = new LongAdder();

	private QuarterDripstone() {
	}

	/** Whether dripstone is to be of these shapes in a world. */
	private static boolean ours(WorldGenLevel level) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		return settings.enabled() && settings.dripstone()
				&& (level instanceof ServerLevel || level instanceof WorldGenRegion);
	}

	/**
	 * A great stone and those about it, where vanilla has a great cone or two.
	 *
	 * @return whether any of it is there, or null for one that is vanilla's to make
	 */
	@Nullable
	public static Boolean large(FeaturePlaceContext<LargeDripstoneConfiguration> context) {
		WorldGenLevel level = context.level();
		if (!ours(level)) {
			return null;
		}
		TRIED[0].increment();
		LargeDripstoneConfiguration config = context.config();
		RandomSource random = context.random();
		BlockPos origin = context.origin();
		FeatureWriter writer = new FeatureWriter(level);
		try {
			if (!writer.within(origin) || !DripstoneUtils.isEmptyOrWater(level.getBlockState(origin))) {
				return false;
			}
			Seep seep = Seep.at(level.getSeed(), origin.getX(), origin.getZ());
			if (random.nextDouble() > 0.3 + 0.7 * seep.wet) {
				return false;
			}
			Cave cave = new Cave(writer, origin);
			int far = config.floorToCeilingSearchRange * 4, x = 1 + random.nextInt(2), y = 2, z = 1 + random.nextInt(2);
			int roof = cave.roof(x, y, z, far), floor = cave.floor(x, y, z, far);
			if (roof == NONE || floor == NONE || roof - floor + 1 < LOW || !cave.grows(x, roof + 1, z, roof) || !cave.grows(x, floor - 1, z, floor)) {
				return false;
			}
			// Few of them are as great as the cave has room for.
			double most = Math.clamp((roof - floor + 1) * config.maxColumnRadiusToCaveHeightRatio * 0.6, 3, GREATEST);
			double radius = 2.5 + (most - 2.5) * square(random.nextDouble());
			while (!cave.held(x, roof, z, radius, 1) || !cave.held(x, floor, z, radius, -1)) {
				// It is at the side of the cave, or at a step in the roof: a thinner one may have rock all round it.
				radius *= 0.7;
				if (radius < 2) {
					return false;
				}
			}
			DripstoneShape shape = new DripstoneShape(cave);
			if (!drip(cave, shape, random, seep, x, y, z, radius, far, 100, true, true)) {
				return false;
			}
			for (int more = 2 + random.nextInt(3 + (int) (radius / 2)); more > 0; more--) {
				// Along the crack that the great one is on, most of them, and near enough to be grown into it.
				double way = random.nextInt(3) == 0 ? random.nextDouble() * Math.PI * 2 : seep.along + (random.nextBoolean() ? Math.PI : 0) + (random.nextDouble() - 0.5) * 0.9;
				double small = Math.max(0.5, radius * (0.1 + 0.4 * square(random.nextDouble())));
				double away = Math.min(radius * (0.9 + random.nextDouble() * 1.3) + small, REACH - small * 1.7);
				drip(cave, shape, random, seep, x + (int) Math.round(Math.cos(way) * away), y, z + (int) Math.round(Math.sin(way) * away), small, far, PAIRED, true, true);
			}
			return put(writer, shape, origin, 0);
		} finally {
			writer.close();
		}
	}

	/**
	 * The stones of a place where much water comes through, with the rock about them dripstone and pools in the floor.
	 *
	 * @return whether it is there, or null for a cluster that is vanilla's to make
	 */
	@Nullable
	public static Boolean cluster(FeaturePlaceContext<DripstoneClusterConfiguration> context) {
		WorldGenLevel level = context.level();
		if (!ours(level)) {
			return null;
		}
		TRIED[1].increment();
		DripstoneClusterConfiguration config = context.config();
		RandomSource random = context.random();
		BlockPos origin = context.origin();
		FeatureWriter writer = new FeatureWriter(level);
		try {
			if (!writer.within(origin) || !DripstoneUtils.isEmptyOrWater(level.getBlockState(origin))) {
				return false;
			}
			int tall = config.height.sample(random);
			float pools = config.wetness.sample(random), dense = config.density.sample(random);
			int radiusX = config.radius.sample(random), radiusZ = config.radius.sample(random);
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			// The rock and the pools as vanilla has them, but that rock which is finer than blocks keeps its shape.
			for (int x = -radiusX; x <= radiusX; x++) {
				for (int z = -radiusZ; z <= radiusZ; z++) {
					int edge = Math.min(radiusX - Math.abs(x), radiusZ - Math.abs(z));
					double chance = Mth.clampedMap((float) edge, 0, config.maxDistanceFromEdgeAffectingChanceOfDripstoneColumn,
							config.chanceOfDripstoneColumnAtMaxDistanceFromCenter, 1);
					if (!writer.within(pos.setWithOffset(origin, x, 0, z))) {
						continue;
					}
					Optional<Column> column = Column.scan(level, pos, config.floorToCeilingSearchRange, DripstoneUtils::isEmptyOrWater, DripstoneUtils::isNeitherEmptyNorWater);
					if (column.isEmpty()) {
						continue;
					}
					OptionalInt ceiling = column.get().getCeiling(), floor = column.get().getFloor();
					if (floor.isPresent() && random.nextFloat() < pools && pool(writer, pos.setY(floor.getAsInt()))) {
						level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
						floor = OptionalInt.of(floor.getAsInt() - 1);
					}
					if (ceiling.isPresent() && random.nextDouble() < chance && !level.getBlockState(pos.setY(ceiling.getAsInt())).is(Blocks.LAVA)) {
						deposit(writer, pos, config.dripstoneBlockLayerThickness.sample(random), Direction.UP);
					}
					pos.setWithOffset(origin, x, 0, z);
					if (floor.isPresent() && random.nextDouble() < chance && !level.getBlockState(pos.setY(floor.getAsInt())).is(Blocks.LAVA)) {
						deposit(writer, pos, config.dripstoneBlockLayerThickness.sample(random), Direction.DOWN);
					}
				}
			}
			Seep seep = Seep.at(level.getSeed(), origin.getX(), origin.getZ());
			Cave cave = new Cave(writer, origin);
			DripstoneShape shape = new DripstoneShape(cave);
			// As thick at the middle of it as vanilla's are high there, and thinner towards its edge.
			double greatest = 0.6 + 0.45 * tall;
			int drips = (int) Math.ceil(Math.PI * (radiusX + 0.5) * (radiusZ + 0.5) * dense * DRIPS * (0.2 + 1.2 * seep.wet));
			for (int drip = 0; drip < drips; drip++) {
				double turn = random.nextDouble() * Math.PI * 2, out = Math.sqrt(random.nextDouble());
				int x = 2 + (int) Math.round(Math.cos(turn) * out * (radiusX * 4 + 2)), z = 2 + (int) Math.round(Math.sin(turn) * out * (radiusZ * 4 + 2));
				double off = random.nextInt(100) < CRACKED ? seep.off(origin.getX() * 4 + x, origin.getZ() * 4 + z) * (0.7 + 0.3 * random.nextDouble()) : 0;
				double radius = 0.5 + (greatest * (1 - 0.55 * out) - 0.5) * square(random.nextDouble());
				drip(cave, shape, random, seep, x + (int) Math.round(off * seep.sin), 2, z - (int) Math.round(off * seep.cos), radius, FAR, PAIRED, true, true);
			}
			if (seep.wet > 0.4 && random.nextInt(5) == 0) {
				// One that all the others are small beside.
				drip(cave, shape, random, seep, 2, 2, 2, greatest * 1.5 + 1, FAR, 100, true, true);
			}
			if (random.nextInt(100) < CURTAINS) {
				for (int curtains = 1 + random.nextInt(2); curtains > 0; curtains--) {
					int x = 2 + random.nextInt(radiusX * 4 + 1) - radiusX * 2, z = 2 + random.nextInt(radiusZ * 4 + 1) - radiusZ * 2;
					double off = seep.off(origin.getX() * 4 + x, origin.getZ() * 4 + z);
					curtain(cave, shape, random, seep, x + (int) Math.round(off * seep.sin), 2, z - (int) Math.round(off * seep.cos));
				}
			}
			put(writer, shape, origin, 1);
			return true;
		} finally {
			writer.close();
		}
	}

	/**
	 * A small stone, or a few, where vanilla has a point of dripstone.
	 *
	 * @return whether any is there, or null for a point that is vanilla's to make
	 */
	@Nullable
	public static Boolean pointed(FeaturePlaceContext<PointedDripstoneConfiguration> context) {
		WorldGenLevel level = context.level();
		if (!ours(level)) {
			return null;
		}
		TRIED[2].increment();
		PointedDripstoneConfiguration config = context.config();
		RandomSource random = context.random();
		BlockPos origin = context.origin();
		FeatureWriter writer = new FeatureWriter(level);
		try {
			if (!writer.within(origin) || !writer.within(origin.above()) || !writer.within(origin.below()) || !DripstoneUtils.isEmptyOrWater(level.getBlockState(origin))) {
				return false;
			}
			boolean above = grows(level.getBlockState(origin.above())), below = grows(level.getBlockState(origin.below()));
			if (!above && !below) {
				return false;
			}
			Seep seep = Seep.at(level.getSeed(), origin.getX(), origin.getZ());
			if (random.nextDouble() > SPARSE + WETTER * seep.wet) {
				return false;
			}
			boolean hangs = above && (!below || random.nextBoolean());
			// The rock that it is grown out of, and some of that about it, as vanilla has it.
			BlockPos.MutableBlockPos pos = origin.mutable().move(hangs ? Direction.UP : Direction.DOWN);
			deposit(writer, pos);
			for (Direction side : Direction.Plane.HORIZONTAL) {
				if (random.nextFloat() > config.chanceOfDirectionalSpread) {
					continue;
				}
				pos.setWithOffset(origin, 0, hangs ? 1 : -1, 0).move(side);
				for (float further : new float[] { config.chanceOfSpreadRadius2, config.chanceOfSpreadRadius3, 0 }) {
					if (writer.within(pos)) {
						deposit(writer, pos);
					}
					if (random.nextFloat() > further) {
						break;
					}
					pos.move(Direction.getRandom(random));
				}
			}
			Cave cave = new Cave(writer, origin);
			DripstoneShape shape = new DripstoneShape(cave);
			double taller = random.nextFloat() < config.chanceOfTallerDripstone ? 1.5 : 1;
			for (int drips = random.nextInt(3) == 0 ? 2 + random.nextInt(2) : 1, drip = 0; drip < drips; drip++) {
				int x = random.nextInt(4) + (drip == 0 ? 0 : random.nextInt(9) - 4), z = random.nextInt(4) + (drip == 0 ? 0 : random.nextInt(9) - 4);
				double off = drip > 0 && random.nextInt(100) < CRACKED ? seep.off(origin.getX() * 4 + x, origin.getZ() * 4 + z) : 0;
				double radius = (0.5 + 1.1 * square(random.nextDouble())) * taller;
				// Now and then with the other of its pair, where that has rock to be grown out of.
				drip(cave, shape, random, seep, x + (int) Math.round(off * seep.sin), hangs ? 2 : 1, z - (int) Math.round(off * seep.cos), radius, NEAR, 100,
						hangs || random.nextInt(4) == 0, !hangs || random.nextInt(3) == 0);
			}
			return put(writer, shape, origin, 2);
		} finally {
			writer.close();
		}
	}

	/**
	 * For each of vanilla's three, the great cone, the cluster and the point: how many were to be there since the game
	 * started, and how many are, as stones of these shapes. Then how many blocks all of those are in.
	 */
	public static long[] grown() {
		return new long[] { TRIED[0].sum(), GROWN[0].sum(), TRIED[1].sum(), GROWN[1].sum(), TRIED[2].sum(), GROWN[2].sum(), BLOCKS.sum() };
	}

	/**
	 * What the water of one drip has left: a stone that hangs, one that stands under it, both, or the two as one where
	 * they would have met.
	 *
	 * @param y      a cell about as high as the cave is there
	 * @param radius how thick the stone that hangs is at the roof, as half of that, in cells
	 * @param far    how far over and under that cell the roof and the floor are looked for, in cells
	 * @param paired how likely the one is to be there with the other, of a hundred, where both may be
	 * @param hangs  whether there may be one that hangs
	 * @param stands whether there may be one that stands
	 * @return whether there is any
	 */
	private static boolean drip(Cave cave, DripstoneShape shape, RandomSource random, Seep seep, int x, int y, int z, double radius, int far, int paired,
			boolean hangs, boolean stands) {
		y = cave.open(x, y, z);
		if (y == NONE) {
			return false;
		}
		int roof = cave.roof(x, y, z, far), floor = cave.floor(x, y, z, far), room = roof != NONE && floor != NONE ? roof - floor + 1 : Integer.MAX_VALUE;
		boolean hang = hangs && roof != NONE && cave.grows(x, roof + 1, z, roof), stand = stands && floor != NONE && cave.grows(x, floor - 1, z, floor);
		if (!hang && !stand || room < 3) {
			return false;
		}
		boolean straw = radius < 0.75;
		DripstoneShape.Hang down = HANGS[random.nextInt(100) < KIN ? seep.hang : random.nextInt(HANGS.length)];
		// A round heap now and then, wherever it is. The others are as most are about there.
		DripstoneShape.Stand up = random.nextInt(6) == 0 ? DripstoneShape.Stand.DOME : STANDS[random.nextInt(100) < KIN ? seep.stand : random.nextInt(STANDS.length - 1)];
		int length = straw ? 3 + random.nextInt(10) : (int) (radius * between(random, down.least, down.most)) + 1;
		// What stands is thicker than what hangs over it, and not as long.
		double thick = straw ? 0.5 + random.nextDouble() * 0.8 : radius * (1.2 + random.nextDouble() * 0.6);
		int height = Math.max(2, (int) (thick * between(random, up.least, up.most)));
		double along = seep.along + (random.nextDouble() - 0.5) * 0.3;
		if (hang && stand && !straw && length + height >= room - 1) {
			shape.column(random.nextLong(), x, floor, roof, z, thick, along);
			return true;
		}
		if (hang && stand && random.nextInt(100) >= paired) {
			// The water of a slow drip is dry before it falls, and of a fast one the floor has all the stone.
			hang = random.nextInt(10) < 7;
			stand = !hang;
		}
		if (room != Integer.MAX_VALUE) {
			// Not into the floor, nor into the roof, nor the one into the other.
			height = Math.min(height, hang ? (room - 2) * 2 / 3 : room - 2);
			length = Math.min(length, room - 2 - (stand ? height : 0));
			stand &= height >= 1;
		}
		if (hang && length >= 2) {
			shape.stalactite(random.nextLong(), down, x, roof, z, length, radius, along);
		}
		if (stand) {
			shape.stalagmite(random.nextLong(), up, x, floor, z, height, thick, along);
		}
		return stand || hang && length >= 2;
	}

	/** A curtain that hangs along a crack, where there is a roof for it and room under that. */
	private static void curtain(Cave cave, DripstoneShape shape, RandomSource random, Seep seep, int x, int y, int z) {
		y = cave.open(x, y, z);
		if (y == NONE) {
			return;
		}
		int roof = cave.roof(x, y, z, FAR), floor = cave.floor(x, roof == NONE ? y : roof, z, FAR);
		if (roof == NONE || !cave.grows(x, roof + 1, z, roof)) {
			return;
		}
		int drop = Math.min(3 + random.nextInt(8), floor == NONE ? Integer.MAX_VALUE : (roof - floor + 1) / 2);
		if (drop >= 2) {
			shape.curtain(random.nextLong(), x, roof, z, seep.along + (random.nextDouble() - 0.5) * 0.3, 8 + random.nextInt(18), drop);
		}
	}

	/**
	 * Puts the stones into the world: into the air and the water, and into the rock that is finer than blocks, which
	 * they are grown out of.
	 *
	 * @param which of vanilla's three they are in the place of
	 * @return whether any of them is there now
	 */
	private static boolean put(FeatureWriter writer, DripstoneShape shape, BlockPos origin, int which) {
		WorldGenLevel level = writer.level;
		TerrainCarrierBlock dripstone = OctantBlocks.carrierOf(Blocks.DRIPSTONE_BLOCK);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int blocks = 0;
		for (Long2LongMap.Entry entry : shape.cells().long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue(), mask;
			pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
			if (!writer.within(pos)) {
				continue;
			}
			BlockState old = level.getBlockState(pos);
			TerrainCarrierBlock of = dripstone;
			boolean water;
			if (old.getBlock() instanceof TerrainCarrierBlock carrier) {
				long before = writer.mask(pos), more = cells & ~before;
				if (before == 0 || more == 0 || !carrier.ground()) {
					continue;
				}
				mask = before | cells;
				// A block has one material. With a little of a stone in it, it is the rock yet that the stone is grown out of.
				if (Long.bitCount(more) < DEPOSIT) {
					of = carrier;
				}
				water = old.getValue(TerrainCarrierBlock.WATERLOGGED);
			} else if (old.canBeReplaced() && !old.getFluidState().is(FluidTags.LAVA)) {
				mask = cells;
				water = old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource();
			} else {
				continue;
			}
			// A block that is all of one thing is vanilla's block of that.
			BlockState state = mask == QuarterMask.FULL ? of.base().defaultBlockState() : of == old.getBlock() ? old : of.state(water);
			if (writer.set(pos, old, state, mask)) {
				blocks++;
			}
		}
		if (blocks > 0) {
			GROWN[which].increment();
			BLOCKS.add(blocks);
		}
		return blocks > 0;
	}

	/** Has rock be dripstone, from a block of it on into it, as far as it is rock that may be. */
	private static void deposit(FeatureWriter writer, BlockPos.MutableBlockPos pos, int deep, Direction into) {
		for (; deep > 0 && writer.within(pos) && deposit(writer, pos); deep--) {
			pos.move(into);
		}
	}

	/** Has a block of rock be dripstone, of the shape that it was. */
	private static boolean deposit(FeatureWriter writer, BlockPos pos) {
		BlockState state = writer.level.getBlockState(pos);
		if (!base(state).defaultBlockState().is(BlockTags.DRIPSTONE_REPLACEABLE)) {
			return false;
		}
		writer.level.setBlock(pos, OctantBlocks.withShapeOf(state, Blocks.DRIPSTONE_BLOCK.defaultBlockState()), 2);
		return true;
	}

	/** Whether the floor of a cave may be a pool at a block, as vanilla has it: one that the water stays in. */
	private static boolean pool(FeatureWriter writer, BlockPos pos) {
		WorldGenLevel level = writer.level;
		BlockState state = level.getBlockState(pos);
		if (state.is(Blocks.WATER) || base(state) == Blocks.DRIPSTONE_BLOCK || state.is(Blocks.POINTED_DRIPSTONE)
				|| level.getBlockState(pos.above()).getFluidState().is(FluidTags.WATER)) {
			return false;
		}
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (!holds(writer, pos.relative(side), side.getOpposite())) {
				return false;
			}
		}
		return holds(writer, pos.below(), Direction.UP);
	}

	/** Whether a block keeps water in that is on one side of it: water, or rock that is whole on that side. */
	private static boolean holds(FeatureWriter writer, BlockPos pos, Direction side) {
		if (!writer.within(pos)) {
			return false;
		}
		BlockState state = writer.level.getBlockState(pos);
		if (state.getFluidState().is(FluidTags.WATER)) {
			return true;
		}
		if (!base(state).defaultBlockState().is(BlockTags.BASE_STONE_OVERWORLD)) {
			return false;
		}
		return !(state.getBlock() instanceof TerrainCarrierBlock)
				|| QuarterMask.boundary(writer.mask(pos), side.getAxis().ordinal(), side.getAxisDirection() == Direction.AxisDirection.POSITIVE) == 0xFFFF;
	}

	/** What a block is made of: for rock that is finer than blocks, the block that it is of. */
	private static Block base(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock();
	}

	/** Whether a block is rock that dripstone is grown out of, as vanilla has it. */
	private static boolean grows(BlockState state) {
		Block base = base(state);
		return base == Blocks.DRIPSTONE_BLOCK || base.defaultBlockState().is(BlockTags.DRIPSTONE_REPLACEABLE);
	}

	private static double between(RandomSource random, double least, double most) {
		return least + random.nextDouble() * (most - least);
	}

	private static double square(double value) {
		return value * value;
	}

	/**
	 * How water comes through the rock over a place.
	 *
	 * @param along which way the cracks of the rock go, as an angle
	 * @param apart how far they are from one another, in cells
	 * @param wet   how much water there is, from none to as much as there is anywhere
	 * @param hang  what most of the stones that hang are like about there, of {@link DripstoneShape.Hang}
	 * @param stand what most of those that stand are like, of {@link DripstoneShape.Stand}
	 */
	record Seep(double along, double cos, double sin, int apart, double wet, int hang, int stand) {
		/**
		 * The cracks, and what the stones are like, are the same for some way and others past that, as what most of the
		 * corals of a reef are is. How wet the rock is changes little by little.
		 */
		static Seep at(long seed, int x, int z) {
			int about = QuarterCorals.about(seed ^ 0x6A09E667F3BCC909L, x, z);
			double along = (about & 1023) / 1024.0 * Math.PI;
			double one = (seed & 1023) * 0.0061, two = (seed >>> 10 & 1023) * 0.0061, three = (seed >>> 20 & 1023) * 0.0061;
			double wet = Math.clamp(0.5 + 0.3 * (Math.sin(x / 11.0 + one) + Math.sin(z / 9.0 + two) + Math.sin((x - z) / 17.0 + three)), 0, 1);
			// Of those that stand, all but the round heap, which is not what most are anywhere.
			return new Seep(along, Math.cos(along), Math.sin(along), APART + (about >>> 10) % WIDER, wet, (about >>> 14) % HANGS.length, (about >>> 18) % (STANDS.length - 1));
		}

		/**
		 * How far a cell of the world is from the nearest crack, to the one side of it or to the other. A place that is
		 * as far as that the way of {@code sin} and against that of {@code cos} is on the crack.
		 */
		double off(int x, int z) {
			double across = (z + 0.5) * cos - (x + 0.5) * sin;
			return across - Math.round(across / apart) * apart;
		}
	}

	/** What is rock about a place and what is not, to the quarter cell, as it was found there. */
	private static final class Cave implements DripstoneShape.Rock {
		/** How far over and under a cell that is rock one that is not is looked for, in cells. */
		private static final int THROUGH = 16;
		private final FeatureWriter writer;
		private final BlockPos origin;
		private final Long2LongOpenHashMap rock = new Long2LongOpenHashMap();
		private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		/** The block that was last asked for, and which of its cells are rock. */
		private long last = Long.MIN_VALUE, cells;

		Cave(FeatureWriter writer, BlockPos origin) {
			this.writer = writer;
			this.origin = origin;
		}

		/** Whether a cell is rock, or anything else that a stone is not to go through. Beyond what may be written to, nothing is. */
		@Override
		public boolean at(int x, int y, int z) {
			long block = TreeShape.block(x >> 2, y >> 2, z >> 2);
			if (block != last) {
				last = block;
				if (rock.containsKey(block)) {
					cells = rock.get(block);
				} else {
					pos.setWithOffset(origin, x >> 2, y >> 2, z >> 2);
					cells = 0;
					if (writer.within(pos)) {
						BlockState state = writer.level.getBlockState(pos);
						if (state.getBlock() instanceof TerrainCarrierBlock) {
							cells = writer.mask(pos);
							// One that has lost its shape is whole until that is found again.
							cells = cells == 0 ? QuarterMask.FULL : cells;
						} else if (state.blocksMotion() || !state.canBeReplaced() || state.getFluidState().is(FluidTags.LAVA)) {
							// What no stone is put into is in its way as rock is: a rail, or lava. None of one is beyond it then, with nothing under it.
							cells = QuarterMask.FULL;
						}
					}
					rock.put(block, cells);
				}
			}
			return (cells >>> QuarterMask.index(x & 3, y & 3, z & 3) & 1) != 0;
		}

		/** The cell nearest to one, over it or under it, that is not rock; that cell if it is not. */
		int open(int x, int y, int z) {
			for (int far = 0; far <= THROUGH; far++) {
				if (!at(x, y + far, z)) {
					return y + far;
				}
				if (!at(x, y - far, z)) {
					return y - far;
				}
			}
			return NONE;
		}

		/** The highest cell under the roof over a cell that is not rock, if that is no further than so many cells. */
		int roof(int x, int y, int z, int far) {
			for (int up = 1; up <= far; up++) {
				if (at(x, y + up, z)) {
					return y + up - 1;
				}
			}
			return NONE;
		}

		/** The lowest cell over the floor under a cell that is not rock, if that is no further than so many cells. */
		int floor(int x, int y, int z, int far) {
			for (int down = 1; down <= far; down++) {
				if (at(x, y - down, z)) {
					return y - down + 1;
				}
			}
			return NONE;
		}

		/**
		 * Whether a stone may be grown out of the rock at a cell: it is rock that dripstone grows out of, and there is
		 * no lava where the stone would be.
		 *
		 * @param open the height of the cell next to it that the stone begins in
		 */
		boolean grows(int x, int y, int z, int open) {
			if (!writer.within(pos.setWithOffset(origin, x >> 2, y >> 2, z >> 2)) || !QuarterDripstone.grows(writer.level.getBlockState(pos))) {
				return false;
			}
			return !writer.level.getFluidState(pos.setWithOffset(origin, x >> 2, open >> 2, z >> 2)).is(FluidTags.LAVA);
		}

		/**
		 * Whether a stone so thick has rock all round to be grown out of, or near enough all round.
		 *
		 * @param y  the cell at the middle of it that is next to the rock
		 * @param to which way the rock is: up or down
		 */
		boolean held(int x, int y, int z, double radius, int to) {
			int carried = DripstoneShape.carried(radius), without = 0;
			for (int side = 0; side < 8; side++) {
				int atX = x + (int) Math.round(Math.cos(side * Math.PI / 4) * radius * 0.85), atZ = z + (int) Math.round(Math.sin(side * Math.PI / 4) * radius * 0.85);
				int far = 0;
				while (far <= carried && !at(atX, y + to * far, atZ)) {
					far++;
				}
				if (far > carried && ++without > 2) {
					return false;
				}
			}
			return true;
		}
	}
}
