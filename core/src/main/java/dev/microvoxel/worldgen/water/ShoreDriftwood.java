package dev.microvoxel.worldgen.water;

import java.util.SplittableRandom;
import dev.microvoxel.terrain.geometry.QuarterMask;

/** Sparse, short washed trunks. Every candidate belongs entirely to one chunk. */
public final class ShoreDriftwood {
	private ShoreDriftwood() { }
	public record Log(double x, double z, double dx, double dz, double length, double radius, boolean spruce) {
		/** Wood cells above and below the sand line; the writer leaves deeply buried cells as ground. */
		public long mask(int bx, int by, int bz, double from, double to) {
			long result = 0;
			for (int qz = 0; qz < 4; qz++) for (int qy = 0; qy < 4; qy++) for (int qx = 0; qx < 4; qx++) {
				double px = bx + qx * 0.25 + 0.125 - x, pz = bz + qz * 0.25 + 0.125 - z;
				double along = px * dx + pz * dz, across = -px * dz + pz * dx;
				if (Math.abs(along) > length * 0.5) continue;
				double t = along / length + 0.5;
				double r = radius * (1 - 0.22 * t) + 0.025 * Math.sin(along * 5);
				double py = by + qy * 0.25 + 0.125 - (from + t * (to - from));
				if (across * across + py * py <= r * r) result |= 1L << QuarterMask.index(qx, qy, qz);
			}
			return result;
		}
	}
	public static Log candidate(long seed, int cellX, int cellZ) {
		SplittableRandom random = new SplittableRandom(seed ^ cellX * 0x9E3779B97F4A7C15L ^ cellZ * 0xC2B2AE3D27D4EB4FL ^ 0x51DEB815L);
		if (random.nextDouble() >= 0.28) return null;
		double x = cellX * 32.0 + 8 + random.nextInt(2) * 16 + random.nextDouble(-1, 1);
		double z = cellZ * 32.0 + 8 + random.nextInt(2) * 16 + random.nextDouble(-1, 1);
		double angle = random.nextDouble(Math.PI * 2);
		return new Log(x, z, Math.cos(angle), Math.sin(angle), random.nextDouble(3.5, 6.5), random.nextDouble(0.35, 0.55), random.nextBoolean());
	}
}
