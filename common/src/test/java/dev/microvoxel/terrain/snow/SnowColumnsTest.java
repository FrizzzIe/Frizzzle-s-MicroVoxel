package dev.microvoxel.terrain.snow;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.LeafTerrainBlock;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.SnowTerrainBlock;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.SnowSurface;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SnowColumnsTest {
	private static TerrainCarrierBlock grassCarrier;
	private static TerrainCarrierBlock stoneCarrier;
	private static TerrainCarrierBlock snowCarrier;
	private static TerrainCarrierBlock leavesCarrier;
	private static TerrainCarrierBlock firnCarrier;

	@SuppressWarnings("unchecked")
	@BeforeAll
	static void bootstrap() throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Field frozen = MappedRegistry.class.getDeclaredField("frozen");
		frozen.setAccessible(true);
		Field intrusive = MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
		intrusive.setAccessible(true);
		boolean wasFrozen = frozen.getBoolean(BuiltInRegistries.BLOCK);
		Object previous = intrusive.get(BuiltInRegistries.BLOCK);
		frozen.setBoolean(BuiltInRegistries.BLOCK, false);
		intrusive.set(BuiltInRegistries.BLOCK, new IdentityHashMap<>());
		try {
			grassCarrier = new TerrainCarrierBlock(Blocks.GRASS_BLOCK);
			stoneCarrier = new TerrainCarrierBlock(Blocks.STONE);
			snowCarrier = new SnowTerrainBlock();
			leavesCarrier = new LeafTerrainBlock(Blocks.SPRUCE_LEAVES);
			firnCarrier = new TerrainCarrierBlock(Blocks.PACKED_ICE);
		} finally {
			intrusive.set(BuiltInRegistries.BLOCK, previous);
			frozen.setBoolean(BuiltInRegistries.BLOCK, wasFrozen);
		}
		Field carriersField = OctantBlocks.class.getDeclaredField("CARRIERS");
		carriersField.setAccessible(true);
		Map<Block, TerrainCarrierBlock> carriers = (Map<Block, TerrainCarrierBlock>) carriersField.get(null);
		carriers.putIfAbsent(Blocks.GRASS_BLOCK, grassCarrier);
		carriers.putIfAbsent(Blocks.STONE, stoneCarrier);
		carriers.putIfAbsent(Blocks.SNOW_BLOCK, snowCarrier);
	}

	private static final class TestLevel implements BlockGetter, TerrainView {
		final Map<BlockPos, BlockState> states = new HashMap<>();
		final Map<BlockPos, Long> masks = new HashMap<>();
		final Map<BlockPos, TerrainHybrid> hybrids = new HashMap<>();

		void set(int x, int y, int z, BlockState state) {
			states.put(new BlockPos(x, y, z), state);
		}

		void setCarrier(int x, int y, int z, BlockState state, long mask) {
			BlockPos pos = new BlockPos(x, y, z);
			states.put(pos, state);
			masks.put(pos, mask);
		}

		void setHybrid(int x, int y, int z, BlockState state, long mask, long secondCells, int secondMaterial) {
			BlockPos pos = new BlockPos(x, y, z);
			states.put(pos, state);
			masks.put(pos, mask);
			hybrids.put(pos, new TerrainHybrid(secondCells, secondMaterial));
		}

		@Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
		@Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
		@Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
		@Override public int getHeight() { return 256; }
		@Override public int getMinBuildHeight() { return 0; }
		@Override public long microvoxel$mask(BlockPos pos) { return masks.getOrDefault(pos, 0L); }
		@Override public TerrainHybrid microvoxel$hybrid(BlockPos pos) { return hybrids.get(pos); }
	}

	private static long slabMask(int layers) {
		long mask = 0;
		for (int y = 0; y < layers; y++) {
			mask |= 0xFFFFL << (y * 16);
		}
		return mask;
	}

	@Test
	void snowCoveredGrassCarrierMergesSmoothlyWithDeepSnow() {
		TestLevel level = new TestLevel();
		long half = slabMask(2); // top = 0.5
		long threeQuarters = slabMask(3); // top = 0.75
		BlockState snowyGrass = grassCarrier.defaultBlockState().setValue(TerrainCarrierBlock.SNOW, true);
		BlockState deepSnow = snowCarrier.defaultBlockState();

		for (int z = -1; z <= 1; z++) {
			level.setCarrier(0, 10, z, snowyGrass, half);
			level.setCarrier(1, 10, z, deepSnow, threeQuarters);
		}

		SnowColumns grassCols = SnowColumns.about(level, new BlockPos(0, 10, 0), half, half);
		SnowColumns snowCols = SnowColumns.about(level, new BlockPos(1, 10, 0), threeQuarters, threeQuarters);

		// Shared boundary between x=3 of block 0 (0.5) and x=0 of block 1 (0.75) averages to 0.625 on both sides.
		float[] grassTops = grassCols.window();
		float[] snowTops = snowCols.window();
		assertEquals(0.625f, SnowSurface.corner(grassTops, 3, 1, 1), 1e-5f);
		assertEquals(0.625f, SnowSurface.corner(snowTops, 0, 1, 0), 1e-5f);
		assertTrue(SnowSurface.joins(grassTops, 3, 1, 4, 1));
		assertTrue(SnowSurface.joins(snowTops, 0, 1, -1, 1));
	}

	@Test
	void fullGroundBlockUnderSnowedCarrierAgreesWithCarrierAbove() {
		TestLevel level = new TestLevel();
		BlockState snowyGrass = grassCarrier.defaultBlockState().setValue(TerrainCarrierBlock.SNOW, true);
		// Upper block covers all columns on y=0 except corner (3, 3), exposing the full grass block below.
		long upperMask = 0xFFFFL & ~(1L << (3 + 4 * 3));
		level.set(0, 10, 0, Blocks.GRASS_BLOCK.defaultBlockState());
		level.setCarrier(0, 11, 0, snowyGrass, upperMask);

		assertTrue(SnowColumns.snowCovered(level, new BlockPos(0, 10, 0), Blocks.GRASS_BLOCK.defaultBlockState()));
		assertTrue(SnowColumns.fitted(level, new BlockPos(0, 10, 0), Blocks.GRASS_BLOCK.defaultBlockState()));

		SnowColumns lowerCols = SnowColumns.about(level, new BlockPos(0, 10, 0), QuarterMask.FULL, QuarterMask.FULL);
		SnowColumns upperCols = SnowColumns.about(level, new BlockPos(0, 11, 0), upperMask, upperMask);

		// Column (3, 3) is exposed at top = 1.0 in lower block (= 0.0 in upper block); (2, 3) is at 1.25 (= 0.25).
		assertEquals(1.0f, lowerCols.top(3, 3), 1e-5f);
		assertEquals(0.0f, upperCols.top(3, 3), 1e-5f);
		assertEquals(1.25f, lowerCols.top(2, 3), 1e-5f);
		assertEquals(0.25f, upperCols.top(2, 3), 1e-5f);

		// The shared corner between (2, 3) and (3, 3) agrees exactly (offset by 1 block in Y).
		float lowerCorner = SnowSurface.corner(lowerCols.window(), 3, 3, 0);
		float upperCorner = SnowSurface.corner(upperCols.window(), 2, 3, 1);
		assertEquals(lowerCorner - 1f, upperCorner, 1e-5f);
	}

	@Test
	void thinVanillaSnowLayerCoversGroundButNotNonGroundBlocks() {
		TestLevel level = new TestLevel();
		BlockState thinSnow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1);
		BlockState thickSnow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3);
		BlockState fullSnow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 8);

		level.set(0, 10, 0, Blocks.GRASS_BLOCK.defaultBlockState());
		level.set(0, 11, 0, thinSnow);
		assertTrue(SnowColumns.snowCovered(level, new BlockPos(0, 10, 0), Blocks.GRASS_BLOCK.defaultBlockState()));
		assertTrue(SnowColumns.fitted(level, new BlockPos(0, 10, 0), Blocks.GRASS_BLOCK.defaultBlockState()));

		level.set(1, 10, 0, Blocks.GRASS_BLOCK.defaultBlockState());
		level.set(1, 11, 0, thickSnow);
		assertFalse(SnowColumns.snowCovered(level, new BlockPos(1, 10, 0), Blocks.GRASS_BLOCK.defaultBlockState()));

		level.set(2, 10, 0, Blocks.OAK_PLANKS.defaultBlockState());
		level.set(2, 11, 0, thinSnow);
		assertFalse(SnowColumns.snowCovered(level, new BlockPos(2, 10, 0), Blocks.OAK_PLANKS.defaultBlockState()));
		assertFalse(SnowColumns.fitted(level, new BlockPos(2, 10, 0), Blocks.OAK_PLANKS.defaultBlockState()));

		assertTrue(SnowColumns.fullSnowLayer(fullSnow));
		assertTrue(SnowColumns.fitted(level, new BlockPos(3, 10, 0), fullSnow));
	}

	@Test
	void hybridSnowBlockFitsSnowColumnsAndPinsAgainstRockColumns() {
		TestLevel level = new TestLevel();
		long half = slabMask(2); // layers 0 and 1 filled
		// Left half (x < 2) is snow, right half (x >= 2) is stone in a hybrid snow block.
		long stoneCells = 0;
		for (int y = 0; y < 2; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 2; x < 4; x++) {
					stoneCells |= 1L << (x + 4 * z + 16 * y);
				}
			}
		}
		BlockState snowState = snowCarrier.defaultBlockState();
		level.setHybrid(0, 10, 0, snowState, half, stoneCells, HybridMaterials.STONE);
		level.setCarrier(-1, 10, 0, snowState, slabMask(3));

		long snowMask = SnowColumns.snowCells(level, new BlockPos(0, 10, 0), snowState, half);
		assertEquals(half & ~stoneCells, snowMask);

		SnowColumns ownCols = SnowColumns.about(level, new BlockPos(0, 10, 0), half, snowMask);
		SnowColumns neighborCols = SnowColumns.about(level, new BlockPos(-1, 10, 0), slabMask(3), slabMask(3));

		// Snow columns are finite, stone columns are NaN, and neighbor sees the exact same per-column result.
		assertEquals(0.5f, ownCols.top(0, 1), 1e-5f);
		assertEquals(0.5f, neighborCols.top(4, 1), 1e-5f);
		assertTrue(Float.isNaN(ownCols.top(2, 1)));
		assertTrue(Float.isNaN(neighborCols.top(6, 1)));
		// Snow column at x=0 smooths with neighbor at x=-1 (0.75); column x=1 pins against stone at x=2.
		assertEquals(0.625f, SnowSurface.corner(ownCols.window(), 0, 1, 0), 1e-5f);
		assertEquals(0.5f, SnowSurface.corner(ownCols.window(), 1, 1, 1), 1e-5f);
	}

	@Test
	void leafCarriersAndFloatingOverhangsDoNotBreakGroundSnow() {
		TestLevel level = new TestLevel();
		long half = slabMask(2);
		BlockState deepSnow = snowCarrier.defaultBlockState();
		level.setCarrier(0, 10, 0, deepSnow, half);
		level.setCarrier(0, 11, 0, leavesCarrier.defaultBlockState(), QuarterMask.FULL);
		// Solid stone overhang two blocks above, with open air at y=11 (leaves ignored).
		level.set(0, 12, 0, Blocks.STONE.defaultBlockState());

		SnowColumns colsAt10 = SnowColumns.about(level, new BlockPos(0, 10, 0), half, half);
		SnowColumns colsAt9 = SnowColumns.about(level, new BlockPos(0, 9, 0), QuarterMask.FULL, QuarterMask.FULL);

		// Both y=10 and y=9 agree that column (1, 1) is snow at y=10.5 (0.5 in y=10, 1.5 in y=9).
		assertEquals(0.5f, colsAt10.top(1, 1), 1e-5f);
		assertEquals(1.5f, colsAt9.top(1, 1), 1e-5f);
	}

	@Test
	void continuousSlopeRisingTwoBlocksStillReadsAbove() {
		TestLevel level = new TestLevel();
		BlockState deepSnow = snowCarrier.defaultBlockState();
		level.set(0, 10, 0, Blocks.SNOW_BLOCK.defaultBlockState());
		level.set(0, 11, 0, Blocks.SNOW_BLOCK.defaultBlockState());
		level.setCarrier(0, 12, 0, deepSnow, slabMask(1)); // top = 2.25 from y=10

		SnowColumns colsAt10 = SnowColumns.about(level, new BlockPos(0, 10, 0), QuarterMask.FULL, QuarterMask.FULL);
		assertEquals(2.25f, colsAt10.top(1, 1), 1e-5f);
	}

	@Test
	void windSlabTaggedBlockAndCarrierJoinSmoothSnowSurface() throws Exception {
		Block tagged = Blocks.PACKED_ICE;
		var holder = tagged.builtInRegistryHolder();
		Field tagsField = net.minecraft.core.Holder.Reference.class.getDeclaredField("tags");
		tagsField.setAccessible(true);
		Object previous = tagsField.get(holder);
		try {
			tagsField.set(holder, java.util.Set.of(DeepSnow.WIND_SLAB));
			assertTrue(SnowColumns.snow(tagged));
			TestLevel level = new TestLevel();
			long half = slabMask(2);
			long threeQuarters = slabMask(3);
			BlockState taggedState = firnCarrier.defaultBlockState();
			BlockState snowState = snowCarrier.defaultBlockState();
			for (int z = -1; z <= 1; z++) {
				level.setCarrier(0, 10, z, taggedState, half);
				level.setCarrier(1, 10, z, snowState, threeQuarters);
			}
			assertTrue(SnowColumns.fitted(level, new BlockPos(0, 10, 0), taggedState));
			assertEquals(half, SnowColumns.snowCells(level, new BlockPos(0, 10, 0), taggedState, half));

			SnowColumns firnCols = SnowColumns.about(level, new BlockPos(0, 10, 0), half, half);
			SnowColumns snowCols = SnowColumns.about(level, new BlockPos(1, 10, 0), threeQuarters, threeQuarters);
			assertEquals(0.625f, SnowSurface.corner(firnCols.window(), 3, 1, 1), 1e-5f);
			assertEquals(0.625f, SnowSurface.corner(snowCols.window(), 0, 1, 0), 1e-5f);
			assertTrue(SnowSurface.joins(firnCols.window(), 3, 1, 4, 1));
		} finally {
			tagsField.set(holder, previous);
		}
	}
}
