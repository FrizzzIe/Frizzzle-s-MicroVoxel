package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;

import dev.microvoxel.api.MicrovoxelApi;
import dev.microvoxel.api.MicrovoxelTerrain;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainApiTest {
	private static TerrainCarrierBlock stoneCarrier;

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
			stoneCarrier = new TerrainCarrierBlock(Blocks.STONE);
		} finally {
			intrusive.set(BuiltInRegistries.BLOCK, previous);
			frozen.setBoolean(BuiltInRegistries.BLOCK, wasFrozen);
		}
	}

	@Test
	void theApiNumbersCellsAsTheStorageDoes() {
		for (int y = 0; y < MicrovoxelTerrain.CELLS; y++)
			for (int z = 0; z < MicrovoxelTerrain.CELLS; z++)
				for (int x = 0; x < MicrovoxelTerrain.CELLS; x++)
					assertEquals(QuarterMask.index(x, y, z), MicrovoxelTerrain.cell(x, y, z));
		assertEquals(QuarterMask.FULL, MicrovoxelTerrain.ALL);
		assertEquals(1, MicrovoxelApi.VERSION);
	}

	@Test
	void carrierAndSnowCoveredApiMethodsWorkOnDefaultAndTerrainApi() {
		BlockState bare = stoneCarrier.defaultBlockState();
		BlockState snowy = bare.setValue(TerrainCarrierBlock.SNOW, true);
		BlockState vanilla = Blocks.STONE.defaultBlockState();

		MicrovoxelTerrain stub = new MicrovoxelTerrain() {
			@Override public boolean isTerrain(BlockGetter level, BlockPos pos) { return false; }
			@Override public long cells(BlockGetter level, BlockPos pos) { return 0; }
			@Override public Block material(BlockGetter level, BlockPos pos) { return null; }
		};
		assertFalse(stub.isCarrier(bare));
		assertFalse(stub.isSnowCovered(snowy));

		TerrainApi api = new TerrainApi();
		assertFalse(api.isCarrier(vanilla));
		assertFalse(api.isSnowCovered(vanilla));
		assertTrue(api.isCarrier(bare));
		assertFalse(api.isSnowCovered(bare));
		assertTrue(api.isCarrier(snowy));
		assertTrue(api.isSnowCovered(snowy));
	}

	@Test
	void customModelPredicateAndCarrierRegistrarHooksWork() {
		BlockPos targetPos = new BlockPos(12, 64, -8);
		assertFalse(MicrovoxelApi.needsCustomModel(Blocks.STONE.defaultBlockState(), targetPos));
		MicrovoxelApi.registerCustomModelPredicate((state, pos) -> state.is(Blocks.COAL_BLOCK) && pos.equals(targetPos));
		assertTrue(MicrovoxelApi.needsCustomModel(Blocks.COAL_BLOCK.defaultBlockState(), targetPos));
		assertFalse(MicrovoxelApi.needsCustomModel(Blocks.COAL_BLOCK.defaultBlockState(), BlockPos.ZERO));
		assertFalse(MicrovoxelApi.needsCustomModel(Blocks.STONE.defaultBlockState(), targetPos));

		ResourceLocation testId = ResourceLocation.parse("test:terrain_dummy");
		try {
			MicrovoxelApi.provideCarrierRegistrar((id, base, drop) -> {
				assertEquals(testId, id);
				assertSame(Blocks.GRANITE, base);
				assertSame(Blocks.COBBLESTONE, drop);
				return Blocks.DEEPSLATE;
			});
			assertSame(Blocks.DEEPSLATE, MicrovoxelApi.registerCarrier(testId, Blocks.GRANITE, Blocks.COBBLESTONE));
		} finally {
			MicrovoxelApi.provideCarrierRegistrar(OctantBlocks::registerExternalCarrier);
		}
	}
}
