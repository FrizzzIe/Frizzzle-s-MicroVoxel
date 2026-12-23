package dev.microvoxel.worldgen.water;

import dev.microvoxel.terrain.geometry.QuarterMask;

/** A shallow, sea-facing cavity in rock, with its roof and submerged footing left intact. */
public final class ShoreNotches {
	public static final double REACH = 1.8;
	private final long seed;
	public ShoreNotches(long seed) { this.seed = seed; }

	/** Horizontal retreat varies slowly along a coast, independently of block and chunk boundaries. */
	public double depth(double x, double z, double y, int seaLevel) {
		if (y <= seaLevel - 1.05 || y >= seaLevel + 1.25) return 0;
		double height = (y - seaLevel - 0.1) / 1.15;
		if (Math.abs(height) >= 1) return 0;
		double sx = x / 13, sz = z / 13;
		long ix = (long) Math.floor(sx), iz = (long) Math.floor(sz);
		double tx = smooth(sx - ix), tz = smooth(sz - iz);
		double a = sample(ix, iz) * (1 - tx) + sample(ix + 1, iz) * tx;
		double b = sample(ix, iz + 1) * (1 - tx) + sample(ix + 1, iz + 1) * tx;
		return (1.05 + 0.7 * (a * (1 - tz) + b * tz)) * Math.sqrt(1 - height * height);
	}

	/** Distances are from the sixteen horizontal quarter centres to admissible original sea cells. */
	public long remove(long original, int x, int y, int z, int seaLevel, double[] distances) {
		if (distances.length != 16) throw new IllegalArgumentException("Sixteen shoreline distances required");
		long result = original;
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
			double distance = distances[qx + qz * 4];
			if (!Double.isFinite(distance) || distance < 0 || distance >= REACH) continue;
			for (int qy = 0; qy < 4; qy++)
				if (distance < depth(x + qx * 0.25 + 0.125, z + qz * 0.25 + 0.125, y + qy * 0.25 + 0.125, seaLevel))
					result &= ~(1L << QuarterMask.index(qx, qy, qz));
		}
		return result;
	}

	private double sample(long x, long z) {
		long value = seed ^ x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ 0x574156454E4F5443L;
		value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
		value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
		return ((value ^ value >>> 31) >>> 11) * 0x1.0p-53;
	}
	private static double smooth(double t) { return t * t * (3 - 2 * t); }
}
