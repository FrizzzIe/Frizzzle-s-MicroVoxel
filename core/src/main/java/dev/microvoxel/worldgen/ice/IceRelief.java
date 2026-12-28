package dev.microvoxel.worldgen.ice;

import dev.microvoxel.terrain.geometry.QuarterMask;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** Continuous world-space fields shared by icebergs and their surrounding sea ice. */
public final class IceRelief {
	private static final int PATCH_SIZE = 32;
	private final long seed;
	private final double cos, sin, phase;
	private final Map<Long, List<Crack>> patches = new HashMap<>();

	/** One finite polyline edge; arc distances taper whole paths rather than each individual edge. */
	private record Crack(double x, double z, double dx, double dz, double length,
			double along, double total, double width0, double width1, double depth, boolean taperStart) { }

	/** Shared by carving, blue ice and snow clearance so all three follow the same fracture. */
	public record Fracture(double distance, double seaCut, double glacierCut) { }

	public IceRelief(long seed) {
		this.seed = seed;
		long hash = seed ^ 0x6A09E667F3BCC909L;
		hash = (hash ^ hash >>> 30) * 0xBF58476D1CE4E5B9L;
		hash = (hash ^ hash >>> 27) * 0x94D049BB133111EBL;
		double angle = ((hash ^ hash >>> 31) >>> 11) * 0x1.0p-53 * Math.PI * 2;
		cos = Math.cos(angle);
		sin = Math.sin(angle);
		phase = angle * 7;
	}

	/** Distance to local, tapering fracture paths; empty ice is capped at four blocks away. */
	public double crackDistance(double x, double z) {
		return fracture(x, z).distance;
	}

	public Fracture fracture(double x, double z) {
		int cellX = (int) Math.floor(x / PATCH_SIZE), cellZ = (int) Math.floor(z / PATCH_SIZE);
		double distance = 4, seaCut = 0, glacierCut = 0;
		// Paths have bounded reach, including their branches. Neighboring patches cover every
		// path that can affect this point; patch boundaries never clip or restart a fracture.
		for (int cz = cellZ - 1; cz <= cellZ + 1; cz++) for (int cx = cellX - 1; cx <= cellX + 1; cx++) {
			long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
			List<Crack> cracks = patches.get(key);
			if (cracks == null) {
				cracks = patch(cx, cz);
				patches.put(key, cracks);
			}
			for (Crack crack : cracks) {
				if (x < Math.min(crack.x, crack.x + crack.dx) - 4 || x > Math.max(crack.x, crack.x + crack.dx) + 4
						|| z < Math.min(crack.z, crack.z + crack.dz) - 4 || z > Math.max(crack.z, crack.z + crack.dz) + 4) continue;
				double t = dev.microvoxel.MathCompat.clamp(((x - crack.x) * crack.dx + (z - crack.z) * crack.dz) / (crack.length * crack.length), 0, 1);
				double px = x - crack.x - t * crack.dx, pz = z - crack.z - t * crack.dz;
				double d = Math.sqrt(px * px + pz * pz), along = crack.along + t * crack.length;
				double taper = dev.microvoxel.MathCompat.clamp((crack.total - along) / 2.5, 0, 1);
				if (crack.taperStart) taper = Math.min(taper, dev.microvoxel.MathCompat.clamp(along / 2.5, 0, 1));
				distance = Math.min(distance, d + (1 - taper) * 0.85);
				double width = (crack.width0 + (crack.width1 - crack.width0) * t) * taper;
				if (width <= 0) continue;
				double depth = crack.depth * taper;
				seaCut = Math.max(seaCut, Math.max(0, 1 - d / (width * 0.75)) * depth * 0.46);
				glacierCut = Math.max(glacierCut, Math.max(0, 1 - d / (width * 1.15)) * depth * 2.5);
			}
		}
		return new Fracture(distance, seaCut, glacierCut);
	}

	private List<Crack> patch(int cellX, int cellZ) {
		SplittableRandom random = new SplittableRandom(seed ^ (long) cellX * 0xD1B54A32D192ED03L ^ (long) cellZ * 0x94D049BB133111EBL);
		if (random.nextDouble() < 0.24) return List.of();
		double x = (cellX + 0.18 + random.nextDouble() * 0.64) * PATCH_SIZE;
		double z = (cellZ + 0.18 + random.nextDouble() * 0.64) * PATCH_SIZE;
		double angle = random.nextDouble() * Math.PI * 2, length = 14 + random.nextDouble() * 20;
		double dx = Math.cos(angle), dz = Math.sin(angle);
		double[] xs = new double[5], zs = new double[5];
		for (int i = 0; i < 5; i++) {
			double along = (i * 0.25 - 0.5) * length, bend = (random.nextDouble() - 0.5) * 4.5;
			xs[i] = x + dx * along - dz * bend;
			zs[i] = z + dz * along + dx * bend;
		}
		List<Crack> cracks = new ArrayList<>(8);
		path(cracks, xs, zs, 0.32 + random.nextDouble() * 0.22, 0.65 + random.nextDouble() * 0.35, true, random);
		int branches = random.nextDouble() < 0.35 ? 2 : 1;
		for (int branch = 0; branch < branches; branch++) {
			int joint = 1 + random.nextInt(3);
			double heading = angle + (random.nextBoolean() ? 1 : -1) * (0.5 + random.nextDouble() * 0.65);
			if (random.nextBoolean()) heading += Math.PI;
			double reach = 3 + random.nextDouble() * 7;
			double bx = Math.cos(heading) * reach, bz = Math.sin(heading) * reach;
			double bend = (random.nextDouble() - 0.5) * 1.2;
			path(cracks, new double[] { xs[joint], xs[joint] + bx * 0.5 - Math.sin(heading) * bend, xs[joint] + bx },
					new double[] { zs[joint], zs[joint] + bz * 0.5 + Math.cos(heading) * bend, zs[joint] + bz },
					0.20 + random.nextDouble() * 0.16, 0.4 + random.nextDouble() * 0.35, false, random);
		}
		return cracks;
	}

