package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;

import org.junit.jupiter.api.Test;

class CliffGeologyTest {
	@Test
	void worldSeedAndCoordinatesDetermineGeologyIndependentOfCacheHistory() {
		CliffGeology first = new CliffGeology(710), otherSeed = new CliffGeology(711);
		int differences = 0;
		EnumSet<CliffGeology.Kind> kinds = EnumSet.noneOf(CliffGeology.Kind.class);
		for (int i = 0; i < 200; i++) {
			double x = i * 273.3 - 25000, z = i * -179.7 + 19000, y = 40 + i * 0.3;
			double expected = first.relief(x, y, z);
			kinds.add(first.kind(x, z));
			assertEquals(expected, new CliffGeology(710).relief(x, y, z));
			if (expected != otherSeed.relief(x, y, z)) differences++;
		}
		assertEquals(4, kinds.size());
		assertTrue(differences > 180);
	}

	@Test
	void quarterCellDetailIsSubordinateToLargerShapes() {
		for (CliffGeology.Kind kind : CliffGeology.Kind.values()) {
			CliffGeology geology = new CliffGeology(42, kind);
			double small = 0, large = 0, minimum = 1, maximum = -4;
			int abrupt = 0, pairs = 0;
			for (int y = 0; y < 160; y++) for (int z = 0; z < 192; z++) {
				double height = 100 + y * 0.25, along = z * 0.25 - 24;
				double a = raster(geology.relief(0, height, along));
				double b = raster(geology.relief(0, height + 0.25, along));
				double c = raster(geology.relief(0, height, along + 0.25));
				minimum = Math.min(minimum, a); maximum = Math.max(maximum, a);
				small += Math.abs(a - b) + Math.abs(a - c);
				large += Math.abs(a - raster(geology.relief(0, height + 4, along)))
						+ Math.abs(a - raster(geology.relief(0, height, along + 4)));
				if (Math.abs(a - b) >= 0.5) abrupt++;
				if (Math.abs(a - c) >= 0.5) abrupt++;
				pairs += 2;
			}
			System.out.printf("[cliff-scale] %s quarterVariation=%.4f fourBlockVariation=%.4f abrupt=%.3f range=%.2f%n",
					kind, small / pairs, large / pairs, (double) abrupt / pairs, maximum - minimum);
			assertTrue(maximum - minimum >= 0.75, kind + " has no readable large relief");
			assertTrue(small < large * 0.38, kind + " is dominated by quarter-cell changes");
			assertTrue(abrupt < pairs * 0.12, kind + " has too many isolated sharp changes");
		}
	}

	@Test
	void columnsKeepTheirIdentityOverManyBlocksOfHeight() {
		CliffGeology basalt = new CliffGeology(42, CliffGeology.Kind.BASALT);
		double horizontal = 0, vertical = 0;
		for (int i = 0; i < 4000; i++) {
			double y = 50 + i % 80 * 0.25, z = -40 + i / 80 * 0.5;
			double base = basalt.relief(0, y, z);
			horizontal += Math.abs(base - basalt.relief(0, y, z + 0.5));
			vertical += Math.abs(base - basalt.relief(0, y + 0.5, z));
		}
		assertTrue(vertical < horizontal * 0.6, "columns lost their vertical continuity");
	}

	@Test
	void regularChunkAndProvinceGridLinesIntroduceNoSteps() {
		CliffGeology geology = new CliffGeology(710);
		int tested = 0;
		for (int i = -32; i <= 32; i++) for (int j = 0; j < 20; j++) {
			double x = i * 16, y = 61.123 + j * 1.137, z = 47.234 + j * 3.421;
			assertEquals(geology.relief(x - 0.000001, y, z), geology.relief(x + 0.000001, y, z), 0.001);
			tested++;
		}
		assertTrue(tested > 1000);
	}

	private static double raster(double relief) { return Math.floor(relief * 4 + 0.5) * 0.25; }
}
