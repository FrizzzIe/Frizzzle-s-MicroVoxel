package dev.microvoxel.worldgen.surface;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.surface.SurfaceRelief.Kind;

class SurfaceReliefTest {
	@Test void structureFoundationsHaveAnEightBlockSmoothTransition() {
		assertEquals(0, SurfaceRelief.structureFade(-1), 1e-12);
		assertEquals(0, SurfaceRelief.structureFade(0), 1e-12);
		assertEquals(0.5, SurfaceRelief.structureFade(4), 1e-12);
		assertEquals(1, SurfaceRelief.structureFade(8), 1e-12);
		assertEquals(SurfaceRelief.structureFade(8 - 1e-5), SurfaceRelief.structureFade(8 + 1e-5), 1e-9);
	}
	@Test void dunesHaveLongWindwardAndShortLeeFacesWithoutACrestJump() {
		assertEquals(0, SurfaceRelief.dune(0), 1e-12);
		assertEquals(1, SurfaceRelief.dune(0.76), 1e-12);
		assertEquals(0.5, SurfaceRelief.dune(0.38), 1e-12);
		assertEquals(0.5, SurfaceRelief.dune(0.88), 1e-12);
		assertEquals(SurfaceRelief.dune(-0.12), SurfaceRelief.dune(0.88), 1e-12);
		assertEquals(SurfaceRelief.dune(0.76 - 1e-6), SurfaceRelief.dune(0.76 + 1e-6), 1e-9);
	}

	@Test void worldSpaceReliefIsContinuousAtPositiveAndNegativeChunkBoundaries() {
		SurfaceRelief field = new SurfaceRelief(8675309);
		for (Kind kind : Kind.values()) for (int x = -128; x <= 128; x += 16) for (int z = -48; z <= 48; z += 16) {
			double before = field.offset(kind, x - 1e-5, z + 0.25, 72, 0.1, 63, 3);
			double after = field.offset(kind, x + 1e-5, z + 0.25, 72, 0.1, 63, 3);
			assertEquals(before, after, 1e-4, kind + " jumps at " + x + "," + z);
		}
	}

	@Test void desertHasVisibleDunesQuietAreasAndSeedVariation() {
		SurfaceRelief first = new SurfaceRelief(8675309), second = new SurfaceRelief(42);
		double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, differences = 0;
		int quiet = 0;
		for (int z = -256; z < 256; z += 2) for (int x = -256; x < 256; x += 2) {
			double value = first.offset(Kind.DESERT, x, z, 80, 0, 63, 8);
			min = Math.min(min, value); max = Math.max(max, value);
			if (Math.abs(value) < 0.125) quiet++;
			differences += Math.abs(value - second.offset(Kind.DESERT, x, z, 80, 0, 63, 8));
		}
		assertTrue(min < -0.4 && max > 2.5, min + ".." + max);
		assertTrue(quiet > 1000, "No open flat sand between dunes");
		assertTrue(differences > 10000, "Seed does not change dune layout");
	}

	@Test void dunesFadeAtWaterAndSteepTerrain() {
		SurfaceRelief field = new SurfaceRelief(1);
		for (int x = -32; x <= 32; x++) {
			assertEquals(0, field.offset(Kind.DESERT, x, 9, 63, 0, 63, 8), 1e-12);
			assertEquals(0, field.offset(Kind.DESERT, x, 9, 80, 0, 63, 0), 1e-12);
			for (Kind kind : Kind.values()) assertEquals(0, field.offset(kind, x, 9, 80, 1.2, 63, 2), 1e-12);
		}
	}

	@Test void bankOnlyCutsNearWaterAndLeavesDryInteriorsAlone() {
		SurfaceRelief field = new SurfaceRelief(8);
		for (int x = 0; x < 64; x++) {
			assertTrue(field.offset(Kind.BANK, x, 1, 65, 0, 63, 1) < 0);
			assertEquals(0, field.offset(Kind.BANK, x, 1, 65, 0, 63, 6), 1e-12);
			assertEquals(0, field.offset(Kind.NONE, x, 1, 65, 0, 63, 1), 1e-12);
		}
	}

	@Test void heightFieldCanCrossWholeBlockBoundariesWithoutLeavingShelvesOrFloatingCells() {
		double[] heights = new double[16];
		Arrays.fill(heights, 65.5);
		assertEquals(QuarterMask.FULL, SurfaceRelief.mask(heights, 64));
		assertEquals(0xFFFFFFFFL, SurfaceRelief.mask(heights, 65));
		assertEquals(0, SurfaceRelief.mask(heights, 66));
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) heights[qx + 4 * qz] = 64.125 + qx * 0.25 + qz * 0.5;
		for (int y = 63; y <= 67; y++) assertTrue(QuarterMask.isHeightField(SurfaceRelief.mask(heights, y)));
	}

	@Test void interpolationUsesTheSameWorldSpacePlaneAcrossBlocks() {
		for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) {
			double h00 = 60 + x * 0.1 + z * 0.2;
			double left = SurfaceRelief.between(h00, h00 + 0.1, h00 + 0.2, h00 + 0.3, 1, 0.3);
			double right = SurfaceRelief.between(h00 + 0.1, h00 + 0.2, h00 + 0.3, h00 + 0.4, 0, 0.3);
			assertEquals(left, right, 1e-12);
		}
	}

	@Test void sedimentHasPatchesAndKeepsDryOrSteepGroundUnchanged() {
		SurfaceRelief field = new SurfaceRelief(8675309);
		int patches = 0, transitions = 0;
		for (int z = -64; z < 64; z++) for (int x = -64; x < 64; x++) {
			var deposit = field.deposit(Kind.BEACH, x, z, 64, 0.1, 63, 2);
			if (deposit != SurfaceRelief.Deposit.ORIGINAL) patches++;
			if (deposit != field.deposit(Kind.BEACH, x + 1, z, 64, 0.1, 63, 2)) transitions++;
			assertEquals(SurfaceRelief.Deposit.ORIGINAL, field.deposit(Kind.BEACH, x, z, 70, 0.1, 63, 2));
			assertEquals(SurfaceRelief.Deposit.ORIGINAL, field.deposit(Kind.BANK, x, z, 64, 0.9, 63, 2));
		}
		assertTrue(patches > 200 && patches < 8000, "Missing patches or uniform gravel carpet");
		assertTrue(transitions < patches / 2, "Sediment is isolated speckles");
	}

	@Test void sandApronsFadeAtOutcropsAndAreAsymmetric() {
		SurfaceRelief field = new SurfaceRelief(1);
		assertEquals(0, field.sandApron(4, 0, 3), 1e-12);
		assertEquals(0, field.sandApron(1, 0, 0), 1e-12);
		assertTrue(field.sandApron(1, 0, 3) > field.sandApron(3, 0, 3));
		assertNotEquals(field.sandApron(1, 0, 3), field.sandApron(-1, 0, 3), 0.01);
		assertEquals(field.sandApron(3.5 - 1e-5, 0, 3), field.sandApron(3.5 + 1e-5, 0, 3), 1e-8);
	}
}
