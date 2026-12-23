package dev.microvoxel.config;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Properties;

import org.junit.jupiter.api.Test;

class TerrainSettingsTest {
	@Test void biomeDetailsCanBeDisabledAndSurviveSaving() {
		assertTrue(TerrainSettings.DEFAULT.biomeDetails());
		TerrainSettings disabled = TerrainSettings.read(properties("biomeDetails", "false"), new Properties());
		assertFalse(disabled.biomeDetails());
		assertFalse(TerrainSettings.read(disabled.write(), new Properties()).biomeDetails());
		assertTrue(TerrainSettings.read(disabled.write(), properties("microvoxel.biomeDetails", "true")).biomeDetails());
	}
	@Test void erosionAndCliffsAreSeparate() {
		assertFalse(TerrainSettings.DEFAULT.erosion());
		assertTrue(TerrainSettings.DEFAULT.cliffs());
		TerrainSettings smoothOnly = TerrainSettings.read(properties("erosion", "false", "cliffs", "false"), new Properties());
		assertFalse(smoothOnly.erosion());
		assertFalse(smoothOnly.cliffs());
		assertEquals(smoothOnly, TerrainSettings.read(smoothOnly.write(), new Properties()));
		TerrainSettings erodedOnly = TerrainSettings.read(properties("cliffs", "false", "erosion", "true"), new Properties());
		assertTrue(erodedOnly.erosion());
		assertFalse(erodedOnly.cliffs());
		assertEquals(erodedOnly, TerrainSettings.read(erodedOnly.write(), new Properties()));
		assertTrue(TerrainSettings.read(properties("erosion", "true"), new Properties()).erosion());
		assertTrue(TerrainSettings.read(properties("erosion", "true"), new Properties()).cliffs());
		assertFalse(TerrainSettings.read(properties("cliffs", "false"), new Properties()).erosion());
		assertFalse(TerrainSettings.read(properties("cliffs", "true"), new Properties()).erosion());
	}
	@Test void fineLeavesDefaultsOffAndCanBeEnabled() {
		assertFalse(TerrainSettings.DEFAULT.fineLeaves());
		TerrainSettings enabled = TerrainSettings.read(properties("fineLeaves", "true"), new Properties());
		assertTrue(enabled.fineLeaves());
		assertTrue(TerrainSettings.read(enabled.write(), new Properties()).fineLeaves());
		assertFalse(TerrainSettings.read(enabled.write(), properties("microvoxel.fineLeaves", "false")).fineLeaves());
		assertTrue(TerrainSettings.read(new Properties(), properties("microvoxel.fineLeaves", "true")).fineLeaves());
	}
	@Test
	void anEmptyFileIsTheDefault() {
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(new Properties(), new Properties()));
		assertFalse(TerrainSettings.DEFAULT.superSmooth());
		assertTrue(TerrainSettings.read(properties("superSmooth", "true"), new Properties()).superSmooth());
		// A file from when terrain could have two steps to a block reads as one of four.
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(properties("quarters", "false"), new Properties()));
		assertFalse(TerrainSettings.DEFAULT.write().containsKey("quarters"));
	}

	@Test
	void settingsAreReadAsTheyWereWritten() {
		TerrainSettings settings = new TerrainSettings(false, true, 2.75, false, false, false, false, true, true, true, false, true, true, true, true, true, true, true);
		assertEquals(settings, TerrainSettings.read(settings.write(), new Properties()));
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(TerrainSettings.DEFAULT.write(), new Properties()));
		// What cannot be made out is as it is by default.
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(properties("enabled", "", "superSmooth", "yes", "stepWidth", "wide", "snow", "?"), new Properties()));
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(properties("stepWidth", "-1"), new Properties()));
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(properties("stepWidth", "NaN"), new Properties()));
	}

	@Test
	void theCommandLineIsUsedInTheFilesPlace() {
		Properties file = TerrainSettings.DEFAULT.write();
		TerrainSettings settings = TerrainSettings.read(file, properties("microvoxel.disable", "true", "microvoxel.superSmooth", "true",
				"microvoxel.stepWidth", "0.5", "microvoxel.snow", "false", "microvoxel.tellus", "false", "microvoxel.cliffs", "false",
				"microvoxel.caves", "false", "microvoxel.erosion", "true", "microvoxel.fineLeaves", "true"));
		assertEquals(new TerrainSettings(false, true, 0.5, false, false, false, false, true, true, true, false, true, true, true, true, true, true, true), settings);
		assertTrue(TerrainSettings.read(new Properties(), properties("microvoxel.superSmooth", "true")).superSmooth());
		assertTrue(TerrainSettings.DEFAULT.trees());
		assertFalse(TerrainSettings.read(new Properties(), properties("microvoxel.trees", "false")).trees());
		assertFalse(TerrainSettings.read(properties("trees", "false"), new Properties()).trees());
		assertTrue(TerrainSettings.DEFAULT.corals());
		assertFalse(TerrainSettings.read(new Properties(), properties("microvoxel.corals", "false")).corals());
		assertFalse(TerrainSettings.read(properties("corals", "false"), new Properties()).corals());
		assertTrue(TerrainSettings.DEFAULT.dripstone());
		assertFalse(TerrainSettings.read(new Properties(), properties("microvoxel.dripstone", "false")).dripstone());
		assertFalse(TerrainSettings.read(properties("dripstone", "false"), new Properties()).dripstone());
		assertFalse(TerrainSettings.DEFAULT.stoneSeas());
		assertFalse(TerrainSettings.read(properties("stoneSeas", "true"), new Properties()).stoneSeas());
		assertTrue(TerrainSettings.read(new Properties(), properties("microvoxel.stoneSeas", "true")).stoneSeas());
		assertFalse(TerrainSettings.DEFAULT.write().containsKey("stoneSeas"));
		assertEquals(TerrainSettings.DEFAULT, TerrainSettings.read(TerrainSettings.DEFAULT.write(), new Properties()));
	}

	static Properties properties(String... pairs) {
		Properties properties = new Properties();
		for (int pair = 0; pair < pairs.length; pair += 2) {
			properties.setProperty(pairs[pair], pairs[pair + 1]);
		}
		return properties;
	}
}
