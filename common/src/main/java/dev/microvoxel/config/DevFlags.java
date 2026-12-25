package dev.microvoxel.config;

/**
 * What is only to be had from the command line, as {@code -Dmicrovoxel.<name>=<value>}, for development: to compare
 * with, to look at something more of, or to have a test told more. None of it is a setting, and none is kept. Those
 * that are fields are read once, as the game starts; those that are methods are read again each time, so that a probe
 * can change them while the game runs.
 */
public final class DevFlags {
	/** {@code faceCulling=false} draws the faces of terrain that its neighbours hide, to compare. */
	public static final boolean FACE_CULLING = Boolean.parseBoolean(System.getProperty("microvoxel.faceCulling", "true"));
	/** {@code crossBlockMerge=false} disables section-level cross-block greedy meshing in SodiumDirectMesher. */
	public static final boolean CROSS_BLOCK_MERGE = Boolean.parseBoolean(System.getProperty("microvoxel.crossBlockMerge", "true"));
	/** {@code directMesher=false} disables SodiumDirectMesher and falls back to Sodium BlockRenderer (for A/B benchmarks). */
	public static final boolean DIRECT_MESHER = Boolean.parseBoolean(System.getProperty("microvoxel.directMesher", "true"));
	/** {@code zeroRebuildLod=false} disables same-VBO half-LOD tier switching and falls back to DarkTerrain rebuilds. */
	public static final boolean ZERO_REBUILD_LOD = Boolean.parseBoolean(System.getProperty("microvoxel.zeroRebuildLod", "true"));
	/** {@code brickDda=true} enables the experimental OpenGL 4.3 Tight-AABB Brick DDA pass for 1/8 fine and high-face 1/4 blocks. */
	public static final boolean BRICK_DDA = Boolean.parseBoolean(System.getProperty("microvoxel.brickDda", "false"));
	/** {@code brickDdaMinFaces=8}: minimum exposed greedy faces required before a non-fine 1/4 block routes to Brick DDA. */
	public static final int BRICK_DDA_MIN_FACES = positiveInt("microvoxel.brickDdaMinFaces", 8);
	/**
	 * {@code fallenLogs}: how many of the round trees of a new world have come down, zero to one. More of them than
	 * there are is for looking at them.
	 */
	public static final double FALLEN_LOGS = share("microvoxel.fallenLogs", 0.1);
	/**
	 * {@code stoneSeas.share}: how much of the land of a new world the seas of stone are looked for in, zero to one.
	 * All of it is for looking at them: they lie wherever the ground lets them.
	 */
	public static final double STONE_SEAS = share("microvoxel.stoneSeas.share", 0.07);
	/** {@code sidecar.interactionTest}: the block updates that go with the terrain's are counted, for a test to see they were sent. */
	public static final boolean INTERACTION_TEST = Boolean.getBoolean("microvoxel.sidecar.interactionTest");
	/** {@code devCommands=true}: registers development-only commands ({@code /microvoxel impact}, {@code /microvoxel blast}) in release jars. */
	public static final boolean DEV_COMMANDS = Boolean.getBoolean("microvoxel.devCommands");

	private DevFlags() {
	}

	/** {@code surfacePassages=false} leaves out the passages squeezed between the surface and the caves under it. */
	public static boolean surfacePassages() {
		return Boolean.parseBoolean(System.getProperty("microvoxel.surfacePassages", "true"));
	}

	/** {@code waterPassages=false} leaves out the passages from water down into caves. */
	public static boolean waterPassages() {
		return Boolean.parseBoolean(System.getProperty("microvoxel.waterPassages", "true"));
	}

	/** {@code streams.test}: each stream that is refined tells of it in the log, not only the first. */
	public static boolean streamsTest() {
		return Boolean.getBoolean("microvoxel.streams.test");
	}

	/** {@code voxyBoundaryOverlap}: quarter terrain and Voxy's are both drawn where they meet, see {@code VoxyBoundaryShaders}. */
	public static boolean voxyBoundaryOverlap() {
		return Boolean.getBoolean("microvoxel.voxyBoundaryOverlap");
	}

	private static double share(String name, double otherwise) {
		try {
			return Math.clamp(Double.parseDouble(System.getProperty(name, "")), 0, 1);
		} catch (NumberFormatException none) {
			return otherwise;
		}
	}

	private static int positiveInt(String name, int otherwise) {
		try {
			int parsed = Integer.parseInt(System.getProperty(name, "").trim());
			return parsed > 0 ? parsed : otherwise;
		} catch (NumberFormatException none) {
			return otherwise;
		}
	}
}
