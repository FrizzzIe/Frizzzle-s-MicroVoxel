package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.microvoxel.api.MicrovoxelTerrain;
import dev.microvoxel.terrain.geometry.QuarterMask;
import org.junit.jupiter.api.Test;

class TerrainApiTest {
	@Test
	void theApiNumbersCellsAsTheStorageDoes() {
		for (int y = 0; y < MicrovoxelTerrain.CELLS; y++)
			for (int z = 0; z < MicrovoxelTerrain.CELLS; z++)
				for (int x = 0; x < MicrovoxelTerrain.CELLS; x++)
					assertEquals(QuarterMask.index(x, y, z), MicrovoxelTerrain.cell(x, y, z));
		assertEquals(QuarterMask.FULL, MicrovoxelTerrain.ALL);
	}
}
