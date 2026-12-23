package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class QuarterSnowTest {
	@Test
	void footprintsCoverEveryColumnAtItsActualHeight() {
		Random random = new Random(20261010);
		for (int sample = 0; sample < 1024; sample++) {
			long mask = random.nextLong();
			int covered = 0;
			for (int height = 0; height <= 4; height++) {
				int footprint = QuarterSnow.footprint(mask, height);
				assertEquals(0, covered & footprint);
				covered |= footprint;
				for (int cell = 0; cell < 16; cell++) {
					if ((footprint & 1 << cell) != 0) {
						int column = QuarterMask.column(mask, cell & 3, cell >> 2);
						assertEquals(height, column == 0 ? 0 : Integer.toBinaryString(column).length());
					}
				}
			}
			assertEquals(0xFFFF, covered);
		}
	}

	@Test
	void supportedGapsAndTopBitRetainTheirFootprints() {
		long mask = 1L << 63;
		assertEquals(0x8000, QuarterSnow.footprint(mask, 4));
		assertEquals(0x7FFF, QuarterSnow.footprint(mask, 0));
		assertEquals(0x7FFF, QuarterSnow.floor(mask, 0x7FFF));
		assertEquals(0x7FFE, QuarterSnow.floor(mask, 0x7FFE));
		assertEquals(0, QuarterSnow.floor(QuarterMask.fromLegacyOctants(0x33), 0xFFFF));
	}
}
