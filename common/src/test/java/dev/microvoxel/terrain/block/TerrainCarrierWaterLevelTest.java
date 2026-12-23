package dev.microvoxel.terrain.block;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainCarrierWaterLevelTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void waterLevelPropertyAndFluidStatesCoverSourceAndAllSlopedFlowingLevels() {
		assertEquals(8, TerrainCarrierBlock.WATER_LEVEL.getPossibleValues().size());
		assertTrue(TerrainCarrierBlock.WATER_LEVEL.getPossibleValues().contains(0));
		assertTrue(TerrainCarrierBlock.WATER_LEVEL.getPossibleValues().contains(7));

		FluidState source = TerrainCarrierBlock.waterFluid(0);
		assertTrue(source.isSource());
		assertEquals(Fluids.WATER, source.getType());

		for (int lvl = 1; lvl <= 7; lvl++) {
			FluidState sloped = TerrainCarrierBlock.waterFluid(lvl);
			assertFalse(sloped.isEmpty());
			assertFalse(sloped.isSource());
			assertEquals(Fluids.FLOWING_WATER, sloped.getType());
			assertEquals(8 - lvl, sloped.getAmount());
		}
	}
}
