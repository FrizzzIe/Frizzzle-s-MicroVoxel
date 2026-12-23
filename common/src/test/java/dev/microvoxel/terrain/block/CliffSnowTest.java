package dev.microvoxel.terrain.block;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CliffSnowTest {
	@Test
	void broadBenchesAndGentleCapsKeepSnow() {
		assertTrue(CliffSnow.retains((x, z) -> 80));
		assertTrue(CliffSnow.retains((x, z) -> 80 + 0.4 * x + 0.2 * z));
		assertTrue(CliffSnow.retains((x, z) -> 80 + Math.floor(x * 2) * 0.25));
	}

	@Test
	void steepFacesAndNarrowStairTreadsDoNotKeepSnow() {
		assertFalse(CliffSnow.retains((x, z) -> 80 + 2 * x));
		assertFalse(CliffSnow.retains((x, z) -> 80 + Math.floor(z * 4) * 0.5));
		assertFalse(CliffSnow.retains((x, z) -> Math.abs(x) < 1 ? 80 : 74));
		assertFalse(CliffSnow.retains((x, z) -> 80 + 1.2 * x + 1.2 * z));
	}
}