	private static void path(List<Crack> cracks, double[] xs, double[] zs, double width, double depth, boolean taperStart, SplittableRandom random) {
		double total = 0;
		for (int i = 1; i < xs.length; i++) total += Math.hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1]);
		double along = 0, width0 = width * (0.7 + random.nextDouble() * 0.6);
		for (int i = 1; i < xs.length; i++) {
			double dx = xs[i] - xs[i - 1], dz = zs[i] - zs[i - 1], length = Math.hypot(dx, dz);
			double width1 = width * (0.7 + random.nextDouble() * 0.6);
			cracks.add(new Crack(xs[i - 1], zs[i - 1], dx, dz, length, along, total, width0, width1, depth, taperStart));
			along += length;
			width0 = width1;
		}
	}

	/** Narrow fractures are deeper on an iceberg; sea ice keeps at least half its thickness. */
	public double cutDepth(double x, double z, boolean seaIce, boolean snow) {
		return cutDepth(x, z, seaIce, snow, fracture(x, z));
	}

	public double cutDepth(double x, double z, boolean seaIce, boolean snow, Fracture fracture) {
		double u = x * cos + z * sin, v = z * cos - x * sin;
		double depth = seaIce ? fracture.seaCut : fracture.glacierCut;
		if (snow) {
			// Parallel wind ribs are continuous over block and chunk boundaries.
			depth = Math.max(depth, 0.12 + 0.38 * (0.5 + 0.5 * Math.sin(v * 2.5 + 0.3 * Math.sin(u * 0.2) + phase)));
		}
		return depth;
	}

	/** Undercut only the waterline; the deep submerged keel remains broad. */
	public double waterline(double y, int seaLevel) {
		double dy = (y - (seaLevel - 0.3)) / 0.8;
		return 0.27 * Math.exp(-dy * dy);
	}

	/** Tilted strata exposed on a face, with a little blue ice also following fracture walls. */
	public boolean blue(double x, double y, double z) {
		return blue(x, y, z, fracture(x, z));
	}

	public boolean blue(double x, double y, double z, Fracture fracture) {
		double u = x * cos + z * sin, v = z * cos - x * sin;
		double stratum = y + u * 0.12 + 0.35 * Math.sin(v * 0.14 + phase);
		return Math.abs(stratum - Math.rint(stratum / 7.5) * 7.5) < 0.32 || fracture.distance < 0.65;
	}

	public boolean snowPatch(double x, double z) {
		return snowPatch(x, z, fracture(x, z));
	}

	public boolean snowPatch(double x, double z, Fracture fracture) {
		double u = x * cos + z * sin, v = z * cos - x * sin;
		return Math.sin(u * 0.24 + phase) + 0.55 * Math.sin(v * 0.43 - phase) > 0.8 && fracture.distance > 0.8;
	}

	/** A few thin fragments in the water beside existing ice; bits of neighbors are west/east/north/south. */
	public long fragments(double x, double z, int neighbors) {
		if (neighbors == 0) return 0;
		double u = x * cos + z * sin, v = z * cos - x * sin;
		if (Math.sin(u * 0.6 + phase) + 0.5 * Math.sin(v * 0.8) < 1.05) return 0;
		long mask = 0;
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
			double lx = qx * 0.25 + 0.125, lz = qz * 0.25 + 0.125;
			double reach = -1;
			if ((neighbors & 1) != 0) reach = Math.max(reach, 0.4 - lx);
			if ((neighbors & 2) != 0) reach = Math.max(reach, lx - 0.6);
			if ((neighbors & 4) != 0) reach = Math.max(reach, 0.4 - lz);
			if ((neighbors & 8) != 0) reach = Math.max(reach, lz - 0.6);
			if (reach + 0.1 * Math.sin((x + lx) * 2.1 + (z + lz) * 1.7 + phase) > 0) {
				mask |= 1L << QuarterMask.index(qx, 3, qz);
			}
		}
		return mask;
	}
}
