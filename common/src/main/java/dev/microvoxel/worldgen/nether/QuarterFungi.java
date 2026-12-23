package dev.microvoxel.worldgen.nether;

import java.util.concurrent.atomic.LongAdder;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.feature.FungusShape;
import dev.microvoxel.worldgen.feature.QuarterTrees;
import dev.microvoxel.worldgen.feature.TreeShape;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.WeepingVinesFeature;
import net.minecraft.world.level.levelgen.feature.HugeFungusConfiguration;
import net.minecraft.world.level.material.FluidState;

/**
 * Grows the nether's huge fungi finer than blocks, as {@link FungusShape} has them, wherever one is grown: in its
 * forests as they are generated, and from a fungus that is bonemealed. Their stems are of their hyphae, which a
 * player takes for stems, their caps of the terrain's wart, and their lights of shroomlight; each is had whole
 * from any part of a block of it.
 *
 * <p>They are as tall as vanilla's are, but now and then one that is out in the forest grows to be a giant, where
 * there is room for it.
 */
public final class QuarterFungi {
	/** How often a fungus that is not planted is a giant, and how tall that is at the least. */
	private static final float GIANT = 1 / 30F;
	private static final int GIANT_HEIGHT = 20;
	/** The middle cell of a block, which the wood of a stem goes without where it would be whole. */
	private static final long HEART = 1L << QuarterMask.index(1, 1, 1);
	private static final LongAdder GROWN = new LongAdder(), GIANTS = new LongAdder();

	private QuarterFungi() {
	}

	/** @return whether a fungus was grown, or null for one that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<HugeFungusConfiguration> context) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		if (!settings.enabled() || !settings.nether() || !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		HugeFungusConfiguration config = context.config();
		TerrainCarrierBlock stem = OctantBlocks.fungusOf(config.stemState.getBlock()), cap = OctantBlocks.carrierOf(config.hatState.getBlock()),
				light = OctantBlocks.carrierOf(config.decorState.getBlock());
		if (stem == null || cap == null || light == null || !cap.ground()) {
			return null;
		}
		BlockPos origin = context.origin();
		RandomSource random = context.random();
		BlockState ground = level.getBlockState(origin.below());
		if (!ground.is(config.validBaseState.getBlock()) && !NetherTerrain.is(ground, config.validBaseState.getBlock())) {
			return false;
		}
		int height = Mth.nextInt(random, 4, 13);
		if (random.nextInt(12) == 0) {
			height *= 2;
		}
		int depth = context.chunkGenerator().getGenDepth();
		if (!config.planted && origin.getY() + height + 1 >= depth) {
			return false;
		}
		boolean giant = false;
		if (!config.planted && random.nextFloat() < GIANT) {
			// As tall as it may be, with room for its cap under the roof.
			int tall = Math.min(GIANT_HEIGHT + random.nextInt(9), room(level, origin, GIANT_HEIGHT + 10, depth) - 2);
			if (tall >= GIANT_HEIGHT) {
				height = tall;
				giant = true;
			}
		}
		boolean crimson = config.hatState.is(Blocks.NETHER_WART_BLOCK);
		FungusShape shape = crimson ? FungusShape.crimson(random, height, giant) : FungusShape.warped(random, height, giant);
		level.setBlock(origin, Blocks.AIR.defaultBlockState(), 4);
		FeatureWriter writer = new FeatureWriter(level);
		try {
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			put(writer, origin, shape.stem, stem, true, pos);
			put(writer, origin, shape.cap, cap, false, pos);
			put(writer, origin, shape.lights, light, false, pos);
			for (int i = 0; i < shape.vines.size(); i++) {
				long block = shape.vines.getLong(i);
				pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
				if (!writer.within(pos) || level.getBlockState(pos).getBlock() != cap && !level.getBlockState(pos).is(cap.base())) continue;
				pos.move(0, -1, 0);
				if (writer.within(pos) && level.isEmptyBlock(pos)) {
					int length = Mth.nextInt(random, 2, giant ? 12 : 7);
					WeepingVinesFeature.placeWeepingVinesColumn(level, random, pos, length, 23, 25);
				}
			}
		} finally {
			writer.close();
		}
		GROWN.increment();
		if (giant) GIANTS.increment();
		return true;
	}

	/** How many fungi were grown since the game started, and how many of them were giants. */
	public static long[] grown() {
		return new long[] { GROWN.sum(), GIANTS.sum() };
	}

	/** How many blocks over a fungus are open, up to {@code most}, and short of the top of the world. */
	private static int room(WorldGenLevel level, BlockPos origin, int most, int depth) {
		BlockPos.MutableBlockPos pos = origin.mutable();
		for (int y = 1; y <= most; y++) {
			if (origin.getY() + y + 1 >= depth || !level.getBlockState(pos.move(0, 1, 0)).isAir()) return y - 1;
		}
		return most;
	}

	/** A whole block of something that grows: one of a huge mushroom has its flesh at the ends of its stem and its gills under its cap. */
	private static BlockState whole(Block base) {
		BlockState state = base.defaultBlockState();
		if (!(base instanceof HugeMushroomBlock)) return state;
		state = state.setValue(HugeMushroomBlock.DOWN, false);
		return base == Blocks.MUSHROOM_STEM ? state.setValue(HugeMushroomBlock.UP, false) : state;
	}

	/**
	 * Puts the cells of something that grows, by {@link TreeShape#block} about where it grows from. It goes where
	 * there is nothing, or something that it may take the place of, and joins more of itself. Where it meets
	 * terrain finer than blocks, its cells are of the terrain if {@code heap} is set, as ground heaped about the
	 * foot of a stem or rock about the root of a crystal, and it leaves the terrain alone otherwise.
	 */
	public static void put(FeatureWriter writer, BlockPos origin, Long2LongMap blocks, TerrainCarrierBlock material, boolean heap, BlockPos.MutableBlockPos pos) {
		WorldGenLevel level = writer.level;
		for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue();
			pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
			if (!writer.within(pos)) continue;
			BlockState old = level.getBlockState(pos), state;
			TerrainCarrierBlock carrier;
			long mask;
			if (old.getBlock() instanceof TerrainCarrierBlock existing) {
				if (existing != material && !(heap && existing.ground())) continue;
				carrier = existing;
				mask = writer.mask(pos) | cells;
				state = old;
			} else if (old.isAir() || old.canBeReplaced()) {
				carrier = material;
				mask = cells;
				FluidState fluid = old.getFluidState();
				state = fluid.is(FluidTags.LAVA) && fluid.isSource() ? material.lava(true) : material.state(fluid.is(FluidTags.WATER) && fluid.isSource());
			} else {
				continue;
			}
			if (mask == QuarterMask.FULL) {
				if (carrier.wood()) {
					mask &= ~HEART;
				} else {
					state = whole(carrier.base());
				}
			}
			writer.set(pos, old, state, mask);
		}
	}
}
