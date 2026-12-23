package dev.microvoxel.client;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.config.ViewSettings;

/**
 * Pure-Java draft state, grouping, dependency rules, and slider value mapping for {@link MicrovoxelConfigScreen}.
 */
final class SettingsDraft {
	static final double NARROWEST_STEP = 0.25;
	static final double WIDEST_STEP = 4.0;
	private static final DecimalFormat BLOCKS = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));

	enum Category {
		TERRAIN("terrain", Scope.NEW_CHUNKS),
		FEATURES("features", Scope.NEW_CHUNKS),
		GAMEPLAY("gameplay", Scope.EXISTING_WORLD),
		RENDERING("rendering", Scope.IMMEDIATE);

		final String key;
		final Scope defaultScope;

		Category(String key, Scope defaultScope) {
			this.key = key;
			this.defaultScope = defaultScope;
		}

		String titleKey() {
			return "microvoxel.settings.category." + key;
		}

		String descriptionKey() {
			return "microvoxel.settings.category." + key + ".desc";
		}
	}

	enum Section {
		CORE("core"),
		LANDFORMS("landforms"),
		SURFACES("surfaces"),
		FLORA("flora"),
		CAVE_FEATURES("caveFeatures"),
		INTERACTION("interaction"),
		VISUALS("visuals"),
		LOD("lod"),
		SHADERS("shaders");

		final String key;

		Section(String key) {
			this.key = key;
		}

		String titleKey() {
			return "microvoxel.settings.section." + key;
		}
	}

	enum Scope {
		NEW_CHUNKS("newChunks"),
		EXISTING_WORLD("existingWorld"),
		IMMEDIATE("immediate");

		final String key;

		Scope(String key) {
			this.key = key;
		}

		String labelKey() {
			return "microvoxel.settings.scope." + key;
		}
	}

	enum ControlKind {
		TOGGLE,
		STEP_WIDTH,
		FULL_DETAIL_PERCENT,
		CHUNK_DISTANCE,
		LOD_EDGE
	}

	enum OptionId {
		// Terrain
		ENABLED("enabled", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		SUPER_SMOOTH("superSmooth", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		STEP_WIDTH("stepWidth", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, ControlKind.STEP_WIDTH, true, null),
		TELLUS("tellus", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),

		EROSION("erosion", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		CLIFFS("cliffs", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		CAVES("caves", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		NETHER("nether", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),

		// Features
		BIOME_DETAILS("biomeDetails", Category.FEATURES, Section.SURFACES, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		HYBRIDS("hybrids", Category.FEATURES, Section.SURFACES, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),

		TREES("trees", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		FINE_LEAVES("fineLeaves", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, ControlKind.TOGGLE, true, null),
		CORALS("corals", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),
		FINE_CORALS("fineCorals", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, ControlKind.TOGGLE, true, null),

		DRIPSTONE("dripstone", Category.FEATURES, Section.CAVE_FEATURES, Scope.NEW_CHUNKS, ControlKind.TOGGLE, false, null),

		// Gameplay
		SNOW("snow", Category.GAMEPLAY, Section.INTERACTION, Scope.EXISTING_WORLD, ControlKind.TOGGLE, false, null),
		DEEP_SNOW("deepSnow", Category.GAMEPLAY, Section.INTERACTION, Scope.EXISTING_WORLD, ControlKind.TOGGLE, false, null),

		// Rendering
		SMOOTH_SNOW("smoothSnow", Category.RENDERING, Section.VISUALS, Scope.IMMEDIATE, ControlKind.TOGGLE, false, null),

		FULL_DETAIL_PERCENT("fullDetailPercent", Category.RENDERING, Section.LOD, Scope.IMMEDIATE, ControlKind.FULL_DETAIL_PERCENT, false, "microvoxel.settings.req.sodium"),
		LOD_EDGE("lodEdge", Category.RENDERING, Section.LOD, Scope.IMMEDIATE, ControlKind.LOD_EDGE, false, "microvoxel.settings.req.sodiumLod"),

		SIMPLE_SHADOWS("simpleShadows", Category.RENDERING, Section.SHADERS, Scope.IMMEDIATE, ControlKind.CHUNK_DISTANCE, false, "microvoxel.settings.req.sodiumIris");

		final String key;
		final Category category;
		final Section section;
		final Scope scope;
		final ControlKind kind;
		final boolean indented;
		final String requirementKey;

		OptionId(String key, Category category, Section section, Scope scope, ControlKind kind, boolean indented, String requirementKey) {
			this.key = key;
			this.category = category;
			this.section = section;
			this.scope = scope;
			this.kind = kind;
			this.indented = indented;
			this.requirementKey = requirementKey;
		}

		String labelKey() {
			return kind == ControlKind.TOGGLE
					? "microvoxel.settings." + key
					: "microvoxel.settings." + key + ".label";
		}

		String tooltipKey() {
			return "microvoxel.settings." + key + ".tooltip";
		}

		boolean isSlider() {
			return kind != ControlKind.TOGGLE;
		}
	}

	record ValueDisplay(String translationKey, String arg, String secondArg) {
		ValueDisplay(String translationKey, String arg) {
			this(translationKey, arg, null);
		}
	}

	private static final Map<Category, List<OptionId>> BY_CATEGORY = new EnumMap<>(Category.class);
	static {
		for (Category cat : Category.values()) {
			BY_CATEGORY.put(cat, new ArrayList<>());
		}
		for (OptionId id : OptionId.values()) {
			BY_CATEGORY.get(id.category).add(id);
		}
	}

	private final TerrainSettings initialTerrain;
	private final ViewSettings initialView;
	private final boolean lodModPresent;
	private int renderDistance;

	private boolean enabled, superSmooth, snow, tellus, cliffs, caves, trees, corals, dripstone, stoneSeas, biomeDetails, hybrids, erosion, fineCorals, nether, fineLeaves, deepSnow;
	private double stepWidth;
	private int detailDistance, lodEdge, fullDetailPercent, wholeDistance, simpleShadows;
	private boolean stoneCubes, smoothSnow;

	SettingsDraft(TerrainSettings terrain, ViewSettings view) {
		this(terrain, view, DarkTerrain.hasLodMod(), 12);
	}

	SettingsDraft(TerrainSettings terrain, ViewSettings view, boolean lodModPresent, int renderDistance) {
		this.initialTerrain = terrain;
		this.initialView = view;
		this.lodModPresent = lodModPresent;
		this.renderDistance = Math.max(ViewSettings.MIN_HALF_LOD_CHUNKS, renderDistance);
		applyTerrain(terrain);
		applyView(view);
	}

	void setRenderDistance(int renderDistance) {
		this.renderDistance = Math.max(ViewSettings.MIN_HALF_LOD_CHUNKS, renderDistance);
	}

	boolean isVisible(OptionId id) {
		return id != OptionId.LOD_EDGE || lodModPresent;
	}

	private void applyTerrain(TerrainSettings settings) {
		enabled = settings.enabled();
		superSmooth = settings.superSmooth();
		stepWidth = settings.stepWidth();
		snow = settings.snow();
		tellus = settings.tellus();
		erosion = settings.erosion();
		cliffs = settings.cliffs();
		caves = settings.caves();
		trees = settings.trees();
		corals = settings.corals();
		fineCorals = settings.fineCorals();
		nether = settings.nether();
		fineLeaves = settings.fineLeaves();
		deepSnow = settings.deepSnow();
		dripstone = settings.dripstone();
		stoneSeas = settings.stoneSeas();
		biomeDetails = settings.biomeDetails();
		hybrids = settings.hybrids();
	}

	private void applyView(ViewSettings view) {
		detailDistance = view.detailDistance();
		stoneCubes = view.cubeStones();
		lodEdge = view.lodEdge();
		fullDetailPercent = view.fullDetailPercent();
		wholeDistance = view.wholeDistance();
		simpleShadows = view.simpleShadows();
		smoothSnow = view.smoothSnow();
	}

	TerrainSettings initialTerrain() {
		return initialTerrain;
	}

	ViewSettings initialView() {
		return initialView;
	}

	TerrainSettings toTerrainSettings() {
		return new TerrainSettings(enabled, superSmooth, stepWidth, snow, tellus, cliffs, caves, trees, corals,
				dripstone, stoneSeas, biomeDetails, hybrids, erosion, fineCorals, nether, fineLeaves, deepSnow);
	}

	ViewSettings toViewSettings() {
		return new ViewSettings(detailDistance, stoneCubes, lodEdge, fullDetailPercent, wholeDistance, simpleShadows, smoothSnow);
	}

	boolean requiresChunkReload(ViewSettings previous) {
		ViewSettings current = toViewSettings();
		return current.simpleShadows() != previous.simpleShadows()
				|| current.cubeStones() != previous.cubeStones()
				|| current.smoothSnow() != previous.smoothSnow();
	}

	static List<OptionId> optionsIn(Category category) {
		return List.copyOf(BY_CATEGORY.get(category));
	}

	List<OptionId> visibleOptionsIn(Category category) {
		List<OptionId> visible = new ArrayList<>();
		for (OptionId id : BY_CATEGORY.get(category)) {
			if (isVisible(id)) {
				visible.add(id);
			}
		}
		return visible;
	}

	List<OptionId> search(String query, Function<OptionId, String> labelResolver, Function<OptionId, String> descResolver) {
		String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		if (needle.isEmpty()) {
			return List.of();
		}
		List<OptionId> matches = new ArrayList<>();
		for (OptionId id : OptionId.values()) {
			if (!isVisible(id)) {
				continue;
			}
			String label = labelResolver.apply(id).toLowerCase(Locale.ROOT);
			String desc = descResolver.apply(id).toLowerCase(Locale.ROOT);
			String key = id.key.toLowerCase(Locale.ROOT);
			if (label.contains(needle) || desc.contains(needle) || key.contains(needle)) {
				matches.add(id);
			}
		}
		return matches;
	}

	boolean isActive(OptionId id) {
		return switch (id) {
			case ENABLED, SNOW, DEEP_SNOW,
					SMOOTH_SNOW, FULL_DETAIL_PERCENT, LOD_EDGE, SIMPLE_SHADOWS -> true;
			case STEP_WIDTH -> enabled && !superSmooth;
			case FINE_LEAVES -> enabled && trees;
			case FINE_CORALS -> enabled && corals;
			default -> enabled;
		};
	}

	String inactiveReasonKey(OptionId id) {
		if (isActive(id)) {
			return null;
		}
		if (!enabled) {
			return "microvoxel.settings.req.enabled";
		}
		return switch (id) {
			case STEP_WIDTH -> "microvoxel.settings.req.noSuperSmooth";
			case FINE_LEAVES -> "microvoxel.settings.req.trees";
			case FINE_CORALS -> "microvoxel.settings.req.corals";
			default -> "microvoxel.settings.req.enabled";
		};
	}

	boolean getBoolean(OptionId id) {
		return switch (id) {
			case ENABLED -> enabled;
			case SUPER_SMOOTH -> superSmooth;
			case TELLUS -> tellus;
			case EROSION -> erosion;
			case CLIFFS -> cliffs;
			case CAVES -> caves;
			case NETHER -> nether;
			case BIOME_DETAILS -> biomeDetails;
			case HYBRIDS -> hybrids;
			case TREES -> trees;
			case FINE_LEAVES -> fineLeaves;
			case CORALS -> corals;
			case FINE_CORALS -> fineCorals;
			case DRIPSTONE -> dripstone;
			case SNOW -> snow;
			case DEEP_SNOW -> deepSnow;
			case SMOOTH_SNOW -> smoothSnow;
			default -> throw new IllegalArgumentException("Not a boolean option: " + id);
		};
	}

	void setBoolean(OptionId id, boolean value) {
		switch (id) {
			case ENABLED -> enabled = value;
			case SUPER_SMOOTH -> superSmooth = value;
			case TELLUS -> tellus = value;
			case EROSION -> erosion = value;
			case CLIFFS -> cliffs = value;
			case CAVES -> caves = value;
			case NETHER -> nether = value;
			case BIOME_DETAILS -> biomeDetails = value;
			case HYBRIDS -> hybrids = value;
			case TREES -> trees = value;
			case FINE_LEAVES -> fineLeaves = value;
			case CORALS -> corals = value;
			case FINE_CORALS -> fineCorals = value;
			case DRIPSTONE -> dripstone = value;
			case SNOW -> snow = value;
			case DEEP_SNOW -> deepSnow = value;
			case SMOOTH_SNOW -> smoothSnow = value;
			default -> throw new IllegalArgumentException("Not a boolean option: " + id);
		}
	}

	void toggle(OptionId id) {
		setBoolean(id, !getBoolean(id));
	}

	double stepWidth() {
		return stepWidth;
	}

	int getInt(OptionId id) {
		return switch (id) {
			case FULL_DETAIL_PERCENT -> fullDetailPercent;
			case LOD_EDGE -> lodEdge;
			case SIMPLE_SHADOWS -> simpleShadows;
			default -> throw new IllegalArgumentException("Not an int slider option: " + id);
		};
	}

	void setInt(OptionId id, int value) {
		switch (id) {
			case FULL_DETAIL_PERCENT -> fullDetailPercent = Math.clamp(value, ViewSettings.MIN_FULL_DETAIL_PERCENT, ViewSettings.MAX_FULL_DETAIL_PERCENT);
			case LOD_EDGE -> lodEdge = Math.clamp(value, 0, ViewSettings.WIDEST_EDGE);
			case SIMPLE_SHADOWS -> simpleShadows = Math.clamp(value, 0, ViewSettings.WIDEST_DETAIL);
			default -> throw new IllegalArgumentException("Not an int slider option: " + id);
		}
	}

	void setStepWidth(double value) {
		if (Double.isFinite(value)) {
			double clamped = Math.clamp(value, NARROWEST_STEP, WIDEST_STEP);
			stepWidth = Math.round(clamped * 4.0) / 4.0;
		}
	}

	double getNormalized(OptionId id) {
		return switch (id) {
			case STEP_WIDTH -> Math.clamp((stepWidth - NARROWEST_STEP) / (WIDEST_STEP - NARROWEST_STEP), 0.0, 1.0);
			case FULL_DETAIL_PERCENT -> Math.clamp(
					(fullDetailPercent - ViewSettings.MIN_FULL_DETAIL_PERCENT)
							/ (double) (ViewSettings.MAX_FULL_DETAIL_PERCENT - ViewSettings.MIN_FULL_DETAIL_PERCENT),
					0.0, 1.0);
			case SIMPLE_SHADOWS -> simpleShadows / (double) ViewSettings.WIDEST_DETAIL;
			case LOD_EDGE -> lodEdge / (double) ViewSettings.WIDEST_EDGE;
			default -> getBoolean(id) ? 1.0 : 0.0;
		};
	}

	void setNormalized(OptionId id, double normalized) {
		double t = Math.clamp(normalized, 0.0, 1.0);
		switch (id) {
			case STEP_WIDTH -> stepWidth = Math.round((NARROWEST_STEP + t * (WIDEST_STEP - NARROWEST_STEP)) * 4.0) / 4.0;
			case FULL_DETAIL_PERCENT -> {
				int steps = (ViewSettings.MAX_FULL_DETAIL_PERCENT - ViewSettings.MIN_FULL_DETAIL_PERCENT) / ViewSettings.FULL_DETAIL_STEP;
				fullDetailPercent = ViewSettings.MIN_FULL_DETAIL_PERCENT + (int) Math.round(t * steps) * ViewSettings.FULL_DETAIL_STEP;
			}
			case SIMPLE_SHADOWS -> simpleShadows = (int) Math.round(t * ViewSettings.WIDEST_DETAIL);
			case LOD_EDGE -> lodEdge = (int) Math.round(t * ViewSettings.WIDEST_EDGE);
			default -> throw new IllegalArgumentException("Not a slider option: " + id);
		}
	}

	ValueDisplay displayValue(OptionId id) {
		return formatValue(id, this);
	}

	static ValueDisplay defaultDisplayValue(OptionId id) {
		return formatValue(id, new SettingsDraft(TerrainSettings.DEFAULT, ViewSettings.DEFAULT, true, 12));
	}

	private static ValueDisplay formatValue(OptionId id, SettingsDraft source) {
		return switch (id.kind) {
			case TOGGLE -> new ValueDisplay(source.getBoolean(id) ? "microvoxel.settings.value.on" : "microvoxel.settings.value.off", null);
			case STEP_WIDTH -> new ValueDisplay("microvoxel.settings.value.blocks", BLOCKS.format(source.stepWidth));
			case FULL_DETAIL_PERCENT -> {
				int pct = source.fullDetailPercent;
				if (pct >= ViewSettings.MAX_FULL_DETAIL_PERCENT) {
					yield new ValueDisplay("microvoxel.settings.value.fullDetail", null);
				}
				int chunks = ViewSettings.halfDistanceChunks(pct, source.renderDistance);
				yield new ValueDisplay("microvoxel.settings.value.percentChunks", Integer.toString(pct), Integer.toString(chunks));
			}
			case CHUNK_DISTANCE, LOD_EDGE -> {
				int d = source.getInt(id);
				yield d == 0
						? new ValueDisplay("microvoxel.settings.value.off", null)
						: new ValueDisplay("microvoxel.settings.value.chunks", Integer.toString(d));
			}
		};
	}

	boolean isDefault(OptionId id) {
		return equalsIn(id, TerrainSettings.DEFAULT, ViewSettings.DEFAULT);
	}

	boolean isChanged(OptionId id) {
		return !equalsIn(id, initialTerrain, initialView);
	}

	private boolean equalsIn(OptionId id, TerrainSettings t, ViewSettings v) {
		return switch (id) {
			case ENABLED -> enabled == t.enabled();
			case SUPER_SMOOTH -> superSmooth == t.superSmooth();
			case STEP_WIDTH -> Double.compare(stepWidth, t.stepWidth()) == 0;
			case TELLUS -> tellus == t.tellus();
			case EROSION -> erosion == t.erosion();
			case CLIFFS -> cliffs == t.cliffs();
			case CAVES -> caves == t.caves();
			case NETHER -> nether == t.nether();
			case BIOME_DETAILS -> biomeDetails == t.biomeDetails();
			case HYBRIDS -> hybrids == t.hybrids();
			case TREES -> trees == t.trees();
			case FINE_LEAVES -> fineLeaves == t.fineLeaves();
			case CORALS -> corals == t.corals();
			case FINE_CORALS -> fineCorals == t.fineCorals();
			case DRIPSTONE -> dripstone == t.dripstone();
			case SNOW -> snow == t.snow();
			case DEEP_SNOW -> deepSnow == t.deepSnow();
			case SMOOTH_SNOW -> smoothSnow == v.smoothSnow();
			case FULL_DETAIL_PERCENT -> fullDetailPercent == v.fullDetailPercent();
			case LOD_EDGE -> lodEdge == v.lodEdge();
			case SIMPLE_SHADOWS -> simpleShadows == v.simpleShadows();
		};
	}

	boolean isCategoryDefault(Category category) {
		for (OptionId id : BY_CATEGORY.get(category)) {
			if (isVisible(id) && !isDefault(id)) {
				return false;
			}
		}
		return true;
	}

	boolean isAllDefault() {
		for (OptionId id : OptionId.values()) {
			if (isVisible(id) && !isDefault(id)) {
				return false;
			}
		}
		return true;
	}

	int changedCount() {
		int count = 0;
		for (OptionId id : OptionId.values()) {
			if (isVisible(id) && isChanged(id)) {
				count++;
			}
		}
		return count;
	}

	int categoryChangedCount(Category category) {
		int count = 0;
		for (OptionId id : BY_CATEGORY.get(category)) {
			if (isVisible(id) && isChanged(id)) {
				count++;
			}
		}
		return count;
	}

	void reset(OptionId id) {
		TerrainSettings dt = TerrainSettings.DEFAULT;
		ViewSettings dv = ViewSettings.DEFAULT;
		switch (id) {
			case ENABLED -> enabled = dt.enabled();
			case SUPER_SMOOTH -> superSmooth = dt.superSmooth();
			case STEP_WIDTH -> stepWidth = dt.stepWidth();
			case TELLUS -> tellus = dt.tellus();
			case EROSION -> erosion = dt.erosion();
			case CLIFFS -> cliffs = dt.cliffs();
			case CAVES -> caves = dt.caves();
			case NETHER -> nether = dt.nether();
			case BIOME_DETAILS -> biomeDetails = dt.biomeDetails();
			case HYBRIDS -> hybrids = dt.hybrids();
			case TREES -> trees = dt.trees();
			case FINE_LEAVES -> fineLeaves = dt.fineLeaves();
			case CORALS -> corals = dt.corals();
			case FINE_CORALS -> fineCorals = dt.fineCorals();
			case DRIPSTONE -> dripstone = dt.dripstone();
			case SNOW -> snow = dt.snow();
			case DEEP_SNOW -> deepSnow = dt.deepSnow();
			case SMOOTH_SNOW -> smoothSnow = dv.smoothSnow();
			case FULL_DETAIL_PERCENT -> fullDetailPercent = dv.fullDetailPercent();
			case LOD_EDGE -> lodEdge = dv.lodEdge();
			case SIMPLE_SHADOWS -> simpleShadows = dv.simpleShadows();
		}
	}

	void resetCategory(Category category) {
		for (OptionId id : BY_CATEGORY.get(category)) {
			if (isVisible(id)) {
				reset(id);
			}
		}
	}

	void resetAll() {
		applyTerrain(TerrainSettings.DEFAULT);
		applyView(ViewSettings.DEFAULT);
	}

	/** Used by {@link dev.microvoxel.client.debug.SettingsProbe} to exercise option toggles without widget lookup. */
	void flipNonMasterBooleans() {
		for (OptionId id : OptionId.values()) {
			if (id != OptionId.ENABLED && !id.isSlider()) {
				toggle(id);
			}
		}
	}
}
