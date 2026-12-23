package dev.microvoxel.worldgen.nether;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class BasaltColumnsTest {
	@Test
	void hexagonsAreAboutAsWideAsTheyAreApart() {
		Map<Long, int[]> bounds = new HashMap<>();
		for (int x = -200; x < 200; x++) {
			for (int z = -200; z < 200; z++) {
				int[] b = bounds.computeIfAbsent(BasaltColumns.hexagon(x, z), k -> new int[] { 200, -200, 200, -200 });
				b[0] = Math.min(b[0], x);
				b[1] = Math.max(b[1], x);
				b[2] = Math.min(b[2], z);
				b[3] = Math.max(b[3], z);
			}
		}
		for (int[] b : bounds.values()) {
			if (b[0] == -200 || b[1] == 199 || b[2] == -200 || b[3] == 199) continue;
			assertTrue(b[1] - b[0] <= 12 && b[3] - b[2] <= 12, "a hexagon is too wide");
			assertTrue(b[1] - b[0] >= 6 && b[3] - b[2] >= 6, "a hexagon is too narrow");
		}
	}

	@Test
	void columnsRiseLittleAndHaveJoints() {
		int[] counts = new int[4];
		for (int x = -100; x < 100; x++) {
			for (int z = -100; z < 100; z++) {
				int d = BasaltColumns.offset(42, x, z);
				assertTrue(d >= 0 && d <= 3);
				counts[d]++;
			}
		}
		for (int count : counts) assertTrue(count > 0);
	}

	@Test
	void theSameSeedHasTheSameColumns() {
		for (int i = 0; i < 1000; i++) {
			assertEquals(BasaltColumns.offset(7, i * 13, -i * 7), BasaltColumns.offset(7, i * 13, -i * 7));
		}
	}
}
