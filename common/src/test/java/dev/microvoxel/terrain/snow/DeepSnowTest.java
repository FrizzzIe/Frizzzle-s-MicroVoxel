package dev.microvoxel.terrain.snow;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DeepSnowTest {
	@Test
	void aColumnsTopIsItsHighestSolidCell() {
		assertEquals(-1, DeepSnow.top(0, 1, 2));
		assertEquals(3, DeepSnow.top(-1L, 3, 3));
		long cells = DeepSnow.bit(1, 0, 2) | DeepSnow.bit(1, 2, 2) | DeepSnow.bit(2, 3, 2);
		assertEquals(2, DeepSnow.top(cells, 1, 2));
		assertEquals(3, DeepSnow.top(cells, 2, 2));
		assertEquals(-1, DeepSnow.top(cells, 2, 1));
	}
}
