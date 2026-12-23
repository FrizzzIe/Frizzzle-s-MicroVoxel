package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SnowTrenchesTest {
	@Test
	void aTrenchIsDeepInTheMiddleAndGoesSmoothlyUpToALowHeapAlongIt() {
		double deep = 0.4, lip = 0.04;
		assertEquals(deep, SnowTrenches.shape(0, deep, lip), 1.0E-9);
		assertEquals(deep, SnowTrenches.shape(0.3, deep, lip), 1.0E-9);
		double last = deep;
		for (double out = 0.3; out <= 1; out += 0.01) {
			double now = SnowTrenches.shape(out, deep, lip);
			assertTrue(now <= last + 1.0E-9, "goes up the wall at " + out);
			assertTrue(last - now < 0.03, "smoothly at " + out);
			last = now;
		}
		assertEquals(0, SnowTrenches.shape(1, deep, lip), 1.0E-9);
		assertEquals(-lip, SnowTrenches.shape(1.25, deep, lip), 1.0E-9);
		assertEquals(0, SnowTrenches.shape(1.5, deep, lip), 1.0E-9);
		assertEquals(0, SnowTrenches.shape(3, deep, lip), 1.0E-9);
	}
}
