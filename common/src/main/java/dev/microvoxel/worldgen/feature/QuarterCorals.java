package dev.microvoxel.worldgen.feature;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.worldgen.FeatureWriter;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Grows the corals of a reef as colonies of the shapes of {@link CoralShape}, where vanilla would have put one of its
 * three of whole blocks.
 *
 * <p>A colony is of one coral, and is not always of the one that its shape is the likeness of: a sea fan is as often
 * purple or yellow as red. It stays under the water, and stands on the ground as that is to the quarter cell. A block
 * has one material, so the block of ground that a colony's foot is in is coral where there is much of the colony in
 * it, as the foot of a coral is that has grown over what it stands on, and stays ground where there is little.
 *
 * <p>A reef is more than its colonies one by one. Now and then there is a mound, that stands high over the ground
 * and has a garden of colonies on it, each of its own coral. A colony grows on another where that is broad enough to
 * stand on. Much of what grows about a place is of one shape and one coral, as a thicket of antlers is or a field of
 * tables, and the rest is of any. And the pickles of the sea are on them, that are a light there at night. About
 * a colony there are now and then the small ones, that are not drawn as colonies of their own: discs that lie free on
 * the ground.
 *
 * <p>The fans of a reef are across the water that goes over it, which goes much the same way for a long way.
 */
public final class QuarterCorals {
	/** How likely a colony is to be of each shape, of a hundred; in the order of {@link CoralShape.Form}. */
	private static final int[] CHANCES = { 8, 7, 7, 7, 9, 10, 8, 8, 7, 8, 7, 7, 7 };
	/** How likely a colony is to be of the shape and the coral that most are of about it, of a hundred. */
	private static final int KIN = 40;
	/** How far it is from where most are of one shape to where they are of another, in blocks. */
	private static final int FIELD = 22;
	/** How far up from its foot the water is looked for that a colony may grow in, in blocks. */
	private static final int DEEPEST = 20;
	/** How much water there is to be over the ground for a mound, in cells. */
	private static final int HILL = 28;
	/** How many cells of another colony there are to be under a colony's foot for it to stand on that. */
	private static final int BROAD = 8;
	/** How much water is left over a colony, in cells. */
	private static final int COVER = 3;
	/** How many cells of a colony there are to be in a block of ground for that to be coral. */
	private static final int OVERGROWN = 4;
	/** How likely a colony is to have discs about it, of a hundred; and how far from it those may be, in blocks. */
	private static final int DISCS = 45, NEAR = 7;
	/** The lowest cell of each of the four columns at the middle of a block, where a colony's foot is. */
	private static final int[] MIDDLE = { QuarterMask.index(1, 0, 1), QuarterMask.index(2, 0, 1), QuarterMask.index(1, 0, 2), QuarterMask.index(2, 0, 2) };
	private static final CoralShape.Form[] FORMS = CoralShape.Form.values();
	private static final LongAdder TRIED = new LongAdder(), GROWN = new LongAdder();
	private static final LongAdder[] OF_FORM = new LongAdder[FORMS.length];

	static {
		for (int form = 0; form < OF_FORM.length; form++) {
			OF_FORM[form] = new LongAdder();
		}
	}

	private QuarterCorals() {
	}

