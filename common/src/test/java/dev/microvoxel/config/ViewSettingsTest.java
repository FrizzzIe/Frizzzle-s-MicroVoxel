package dev.microvoxel.config;

import static dev.microvoxel.config.TerrainSettingsTest.properties;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Properties;

import org.junit.jupiter.api.Test;

class ViewSettingsTest {
	@Test
	void darkDetailIsFixedToThreeChunksUnlessOverriddenOnCommandLine() {
		assertEquals(3, detail(new Properties(), new Properties()));
		// Stale file values are ignored so players automatically get the fixed 3-chunk underground optimization.
		assertEquals(3, detail(properties("detailDistance", "6"), new Properties()));
		assertEquals(3, detail(properties("detailDistance", "2"), new Properties()));
		assertEquals(0, detail(new Properties(), properties("microvoxel.detailDistance", " 0 ")));
		assertEquals(12, detail(properties("detailDistance", "6"), properties("microvoxel.detailDistance", "12")));
		assertEquals(ViewSettings.WIDEST_DETAIL, detail(new Properties(), properties("microvoxel.detailDistance", "400")));
		// What cannot be made out is as it is by default.
		assertEquals(3, detail(new Properties(), properties("microvoxel.detailDistance", "-3")));
		assertEquals(3, detail(new Properties(), properties("microvoxel.detailDistance", "far")));
	}

	@Test
	void fullDetailPercentClampsAndConvertsToHalfLodChunks() {
		assertEquals(100, ViewSettings.read(new Properties(), new Properties()).fullDetailPercent());
		assertEquals(65, ViewSettings.read(properties("fullDetailPercent", "65"), new Properties()).fullDetailPercent());
		assertEquals(40, ViewSettings.read(properties("fullDetailPercent", "65"), properties("microvoxel.fullDetailPercent", "40")).fullDetailPercent());
		assertEquals(ViewSettings.MIN_FULL_DETAIL_PERCENT, ViewSettings.read(properties("fullDetailPercent", "0"), new Properties()).fullDetailPercent());
		assertEquals(ViewSettings.MAX_FULL_DETAIL_PERCENT, ViewSettings.read(properties("fullDetailPercent", "250"), new Properties()).fullDetailPercent());
		assertEquals(100, ViewSettings.read(properties("fullDetailPercent", "-5"), new Properties()).fullDetailPercent());
		assertEquals(100, ViewSettings.read(properties("fullDetailPercent", "half"), new Properties()).fullDetailPercent());
		// Legacy chunk-based halfDistance / wholeDistance properties in old files do not break defaults.
		assertEquals(100, ViewSettings.read(properties("halfDistance", "0"), new Properties()).fullDetailPercent());
		assertEquals(0, ViewSettings.read(properties("wholeDistance", "8"), new Properties()).wholeDistance());
		assertEquals(8, ViewSettings.read(new Properties(), properties("microvoxel.wholeDistance", "8")).wholeDistance());

		assertEquals(0, ViewSettings.halfDistanceChunks(100, 12));
		assertEquals(11, ViewSettings.halfDistanceChunks(95, 12));
		assertEquals(9, ViewSettings.halfDistanceChunks(75, 12));
		assertEquals(7, ViewSettings.halfDistanceChunks(60, 12));
		assertEquals(6, ViewSettings.halfDistanceChunks(50, 12));
		assertEquals(3, ViewSettings.halfDistanceChunks(25, 12));
		// Small render distances preserve the 2-chunk full-detail floor and still step outer rings down.
		assertEquals(2, ViewSettings.halfDistanceChunks(25, 4));
		assertEquals(5, ViewSettings.halfDistanceChunks(95, 6));
	}

	@Test
	void theEdgeBesideDistantTerrainIsInChunksAndNoneIsNoEdge() {
		assertEquals(1, edge(new Properties(), new Properties()));
		assertEquals(5, edge(properties("lodEdge", "5"), new Properties()));
		assertEquals(0, edge(properties("lodEdge", " 0 "), new Properties()));
		assertEquals(3, edge(properties("lodEdge", "5"), properties("microvoxel.lodEdge", "3")));
		assertEquals(ViewSettings.WIDEST_EDGE, edge(properties("lodEdge", "400"), new Properties()));
		assertEquals(1, edge(properties("lodEdge", "-1"), new Properties()));
		assertEquals(1, edge(properties("lodEdge", "wide"), new Properties()));
	}

	@Test
	void stonesAreDrawnSmoothUnlessToldOtherwise() {
		assertFalse(cubes(new Properties(), new Properties()));
		assertTrue(cubes(properties("cubeStones", "true"), new Properties()));
		assertFalse(cubes(properties("cubeStones", "true"), properties("microvoxel.cubeStones", " FALSE ")));
		assertTrue(cubes(properties("cubeStones", "false"), properties("microvoxel.cubeStones", "true")));
		assertFalse(cubes(properties("cubeStones", "rough"), new Properties()));
		// What the stones were drawn as by the setting of before, which was cubes unless told otherwise.
		assertFalse(cubes(properties("stoneCubes", "true"), new Properties()));
	}

	@Test
	void snowIsDrawnSmoothUnlessToldOtherwise() {
		assertTrue(ViewSettings.read(new Properties(), new Properties()).smoothSnow());
		assertFalse(ViewSettings.read(properties("smoothSnow", " False "), new Properties()).smoothSnow());
		assertTrue(ViewSettings.read(properties("smoothSnow", "false"), properties("microvoxel.smoothSnow", "true")).smoothSnow());
		assertTrue(ViewSettings.read(properties("smoothSnow", "maybe"), new Properties()).smoothSnow());
	}

	@Test
	void theSettingsAreReadAsTheyWereWrittenAndHeldToWhatThereCanBe() {
		assertEquals(ViewSettings.DEFAULT, ViewSettings.read(new Properties(), new Properties()));
		ViewSettings view = new ViewSettings(ViewSettings.DEFAULT_DETAIL, true, 3, 65, 0, 0, false);
		assertEquals(view, ViewSettings.read(view.write(), new Properties()));
		assertEquals(new ViewSettings(ViewSettings.WIDEST_DETAIL, false, ViewSettings.WIDEST_EDGE,
				ViewSettings.MIN_FULL_DETAIL_PERCENT, 0, ViewSettings.WIDEST_DETAIL, true),
				new ViewSettings(100, false, 100, -4, -1, 1000, true));
		Properties both = TerrainSettings.DEFAULT.write();
		both.putAll(view.write());
		assertEquals(view, ViewSettings.read(both, new Properties()));
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(both, new Properties()));
	}

	private static int detail(Properties file, Properties overriding) {
		return ViewSettings.read(file, overriding).detailDistance();
	}

	private static int edge(Properties file, Properties overriding) {
		return ViewSettings.read(file, overriding).lodEdge();
	}

	private static boolean cubes(Properties file, Properties overriding) {
		return ViewSettings.read(file, overriding).cubeStones();
	}
}
