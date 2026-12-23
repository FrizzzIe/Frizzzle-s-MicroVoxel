package dev.microvoxel.worldgen;

import dev.microvoxel.config.TerrainSettings;

/** Exposes shared {@link PreliminarySurfaceCache} and {@link CornerSliceCache} bound to a {@link net.minecraft.world.level.levelgen.RandomState}. */
public interface PreliminarySurfaceAccess {
	PreliminarySurfaceCache microvoxel$preliminaryCache(
			int minY, int height, int cellHeight, boolean eroded, TerrainSettings settings);

	CornerSliceCache microvoxel$cornerSliceCache(
			int fullMinY, int fullHeight, int cellWidth, int cellHeight,
			boolean eroded, int seaLevel, TerrainSettings settings);
}