	/** @return whether a colony was grown, or null for a coral that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		if (!settings.enabled() || !settings.corals()
				|| !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		TRIED.increment();
		RandomSource random = context.random();
		BlockPos origin = context.origin();
		FeatureWriter writer = new FeatureWriter(level);
		LongArrayList tops = new LongArrayList();
		int form;
		try {
			int sunk = foot(writer, origin, true);
			if (sunk < 0) {
				return false;
			}
			int room = room(writer, origin, sunk), about = about(level.getSeed(), origin.getX(), origin.getZ()), most = about % CoralShape.Form.MOUND.ordinal();
			boolean kin = random.nextInt(100) < KIN;
			form = kin ? most : form(random);
			if (FORMS[form] == CoralShape.Form.MOUND && (room < HILL || level.getBlockState(origin.below()).is(BlockTags.CORAL_BLOCKS))) {
				// A mound stands on the ground, and in water that it may be high in.
				form = most;
			}
			List<TerrainCarrierBlock> corals = OctantBlocks.corals();
			int coral = kin && random.nextInt(4) != 0 ? about / FORMS.length % corals.size() : random.nextBoolean() ? FORMS[form].likeness : random.nextInt(corals.size());
			double current = current(level.getSeed(), origin.getX(), origin.getZ()) + (random.nextDouble() - 0.5) * 0.7;
			// Of eighth cells only where the chunk is being generated, as those go to the players with it.
			boolean fine = settings.fineCorals() && writer.server == null;
			CoralShape shape = CoralShape.grow(FORMS[form], random.nextLong(), room, current, sunk, fine);
			if (shape == null || !put(writer, shape, corals, coral, origin, tops)) {
				return false;
			}
			GROWN.increment();
			OF_FORM[form].increment();
			small(writer, origin, random, corals, current, fine);
		} finally {
			writer.close();
		}
		// Its cells are there now for the pickles to be told where to stand by.
		pickles(level, tops, random, FORMS[form] == CoralShape.Form.MOUND ? 4 + random.nextInt(6) : random.nextInt(100) < 40 ? 1 + random.nextInt(3) : 0);
		return true;
	}

	/**
	 * How far down into the block under a place the ground is that a colony's foot would stand on there, or less than
	 * nothing where there is none to stand on.
	 *
	 * @param onCoral whether it may stand on another colony, where that is broad enough
	 */
	private static int foot(FeatureWriter writer, BlockPos origin, boolean onCoral) {
		WorldGenLevel level = writer.level;
		if (!writer.within(origin) || !writer.within(origin.below()) || !water(level.getBlockState(origin))) {
			return -1;
		}
		BlockState under = level.getBlockState(origin.below());
		int sunk = 0;
		if (under.getBlock() instanceof TerrainCarrierBlock carrier) {
			if (carrier.wood()) {
				return -1;
			}
			// As far down as the ground is at the lowest of the middle of the block, that no side of the foot is over water.
			long mask = writer.mask(origin.below());
			for (int column : MIDDLE) {
				long standing = mask >>> column & 0x0001000100010001L;
				sunk = Math.max(sunk, standing == 0 ? 4 : Long.numberOfLeadingZeros(standing) / 16);
			}
			// On another colony where that is broad enough to stand on, as a reef is built, and not on a limb of one.
			if (carrier.coral() && (!onCoral || sunk > 3 || Long.bitCount(mask >>> 16 * (3 - sunk) & 0xFFFF) < BROAD)) {
				return -1;
			}
		} else if (!under.blocksMotion() || !onCoral && under.is(BlockTags.CORAL_BLOCKS)) {
			return -1;
		}
		return sunk;
	}

	/** How high the water is over a colony's foot that it may grow in, in cells. */
	private static int room(FeatureWriter writer, BlockPos origin, int sunk) {
		int deep = 1;
		BlockPos.MutableBlockPos pos = origin.mutable();
		while (deep < DEEPEST && writer.within(pos.move(0, 1, 0)) && water(writer.level.getBlockState(pos))) {
			deep++;
		}
		return deep * 4 + sunk - COVER;
	}

	/**
	 * Has the small corals be about a colony that has grown: the discs that lie free on the ground near it. Each is of
	 * its own coral, and lies on the ground and not on another colony.
	 */
	private static void small(FeatureWriter writer, BlockPos origin, RandomSource random, List<TerrainCarrierBlock> corals, double current, boolean fine) {
		int discs = random.nextInt(100) < DISCS ? 1 + random.nextInt(3) : 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		CoralShape.Form form = CoralShape.Form.MUSHROOM;
		for (int tries = discs * 3; tries > 0 && discs > 0; tries--) {
			double way = random.nextDouble() * Math.TAU, far = 2 + random.nextDouble() * NEAR;
			pos.set(origin.getX() + (int) Math.floor(Math.cos(way) * far), origin.getY(), origin.getZ() + (int) Math.floor(Math.sin(way) * far));
			int sunk = settle(writer, pos) ? foot(writer, pos, false) : -1;
			if (sunk < 0) {
				continue;
			}
			CoralShape shape = CoralShape.grow(form, random.nextLong(), room(writer, pos, sunk), current + (random.nextDouble() - 0.5) * 0.7, sunk, fine);
			int coral = random.nextBoolean() ? form.likeness : random.nextInt(corals.size());
			if (shape != null && put(writer, shape, corals, coral, pos.immutable(), new LongArrayList())) {
				OF_FORM[form.ordinal()].increment();
				discs--;
			}
		}
	}

	/** Moves a place up or down to the water that is just over the ground there, if that is not far; whether it is there. */
	private static boolean settle(FeatureWriter writer, BlockPos.MutableBlockPos pos) {
		WorldGenLevel level = writer.level;
		for (int steps = 0; steps < 6 && writer.within(pos) && !water(level.getBlockState(pos)); steps++) {
			pos.move(0, 1, 0);
		}
		for (int steps = 0; steps < 8 && writer.within(pos.below()) && water(level.getBlockState(pos.below())); steps++) {
			pos.move(0, -1, 0);
		}
		return writer.within(pos) && writer.within(pos.below()) && water(level.getBlockState(pos)) && !water(level.getBlockState(pos.below()));
	}

