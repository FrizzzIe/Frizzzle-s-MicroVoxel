package dev.microvoxel.entity;

import java.util.List;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CrawlTerrainTest {
	private static CrawlTerrain.Heights ground(java.util.function.DoubleBinaryOperator surface) {
		return (x, y, z, up, down) -> {
			double h = surface.applyAsDouble(x, z);
			return h <= y + up && h >= y - down ? h : Double.NaN;
		};
	}

	@Test void reproducesSlopesInEveryDirectionWithoutFollowingTheFeetSteps() {
		var ground = ground((x, z) -> 10 + x * 0.25 + z * 0.125);
		for (double x = -0.5; x < 1; x += 0.037) {
			var fit = CrawlTerrain.fit(ground, x, 10.5, 0.37);
			assertTrue(fit.valid());
			assertEquals(10 + x * 0.25 + 0.37 * 0.125, fit.height(), 1.0E-8);
			assertEquals(0.25, fit.gradX(), 1.0E-8); assertEquals(0.125, fit.gradZ(), 1.0E-8);
			assertTrue(fit.pitch(-90) < 0); assertTrue(fit.pitch(90) > 0);
		}
	}

	@Test void aQuarterStaircaseHasContinuousHeightAndPitchAcrossEveryCellBoundary() {
		var ground = ground((x, z) -> 10 + Math.floor(x) * 0.25);
		for (double edge = -0.125; edge <= 1.125; edge += 0.0625) {
			var left = CrawlTerrain.fit(ground, edge - 0.0001, 10.25, 0.31);
			var right = CrawlTerrain.fit(ground, edge + 0.0001, 10.25, 0.31);
			assertTrue(left.valid() && right.valid());
			assertEquals(left.height(), right.height(), 0.0002);
			assertEquals(left.pitch(-90), right.pitch(-90), 0.02);
		}
		var before = CrawlTerrain.fit(ground, 0.9999, 10, 0.31);
		var after = CrawlTerrain.fit(ground, 1.0001, 10.25, 0.31);
		assertEquals(before.height(), after.height(), 0.0002, "collision stepping must not move the fitted ground");
	}

	@Test void crestAndFlatApproachTurnGraduallyAndKeepDownhillSign() {
		var ground = ground((x, z) -> 10 + Math.min(3, Math.max(0, Math.floor(x))) * 0.25);
		float previous = 0;
		double previousHeight = 10;
		for (double x = -2; x < 5; x += 0.02) {
			var fit = CrawlTerrain.fit(ground, x, 10 + Math.min(3, Math.max(0, Math.floor(x))) * 0.25, 0.37);
			assertTrue(fit.valid());
			assertTrue(Math.abs(fit.pitch(-90) - previous) < 0.8, "angle jumped near " + x);
			assertTrue(Math.abs(fit.height() - previousHeight) < 0.015, "height jumped near " + x);
			assertEquals(-fit.pitch(-90), fit.pitch(90), 1.0E-5);
			previous = fit.pitch(-90); previousHeight = fit.height();
		}
		assertEquals(0, previous, 0.001);
	}

	@Test void wallsAndCeilingsAreNotReportedAsSupportButHalfBlockTunnelsAre() {
		AABB floor = new AABB(0, 0, 0, 1, 1, 1);
		assertEquals(1, CrawlTerrain.height(List.of(floor, new AABB(0, 1.5, 0, 1, 2, 1)), 0.5, 1, 0.5, 0.55, 1.25));
		assertTrue(Double.isNaN(CrawlTerrain.height(List.of(floor, new AABB(0, 1, 0, 1, 4, 1)), 0.5, 1, 0.5, 0.55, 1.25)));
		assertTrue(Double.isNaN(CrawlTerrain.height(List.of(floor, new AABB(0, 1.25, 0, 1, 2, 1)), 0.5, 1, 0.5, 0.55, 1.25)));
		assertFalse(CrawlTerrain.fit((x, y, z, up, down) -> Double.NaN, 0, 0, 0).valid());
	}

	@Test void retainsLocalCurvatureAndCrossSlopeInsteadOfFlatteningIntoOnePlane() {
		var surface = ground((x, z) -> 10 + 0.1 * x + 0.05 * z + 0.12 * x * x - 0.08 * x * z - 0.1 * z * z);
		for (double x = -0.4; x < 0.5; x += 0.037) {
			double z = 0.23;
			var fit = CrawlTerrain.fit(surface, x, 10, z);
			assertTrue(fit.valid());
			assertEquals(10 + 0.1 * x + 0.05 * z + 0.12 * x * x - 0.08 * x * z - 0.1 * z * z, fit.height(), 1.0E-8);
			assertEquals(0.1 + 0.24 * x - 0.08 * z, fit.gradX(), 1.0E-8);
			assertEquals(0.05 - 0.08 * x - 0.2 * z, fit.gradZ(), 1.0E-8);
			assertEquals(0.12, fit.curveX(), 1.0E-8); assertEquals(-0.08, fit.curveXZ(), 1.0E-8); assertEquals(-0.1, fit.curveZ(), 1.0E-8);
			double aheadX = x + 0.2, aheadZ = z - 0.15;
			assertEquals(10 + 0.1 * aheadX + 0.05 * aheadZ + 0.12 * aheadX * aheadX - 0.08 * aheadX * aheadZ - 0.1 * aheadZ * aheadZ, fit.heightAt(0.2, -0.15), 1.0E-8);
		}
	}

	@Test void seesQuarterCellDetailBetweenNeighbouringBlockCentres() {
		var detail = ground((x, z) -> 10 + (x >= 0 && x < 0.25 ? 0.25 : 0));
		var centre = CrawlTerrain.fit(detail, 0.125, 10.25, 0.31);
		var away = CrawlTerrain.fit(detail, 1.4, 10, 0.31);
		assertTrue(centre.valid());
		assertTrue(centre.height() > 10.08, "quarter-cell bump lost to neighbourhood averaging");
		assertEquals(10, away.height(), 1.0E-8);
		var left = CrawlTerrain.fit(detail, -0.125, 10, 0.31);
		var right = CrawlTerrain.fit(detail, 0.375, 10, 0.31);
		assertTrue(left.pitch(-90) < -5); assertTrue(right.pitch(-90) > 5);
	}
}
