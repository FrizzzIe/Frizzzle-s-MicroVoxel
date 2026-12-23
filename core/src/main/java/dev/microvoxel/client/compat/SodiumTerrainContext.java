package dev.microvoxel.client.compat;

import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;

/** Read-only snapshots owned by one Sodium mesh build, independent of the live client world. */
public interface SodiumTerrainContext {
	TerrainSectionSnapshot microvoxel$terrainSection(int index);
}
