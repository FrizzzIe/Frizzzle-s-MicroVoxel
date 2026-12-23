package dev.microvoxel.api;

/**
 * What other mods may ask of Microvoxel. Compile against the {@code microvoxel-api} jar alone; at run time the
 * classes are those of the installed mod, so check that it is loaded before touching any of them.
 */
public final class MicrovoxelApi {
	/** Raised whenever something here changes in a way that breaks a mod compiled against an earlier version. */
	public static final int VERSION = 1;

	private static volatile MicrovoxelTerrain terrain;
	private static volatile MicrovoxelSnow snow;

	private MicrovoxelApi() {
	}

	/**
	 * The terrain of quarter-block cells.
	 *
	 * @throws IllegalStateException before Microvoxel has been initialised
	 */
	public static MicrovoxelTerrain terrain() {
		MicrovoxelTerrain terrain = MicrovoxelApi.terrain;
		if (terrain == null) throw new IllegalStateException("Microvoxel has not been initialised yet");
		return terrain;
	}

	/**
	 * Deep snow, which skis sink into: see {@link MicrovoxelSnow}. Added after the first version, so check for this
	 * method before calling it if an older Microvoxel may be installed.
	 *
	 * @throws IllegalStateException before Microvoxel has been initialised
	 */
	public static MicrovoxelSnow snow() {
		MicrovoxelSnow snow = MicrovoxelApi.snow;
		if (snow == null) throw new IllegalStateException("Microvoxel has not been initialised yet");
		return snow;
	}

	/** Only for Microvoxel itself, which hands over what the API is answered by while it initialises. */
	public static void provide(MicrovoxelTerrain terrain) {
		if (MicrovoxelApi.terrain != null) throw new IllegalStateException("Microvoxel's API has already been provided");
		MicrovoxelApi.terrain = terrain;
	}

	/** Only for Microvoxel itself, as {@link #provide(MicrovoxelTerrain)}. */
	public static void provide(MicrovoxelSnow snow) {
		if (MicrovoxelApi.snow != null) throw new IllegalStateException("Microvoxel's snow has already been provided");
		MicrovoxelApi.snow = snow;
	}
}
