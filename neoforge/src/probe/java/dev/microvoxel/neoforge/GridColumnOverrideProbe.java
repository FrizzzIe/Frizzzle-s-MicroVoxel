package dev.microvoxel.neoforge;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.worldgen.BaseColumnGrid;
import dev.microvoxel.worldgen.water.WaterCaveConnections;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/** NeoForge permits custom noise-generator subclasses; Fabric keeps the vanilla class final. */
public final class GridColumnOverrideProbe {
    public static void check(ServerLevel level, NoiseBasedChunkGenerator generator) {
        var height = WaterCaveConnections.columnHeight(generator, level, level.getSeaLevel());
        int width = generator.generatorSettings().value().noiseSettings().getCellWidth();
		var custom = new NoiseBasedChunkGenerator(generator.getBiomeSource(), generator.generatorSettings()) {
			@Override public net.minecraft.world.level.NoiseColumn getBaseColumn(int px, int pz,
					net.minecraft.world.level.LevelHeightAccessor bounds, net.minecraft.world.level.levelgen.RandomState random) {
				var states = new net.minecraft.world.level.block.state.BlockState[bounds.getHeight()];
				java.util.Arrays.fill(states, Math.floorMod(px + pz, 2) == 0
						? net.minecraft.world.level.block.Blocks.WATER.defaultBlockState() : net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
				return new net.minecraft.world.level.NoiseColumn(bounds.getMinBuildHeight(), states);
			}
		};
		var customGrid = new BaseColumnGrid(custom, level.getChunkSource().randomState(), height, -1, 0);
		for (int px = -width; px < 0; px++) for (int pz = 0; pz < width; pz++) {
			if (customGrid.column(px, pz).getBlock(height.getMinBuildHeight()) !=
					custom.getBaseColumn(px, pz, height, level.getChunkSource().randomState()).getBlock(height.getMinBuildHeight())) {
				throw new AssertionError("Custom generator base-column override bypassed");
			}
		}
		Microvoxel.LOGGER.info("[grid-column-probe] PASS customGeneratorOverride=true");
    }
}
