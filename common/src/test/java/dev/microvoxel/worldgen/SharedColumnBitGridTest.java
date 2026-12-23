package dev.microvoxel.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

final class SharedColumnBitGridTest {
	@Test
	void bitCellPacksAndUnpacksAllFourKindsAcrossNegativeCoordsAndMultiWordHeights() {
		int width = 4, minY = -64, height = 144;
		int[] kinds = new int[width * width * height];
		Random rng = new Random(0xB17C311L);
		for (int i = 0; i < kinds.length; i++) {
			kinds[i] = rng.nextInt(4);
		}
		SharedColumnBitGrid.BitCell cell = SharedColumnBitGrid.fromKinds(width, minY, height, kinds);
		assertTrue(cell.covers(-64, 80));
		assertTrue(cell.covers(-32, 64));
		assertFalse(cell.covers(-72, 64));
		assertFalse(cell.covers(0, 81));

		// Verify across both negative and positive cell-aligned world coordinates
		int[] origins = { -1024, -4, 0, 128 };
		for (int ox : origins) {
			for (int oz : origins) {
				for (int dx = 0; dx < width; dx++) {
					for (int dz = 0; dz < width; dz++) {
						int base = (dx * width + dz) * height;
						for (int ly = 0; ly < height; ly++) {
							assertEquals(kinds[base + ly], cell.kind(ox + dx, minY + ly, oz + dz));
						}
						// Out-of-bounds Y returns KIND_AIR
						assertEquals(SharedColumnBitGrid.KIND_AIR, cell.kind(ox + dx, minY - 1, oz + dz));
						assertEquals(SharedColumnBitGrid.KIND_AIR, cell.kind(ox + dx, minY + height, oz + dz));
					}
				}
			}
		}
	}

	@Test
	void packKeyDistinguishesCoordsAndVerticalBands() {
		long k1 = SharedColumnBitGrid.packKey(-123, 456, -8, 18);
		long k2 = SharedColumnBitGrid.packKey(-123, 456, -8, 19);
		long k3 = SharedColumnBitGrid.packKey(-123, 457, -8, 18);
		long k4 = SharedColumnBitGrid.packKey(123, 456, -8, 18);
		assertNotEquals(k1, k2);
		assertNotEquals(k1, k3);
		assertNotEquals(k1, k4);
		for (int i = -100; i < 100; i++) {
			int shard = SharedColumnBitGrid.shardIndex(i, -i * 3);
			assertTrue(shard >= 0 && shard < 64);
		}
	}
}
