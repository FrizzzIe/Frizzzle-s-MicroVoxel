package dev.microvoxel.mixin.compat;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TriedVersionsTest {
	@Test
	void versionsAreComparedByTheirLeadingNumbers() {
		assertEquals(0, TriedVersions.compare("0.8.13+mc1.21.1", "0.8.13"));
		assertEquals(0, TriedVersions.compare("0.8", "0.8.0"));
		assertTrue(TriedVersions.compare("0.8.13", "0.8.9") > 0);
		assertTrue(TriedVersions.compare("0.10", "0.9") > 0);
		assertTrue(TriedVersions.compare("0.6.13+mc1.21.1", "0.8") < 0);
		assertTrue(TriedVersions.compare("1.0.0-beta.2", "0.9") > 0);
		// What has no number at its start is before all that have.
		assertTrue(TriedVersions.compare("snapshot", "0.1") < 0);
	}

	@Test
	void theTriedVersionsGoFromTheFirstToBelowTheSecond() {
		TriedVersions sodium = TriedVersions.OF.get("sodium");
		assertTrue(sodium.holds("0.8.13+mc1.21.1"));
		assertTrue(sodium.holds("0.8.0"));
		assertFalse(sodium.holds("0.9.0+mc1.21.1"));
		assertFalse(sodium.holds("0.6.13+mc1.21.1"));
		assertTrue(TriedVersions.OF.get("tellus").holds("0.8.3"));
		assertNull(TriedVersions.OF.get("voxy"));
	}
}
