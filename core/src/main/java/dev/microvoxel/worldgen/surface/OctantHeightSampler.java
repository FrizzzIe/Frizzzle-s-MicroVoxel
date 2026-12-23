package dev.microvoxel.worldgen.surface;

/** Converts four continuous surface samples into the octants of a block. */
public final class OctantHeightSampler {
	private OctantHeightSampler() {
	}

	/**
	 * Heights use the generator's integer block sampling coordinates, rather than block-top coordinates.
	 * Samples are at x/z minus or plus a quarter block, in the order 00, 10, 01, 11.
	 * As with the noise sampler, flat ground is kept whole except in a strip around a whole-block step.
	 */
	public static int mask(int y, double h00, double h10, double h01, double h11, int vanillaSurface, double stepWidth) {
		validate(h00, h10, h01, h11);
		double alongX = h10 + h11 - h00 - h01;
		double alongZ = h01 + h11 - h00 - h10;
		double reach = Math.hypot(alongX, alongZ) * stepWidth / 2;
		return columns(y, h00, h10, h01, h11, vanillaSurface, reach);
	}

	/** Retains fractional flat ground instead of forcing it to the vanilla whole-block surface. */
	public static int rawMask(int y, double h00, double h10, double h01, double h11) {
		validate(h00, h10, h01, h11);
		return columns(y, h00, h10, h01, h11, 0, Double.POSITIVE_INFINITY);
	}

	private static void validate(double h00, double h10, double h01, double h11) {
		if (!Double.isFinite(h00) || !Double.isFinite(h10) || !Double.isFinite(h01) || !Double.isFinite(h11)) {
			throw new IllegalArgumentException("Surface samples must be finite");
		}
	}

	private static int columns(int y, double h00, double h10, double h01, double h11, int vanillaSurface, double reach) {
		return column(y, h00, vanillaSurface, reach, 0)
				| column(y, h10, vanillaSurface, reach, 1)
				| column(y, h01, vanillaSurface, reach, 4)
				| column(y, h11, vanillaSurface, reach, 5);
	}

	private static int column(int y, double height, int vanillaSurface, double reach, int bit) {
		double offset = height - y;
		boolean low = offset > -0.25, high = offset > 0.25;
		if (low != high && reach < 0.25 && Math.abs(offset) > reach) {
			low = high = offset > 0;
		} else if (low != high && reach == 0 && offset == 0) {
			// Tellus rounds positive elevation up and negative elevation down. At an exact integer,
			// the supplied vanilla surface resolves which side owns the boundary.
			low = high = y <= vanillaSurface;
		}
		return (low ? 1 << bit : 0) | (high ? 1 << (bit + 2) : 0);
	}

	/** Tellus fills through its rounded surface block, inclusively. */
	public static double boundary(double scaledElevation, int heightOffset, int resolvedSurface) {
		int rounded = scaledElevation >= 0 ? (int) Math.ceil(scaledElevation) : (int) Math.floor(scaledElevation);
		return scaledElevation + heightOffset + (scaledElevation >= 0 ? 1 : 0)
				+ (resolvedSurface - (rounded + heightOffset));
	}
}
