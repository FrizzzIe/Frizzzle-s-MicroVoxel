package dev.microvoxel.terrain.geometry;

/** Snow follows the highest surface of each quarter column, including supported gaps at the floor. */
public final class QuarterSnow {
	private QuarterSnow() {
	}

	public static int footprint(long mask, int height) {
		int cells = 0;
		for (int cell = 0; cell < 16; cell++) {
			if (QuarterMask.height(mask, cell & 3, cell >> 2) == height) cells |= 1 << cell;
		}
		return cells;
	}

	/** Snow reaches the floor only in empty columns with solid support immediately below. */
	public static int floor(long mask, int belowTop) {
		return footprint(mask, 0) & belowTop;
	}
}
