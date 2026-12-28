package dev.microvoxel.worldgen.surface;

/** Continuous, seeded shapes for loose surface materials. Distances are in blocks. */
public final class SurfaceRelief {
	public enum Kind { NONE, DESERT, BEACH, BANK, STONY_SHORE }
	public enum Deposit { ORIGINAL, SAND, GRAVEL }
	private final long seed;
	private final double windX, windZ, phase;

	public SurfaceRelief(long seed) {
		this.seed = seed;
		double angle = unit(seed) * Math.PI * 2;
		windX = Math.cos(angle);
		windZ = Math.sin(angle);
		phase = unit(seed ^ 0x75BA91L) * 1000;
	}

	/** A long shallow windward face and a shorter lee face, with smooth crests and troughs. */
	public static double dune(double cycle) {
		double t = cycle - Math.floor(cycle);
		return t < 0.76 ? smooth(t / 0.76) : 1 - smooth((t - 0.76) / 0.24);
	}

	/** Meet unchanged structure foundations gradually, rather than cutting a wall along their chunk edge. */
	public static double structureFade(double distance) { return ramp(0, 8, distance); }

	/** Surface displacement; ocean water levels and the base height are not moved. */
	public double offset(Kind kind, double x, double z, double height, double slope, int seaLevel, double waterDistance) {
		double gentle = 1 - ramp(0.45, 1.1, slope);
		if (gentle == 0 || kind == Kind.NONE) return 0;
		double u = windX * x + windZ * z, v = -windZ * x + windX * z;
		double bend = 3.5 * noise(x / 78, z / 78, 1) + 1.8 * noise(x / 31, z / 31, 2);
		double quiet = ramp(-0.28, 0.35, noise(x / 71, z / 71, 3));
		double value = switch (kind) {
			case DESERT -> {
				double ridge = dune((u + bend + phase) / 38 + 0.08 * Math.sin(v / 27));
				double windRibs = Math.pow(0.5 + 0.5 * Math.cos((u + bend * 0.4) * Math.PI / 2.4 + phase), 3);
				double patches = ramp(0.05, 0.5, noise(x / 19, z / 19, 4));
				double dry = ramp(0, 5, height - seaLevel) * ramp(0.5, 5, waterDistance);
				yield dry * (quiet * (3.6 * ridge - 0.65) + patches * 0.27 * windRibs);
			}
			case BEACH -> {
				double inland = ramp(0.25, 3, waterDistance);
				double berm = Math.exp(-square((height - seaLevel - 1.4) / 1.6));
				double continuity = 0.72 + 0.28 * noise(x / 36, z / 36, 5);
				double ripple = 0.19 * quiet * Math.cos((u + bend) / 2.2 + phase);
				yield inland * (0.65 * berm * continuity + ripple) - 0.22 * Math.exp(-square((height - seaLevel) / 0.8));
			}
			case BANK -> {
				double edge = 1 - ramp(1, 5, waterDistance);
				double scallop = 0.2 + 0.8 * ramp(-0.3, 0.45, noise(x / 5, z / 5, 6));
				yield -0.48 * edge * scallop;
			}
			case STONY_SHORE -> {
				double edge = 1 - ramp(1, 6, waterDistance);
				double joints = Math.pow(0.5 + 0.5 * Math.cos((u + bend) / 2.8 + phase), 10);
				// Low wave-cut benches remain broad, with deeper joints between them.
				double shelf = height - (seaLevel + Math.floor((height - seaLevel) / 0.75) * 0.75);
				double shore = Math.exp(-square((height - seaLevel - 0.4) / 2.4));
				yield -edge * (0.2 + 0.55 * joints + 0.35 * shelf * shore);
			}
			default -> 0;
		};
		return value * gentle;
	}

	/** Coherent sediment patches follow the water line rather than forming isolated speckles. */
	public Deposit deposit(Kind kind, double x, double z, double height, double slope, int waterLevel, double waterDistance) {
		if (kind == Kind.NONE || kind == Kind.DESERT || waterDistance > 5 || slope > 0.65 || Math.abs(height - waterLevel) > 2.5)
			return Deposit.ORIGINAL;
		double patch = noise(x / 8, z / 8, 7) * 0.7 + noise(x / 23, z / 23, 8) * 0.3;
		if (kind == Kind.STONY_SHORE) return patch > 0.28 ? Deposit.GRAVEL : patch < -0.42 ? Deposit.SAND : Deposit.ORIGINAL;
		return patch > 0.38 ? Deposit.GRAVEL : Deposit.ORIGINAL;
	}

	/** Loose sand accumulates against an outcrop, more deeply on its lee side. */
	public double sandApron(double dx, double dz, double standingAbove) {
		double distance = Math.hypot(dx, dz);
		if (distance >= 3.5 || standingAbove <= 0.25) return 0;
		double lee = distance < 1e-9 ? 0.5 : 0.5 + 0.5 * (dx * windX + dz * windZ) / distance;
		return (0.22 + 0.48 * lee) * (1 - ramp(1, 3.5, distance)) * ramp(0.25, 1.5, standingAbove);
	}

	/** Bilinear world-space height; the same point has the same result on either side of a chunk. */
	public static double between(double h00, double h10, double h01, double h11, double x, double z) {
		return (1 - z) * (h00 + x * (h10 - h00)) + z * (h01 + x * (h11 - h01));
	}

	/** Occupancy against one shared height field, including complete removal and added surface blocks. */
	public static long mask(double[] heights, int y) {
		long mask = 0;
		for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
			for (int sy = 0; sy < 4; sy++) if (y + sy * 0.25 + 0.125 < heights[x + 4 * z])
				mask |= 1L << dev.microvoxel.terrain.geometry.QuarterMask.index(x, sy, z);
		}
		return mask;
	}

	private double noise(double x, double z, long salt) {
		long ix = (long) Math.floor(x), iz = (long) Math.floor(z);
		double tx = smooth(x - ix), tz = smooth(z - iz);
		return between(sample(ix, iz, salt), sample(ix + 1, iz, salt), sample(ix, iz + 1, salt), sample(ix + 1, iz + 1, salt), tx, tz);
	}

	private double sample(long x, long z, long salt) {
		return unit(seed ^ x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L) * 2 - 1;
	}
	private static double unit(long key) {
		key = (key ^ key >>> 30) * 0xBF58476D1CE4E5B9L;
		key = (key ^ key >>> 27) * 0x94D049BB133111EBL;
		return ((key ^ key >>> 31) >>> 11) * 0x1.0p-53;
	}
	private static double square(double x) { return x * x; }
	private static double ramp(double low, double high, double x) { return smooth(dev.microvoxel.MathCompat.clamp((x - low) / (high - low), 0, 1)); }
	private static double smooth(double x) { return x * x * (3 - 2 * x); }
}
