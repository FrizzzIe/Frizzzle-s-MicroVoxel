package dev.microvoxel.terrain.geometry;

/**
 * The parts of a block's top face that half-block terrain can reach, and so that snow lying on it can cover. A
 * footprint's ID is stored in saves: a bit {@code x | z << 1} for each quadrant.
 */
public final class SnowFootprints {
	public static final int LAST_ID = 15;
	private static final int[] CELLS = new int[LAST_ID + 1];
	private static final TerrainTemplate[] SHAPES = new TerrainTemplate[LAST_ID + 1];

	static {
		for (int quadrants = 0; quadrants <= LAST_ID; quadrants++) {
			for (int cell = 0; cell < 16; cell++) {
				if ((quadrants & 1 << ((cell & 3) / 2 + 2 * ((cell >> 2) / 2))) != 0) {
					CELLS[quadrants] |= 1 << cell;
				}
			}
			byte[] heights = new byte[4];
			for (int quadrant = 0; quadrant < 4; quadrant++) {
				heights[quadrant] = (byte) (quadrants >> quadrant & 1);
			}
			SHAPES[quadrants] = new TerrainTemplate(2, heights);
		}
	}

	private SnowFootprints() {
	}

	/** A bit for each of the sixteen quarter columns, {@code x + 4 * z}. */
	public static int cells(int footprint) {
		return CELLS[footprint];
	}

	/** The footprint as columns one unit high. */
	public static TerrainTemplate shape(int footprint) {
		return SHAPES[footprint];
	}
}
