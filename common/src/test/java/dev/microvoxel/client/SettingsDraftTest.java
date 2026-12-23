package dev.microvoxel.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.microvoxel.client.SettingsDraft.Category;
import dev.microvoxel.client.SettingsDraft.OptionId;
import dev.microvoxel.client.SettingsDraft.Scope;
import dev.microvoxel.client.SettingsDraft.Section;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.config.ViewSettings;
import org.junit.jupiter.api.Test;

class SettingsDraftTest {
	@Test
	void coversAllTerrainAndViewSettingsFields() {
		assertEquals(17 + 4, OptionId.values().length);
		assertEquals(18, TerrainSettings.class.getRecordComponents().length);
		assertEquals(7, ViewSettings.class.getRecordComponents().length);

		Set<OptionId> grouped = new HashSet<>();
		for (Category cat : Category.values()) {
			grouped.addAll(SettingsDraft.optionsIn(cat));
		}
		assertEquals(OptionId.values().length, grouped.size());
	}

	@Test
	void roundTripsAllOptionsIndependently() {
		SettingsDraft draft = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);
		assertEquals(TerrainSettings.DEFAULT, draft.toTerrainSettings());
		assertEquals(ViewSettings.DEFAULT, draft.toViewSettings());
		assertEquals(0, draft.changedCount());

		for (OptionId id : OptionId.values()) {
			if (id.isSlider()) {
				draft.setNormalized(id, 0.5);
			} else {
				draft.toggle(id);
			}
		}

		TerrainSettings terrain = draft.toTerrainSettings();
		ViewSettings view = draft.toViewSettings();
		assertNotEquals(TerrainSettings.DEFAULT.enabled(), terrain.enabled());
		assertNotEquals(TerrainSettings.DEFAULT.superSmooth(), terrain.superSmooth());
		assertNotEquals(TerrainSettings.DEFAULT.stepWidth(), terrain.stepWidth());
		assertNotEquals(TerrainSettings.DEFAULT.snow(), terrain.snow());
		assertNotEquals(TerrainSettings.DEFAULT.tellus(), terrain.tellus());
		assertNotEquals(TerrainSettings.DEFAULT.cliffs(), terrain.cliffs());
		assertNotEquals(TerrainSettings.DEFAULT.caves(), terrain.caves());
		assertNotEquals(TerrainSettings.DEFAULT.trees(), terrain.trees());
		assertNotEquals(TerrainSettings.DEFAULT.corals(), terrain.corals());
		assertNotEquals(TerrainSettings.DEFAULT.dripstone(), terrain.dripstone());
		assertEquals(TerrainSettings.DEFAULT.stoneSeas(), terrain.stoneSeas());
		assertFalse(terrain.stoneSeas());
		assertNotEquals(TerrainSettings.DEFAULT.biomeDetails(), terrain.biomeDetails());
		assertNotEquals(TerrainSettings.DEFAULT.hybrids(), terrain.hybrids());
		assertNotEquals(TerrainSettings.DEFAULT.erosion(), terrain.erosion());
		assertNotEquals(TerrainSettings.DEFAULT.fineCorals(), terrain.fineCorals());
		assertNotEquals(TerrainSettings.DEFAULT.nether(), terrain.nether());
		assertNotEquals(TerrainSettings.DEFAULT.fineLeaves(), terrain.fineLeaves());
		assertNotEquals(TerrainSettings.DEFAULT.deepSnow(), terrain.deepSnow());

