package dev.microvoxel.client.net;

import static org.junit.jupiter.api.Assertions.*;

import dev.microvoxel.mixin.client.PredictedStateMixin;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import org.junit.jupiter.api.Test;

class TerrainPredictionStateTest {
	private static TerrainFine fine(long layer0) {
		long[] layers = new long[TerrainFine.SIZE];
		layers[0] = layer0;
		TerrainFine built = TerrainFine.of(layers);
		assertNotNull(built);
		return built;
	}

	@Test
	void firstRetainWinsAndUpdateOverwritesFullGeometryTuple() {
		TerrainPredictedState state = new PredictedStateMixin();
		assertThrows(IllegalStateException.class, state::microvoxel$geometry);
		assertThrows(IllegalStateException.class, state::microvoxel$fine);
		assertThrows(IllegalStateException.class, state::microvoxel$hybrid);

		long mask1 = 0b11L;
		TerrainFine fine1 = fine(1L | (0x3L << 2));
		TerrainHybrid hybrid1 = new TerrainHybrid(0b01L, 3);

		// First retain snapshots pre-prediction authoritative geometry.
		state.microvoxel$retain(mask1, fine1, hybrid1);
		assertEquals(mask1, state.microvoxel$geometry());
		assertEquals(fine1, state.microvoxel$fine());
		assertEquals(hybrid1, state.microvoxel$hybrid());

		// Subsequent retain during the same prediction sequence must NOT overwrite the pre-prediction snapshot.
		long mask2 = 0b1111L;
		TerrainFine fine2 = fine(0x3L | (1L << 2));
		TerrainHybrid hybrid2 = new TerrainHybrid(0b10L, 5);
		state.microvoxel$retain(mask2, fine2, hybrid2);
		assertEquals(mask1, state.microvoxel$geometry());
		assertEquals(fine1, state.microvoxel$fine());
		assertEquals(hybrid1, state.microvoxel$hybrid());

		// Server authoritative update arriving mid-prediction MUST overwrite (mask, fine, hybrid).
		state.microvoxel$update(mask1, fine2, hybrid2);
		assertEquals(mask1, state.microvoxel$geometry());
		assertEquals(fine2, state.microvoxel$fine());
		assertEquals(hybrid2, state.microvoxel$hybrid());

		// Clearing to non-carrier mask == 0 clears fine and hybrid as well.
		state.microvoxel$update(0L, fine2, hybrid2);
		assertEquals(0L, state.microvoxel$geometry());
		assertNull(state.microvoxel$fine());
		assertNull(state.microvoxel$hybrid());
	}

	@Test
	void geometryChangedDetectsMaskFineAndHybridDeltasIndependently() {
		long mask = 0b11L;
		TerrainFine fineA = fine(1L | (0x3L << 2));
		TerrainFine fineACopy = fine(1L | (0x3L << 2));
		TerrainFine fineB = fine(0x3L | (1L << 2));
		TerrainHybrid hybridA = new TerrainHybrid(0b01L, 3);
		TerrainHybrid hybridACopy = new TerrainHybrid(0b01L, 3);
		TerrainHybrid hybridB = new TerrainHybrid(0b01L, 4);

		assertFalse(TerrainClientUpdates.geometryChanged(mask, fineA, hybridA, mask, fineACopy, hybridACopy));
		assertFalse(TerrainClientUpdates.geometryChanged(0L, null, null, 0L, null, null));

		// Only mask differs
		assertTrue(TerrainClientUpdates.geometryChanged(mask, null, null, 0b111L, null, null));
		// Only fine differs (same mask & hybrid)
		assertTrue(TerrainClientUpdates.geometryChanged(mask, fineA, hybridA, mask, fineB, hybridA));
		assertTrue(TerrainClientUpdates.geometryChanged(mask, fineA, hybridA, mask, null, hybridA));
		assertTrue(TerrainClientUpdates.geometryChanged(mask, null, hybridA, mask, fineA, hybridA));
		// Only hybrid differs (same mask & fine)
		assertTrue(TerrainClientUpdates.geometryChanged(mask, fineA, hybridA, mask, fineA, hybridB));
		assertTrue(TerrainClientUpdates.geometryChanged(mask, fineA, hybridA, mask, fineA, null));
		assertTrue(TerrainClientUpdates.geometryChanged(mask, fineA, null, mask, fineA, hybridA));
	}
}
