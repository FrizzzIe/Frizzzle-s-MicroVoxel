package dev.microvoxel.worldgen.cliff;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A collapse and its runout share one plan. Coordinates are local to an owning chunk. */
public final class CliffRockfall {
	private CliffRockfall() { }

	interface Ground {
		double height(double x, double z);
		boolean rock(double x, double y, double z);
		default void stage(String stage) { }
	}

	public record Plan(double x, double z, double floor, double bottom, int nx, int nz, long seed) {
		public double tangent(double x, double z) { return -nz * (x - this.x) + nx * (z - this.z); }
		public double outward(double x, double z) { return nx * (x - this.x) + nz * (z - this.z); }
		public double height() { return 6.5 + unit(seed, 6); }

		/** One angular missing slab: broad back, slanting edges, no per-voxel noise. */
		public boolean scar(double x, double y, double z) {
			double v = y - bottom, u = tangent(x, z) - 0.12 * (v - height() * 0.5), d = -outward(x, z);
			return v > 0.18 * u && v < height() - 0.15 * u && Math.abs(u) < 2.7
					&& Math.abs(u) / 2.7 + Math.abs(v - height() * 0.5) / height() < 1.3
					&& d >= -0.5 && d < 2.4 - 0.12 * Math.abs(u) + 0.04 * v;
		}

		/** Three large fragments in a short fan beneath the source; the largest stops nearest it. */
		public int fragment(double x, double y, double z, double scale) {
			double u = tangent(x, z), d = outward(x, z), v = Math.max(0, (y - floor + 0.5) / scale);
			if (slab(u + 0.35, v, d - 3.7, 2.35, 1.7, 3.8, 0.24)) return 0;
			if (slab(u - 2.0, v, d - 4.7, 1.25, 1.05, 2.3, -0.25)) return 1;
			if (slab(u + 1.55, v, d - 6.0, 1.1, 0.85, 1.6, 0.32)) return 2;
			return -1;
		}

		boolean contained() {
			for (double u : new double[] {-3.3, 3.3}) for (double d : new double[] {-4, 7}) {
				double px = x + nx * d - nz * u, pz = z + nz * d + nx * u;
				if (px < 0.25 || px > 15.75 || pz < 0.25 || pz > 15.75) return false;
			}
			return true;
		}
	}

	/** Height checks shortlist locations; actual quarter occupancy confirms the face and its core. */
	static List<Plan> candidates(Ground ground, long seed, int seaLevel, int buildTop) {
		List<Plan> result = new ArrayList<>();
		if (unit(seed, 0) > 0.55) return result;
		for (int nx : new int[] {-1, 0, 1}) for (int nz : new int[] {-1, 0, 1}) {
			if (Math.abs(nx) + Math.abs(nz) != 1) continue;
			for (int fx = 4; fx <= 11; fx++) for (int fz = 4; fz <= 11; fz++) {
				double floor = ground.height(fx + 0.5, fz + 0.5);
				if (!Double.isFinite(floor) || floor <= seaLevel + 1 || floor + 28 >= buildTop) continue;
				double bx = fx + 0.5 - nx * 5, bz = fz + 0.5 - nz * 5;
				if (bx < 1 || bx > 15 || bz < 1 || bz > 15 || ground.height(bx, bz) < floor + 14) continue;
				ground.stage("steep");
				boolean flat = true;
				for (int u = -2; u <= 2; u++) for (int d = -1; d <= 2; d++) {
					double h = ground.height(fx + 0.5 + nx * d - nz * u, fz + 0.5 + nz * d + nx * u);
					if (!Double.isFinite(h) || Math.abs(h - floor) > 3.5) flat = false;
				}
				if (!flat) continue;
				ground.stage("flat-foot");
				for (int anchor : new int[] {8, 12, 16, 20}) for (double distance = 1.5; distance <= 9; distance += 0.25) {
					double x = fx + 0.5 - nx * distance, z = fz + 0.5 - nz * distance;
					if (!ground.rock(x, floor + anchor, z)) continue;
					Plan p = new Plan(x + nx * 0.125, z + nz * 0.125, floor, floor + anchor - 3, nx, nz, seed);
					ground.stage("face-found");
					if (p.contained()) {
						ground.stage("fits-chunk");
						if (protectedFace(p, ground)) { result.add(p); ground.stage("protected-face"); }
					}
					break;
				}
			}
		}
		result.sort(Comparator.comparingLong(p -> CliffRelief.hash((long) (p.x * 4), (long) (p.z * 4), seed, 91)));
		return result;
	}

	private static boolean protectedFace(Plan p, Ground ground) {
		for (double u : new double[] {-2, 0, 2}) {
			for (double v : new double[] {1, 3.5, 6}) {
				double x = p.x - p.nz * u, z = p.z + p.nx * u;
				if (!ground.rock(x - p.nx * 1.75, p.bottom + v, z - p.nz * 1.75)
						|| !ground.rock(x - p.nx * 3.75, p.bottom + v, z - p.nz * 3.75)) return false;
			}
			if (!ground.rock(p.x - p.nx * 3 - p.nz * u, p.bottom + p.height() + 1.5,
					p.z - p.nz * 3 + p.nx * u)) return false;
		}
		return true;
	}

	/** Convex chamfered fragment with a tipped top and an uninterrupted vertical footprint. */
	static boolean slab(double u, double y, double d, double a, double b, double height, double tilt) {
		double top = height + tilt * u - 0.12 * d;
		return Math.abs(u) < a && Math.abs(d) < b && Math.abs(u) / a + Math.abs(d) / b < 1.65
				&& y >= 0 && y < top && y / top + Math.abs(u) / a * 0.28 + Math.abs(d) / b * 0.22 < 1.35;
	}

	static double unit(long seed, long salt) { return (CliffRelief.hash(seed, 0, 0, salt) >>> 11) * 0x1.0p-53; }
}
