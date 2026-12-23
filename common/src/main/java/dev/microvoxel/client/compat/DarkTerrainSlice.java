package dev.microvoxel.client.compat;

import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import org.jetbrains.annotations.Nullable;

/** Implemented on Sodium's {@code LevelSlice} for zero-overhead section snapshot access and safe DarkTerrain commit. */
public interface DarkTerrainSlice {
	void microvoxel$completeDark();

	/** Returns the captured snapshot for relative section offset (rx, ry, rz) in [-1..1]^3, or null if out of bounds. */
	@Nullable TerrainSectionSnapshot microvoxel$relativeSection(int rx, int ry, int rz);

	@Nullable DarkTerrain.Section microvoxel$darkSection();
}
