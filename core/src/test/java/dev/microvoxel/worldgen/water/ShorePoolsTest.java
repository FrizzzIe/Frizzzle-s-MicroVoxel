package dev.microvoxel.worldgen.water;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShorePoolsTest {
	@Test void basinsHaveWaterDepthAndAnIntactDryRim() {
		var pool = new ShorePools.Pool(0, 0, 3, 2, 1, 0);
		assertEquals(62.45, pool.height(64.5, 0, 0, 63), 1e-12);
		assertTrue(pool.height(64.5, 1.5, 0, 63) < 63, "No useful shallow water area");
		assertTrue(pool.height(64.5, 2.8, 0, 63) > 64, "Rim was cut through");
		assertEquals(64.5, pool.height(64.5, 3, 0, 63), 1e-12);
		assertEquals(64.5, pool.height(64.5, 0, 2, 63), 1e-12);
		assertEquals(64.5, pool.height(64.5, 10, 10, 63), 1e-12);
	}

	@Test void basinEdgesAndChunkBoundariesAreContinuous() {
		var pool = new ShorePools.Pool(-16, 16, 3, 2, 1, 0);
		for (double z = 14; z <= 18; z += 0.125) {
			assertEquals(pool.height(64.5, -16 - 1e-5, z, 63), pool.height(64.5, -16 + 1e-5, z, 63), 1e-4);
		}
		assertEquals(pool.height(64.5, -13 - 1e-5, 16, 63), pool.height(64.5, -13 + 1e-5, 16, 63), 1e-8);
	}

	@Test void candidatesAreSparseSeededAndHaveRoomForTheirRims() {
		int count = 0, seedDifferences = 0;
		for (int z = -10; z < 10; z++) for (int x = -10; x < 10; x++) {
			var pool = ShorePools.candidate(8675309, x, z);
			assertEquals(pool, ShorePools.candidate(8675309, x, z));
			if (!java.util.Objects.equals(pool, ShorePools.candidate(42, x, z))) seedDifferences++;
			if (pool == null) continue;
			count++;
			assertTrue(pool.x() - ShorePools.REACH > x * ShorePools.CELL);
			assertTrue(pool.x() + ShorePools.REACH < (x + 1) * ShorePools.CELL);
			assertTrue(pool.z() - ShorePools.REACH > z * ShorePools.CELL);
			assertTrue(pool.z() + ShorePools.REACH < (z + 1) * ShorePools.CELL);
		}
		assertTrue(count > 100 && count < 200, "Pools cover too much or too little of the coast");
		assertTrue(seedDifferences > 150);
	}
}
