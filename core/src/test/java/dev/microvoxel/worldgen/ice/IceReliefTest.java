package dev.microvoxel.worldgen.ice;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class IceReliefTest {
	@Test void seaIceRetainsHalfItsThicknessAndMostOfItsFlatSurface() {
		IceRelief relief = new IceRelief(8675309);
		int cracked = 0, flat = 0;
		for (int x = -128; x < 128; x++) for (int z = -32; z < 32; z++) {
			double cut = relief.cutDepth(x + 0.125, z + 0.125, true, false);
			assertTrue(cut >= 0 && cut < 0.5);
			if (cut > 0.125) cracked++; else flat++;
		}
		assertTrue(cracked > 100);
		assertTrue(flat > cracked * 8);
	}

	@Test void icebergFracturesAreDeeperThanSeaIceAndWindRibsStayShallow() {
		IceRelief relief = new IceRelief(42);
		double deepest = 0;
		// Finite local fracture clusters leave intact areas; cover several clusters before
		// requiring a deep fracture instead of assuming one crosses the 16x16 origin patch.
		for (int x = -128; x < 128; x++) for (int z = -128; z < 128; z++) {
			double wx = x * 0.5, wz = z * 0.5;
			double ice = relief.cutDepth(wx, wz, false, false);
			deepest = Math.max(deepest, ice);
			assertTrue(ice >= relief.cutDepth(wx, wz, true, false));
			if (relief.crackDistance(wx, wz) > 1) {
				double snow = relief.cutDepth(wx, wz, false, true);
				assertTrue(snow >= 0.12 && snow <= 0.5);
			}
		}
		assertTrue(deepest > 2);
	}

	@Test void fieldsAreContinuousAtPositiveAndNegativeChunkBoundaries() {
		IceRelief relief = new IceRelief(123);
		for (int boundary : new int[] {-32, -16, 0, 16, 32}) for (int z = -20; z < 20; z++) {
			assertEquals(relief.crackDistance(boundary - 1e-7, z), relief.crackDistance(boundary + 1e-7, z), 1e-5);
			assertEquals(relief.cutDepth(boundary - 1e-7, z, false, true), relief.cutDepth(boundary + 1e-7, z, false, true), 1e-5);
		}
	}

	@Test void waterlineErosionDoesNotEatTheKeelOrHighSnowCap() {
		IceRelief relief = new IceRelief(123);
		assertTrue(relief.waterline(62.7, 63) > 0.25);
		assertTrue(relief.waterline(60, 63) < 1e-4);
		assertTrue(relief.waterline(66, 63) < 1e-4);
	}

	@Test void fragmentsNeedAnIceNeighborAndStayThinAndSparse() {
		IceRelief relief = new IceRelief(8675309);
		int fragments = 0, empty = 0, patches = 0;
		for (int x = -64; x < 64; x++) for (int z = -32; z < 32; z++) {
			assertEquals(0, relief.fragments(x, z, 0));
			long mask = relief.fragments(x, z, 1);
			assertEquals(0, mask & 0xFFFFFFFFFFFFL, "Fragments are only a quarter block thick");
			assertTrue(Long.bitCount(mask) <= 8, "A fragment must stay beside its ice neighbor");
			if (mask == 0) empty++; else fragments++;
			if (relief.snowPatch(x, z)) {
				patches++;
				assertTrue(relief.crackDistance(x, z) > 0.8, "Drifts must not fill the fracture lines");
			}
		}
		assertTrue(fragments > 20 && empty > fragments * 4);
		assertTrue(patches > 100 && patches < 4096);
	}
}
