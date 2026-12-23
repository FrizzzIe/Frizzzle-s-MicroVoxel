package dev.microvoxel.client.compat;

import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;

/** Added to Sodium's cloned section; the reference is frozen with its block palette. */
public interface SodiumTerrainSection {
	TerrainSectionSnapshot microvoxel$terrainSnapshot();
}
