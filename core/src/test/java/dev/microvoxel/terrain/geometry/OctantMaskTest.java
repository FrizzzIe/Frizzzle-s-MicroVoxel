package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OctantMaskTest {
	@Test
	void columnsAreReadOffTheLowerOctants() {
		assertEquals(0x33, OctantMask.occupied(0x33));
		assertEquals(0, OctantMask.whole(0x33));
		assertEquals(0x22, OctantMask.whole(0xBB));
		assertEquals(0x33, OctantMask.occupied(0xBB));
		assertEquals(0x33, OctantMask.whole(0xFF));
		// A ceiling occupies its column without resting on anything.
		assertEquals(0x01, OctantMask.occupied(0x04));
		assertEquals(0x01, OctantMask.whole(0x04));
	}

	@Test
	void heightFieldsHaveNothingOpenUnderAnOctant() {
		for (int mask = 0; mask <= OctantMask.FULL; mask++) {
			boolean expected = true;
			for (int column : new int[] { 0, 1, 4, 5 }) {
				expected &= (mask & 1 << column) != 0 || (mask & 1 << (column + 2)) == 0;
			}
			assertEquals(expected, OctantMask.isHeightField(mask), Integer.toHexString(mask));
		}
		assertFalse(OctantMask.isHeightField(0x04));
	}

	@Test
	void halfColumnsWithNothingUnderThemAreTakenAway() {
		assertEquals(0, OctantMask.resting(0x33, 0));
		assertEquals(0x33, OctantMask.resting(0x33, 0x33));
		assertEquals(0x22, OctantMask.resting(0x33, 0x22));
		// Whole columns stay as the roof they are.
		assertEquals(0xAA, OctantMask.resting(0xBB, 0));
		assertEquals(0xBB, OctantMask.resting(0xBB, 0x11));
		assertEquals(0xFF, OctantMask.resting(0xFF, 0));
		// Shapes that are not height fields are left alone.
		assertEquals(0x0C, OctantMask.resting(0x0C, 0));
		for (int mask = 0; mask <= OctantMask.FULL; mask++) {
			assertEquals(mask, OctantMask.resting(mask, OctantMask.LOWER));
			int rest = OctantMask.resting(mask, 0);
			assertEquals(0, rest & ~mask);
			assertEquals(OctantMask.whole(mask), OctantMask.whole(rest));
			if (OctantMask.isHeightField(mask)) {
				assertEquals(OctantMask.whole(rest), OctantMask.occupied(rest));
			}
		}
	}
}