	/** Has the pickles of the sea on some of the blocks that a colony is uppermost in, if they may be there. */
	private static void pickles(WorldGenLevel level, LongArrayList tops, RandomSource random, int count) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int tries = count * 4; tries > 0 && count > 0 && !tops.isEmpty(); tries--) {
			pos.set(tops.getLong(random.nextInt(tops.size()))).move(0, 1, 0);
			BlockState pickle = Blocks.SEA_PICKLE.defaultBlockState().setValue(SeaPickleBlock.PICKLES, 2 + random.nextInt(3)).setValue(SeaPickleBlock.WATERLOGGED, true);
			BlockState there = level.getBlockState(pos);
			if (there.is(Blocks.WATER) && there.getFluidState().isSource() && pickle.canSurvive(level, pos) && level.setBlock(pos, pickle, 2)) {
				count--;
			}
		}
	}

	/** How many corals were to grow since the game started, how many colonies did, and how many of those of each shape. */
	public static long[] grown() {
		long[] grown = new long[2 + OF_FORM.length];
		grown[0] = TRIED.sum();
		grown[1] = GROWN.sum();
		for (int form = 0; form < OF_FORM.length; form++) {
			grown[2 + form] = OF_FORM[form].sum();
		}
		return grown;
	}

	private static int form(RandomSource random) {
		int chance = random.nextInt(100), form = 0;
		while (form < CHANCES.length - 1 && chance >= CHANCES[form]) {
			chance -= CHANCES[form++];
		}
		return form;
	}

	/**
	 * What most of the colonies about a place are: a number that is the same for some way, and another past that, with
	 * no straight line between the two.
	 */
	public static int about(long seed, int x, int z) {
		double warpX = x + 9 * Math.sin(z / 13.0 + (seed & 255)), warpZ = z + 9 * Math.sin(x / 11.0 + (seed >>> 8 & 255));
		long field = Math.floorDiv((long) Math.floor(warpX), FIELD) * 0x9E3779B97F4A7C15L ^ Math.floorDiv((long) Math.floor(warpZ), FIELD) * 0xC2B2AE3D27D4EB4FL;
		return (int) (HashCommon.mix(seed ^ field) >>> 33);
	}

	/** Which way the water goes over a place, as an angle. It turns as slowly as a reef is wide. */
	static double current(long seed, int x, int z) {
		double one = (seed & 1023) * 0.0061, two = (seed >>> 10 & 1023) * 0.0061, three = (seed >>> 20 & 1023) * 0.0061;
		return Math.PI * (Math.sin(x / 61.0 + one) + Math.sin(z / 53.0 + two) + 0.6 * Math.sin((x + z) / 97.0 + three));
	}

	/** Whether a block is the water of the sea, or that with the grass of the sea in it, which a colony grows in the place of. */
	private static boolean water(BlockState state) {
		return state.is(Blocks.WATER) && state.getFluidState().isSource() || state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS);
	}

	/**
	 * @param own  which of the corals the colony is of, where a block of it is not of another
	 * @param tops has the blocks added to it that the colony is uppermost in
	 * @return whether any of the colony is in the world now
	 */
	private static boolean put(FeatureWriter writer, CoralShape shape, List<TerrainCarrierBlock> corals, int own, BlockPos origin, LongArrayList tops) {
		WorldGenLevel level = writer.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		boolean any = false;
		for (Long2LongMap.Entry entry : shape.cells().long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue(), mask;
			int x = TreeShape.blockX(block), y = TreeShape.blockY(block), z = TreeShape.blockZ(block), tint = shape.coral(block);
			pos.setWithOffset(origin, x, y, z);
			if (!writer.within(pos)) {
				continue;
			}
			TerrainCarrierBlock coral = corals.get(tint < 0 ? own : tint), of;
			BlockState old = level.getBlockState(pos);
			long before = 0;
			TerrainFine had = null;
			if (old.getBlock() instanceof TerrainCarrierBlock carrier) {
				before = writer.mask(pos);
				had = writer.fine(pos);
				long more = cells & ~before;
				if (more == 0 || carrier.wood()) {
					continue;
				}
				mask = before | cells;
				// Another colony's is of that one's coral where the two have grown into one another. What little of a
				// colony is down in the ground is ground.
				of = carrier.coral() || Long.bitCount(more) < OVERGROWN || !old.getValue(TerrainCarrierBlock.WATERLOGGED) ? carrier : coral;
			} else if (water(old)) {
				mask = cells;
				of = coral;
			} else {
				continue;
			}
			// A block that is all of one thing is vanilla's block of that. Where it is coral and is to be seen, there is
			// water beside it that it lives by.
			BlockState state = mask == QuarterMask.FULL ? of.base().defaultBlockState() : of == old.getBlock() ? old : of.state(true);
			if (writer.set(pos, old, state, mask) && of.coral()) {
				any = true;
				long[] layers = shape.fine().get(block);
				if (layers != null && mask != QuarterMask.FULL) {
					// What there was of another colony looks as it did, and this one's as its eighths do.
					long[] joined = TerrainFine.whole(before);
					for (int layer = 0; layer < TerrainFine.SIZE; layer++) {
						joined[layer] = (had != null && had.fits(before) ? had.layer(layer) : joined[layer]) | layers[layer];
					}
					writer.fine(pos, TerrainFine.of(joined));
				}
				if (shape.cells().get(TreeShape.block(x, y + 1, z)) == 0) {
					tops.add(pos.asLong());
				}
			}
		}
		return any;
	}
}
