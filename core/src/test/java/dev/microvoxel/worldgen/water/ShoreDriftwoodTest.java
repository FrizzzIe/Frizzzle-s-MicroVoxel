package dev.microvoxel.worldgen.water;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShoreDriftwoodTest {
	@Test void sparseCandidatesStayWithinTheirChunkIncludingNegativeCoordinates() {
		int count = 0;
		for (int z = -40; z <= 40; z++) for (int x = -40; x <= 40; x++) {
			var log = ShoreDriftwood.candidate(8675309, x, z);
			assertEquals(log, ShoreDriftwood.candidate(8675309, x, z));
			if (log == null) continue;
			count++;
			double reach = log.length() * 0.5 + 1;
			assertEquals((int) Math.floor(log.x() - reach) >> 4, (int) Math.floor(log.x() + reach) >> 4);
			assertEquals((int) Math.floor(log.z() - reach) >> 4, (int) Math.floor(log.z() + reach) >> 4);
		}
		assertTrue(count > 1000 && count < 2500, "Driftwood has become a carpet or disappeared");
	}

	@Test void rigidLogHasWoodOnBothSidesOfTheSandLineAndDoesNotFollowAHollow() {
		var log = new ShoreDriftwood.Log(8, 8, 1, 0, 5, 0.5, false);
		int buried = 0, exposed = 0;
		for (int z = 7; z <= 8; z++) for (int x = 5; x <= 10; x++) {
			buried += Long.bitCount(log.mask(x, 63, z, 64.1, 64.4));
			exposed += Long.bitCount(log.mask(x, 64, z, 64.1, 64.4));
			assertEquals(0, log.mask(x, 66, z, 64.1, 64.4));
		}
		assertTrue(buried > 20 && exposed > 80);
		assertEquals(0, log.mask(12, 64, 8, 64.1, 64.4));
	}
}
