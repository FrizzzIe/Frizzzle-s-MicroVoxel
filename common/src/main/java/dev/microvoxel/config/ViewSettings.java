package dev.microvoxel.config;

import java.util.Properties;

/**
 * The settings of how terrain is drawn, which are not of the terrain: what is drawn goes by them at once. They are
 * kept by {@link MicrovoxelConfig}, beside the {@link TerrainSettings}.
 *
 * @param detailDistance    within how many chunks of the camera terrain that no light reaches is drawn as it is. Farther
 *                          off it is drawn as whole blocks, see {@code dev.microvoxel.client.model.DarkTerrain}; 0 is all
 *                          of it as it is. Fixed to {@link #DEFAULT_DETAIL} in normal play (overridable via
 *                          {@code -Dmicrovoxel.detailDistance}).
 * @param cubeStones        whether the tilted stones of {@link dev.microvoxel.worldgen.surface.StoneSeas} are drawn as small
 *                          cubes that are turned as the stone is, see {@code dev.microvoxel.terrain.rock.RockCubes}, rather
 *                          than smooth as they are worn. It was {@code stoneCubes} when the stones were cubes unless told
 *                          otherwise, which is not read, so that they are smooth now there as well.
 * @param lodEdge           how many chunks at the edge of what the game draws have their quarter terrain drawn as whole
 *                          blocks, where an external LOD mod draws the land beyond as whole blocks too; 0 is none of them
 * @param fullDetailPercent percentage of the effective render distance kept at full microvoxel resolution before outer
 *                          sections switch to half-resolution LOD ({@code 25..100}); {@code 100} disables half-LOD
 *                          completely with zero extra VBO overhead
 * @param wholeDistance     legacy command-line override ({@code -Dmicrovoxel.wholeDistance}): from how many chunks of the
 *                          camera on all quarter terrain is drawn as whole blocks; 0 is none of it
 * @param simpleShadows     from how many chunks of the camera on quarter terrain casts its shadow from a coarser shape of
 *                          it, drawn only into the shadow map, see {@code dev.microvoxel.client.model.ShadowProxy}; 0 is
 *                          none of it. It is only of use with a shader pack in Iris.
 * @param smoothSnow        whether snow terrain is drawn as a surface fitted through its quarter columns, which goes
 *                          smoothly over steps of a quarter or two, rather than as the steps; see
 *                          {@link dev.microvoxel.terrain.geometry.SnowSurface}
 */
