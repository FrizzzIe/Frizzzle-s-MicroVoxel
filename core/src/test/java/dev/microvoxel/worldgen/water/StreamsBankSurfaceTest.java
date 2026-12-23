package dev.microvoxel.worldgen.water;

import static org.junit.jupiter.api.Assertions.*;
import dev.microvoxel.terrain.geometry.QuarterMask;
import org.junit.jupiter.api.Test;

class StreamsBankSurfaceTest {
	@Test void sharedCornersKeepFlatAndAffineSlopes() {
		for (double width : new double[]{0, 0.5, 1}) {
			assertEquals(65.25, StreamsBankSurface.corner((x,z) -> 65.25, -16, 32, width));
			assertEquals(50 + 0.5 * -16 - 0.25 * 32,
					StreamsBankSurface.corner((x,z) -> 50 + 0.5 * (x + 0.5) - 0.25 * (z + 0.5), -16, 32, width));
		}
	}

	@Test void highBankTransitionsAcrossSeveralColumns() {
		StreamsBankSurface.Heights step = (x,z) -> x < 0 ? 64 : 72;
		double[] profile = new double[5];
		for (int i = 0; i < profile.length; i++) profile[i] = StreamsBankSurface.corner(step, i - 2, 16, 1);
		assertArrayEquals(new double[]{64, 65, 68, 71, 72}, profile);
		assertTrue(StreamsBankSurface.corner(step, 1, 16, 1) < 72, "The upper shoulder is cut into a slope");
	}

	@Test void banksNeverFillTheChannelOrGrowAnExistingPartialShape() {
		long thin = QuarterMask.fromColumns(new byte[]{1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1});
		assertEquals(0, StreamsBankSurface.mask(new double[]{100,100,100,100}, 64, 4, 0));
		assertEquals(thin, StreamsBankSurface.mask(new double[]{100,100,100,100}, 64, 4, thin));
	}

	@Test void dryBankCanDisappearWhileLowBedStaysSolid() {
		double[] corners = {64,64,65,65};
		assertEquals(0, StreamsBankSurface.mask(corners, 72, 4, QuarterMask.FULL));
		assertEquals(QuarterMask.FULL, StreamsBankSurface.mask(corners, 63, 4, QuarterMask.FULL));
		long middle = StreamsBankSurface.mask(corners, 64, 4, QuarterMask.FULL);
		assertNotEquals(0, middle);
		assertNotEquals(QuarterMask.FULL, middle);
		assertTrue(QuarterMask.isHeightField(middle));
	}

	@Test void unavailableNeighborDoesNotCreateAnEdgeCut() {
		assertTrue(Double.isNaN(StreamsBankSurface.corner((x,z) -> x == -2 ? Double.NaN : 65, 0, 0, 1)));
		assertEquals(QuarterMask.FULL, StreamsBankSurface.mask(new double[]{65,65,Double.NaN,65}, 64, 4, QuarterMask.FULL));
	}

	@Test void halfResolutionUsesTheSameWorldSurface() {
		assertEquals(255, StreamsBankSurface.mask(new double[]{65,65,65,65}, 64, 2, 255));
		assertEquals(51, StreamsBankSurface.mask(new double[]{64.5,64.5,64.5,64.5}, 64, 2, 255));
	}
}
