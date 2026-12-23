package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class QuarterSupportTest {
	@Test
	void eachMicrocolumnUsesItsHighestOccupiedCellIncludingSuspendedAndSignedBits() {
		for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) for (int column = 0; column < 16; column++) {
			long mask = 0;
			for (int y = 0; y < 4; y++) if ((column & 1 << y) != 0) mask |= 1L << QuarterMask.index(x, y, z);
			double expected = (32 - Integer.numberOfLeadingZeros(column)) * 0.25;
			assertEquals(expected, QuarterSupport.heightAt(mask, (x + 0.5) / 4, (z + 0.5) / 4));
			assertEquals(0, QuarterSupport.heightAt(mask, ((x + 1) % 4 + 0.5) / 4, (z + 0.5) / 4));
		}
	}

	@Test
	void rootsOnEdgesTouchAdjacentColumnsWhileVoidsProvideNoSupport() {
		long mask = 1L << QuarterMask.index(1, 1, 1) | 1L << QuarterMask.index(2, 2, 1) | 1L << QuarterMask.index(1, 0, 2);
		assertEquals(0.75, QuarterSupport.heightAt(mask, 0.5, 0.5));
		assertEquals(0.5, QuarterSupport.heightAt(mask, 0.5 - 1e-6, 0.5 - 1e-6));
		assertEquals(0.75, QuarterSupport.heightAt(mask, 0.5 + 1e-6, 0.5 - 1e-6));
		assertEquals(0, QuarterSupport.heightAt(mask, 0.5 + 1e-6, 0.5 + 1e-6));
		assertEquals(1, QuarterSupport.heightAt(Long.MIN_VALUE, 1, 1));
		assertEquals(0, QuarterSupport.heightAt(0, 0.5, 0.5));
		assertEquals(1, QuarterSupport.heightAt(QuarterMask.FULL, 0, 0));
	}

	@Test
	void invalidCoordinatesAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> QuarterSupport.heightAt(1, Double.NaN, 0.5));
		assertThrows(IllegalArgumentException.class, () -> QuarterSupport.heightAt(1, 0.5, Double.POSITIVE_INFINITY));
	}
}