public record ViewSettings(int detailDistance, boolean cubeStones, int lodEdge, int fullDetailPercent, int wholeDistance, int simpleShadows,
		boolean smoothSnow) {
	/** Default unlit underground simplification radius in chunks. */
	public static final int DEFAULT_DETAIL = 3;
	/** The most chunks that a distance is, short of all of them. */
	public static final int WIDEST_DETAIL = 32;
	/** The most chunks that {@link #lodEdge} is. */
	public static final int WIDEST_EDGE = 8;
	/** Minimum full-detail render distance percentage when half-resolution LOD is enabled. */
	public static final int MIN_FULL_DETAIL_PERCENT = 25;
	/** 100% full detail: disables half-resolution LOD completely. */
	public static final int MAX_FULL_DETAIL_PERCENT = 100;
	/** UI slider step size for {@link #fullDetailPercent}. */
	public static final int FULL_DETAIL_STEP = 5;
	/** Minimum full-detail chunk floor around the camera when half-resolution LOD is enabled. */
	public static final int MIN_HALF_LOD_CHUNKS = 2;

	public static final ViewSettings DEFAULT = new ViewSettings(DEFAULT_DETAIL, false, 1, MAX_FULL_DETAIL_PERCENT, 0, 2, true);

	public ViewSettings {
		detailDistance = Math.clamp(detailDistance, 0, WIDEST_DETAIL);
		lodEdge = Math.clamp(lodEdge, 0, WIDEST_EDGE);
		fullDetailPercent = Math.clamp(fullDetailPercent, MIN_FULL_DETAIL_PERCENT, MAX_FULL_DETAIL_PERCENT);
		wholeDistance = Math.clamp(wholeDistance, 0, WIDEST_DETAIL);
		simpleShadows = Math.clamp(simpleShadows, 0, WIDEST_DETAIL);
	}

	/**
	 * Effective chunk distance from the camera at which quarter terrain switches from full resolution to half
	 * resolution for the given effective render distance. Returns {@code 0} when {@link #fullDetailPercent} is 100%.
	 */
	public int halfDistanceChunks(int renderDistance) {
		return halfDistanceChunks(fullDetailPercent, renderDistance);
	}

	/** Computes the half-resolution LOD switch distance in chunks for a percentage and render distance. */
	public static int halfDistanceChunks(int fullDetailPercent, int renderDistance) {
		if (fullDetailPercent >= MAX_FULL_DETAIL_PERCENT) {
			return 0;
		}
		int clamped = Math.clamp(fullDetailPercent, MIN_FULL_DETAIL_PERCENT, MAX_FULL_DETAIL_PERCENT);
		int rd = Math.max(MIN_HALF_LOD_CHUNKS, renderDistance);
		int chunks = (int) Math.round(rd * (clamped / 100.0));
		return Math.clamp(chunks, MIN_HALF_LOD_CHUNKS, Math.max(MIN_HALF_LOD_CHUNKS, rd - 1));
	}

	/**
	 * @param overriding what has {@code microvoxel.<name>} for the settings that are not to be the file's. What cannot
	 *                   be made out is as it is by default; a distance of more chunks than there can be is the most.
	 */
	public static ViewSettings read(Properties file, Properties overriding) {
		String cubes = SettingsFile.value(file, overriding, "cubeStones"), smooth = SettingsFile.value(file, overriding, "smoothSnow");
		return new ViewSettings(
				overrideChunks(overriding, "detailDistance", DEFAULT.detailDistance),
				cubes != null && cubes.trim().equalsIgnoreCase("true"),
				chunks(file, overriding, "lodEdge", DEFAULT.lodEdge),
				percent(file, overriding, "fullDetailPercent", DEFAULT.fullDetailPercent),
				overrideChunks(overriding, "wholeDistance", DEFAULT.wholeDistance),
				chunks(file, overriding, "simpleShadows", DEFAULT.simpleShadows),
				smooth == null ? DEFAULT.smoothSnow : !smooth.trim().equalsIgnoreCase("false"));
	}

	/** The settings as {@link #read} reads them. */
	public Properties write() {
		Properties file = new Properties();
		file.setProperty("cubeStones", Boolean.toString(cubeStones));
		file.setProperty("lodEdge", Integer.toString(lodEdge));
		file.setProperty("fullDetailPercent", Integer.toString(fullDetailPercent));
		file.setProperty("simpleShadows", Integer.toString(simpleShadows));
		file.setProperty("smoothSnow", Boolean.toString(smoothSnow));
		return file;
	}

	private static int overrideChunks(Properties overriding, String name, int otherwise) {
		return chunks(new Properties(), overriding, name, otherwise);
	}

	private static int chunks(Properties file, Properties overriding, String name, int otherwise) {
		String value = SettingsFile.value(file, overriding, name);
		try {
			if (value != null && Integer.parseInt(value.trim()) >= 0) {
				// More than there can be is held to the most by the record.
				return Integer.parseInt(value.trim());
			}
		} catch (NumberFormatException notANumber) {
			// The default, as for a distance that is not one.
		}
		return otherwise;
	}

	private static int percent(Properties file, Properties overriding, String name, int otherwise) {
		String value = SettingsFile.value(file, overriding, name);
		try {
			if (value != null) {
				int parsed = Integer.parseInt(value.trim());
				if (parsed >= 0) {
					return Math.clamp(parsed, MIN_FULL_DETAIL_PERCENT, MAX_FULL_DETAIL_PERCENT);
				}
			}
		} catch (NumberFormatException notANumber) {
			// The default when the property cannot be parsed.
		}
		return otherwise;
	}
}
