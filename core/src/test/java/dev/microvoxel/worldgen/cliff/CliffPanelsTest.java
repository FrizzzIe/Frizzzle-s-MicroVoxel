package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CliffPanelsTest {
	private static CliffPanels panels(long seed, CliffEnvelope.Density density) {
		return new CliffPanels(seed, new CliffEnvelope(density, 4, 8), new CliffGeology(seed, CliffGeology.Kind.GRANITE));
	}

	@Test
	void allFacetOrientationsReproduceAPlaneAndItsNormal() {
		CliffPanels panels = panels(42, (x, y, z) -> -2 * x - 0.4 * y + 0.7 * z);
		for (int i = -200; i <= 200; i++) {
			double x = i * 0.87, y = 111 + i * 0.317, z = -27 + i * 0.631;
			CliffPanels.Field field = panels.field(x, y, z);
			assertEquals(-2 * x - 0.4 * y + 0.7 * z, field.value(), 1.0E-9);
			assertEquals(-2, field.x(), 1.0E-9);
			assertEquals(-0.4, field.y(), 1.0E-9);
			assertEquals(0.7, field.z(), 1.0E-9);
		}
	}

	@Test
	void aLargeFacetRemovesSmallUndulationsInsteadOfRepeatingTheirSteps() {
		CliffPanels panels = panels(42, (x, y, z) -> -x + 0.75 * Math.sin(y * 0.8) + 0.7 * Math.sin(z * 0.9));
		double largestBend = 0;
		for (double y = 80; y < 110; y += 0.25) {
			double a = panels.field(0, y - 0.25, 17).value(), b = panels.field(0, y, 17).value();
			double c = panels.field(0, y + 0.25, 17).value();
			largestBend = Math.max(largestBend, Math.abs(a - 2 * b + c));
		}
		assertTrue(largestBend < 0.02, "small waves survived the broad facet");
	}

	@Test
	void retreatOnASteepWallLandsOnTheSameSharedFacet() {
		CliffPanels panels = panels(42, (x, y, z) -> -2 * x - 0.1 * y + 0.7 * z);
		double horizontal = Math.hypot(2, 0.7), inX = -2 / horizontal, inZ = 0.7 / horizontal;
		for (double y = 70; y < 100; y += 0.37) {
			double z = 17 + 0.31 * y, x = (-0.1 * y + 0.7 * z) / 2;
			double cut = panels.retreat(x, y, z, inX, inZ, Double.POSITIVE_INFINITY);
			assertTrue(cut > 0.25 && cut <= CliffPanels.CUT);
			assertEquals((0.45 + panels.joint(x, y, z)) * 0.8 * horizontal,
					panels.field(x + inX * cut, y, z + inZ * cut).value(), 1.0E-8);
		}
	}

	@Test
	void sharedFacetsRemainContinuousAcrossChunkBoundariesAndCacheEviction() {
		CliffEnvelope.Density density = (x, y, z) -> -x - 0.3 * y + 0.002 * z * z;
		CliffPanels a = panels(71, density), b = panels(71, density);
		for (int i = 0; i < 1600; i++) a.field(i * 39, i % 200, -i * 37);
		for (double x : new double[] {-256, -16, 0, 16, 256}) for (double z = -90; z < 90; z += 0.31) {
			assertEquals(a.field(x, 80, z).value(), b.field(x, 80, z).value(), 1.0E-9);
			assertEquals(a.field(x - 1.0E-7, 80, z).value(), b.field(x + 1.0E-7, 80, z).value(), 1.0E-5);
		}
	}

	@Test
	void panelCutsRetainThinCoresAndAvoidGentleSlopesAndCrests() {
		CliffPanels ridge = panels(42, (x, y, z) -> 2 - Math.abs(x));
		for (int y = 60; y < 150; y++) {
			double west = ridge.retreat(-2, y, 0, 1, 0, 3), east = ridge.retreat(2, y, 0, -1, 0, 3);
			assertTrue(4 - west - east >= 0.5);
		}
		CliffPanels wall = panels(42, (x, y, z) -> -x);
		assertTrue(wall.retreat(0, 80, 0, -1, 0, Double.POSITIVE_INFINITY) > 0.25);
		assertEquals(0, wall.retreat(0, 80, 0, -1, 0, 2.5));
		assertEquals(0, wall.retreat(0, 80, 0, -1, 0, 1));
		assertEquals(0, wall.retreat(0, 80, 0, 1, 0, 3));
		CliffPanels summit = panels(42, (x, y, z) -> Math.min(-x, 100 - y));
		assertEquals(0, summit.retreat(0, 99, 0, -1, 0, 3));
	}

	@Test
	void aPoorCoarseFitCannotExcavateADeepDiagonalWedge() {
		CliffPanels panels = panels(42, (x, y, z) -> -x);
		assertEquals(0, panels.retreat(4, 80, 0, -1, 0, Double.POSITIVE_INFINITY));
		double previous = panels.retreat(2.9, 80, 0, -1, 0, Double.POSITIVE_INFINITY);
		assertTrue(previous >= 0 && previous < 0.1);
		for (double x = 2.91; x <= 3.1; x += 0.01) {
			double cut = panels.retreat(x, 80, 0, -1, 0, Double.POSITIVE_INFINITY);
			assertTrue(Math.abs(cut - previous) < 0.02, "fit ended abruptly");
			previous = cut;
		}
	}
}