		// Hidden background view fields stay preserved untouched.
		assertEquals(ViewSettings.DEFAULT.detailDistance(), view.detailDistance());
		assertEquals(ViewSettings.DEFAULT.cubeStones(), view.cubeStones());
		assertFalse(view.cubeStones());
		assertEquals(ViewSettings.DEFAULT.wholeDistance(), view.wholeDistance());
		assertNotEquals(ViewSettings.DEFAULT.lodEdge(), view.lodEdge());
		assertNotEquals(ViewSettings.DEFAULT.fullDetailPercent(), view.fullDetailPercent());
		assertNotEquals(ViewSettings.DEFAULT.simpleShadows(), view.simpleShadows());
		assertNotEquals(ViewSettings.DEFAULT.smoothSnow(), view.smoothSnow());
		assertEquals(OptionId.values().length, draft.changedCount());
	}

	@Test
	void hidesLodEdgeWhenNoExternalLodModIsLoaded() {
		SettingsDraft withoutLod = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, false, 12);
		assertFalse(withoutLod.isVisible(OptionId.LOD_EDGE));
		assertFalse(withoutLod.visibleOptionsIn(Category.RENDERING).contains(OptionId.LOD_EDGE));
		assertTrue(withoutLod.visibleOptionsIn(Category.RENDERING).contains(OptionId.FULL_DETAIL_PERCENT));
		assertFalse(withoutLod.search("lodEdge", id -> id.key, id -> "").contains(OptionId.LOD_EDGE));

		SettingsDraft withLod = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);
		assertTrue(withLod.isVisible(OptionId.LOD_EDGE));
		assertTrue(withLod.visibleOptionsIn(Category.RENDERING).contains(OptionId.LOD_EDGE));
		assertTrue(withLod.search("lodEdge", id -> id.key, id -> "").contains(OptionId.LOD_EDGE));
	}

	@Test
	void enforcesDependencyAndActiveRules() {
		SettingsDraft draft = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);
		assertTrue(draft.isActive(OptionId.STEP_WIDTH));
		assertTrue(draft.isActive(OptionId.FINE_LEAVES));
		assertTrue(draft.isActive(OptionId.FINE_CORALS));

		// Super smooth disables step width
		draft.setBoolean(OptionId.SUPER_SMOOTH, true);
		assertFalse(draft.isActive(OptionId.STEP_WIDTH));
		assertEquals("microvoxel.settings.req.noSuperSmooth", draft.inactiveReasonKey(OptionId.STEP_WIDTH));

		// Trees / corals gate their fine children
		draft.setBoolean(OptionId.TREES, false);
		assertFalse(draft.isActive(OptionId.FINE_LEAVES));
		assertEquals("microvoxel.settings.req.trees", draft.inactiveReasonKey(OptionId.FINE_LEAVES));

		draft.setBoolean(OptionId.CORALS, false);
		assertFalse(draft.isActive(OptionId.FINE_CORALS));
		assertEquals("microvoxel.settings.req.corals", draft.inactiveReasonKey(OptionId.FINE_CORALS));

		// Master switch disables terrain & feature options, but leaves gameplay & rendering active
		draft.setBoolean(OptionId.ENABLED, false);
		assertTrue(draft.isActive(OptionId.ENABLED));
		assertFalse(draft.isActive(OptionId.EROSION));
		assertFalse(draft.isActive(OptionId.TREES));
		assertEquals("microvoxel.settings.req.enabled", draft.inactiveReasonKey(OptionId.EROSION));
		assertTrue(draft.isActive(OptionId.SNOW));
		assertTrue(draft.isActive(OptionId.DEEP_SNOW));
		for (OptionId id : SettingsDraft.optionsIn(Category.RENDERING)) {
			assertTrue(draft.isActive(id), () -> "Rendering option must stay active: " + id);
		}
	}

	@Test
	void sliderMappingsMatchRangesAndSpecialEnds() {
		SettingsDraft draft = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);

		draft.setNormalized(OptionId.STEP_WIDTH, 0.0);
		assertEquals(0.25, draft.stepWidth());
		draft.setNormalized(OptionId.STEP_WIDTH, 1.0);
		assertEquals(4.0, draft.stepWidth());

		// Direction A: 100% is rightmost (full detail, off), 25% is leftmost, snapping to 5% increments.
		assertEquals(100, draft.getInt(OptionId.FULL_DETAIL_PERCENT));
		assertEquals(1.0, draft.getNormalized(OptionId.FULL_DETAIL_PERCENT));
		assertEquals("microvoxel.settings.value.fullDetail", draft.displayValue(OptionId.FULL_DETAIL_PERCENT).translationKey());

		draft.setNormalized(OptionId.FULL_DETAIL_PERCENT, 0.0);
		assertEquals(ViewSettings.MIN_FULL_DETAIL_PERCENT, draft.getInt(OptionId.FULL_DETAIL_PERCENT));
		SettingsDraft.ValueDisplay lowDisplay = draft.displayValue(OptionId.FULL_DETAIL_PERCENT);
		assertEquals("microvoxel.settings.value.percentChunks", lowDisplay.translationKey());
		assertEquals("25", lowDisplay.arg());
		assertEquals("3", lowDisplay.secondArg());

		draft.setRenderDistance(16);
		assertEquals("4", draft.displayValue(OptionId.FULL_DETAIL_PERCENT).secondArg());

		draft.setNormalized(OptionId.FULL_DETAIL_PERCENT, 1.0);
		assertEquals(ViewSettings.MAX_FULL_DETAIL_PERCENT, draft.getInt(OptionId.FULL_DETAIL_PERCENT));
		assertEquals("microvoxel.settings.value.fullDetail", draft.displayValue(OptionId.FULL_DETAIL_PERCENT).translationKey());

		draft.setNormalized(OptionId.LOD_EDGE, 1.0);
		assertEquals(ViewSettings.WIDEST_EDGE, draft.getInt(OptionId.LOD_EDGE));
	}

	@Test
	void resetsAndChunkReloadDetectionWork() {
		SettingsDraft draft = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);
		draft.setBoolean(OptionId.CLIFFS, false);
		draft.setInt(OptionId.FULL_DETAIL_PERCENT, 60);
		assertEquals(2, draft.changedCount());
		assertEquals(1, draft.categoryChangedCount(Category.TERRAIN));
		assertEquals(1, draft.categoryChangedCount(Category.RENDERING));
		assertFalse(draft.requiresChunkReload(ViewSettings.DEFAULT));

		draft.setBoolean(OptionId.SMOOTH_SNOW, false);
		assertTrue(draft.requiresChunkReload(ViewSettings.DEFAULT));

		draft.resetCategory(Category.TERRAIN);
		assertTrue(draft.isCategoryDefault(Category.TERRAIN));
		assertFalse(draft.isCategoryDefault(Category.RENDERING));

		draft.reset(OptionId.SMOOTH_SNOW);
		assertFalse(draft.requiresChunkReload(ViewSettings.DEFAULT));

		draft.resetAll();
		assertTrue(draft.isAllDefault());
		assertEquals(0, draft.changedCount());
	}

	@Test
	void searchMatchesAcrossCategories() {
		SettingsDraft draft = new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12);
		List<OptionId> snowMatches = draft.search("snow", id -> id.key, id -> "");
		assertTrue(snowMatches.contains(OptionId.SNOW));
		assertTrue(snowMatches.contains(OptionId.DEEP_SNOW));
		assertTrue(snowMatches.contains(OptionId.SMOOTH_SNOW));
		assertTrue(draft.search("   ", id -> id.key, id -> "").isEmpty());
	}

	@Test
	void translationFilesContainAllKeysUsedByMenu() throws IOException {
		JsonObject en = readLang("en_us.json");
		JsonObject zh = readLang("zh_cn.json");

		Set<String> required = new HashSet<>(List.of(
				"microvoxel.settings.title",
				"microvoxel.settings.note",
				"microvoxel.settings.search",
				"microvoxel.settings.search.hint",
				"microvoxel.settings.search.results",
				"microvoxel.settings.search.empty",
				"microvoxel.settings.unsaved",
				"microvoxel.settings.resetTab",
				"microvoxel.settings.resetAll",
				"microvoxel.settings.save",
				"microvoxel.settings.inspector.hint",
				"microvoxel.settings.inspector.current",
				"microvoxel.settings.inspector.default",
				"microvoxel.settings.banner.disabled",
				"microvoxel.settings.req.enabled",
				"microvoxel.settings.req.noSuperSmooth",
				"microvoxel.settings.req.trees",
				"microvoxel.settings.req.corals",
				"microvoxel.settings.value.on",
				"microvoxel.settings.value.off",
				"microvoxel.settings.value.fullDetail",
				"microvoxel.settings.value.percentChunks",
				"microvoxel.settings.value.blocks",
				"microvoxel.settings.value.chunks"
		));
		for (Category cat : Category.values()) {
			required.add(cat.titleKey());
			required.add(cat.descriptionKey());
			required.add("microvoxel.settings.banner." + cat.key);
		}
		for (Section sec : Section.values()) {
			required.add(sec.titleKey());
		}
		for (Scope scope : Scope.values()) {
			required.add(scope.labelKey());
		}
		for (OptionId id : OptionId.values()) {
			required.add(id.labelKey());
			required.add(id.tooltipKey());
			if (id.requirementKey != null) {
				required.add(id.requirementKey);
			}
		}

		for (String key : required) {
			assertTrue(en.has(key) && !en.get(key).getAsString().isBlank(), "Missing en_us key: " + key);
			assertTrue(zh.has(key) && !zh.get(key).getAsString().isBlank(), "Missing zh_cn key: " + key);
		}
	}

	private static JsonObject readLang(String file) throws IOException {
		Path path = Path.of("src/main/resources/assets/microvoxel/lang", file);
		if (!Files.isRegularFile(path)) {
			path = Path.of("common/src/main/resources/assets/microvoxel/lang", file);
		}
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(reader).getAsJsonObject();
		}
	}
}
