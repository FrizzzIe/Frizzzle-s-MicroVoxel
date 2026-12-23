package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CliffStructureTest {
	private static CliffStructure structure(long seed, CliffEnvelope envelope) {
		return new CliffStructure(seed, envelope, new CliffGeology(seed, CliffGeology.Kind.SANDSTONE));
	}

	private static double[] pocket(CliffStructure structure) {
		double[] best = null;
		double depth = 0;
		for (int y = 32; y <= 400; y += 16) for (int z = -512; z <= 512; z += 16) {
			CliffStructure.Bed bed = structure.bed(0, y, z);
			if (bed.depth() > depth) { depth = bed.depth(); best = new double[] {bed.center(), z}; }
		}
		assertTrue(depth > 2, "fixture must contain a developed alcove");
		return best;
	}

	@Test
	void broadRecessHasAQuietBackWallAndAnIntactThickRoof() {
		CliffStructure structure = structure(42, new CliffEnvelope((x, y, z) -> -x, 4, 8));
		double[] pocket = pocket(structure);
		for (double z = pocket[1] - 8; z <= pocket[1] + 8; z++) {
			double center = structure.bed(0, pocket[0], z).center();
			double cut = structure.retreat(0, center, z, -1, 0, Double.POSITIVE_INFINITY);
			assertTrue(cut > 2 && cut <= CliffStructure.CUT, "missing wide recess at " + z);
			assertEquals(cut, structure.retreat(0, center + 1, z, -1, 0, Double.POSITIVE_INFINITY), 0.03);
			assertEquals(0, structure.retreat(0, center + 11, z, -1, 0, Double.POSITIVE_INFINITY), "roof eroded");
		}
	}

	@Test
	void inclinedOriginalFaceIsRecessedTowardOneVerticalReferenceFace() {
		CliffStructure structure = structure(42, new CliffEnvelope((x, y, z) -> -x - 0.2 * (y - 80), 4, 8));
		double[] pocket = pocket(structure);
		double center = pocket[0], z = pocket[1];
		for (int i = 0; i < 10; i++) center = structure.bed(-0.2 * (center - 80), center, z).center();
		double first = Double.NaN;
		for (double y = center - 1; y <= center + 2; y += 0.25) {
			double x = -0.2 * (y - 80), cut = structure.retreat(x, y, z, -1, 0, 5);
			assertTrue(cut > 0.5);
			if (Double.isNaN(first)) first = x - cut;
			assertEquals(first, x - cut, 0.12, "back wall copied the original incline");
		}
	}

	@Test
	void alcovesAreLocalAndLeaveMostOfAnOtherwiseContinuousWallIntact() {
		CliffStructure structure = structure(42, new CliffEnvelope((x, y, z) -> -x, 4, 8));
		int cut = 0, total = 0, deep = 0;
		for (int y = 32; y <= 400; y += 2) for (int z = -512; z <= 512; z += 4) {
			double retreat = structure.retreat(0, y, z, -1, 0, Double.POSITIVE_INFINITY);
			total++;
			if (retreat > 0.125) cut++;
			if (retreat > 2) deep++;
			assertEquals(0, structure.retreat(0, y, z, -1, 0, 2.5), "ordinary steep slope was cut");
		}
		assertTrue(deep > 0, "alcoves vanished entirely");
		assertTrue(cut < total * 0.15, "wall was covered in repeating slots: " + cut + "/" + total);
	}

	@Test
	void thinRidgesAndSummitsCannotBecomeDeepAlcoves() {
		CliffEnvelope ridge = new CliffEnvelope((x, y, z) -> 2 - Math.abs(x), 1, 1);
		CliffStructure structure = structure(42, ridge);
		for (int y = 60; y < 150; y++) {
			double a = structure.retreat(-2, y, 0, 1, 0, 3), b = structure.retreat(2, y, 0, -1, 0, 3);
			assertTrue(4 - a - b >= 0.5, "opposing cuts perforated ridge");
		}
		CliffStructure summit = structure(42, new CliffEnvelope((x, y, z) -> Math.min(-x, 110 - y), 1, 1));
		assertEquals(0, summit.retreat(0, 109, 0, -1, 0, 3));
		assertEquals(0, structure.retreat(-2, 80, 0, 1, 0, 1));
	}

	@Test
	void independentlyGeneratedNeighborsAgreeAndCacheHistoryDoesNotChangeBeds() {
		CliffStructure a = structure(77, new CliffEnvelope((x, y, z) -> -x, 4, 8));
		CliffStructure b = structure(77, new CliffEnvelope((x, y, z) -> -x, 4, 8));
		for (int i = 0; i < 500; i++) a.retreat(0, 70 + i % 100, i * 9, -1, 0, 3);
		for (double z : new double[] {-256, -16, 0, 16, 256}) for (int y = 60; y < 150; y++) {
			assertEquals(a.retreat(0, y, z, -1, 0, 3), b.retreat(0, y, z, -1, 0, 3));
			assertEquals(a.retreat(0, y, z - 1.0E-7, -1, 0, 3), b.retreat(0, y, z + 1.0E-7, -1, 0, 3), 1.0E-5);
		}
	}

}
