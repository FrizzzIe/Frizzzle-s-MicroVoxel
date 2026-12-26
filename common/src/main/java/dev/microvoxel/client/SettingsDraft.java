package dev.microvoxel.client;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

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
		ENABLED("enabled", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, false, null,
				d -> d.enabled, (d, v) -> d.enabled = v, (t, v) -> t.enabled()),
		SUPER_SMOOTH("superSmooth", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, false, null,
				d -> d.superSmooth, (d, v) -> d.superSmooth = v, (t, v) -> t.superSmooth()),
		STEP_WIDTH("stepWidth", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, ControlKind.STEP_WIDTH, true, null),
		TELLUS("tellus", Category.TERRAIN, Section.CORE, Scope.NEW_CHUNKS, false, null,
				d -> d.tellus, (d, v) -> d.tellus = v, (t, v) -> t.tellus()),

		EROSION("erosion", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, false, null,
				d -> d.erosion, (d, v) -> d.erosion = v, (t, v) -> t.erosion()),
		CLIFFS("cliffs", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, false, null,
				d -> d.cliffs, (d, v) -> d.cliffs = v, (t, v) -> t.cliffs()),
		CAVES("caves", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, false, null,
				d -> d.caves, (d, v) -> d.caves = v, (t, v) -> t.caves()),
		NETHER("nether", Category.TERRAIN, Section.LANDFORMS, Scope.NEW_CHUNKS, false, null,
				d -> d.nether, (d, v) -> d.nether = v, (t, v) -> t.nether()),

		// Features
		BIOME_DETAILS("biomeDetails", Category.FEATURES, Section.SURFACES, Scope.NEW_CHUNKS, false, null,
				d -> d.biomeDetails, (d, v) -> d.biomeDetails = v, (t, v) -> t.biomeDetails()),
		HYBRIDS("hybrids", Category.FEATURES, Section.SURFACES, Scope.NEW_CHUNKS, false, null,
				d -> d.hybrids, (d, v) -> d.hybrids = v, (t, v) -> t.hybrids()),

		TREES("trees", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, false, null,
				d -> d.trees, (d, v) -> d.trees = v, (t, v) -> t.trees()),
		FINE_LEAVES("fineLeaves", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, true, null,
				d -> d.fineLeaves, (d, v) -> d.fineLeaves = v, (t, v) -> t.fineLeaves()),
		CORALS("corals", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, false, null,
				d -> d.corals, (d, v) -> d.corals = v, (t, v) -> t.corals()),
		FINE_CORALS("fineCorals", Category.FEATURES, Section.FLORA, Scope.NEW_CHUNKS, true, null,
				d -> d.fineCorals, (d, v) -> d.fineCorals = v, (t, v) -> t.fineCorals()),

		DRIPSTONE("dripstone", Category.FEATURES, Section.CAVE_FEATURES, Scope.NEW_CHUNKS, false, null,
				d -> d.dripstone, (d, v) -> d.dripstone = v, (t, v) -> t.dripstone()),

		// Gameplay
		SNOW("snow", Category.GAMEPLAY, Section.INTERACTION, Scope.EXISTING_WORLD, false, null,
				d -> d.snow, (d, v) -> d.snow = v, (t, v) -> t.snow()),
		DEEP_SNOW("deepSnow", Category.GAMEPLAY, Section.INTERACTION, Scope.EXISTING_WORLD, false, null,
				d -> d.deepSnow, (d, v) -> d.deepSnow = v, (t, v) -> t.deepSnow()),

		// Rendering
		SMOOTH_SNOW("smoothSnow", Category.RENDERING, Section.VISUALS, Scope.IMMEDIATE, false, null,
				d -> d.smoothSnow, (d, v) -> d.smoothSnow = v, (t, v) -> v.smoothSnow()),

		FULL_DETAIL_PERCENT("fullDetailPercent", Category.RENDERING, Section.LOD, Scope.IMMEDIATE, ControlKind.FULL_DETAIL_PERCENT,
				false, "microvoxel.settings.req.sodium",
				d -> d.fullDetailPercent, (d, v) -> d.fullDetailPercent = v, ViewSettings::fullDetailPercent,
				ViewSettings.MIN_FULL_DETAIL_PERCENT, ViewSettings.MAX_FULL_DETAIL_PERCENT, ViewSettings.FULL_DETAIL_STEP),
		LOD_EDGE("lodEdge", Category.RENDERING, Section.LOD, Scope.IMMEDIATE, ControlKind.LOD_EDGE,
				false, "microvoxel.settings.req.sodiumLod",
				d -> d.lodEdge, (d, v) -> d.lodEdge = v, ViewSettings::lodEdge,
				0, ViewSettings.WIDEST_EDGE, 1),

		SIMPLE_SHADOWS("simpleShadows", Category.RENDERING, Section.SHADERS, Scope.IMMEDIATE, ControlKind.CHUNK_DISTANCE,
				false, "microvoxel.settings.req.sodiumIris",
				d -> d.simpleShadows, (d, v) -> d.simpleShadows = v, ViewSettings::simpleShadows,
				0, ViewSettings.WIDEST_DETAIL, 1);

		final String key;
		final Category category;
		final Section section;
		final Scope scope;
		final ControlKind kind;
		final boolean indented;
		final String requirementKey;
		private final Predicate<SettingsDraft> boolGetter;
		private final BiConsumer<SettingsDraft, Boolean> boolSetter;
		private final BiPredicate<TerrainSettings, ViewSettings> boolFromSettings;
		private final ToIntFunction<SettingsDraft> intGetter;
		private final ObjIntConsumer<SettingsDraft> intSetter;
		private final ToIntFunction<ViewSettings> intFromView;
		private final int minInt, maxInt, intStep;

		/** Boolean toggle option descriptor. */
		OptionId(String key, Category category, Section section, Scope scope, boolean indented, String requirementKey,
				Predicate<SettingsDraft> boolGetter, BiConsumer<SettingsDraft, Boolean> boolSetter,
				BiPredicate<TerrainSettings, ViewSettings> boolFromSettings) {
			this.key = key;
			this.category = category;
			this.section = section;
			this.scope = scope;
			this.kind = ControlKind.TOGGLE;
			this.indented = indented;
			this.requirementKey = requirementKey;
			this.boolGetter = boolGetter;
			this.boolSetter = boolSetter;
			this.boolFromSettings = boolFromSettings;
			this.intGetter = null;
			this.intSetter = null;
			this.intFromView = null;
			this.minInt = 0;
			this.maxInt = 0;
			this.intStep = 1;
		}

		/** Int slider option descriptor. */
		OptionId(String key, Category category, Section section, Scope scope, ControlKind kind, boolean indented, String requirementKey,
				ToIntFunction<SettingsDraft> intGetter, ObjIntConsumer<SettingsDraft> intSetter,
				ToIntFunction<ViewSettings> intFromView, int minInt, int maxInt, int intStep) {
			this.key = key;
			this.category = category;
			this.section = section;
			this.scope = scope;
			this.kind = kind;
			this.indented = indented;
			this.requirementKey = requirementKey;
			this.boolGetter = null;
			this.boolSetter = null;
			this.boolFromSettings = null;
			this.intGetter = intGetter;
			this.intSetter = intSetter;
			this.intFromView = intFromView;
			this.minInt = minInt;
			this.maxInt = maxInt;
			this.intStep = intStep;
		}

		/** Double slider option descriptor ({@link #STEP_WIDTH}). */
		OptionId(String key, Category category, Section section, Scope scope, ControlKind kind, boolean indented, String requirementKey) {
			this.key = key;
			this.category = category;
			this.section = section;
			this.scope = scope;
			this.kind = kind;
			this.indented = indented;
			this.requirementKey = requirementKey;
			this.boolGetter = null;
			this.boolSetter = null;
			this.boolFromSettings = null;
			this.intGetter = null;
			this.intSetter = null;
			this.intFromView = null;
			this.minInt = 0;
			this.maxInt = 0;
			this.intStep = 1;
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
		if (id.boolGetter == null) {
			throw new IllegalArgumentException("Not a boolean option: " + id);
		}
		return id.boolGetter.test(this);
	}

	void setBoolean(OptionId id, boolean value) {
		if (id.boolSetter == null) {
			throw new IllegalArgumentException("Not a boolean option: " + id);
		}
		id.boolSetter.accept(this, value);
	}

	void toggle(OptionId id) {
		setBoolean(id, !getBoolean(id));
	}

	double stepWidth() {
		return stepWidth;
	}

	int getInt(OptionId id) {
		if (id.intGetter == null) {
			throw new IllegalArgumentException("Not an int slider option: " + id);
		}
		return id.intGetter.applyAsInt(this);
	}

	void setInt(OptionId id, int value) {
		if (id.intSetter == null) {
			throw new IllegalArgumentException("Not an int slider option: " + id);
		}
		id.intSetter.accept(this, Math.clamp(value, id.minInt, id.maxInt));
	}

	void setStepWidth(double value) {
		if (Double.isFinite(value)) {
			double clamped = Math.clamp(value, NARROWEST_STEP, WIDEST_STEP);
			stepWidth = Math.round(clamped * 4.0) / 4.0;
		}
	}

	double getNormalized(OptionId id) {
		if (id == OptionId.STEP_WIDTH) {
			return Math.clamp((stepWidth - NARROWEST_STEP) / (WIDEST_STEP - NARROWEST_STEP), 0.0, 1.0);
		}
		if (id.intGetter != null) {
			return Math.clamp((id.intGetter.applyAsInt(this) - id.minInt) / (double) (id.maxInt - id.minInt), 0.0, 1.0);
		}
		return getBoolean(id) ? 1.0 : 0.0;
	}

	void setNormalized(OptionId id, double normalized) {
		double t = Math.clamp(normalized, 0.0, 1.0);
		if (id == OptionId.STEP_WIDTH) {
			stepWidth = Math.round((NARROWEST_STEP + t * (WIDEST_STEP - NARROWEST_STEP)) * 4.0) / 4.0;
			return;
		}
		if (id.intSetter != null) {
			int steps = (id.maxInt - id.minInt) / id.intStep;
			id.intSetter.accept(this, id.minInt + (int) Math.round(t * steps) * id.intStep);
			return;
		}
		throw new IllegalArgumentException("Not a slider option: " + id);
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
		if (id.boolGetter != null) {
			return id.boolGetter.test(this) == id.boolFromSettings.test(t, v);
		}
		if (id.intGetter != null) {
			return id.intGetter.applyAsInt(this) == id.intFromView.applyAsInt(v);
		}
		return Double.compare(stepWidth, t.stepWidth()) == 0;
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
		if (id.boolSetter != null) {
			id.boolSetter.accept(this, id.boolFromSettings.test(TerrainSettings.DEFAULT, ViewSettings.DEFAULT));
		} else if (id.intSetter != null) {
			id.intSetter.accept(this, id.intFromView.applyAsInt(ViewSettings.DEFAULT));
		} else {
			stepWidth = TerrainSettings.DEFAULT.stepWidth();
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
