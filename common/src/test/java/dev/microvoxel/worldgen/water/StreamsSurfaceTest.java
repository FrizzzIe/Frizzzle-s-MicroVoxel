package dev.microvoxel.worldgen.water;

import static org.junit.jupiter.api.Assertions.*;
import dev.microvoxel.terrain.geometry.QuarterMask;
import org.junit.jupiter.api.Test;

class StreamsSurfaceTest {
	@FunctionalInterface private interface Rock { boolean at(int x, int y, int z); }

	private static long mask(Rock rock, int x, int y, int z, int resolution) {
		long[] stencil = new long[27];
		for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
			stencil[StreamsSurface.index(dx, dy, dz)] = rock.at(x + dx, y + dy, z + dz) ? QuarterMask.FULL : 0;
		return StreamsSurface.mask(stencil, resolution, 1);
	}

	@Test void flatWallsFloorsAndCeilingsStayWhole() {
		for (int resolution : new int[]{2, 4}) {
			long full = resolution == 4 ? QuarterMask.FULL : 255;
			assertEquals(full, mask((x,y,z) -> x <= 0, 0, 0, 0, resolution));
			assertEquals(full, mask((x,y,z) -> y <= 0, 0, 0, 0, resolution));
			assertEquals(full, mask((x,y,z) -> y >= 0, 0, 0, 0, resolution));
			assertEquals(full, mask((x,y,z) -> z <= 0, 0, 0, 0, resolution));
		}
	}

	@Test void tallSteppedRiverWallIsRefinedThroughoutItsHeight() {
		// The bank keeps rising far above the water. A heightmap-only pass used to
		// miss every block on this vertical edge except the highest one.
		Rock bank = (x,y,z) -> x <= 15 && z <= 31;
		for (int y = -48; y <= 192; y += 16) for (int resolution : new int[]{2, 4}) {
			long result = mask(bank, 15, y, 31, resolution);
			assertNotEquals(0, result);
			assertNotEquals(resolution == 4 ? QuarterMask.FULL : 255, result);
			assertEquals(Long.bitCount(result), Long.bitCount(mask((x,py,z) -> x >= 16 && z >= 32, 16, y, 32, resolution)));
		}
	}

	@Test void cliffUnderhangUsesThreeDimensionalGeometry() {
		long result = mask((x,y,z) -> x <= 0 && y >= 0, 0, 0, 0, 4);
		assertNotEquals(QuarterMask.FULL, result);
		assertFalse(QuarterMask.isHeightField(result), "An underside cannot be represented by top heights");
		assertTrue(QuarterMask.occupied(result, 0, 3, 2));
	}

	@Test void openRiverCellsNeverAcquireRock() {
		assertEquals(0, mask((x,y,z) -> x != 0 || y != 0 || z != 0, 0, 0, 0, 4));
	}

	@Test void convexCornersRotateWithTheirBank() {
		long original = mask((x,y,z) -> x <= 0 && z <= 0, 0, 0, 0, 4);
		long rotated = mask((x,y,z) -> x >= 0 && z <= 0, 0, 0, 0, 4);
		assertEquals(QuarterMask.rotateY(original), rotated);
		assertEquals(original, mask((x,y,z) -> x <= -17 && z <= 16, -17, 93, 16, 4));
	}

	@Test void exactOccupancyPreservesFlatFacesAndDoesNotAddSolid() {
		long[] stencil = new long[27];
		for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
			stencil[StreamsSurface.index(dx, dy, dz)] = dy <= 0 ? QuarterMask.FULL : 0;
		assertEquals(QuarterMask.FULL, StreamsSurface.mask(stencil, 4, 1));
		assertEquals(255, StreamsSurface.mask(stencil, 2, 1));
		stencil[StreamsSurface.index(0, 0, 0)] = 0;
		assertEquals(0, StreamsSurface.mask(stencil, 4, 1));
	}

	@Test void fractionalGroundIsNotSampledAsAnOpaqueCube() {
		long[] stencil = new long[27];
		long lower = 0xFFFFFFFFL;
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
			stencil[StreamsSurface.index(dx, -1, dz)] = QuarterMask.FULL;
			stencil[StreamsSurface.index(dx, 0, dz)] = lower;
		}
		assertEquals(lower, StreamsSurface.mask(stencil, 4, 1));
		assertEquals(51, StreamsSurface.mask(stencil, 2, 1));
	}

	@Test void occupancyFilterIsSymmetricAtChunkBorders() {
		long[] stencil = new long[27], rotated = new long[27];
		for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
			long mask = dx <= 0 && dz <= 0 ? QuarterMask.FULL : 0;
			stencil[StreamsSurface.index(dx, dy, dz)] = mask;
			rotated[StreamsSurface.index(-dz, dy, dx)] = QuarterMask.rotateY(mask);
		}
		assertEquals(QuarterMask.rotateY(StreamsSurface.mask(stencil, 4, 1)), StreamsSurface.mask(rotated, 4, 1));
	}

	@Test void disconnectedSedimentCrumbsAreRemovedWithoutDroppingTheBank() {
		long[] stencil = new long[27];
		long bank = 1L << QuarterMask.index(0, 0, 0) | 1L << QuarterMask.index(1, 0, 0);
		stencil[StreamsSurface.index(0, 0, 0)] = bank | 1L << QuarterMask.index(3, 3, 3);
		stencil[StreamsSurface.index(0, -1, 0)] = QuarterMask.FULL;
		assertEquals(bank, StreamsSurface.connected(stencil));
		stencil[StreamsSurface.index(0, -1, 0)] = 0;
		assertEquals(0, StreamsSurface.connected(stencil));
	}

	@Test void halfMasksExpandAndRoundTripExactly() {
		for (int half = 0; half < 256; half++) assertEquals(half, StreamsSurface.half(StreamsSurface.quarters(half)));
	}
}
