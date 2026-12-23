package dev.microvoxel.worldgen.water;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BankInletsTest {
	@Test void wetMouthWidensAndTheChannelRisesIntoADryTail() {
		var inlet = new BankInlets.Inlet(0, 0, 1, 0, 4, 1.3, 0);
		assertTrue(inlet.height(64, 0, 0, 63) < 63);
		assertTrue(inlet.weight(0.5, 0.9) > 0);
		assertEquals(0, inlet.weight(3, 0.9));
		assertTrue(inlet.height(64, 3, 0, 63) > 63);
		assertEquals(64, inlet.height(64, 4, 0, 63));
		assertEquals(64, inlet.height(64, -0.75, 0, 63));
	}

	@Test void neverRaisesLandOrCutsAnUnboundedTrench() {
		var inlet = new BankInlets.Inlet(0, 0, 0, -1, 5, 1.2, 0.3);
		for (int level : new int[] { -40, 63, 130 }) for (double h = level - 2; h <= level + 5; h += 0.25)
			for (double z = -6; z <= 1; z += 0.125) for (double x = -2; x <= 2; x += 0.125) {
				double shaped = inlet.height(h, x, z, level);
				assertTrue(shaped <= h + 1e-12 && shaped >= h - 1.25 - 1e-12);
			}
	}

	@Test void negativeChunkBoundaryAndCompactEdgesAreContinuous() {
		var inlet = new BankInlets.Inlet(-18, 16, 1, 0, 4, 1.3, -0.3);
		for (double z = 14; z <= 18; z += 0.125)
			assertEquals(inlet.height(64, -16 - 1e-5, z, 63), inlet.height(64, -16 + 1e-5, z, 63), 1e-4);
		assertEquals(inlet.height(64, -14 - 1e-5, 16, 63), inlet.height(64, -14 + 1e-5, 16, 63), 1e-8);
	}

	@Test void anchorsLeaveRoomForTheWholeMouthAndVaryWithSeed() {
		int count = 0, differences = 0;
		for (int z = -10; z < 10; z++) for (int x = -10; x < 10; x++) {
			var anchor = BankInlets.candidate(8675309, x, z);
			assertEquals(anchor, BankInlets.candidate(8675309, x, z));
			if (!java.util.Objects.equals(anchor, BankInlets.candidate(42, x, z))) differences++;
			if (anchor == null) continue;
			count++;
			assertTrue(anchor.x() - 6 > x * BankInlets.CELL && anchor.x() + 6 < (x + 1) * BankInlets.CELL);
			assertTrue(anchor.z() - 6 > z * BankInlets.CELL && anchor.z() + 6 < (z + 1) * BankInlets.CELL);
		}
		assertTrue(count > 65 && count < 150);
		assertTrue(differences > 120);
	}
}
