package dev.microvoxel.worldgen.surface;


/**
 * Reads the surface through a block off as sixteen column heights in quarters, in the order {@code x + 4 * z},
 * as {@link dev.microvoxel.terrain.geometry.QuarterMask#fromColumns} takes them.
 *
 * <p>A column's height is that of the surface at its centre, rounded to a quarter: the terrain is sampled at
 * the centres of the block's quarter cells, just as octants sample it at the centres of its eighths. Nothing is
 * extrapolated beyond those centres, so a block the surface does not come near is empty or whole.
 */
public final class QuarterColumns {
	private QuarterColumns() {
	}

	/**
	 * @param samples the density at the centres of the block's octants from {@code offset}, in the order of
	 *                their bits
	 * @param scale   see {@link #level}
	 * @return false if the block is not a height field: there is open space under solid in some column
	 */
	public static boolean ofDensity(double[] samples, int offset, double scale, byte[] levels) {
		double l00 = samples[offset], l10 = samples[offset + 1], l01 = samples[offset + 4], l11 = samples[offset + 5];
		double h00 = samples[offset + 2], h10 = samples[offset + 3], h01 = samples[offset + 6], h11 = samples[offset + 7];
		// Quick check: if every octant sample is strictly positive or strictly negative by enough margin,
		// skip per-cell bilinear interpolation? Wait: keep exact IEEE-754 evaluation order with hoisted x-terms.
		for (int ix = 0; ix < 4; ix++) {
			double x = ix * 0.5 - 0.25, ox = 1 - x;
			double lowA = ox * l00 + x * l10, lowB = ox * l01 + x * l11;
			double highA = ox * h00 + x * h10, highB = ox * h01 + x * h11;
			for (int iz = 0; iz < 4; iz++) {
				double z = iz * 0.5 - 0.25, oz = 1 - z;
				double low = oz * lowA + z * lowB;
				double high = oz * highA + z * highB;
				// The density at the centres of the column's lowest and highest quarter cells.
				double bottom = 1.25 * low - 0.25 * high, top = 1.25 * high - 0.25 * low;
				int cell = ix | (iz << 2);
				if (top > 0) {
					if (!(bottom > 0)) {
						return false;
					}
					levels[cell] = 4;
				} else if (bottom > 0) {
					// Density falls from low to high here, so this is within the block and well conditioned.
					levels[cell] = (byte) level(0.25 + 0.5 * low / (low - high), scale);
				} else {
					levels[cell] = 0;
				}
			}
		}
		return true;
	}

	/**
	 * The lowest density of the block's quarter cells, to ask what fills the space a shape leaves open. The
	 * density between the samples is linear along each axis, so it is lowest at one of the outermost cells.
	 */
	public static double lowestDensity(double[] samples, int offset) {
		double l00 = samples[offset], l10 = samples[offset + 1], l01 = samples[offset + 4], l11 = samples[offset + 5];
		double h00 = samples[offset + 2], h10 = samples[offset + 3], h01 = samples[offset + 6], h11 = samples[offset + 7];
		double lowest = Double.POSITIVE_INFINITY;
		for (int corner = 0; corner < 4; corner++) {
			double x = (corner & 1) == 0 ? -0.25 : 1.25, z = (corner & 2) == 0 ? -0.25 : 1.25;
			double ox = 1 - x, oz = 1 - z;
			double low = oz * (ox * l00 + x * l10) + z * (ox * l01 + x * l11);
			double high = oz * (ox * h00 + x * h10) + z * (ox * h01 + x * h11);
			lowest = Math.min(lowest, Math.min(1.25 * low - 0.25 * high, 1.25 * high - 0.25 * low));
		}
		return lowest;
	}

	/** The samples of one layer of octants, taken as far between them as x and z say. */
	private static double between(double[] samples, int offset, double x, double z) {
		return (1 - z) * ((1 - x) * samples[offset] + x * samples[offset + 1])
				+ z * ((1 - x) * samples[offset + 4] + x * samples[offset + 5]);
	}

	/** Full quarter occupancy for non-heightfield regions, using the same local interpolation as ofDensity. */
	public static long occupancy(double[] samples, int offset) {
		long mask = 0;
		for (int z = 0; z < 4; z++) {
			for (int x = 0; x < 4; x++) {
				double px = x * 0.5 - 0.25, pz = z * 0.5 - 0.25;
				double low = between(samples, offset, px, pz), high = between(samples, offset + 2, px, pz);
				for (int y = 0; y < 4; y++) {
					double py = y * 0.5 - 0.25;
					if ((1 - py) * low + py * high > 0) {
						mask |= 1L << dev.microvoxel.terrain.geometry.QuarterMask.index(x, y, z);
					}
				}
			}
		}
		return mask;
	}

	/**
	 * @param h00 the height of the surface above the block's bottom at a quarter of the way along x and z,
	 *            the others likewise in the order of the octants
	 */
	public static void ofHeights(double h00, double h10, double h01, double h11, double scale, byte[] levels) {
		for (int cell = 0; cell < 16; cell++) {
			double x = (cell & 3) * 0.5 - 0.25, z = (cell >> 2) * 0.5 - 0.25;
			levels[cell] = (byte) level((1 - z) * ((1 - x) * h00 + x * h10) + z * ((1 - x) * h01 + x * h11), scale);
		}
	}

	/**
	 * Rounds a height to quarters.
	 *
	 * @param scale how much of the block's height the steps between empty and whole are spread over, from 0 to
	 *              1. At 1 this is plain rounding. Less draws the steps in around half height, so that ground
	 *              which is nearly level is whole or absent as vanilla would have it, and all that is left of
	 *              the quarters is a few treads where it steps from one block to the next.
	 */
	public static int level(double height, double scale) {
		double above = height - 0.5, step = 0.25 * scale;
		return above >= 1.5 * step ? 4 : above >= 0.5 * step ? 3 : above >= -0.5 * step ? 2 : above >= -1.5 * step ? 1 : 0;
	}

	/**
	 * The scale that leaves quarters where octants would leave a half-height strip along a step.
	 *
	 * @param reach how far from half height the surface gets within half that strip's width, see
	 *              {@link dev.microvoxel.worldgen.OctantFill}. Each of the three treads between whole blocks then spans as much.
	 */
	public static double scale(double reach) {
		return reach < 0.25 ? reach * 4 : 1;
	}
}
