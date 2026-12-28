package dev.microvoxel.worldgen.cliff;

import dev.microvoxel.worldgen.NativeWorldgen;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Continuous, seeded geology for cliffs. Large faces come first; joints only subdivide those faces.
 * All distances are in blocks. Quarter-cell rasterization is deliberately left to {@link CliffRelief}.
 */
public final class CliffGeology {
	public enum Kind { SANDSTONE, GRANITE, LIMESTONE, BASALT }
	/** Surface color is independent of the four existing geometry families. */
	public enum Rock { STONE, SANDSTONE, GRANITE, LIMESTONE, BASALT }

	private static final double REGION = 256, TRANSITION = 32;
	private final long seed;
	private final Province forced;
	private final Blend lastBlend = new Blend();
	private double lastX = Double.NaN, lastZ = Double.NaN;
	private Province[] regionNeighbors;
	private long neighborRegionX, neighborRegionZ;
	private final double[] distances = new double[9];
	// A sampler belongs to one NoiseChunk. Neither this bounded cache nor its lookup depends on call order.
	private final Map<Long, Province> provinces = new LinkedHashMap<>(32, 0.75F, true) {
		@Override protected boolean removeEldestEntry(Map.Entry<Long, Province> eldest) { return size() > 64; }
	};

	public CliffGeology(long seed) { this(seed, null); }

	/** A fixed family is useful for comparing silhouettes under the same terrain and lighting. */
	public CliffGeology(long seed, Kind kind) {
		this.seed = seed;
		this.forced = kind == null ? null : new Province(seed, kind, 0, 0);
	}

	long seed() { return seed; }

	int forcedKindOrdinal() { return forced == null ? -1 : forced.kind.ordinal(); }

	public Kind kind(double x, double z) { return forced != null ? forced.kind : nearest(x, z).first.kind; }

	/** Most provinces retain ordinary stone; explicit comparison families retain their named rock. */
	public Rock rock(double x, double z) {
		if (forced != null) return Rock.valueOf(forced.kind.name());
		Province province = nearest(x, z).first;
		return unit(province.seed, 93) < 0.75 ? Rock.STONE : Rock.valueOf(province.kind.name());
	}

	/** Macro beds share one layout; strength blends across material boundaries without a geometric seam. */
	double structureStrength(double x, double z) {
		if (forced != null) return strength(forced.kind);
		Blend blend = nearest(x, z);
		if (blend.count == 0) return strength(blend.first.kind);
		double value = strength(blend.first.kind);
		for (int i = 0; i < blend.count; i++) value += blend.weights[i] * strength(blend.others[i].kind);
		return value / blend.total;
	}

	private static double strength(Kind kind) {
		return switch (kind) { case SANDSTONE -> 1; case LIMESTONE -> 0.95; case GRANITE -> 0.8; case BASALT -> 0.75; };
	}

	/** Outward displacement of the unmodified face, including both large forms and restrained joints. */
	public double relief(double x, double y, double z) {
		if (NativeWorldgen.available()) {
			return NativeWorldgen.cliffGeologyRelief(seed, forced == null ? -1 : forced.kind.ordinal(), x, y, z);
		}
		return reliefJava(x, y, z);
	}

	public double reliefJava(double x, double y, double z) {
		if (forced != null) return dev.microvoxel.MathCompat.clamp(forced.relief(x, y, z), -CliffRelief.CARVE, CliffRelief.REACH);
		Blend blend = nearest(x, z);
		if (blend.count == 0) return dev.microvoxel.MathCompat.clamp(blend.first.relief(x, y, z), -CliffRelief.CARVE, CliffRelief.REACH);
		double value = blend.first.relief(x, y, z);
		for (int i = 0; i < blend.count; i++) {
			if (blend.weights[i] > 0) value += blend.weights[i] * blend.others[i].relief(x, y, z);
		}
		return dev.microvoxel.MathCompat.clamp(value / blend.total, -CliffRelief.CARVE, CliffRelief.REACH);
	}

	/** Only good until the next blend is asked for: there is one, which each query is done with first. */
	private static final class Blend {
		Province first;
		Province[] others;
		final double[] weights = new double[9];
		int count;
		double total;
	}

	private Blend nearest(double x, double z) {
		if (x == lastX && z == lastZ) return lastBlend;
		long rx = floor(x / REGION), rz = floor(z / REGION);
		Province first = null;
		Province[] neighbors = neighbors(rx, rz);
		double[] weights = lastBlend.weights;
		// Exact distances are dear, and only those of provinces near the closest matter: the others are weighed
		// at nothing. The squared distance is first used to rule those out, with room to spare for rounding.
		double estimate = Double.POSITIVE_INFINITY;
		for (int i = 0; i < neighbors.length; i++) {
			double dx = x - neighbors[i].x, dz = z - neighbors[i].z;
			distances[i] = dx * dx + dz * dz;
			estimate = Math.min(estimate, distances[i]);
		}
		double reach = Math.sqrt(estimate) * (1 + 1E-9) + TRANSITION * (1 + 1E-9) + 1E-6;
		reach *= reach;
		int active = 0;
		Province only = null;
		for (int i = 0; i < neighbors.length; i++) {
			if (distances[i] <= reach) {
				active++;
				only = neighbors[i];
			} else {
				distances[i] = Double.POSITIVE_INFINITY;
			}
		}
		if (active == 1) {
			lastX = x; lastZ = z;
			lastBlend.first = only; lastBlend.others = neighbors; lastBlend.count = 0; lastBlend.total = 1;
			return lastBlend;
		}
		double closest = Double.POSITIVE_INFINITY;
		for (int i = 0; i < neighbors.length; i++) {
			if (distances[i] == Double.POSITIVE_INFINITY) continue;
			Province province = neighbors[i];
			double distance = Math.hypot(x - province.x, z - province.z);
			distances[i] = distance;
			if (distance < closest) { first = province; closest = distance; }
		}
		double total = 1;
		for (int i = 0; i < neighbors.length; i++) {
			weights[i] = 0;
			if (neighbors[i] == first) continue;
			// Blend every nearby province, including at triple junctions. Selecting only two creates seams there.
			weights[i] = 1 - smooth((distances[i] - closest) / TRANSITION);
			total += weights[i];
		}
		lastX = x; lastZ = z;
		lastBlend.first = first; lastBlend.others = neighbors; lastBlend.count = neighbors.length; lastBlend.total = total;
		return lastBlend;
	}

	private Province[] neighbors(long rx, long rz) {
		if (regionNeighbors == null || rx != neighborRegionX || rz != neighborRegionZ) {
			Province[] result = new Province[9];
			int i = 0;
			for (long dz = -1; dz <= 1; dz++) for (long dx = -1; dx <= 1; dx++) result[i++] = province(rx + dx, rz + dz);
			neighborRegionX = rx; neighborRegionZ = rz; regionNeighbors = result;
		}
		return regionNeighbors;
	}

	private Province province(long x, long z) {
		long key = (x & 0xFFFFFFFFL) | z << 32;
		return provinces.computeIfAbsent(key, unused -> {
			long local = hash(seed, x, z, 10);
			Kind kind = Kind.values()[(int) (local >>> 32 & 3)];
			return new Province(local, kind, (x + 0.25 + 0.5 * unit(local, 1)) * REGION,
					(z + 0.25 + 0.5 * unit(local, 2)) * REGION);
		});
	}

	private static final class Province {
		private final long seed;
		private final Kind kind;
		private final double x, z, cosine, sine, dipU, dipV, bed, joint;
		private final double[] bx = new double[9], bz = new double[9], bd = new double[9];
		private final long[] nIx = new long[6], nIy = new long[6];
		private final boolean[] nValid = new boolean[6];
		private final double[] nCorners = new double[24];

		Province(long seed, Kind kind, double x, double z) {
			this.seed = seed; this.kind = kind; this.x = x; this.z = z;
			double angle = unit(seed, 3) * Math.PI * 2;
			cosine = Math.cos(angle); sine = Math.sin(angle);
			dipU = (unit(seed, 4) - 0.5) * 0.36;
			dipV = (unit(seed, 5) - 0.5) * 0.22;
			bed = 3.5 + 3 * unit(seed, 6);
			joint = 6 + 5 * unit(seed, 7);
		}

		private double cachedNoise(int slot, double x, double y, long salt) {
			long ix = floor(x), iy = floor(y);
			int base = slot * 4;
			if (!nValid[slot] || nIx[slot] != ix || nIy[slot] != iy) {
				nCorners[base] = unit(hash(seed, ix, iy, salt), 0);
				nCorners[base + 1] = unit(hash(seed, ix + 1, iy, salt), 0);
				nCorners[base + 2] = unit(hash(seed, ix, iy + 1, salt), 0);
				nCorners[base + 3] = unit(hash(seed, ix + 1, iy + 1, salt), 0);
				nIx[slot] = ix;
				nIy[slot] = iy;
				nValid[slot] = true;
			}
			double fx = smooth(x - ix), fy = smooth(y - iy);
			return lerp(lerp(nCorners[base], nCorners[base + 1], fx),
					lerp(nCorners[base + 2], nCorners[base + 3], fx), fy);
		}

		double relief(double x, double y, double z) {
			double u = cosine * x + sine * z, v = -sine * x + cosine * z;
			// This is a broad field, never a random decision per voxel. It stays subordinate to the structure.
			double broad = 0.65 * cachedNoise(0, u / 30, y / 24, 20) + 0.35 * cachedNoise(1, v / 36, y / 28, 21);
			return switch (kind) {
				case SANDSTONE -> sandstone(u, y, v, broad);
				case GRANITE -> granite(u, y, v, broad);
				case LIMESTONE -> limestone(u, y, v, broad);
				case BASALT -> basalt(u, y, v, broad);
			};
		}

		private double sandstone(double u, double y, double v, double broad) {
			double height = y + dipU * u + dipV * v + 0.45 * cachedNoise(2, u / 48, v / 48, 22);
			Band layer = band(seed, height, bed, 30);
			double resistance = unit(hash(seed, layer.index, 0, 31), 0);
			// Thick resistant beds form complete ledges, with weaker beds recessed below them.
			double face = resistance < 0.28 ? -1.65 : resistance < 0.58 ? -0.75 : 0.35;
			face -= 0.4 * broad;
			face -= 0.45 * (1 - smooth(layer.above / 0.65));
			Band jointA = band(seed, u + 0.08 * y + 0.45 * cachedNoise(3, v / 32, y / 32, 32), joint, 33);
			Band jointB = band(seed, v - 0.12 * y, joint * 1.35, 34);
			face -= crack(jointA, 0.3, 0.4, layer.index, 35);
			face -= crack(jointB, 0.25, 0.3, layer.index, 36);
			return face;
		}

		private double granite(double u, double y, double v, double broad) {
			Band a = band(seed, u + 0.17 * y + 0.6 * cachedNoise(4, v / 40, y / 40, 40), joint * 1.8, 41);
			Band b = band(seed, v - 0.13 * y, joint * 2.15, 42);
			Band sheet = band(seed, y + 0.18 * u - 0.08 * v, bed * 2.8, 43);
			long panel = hash(seed, a.index, b.index, sheet.index ^ 44);
			// Broad, slightly tilted slabs. No one-meter checkerboard and no scattered knobs on intact faces.
			double face = 0.18 - 1.65 * unit(panel, 0) - 0.5 * broad;
			face += (a.fraction - 0.5) * 0.28 + (sheet.fraction - 0.5) * 0.2;
			face -= crack(a, 0.3, 0.55, 0, 45);
			face -= crack(b, 0.25, 0.35, 0, 46);
			face -= crack(sheet, 0.25, 0.25, 0, 47);
			return face;
		}

		private double limestone(double u, double y, double v, double broad) {
			Band layer = band(seed, y + dipU * u * 0.6 + dipV * v * 0.6, bed * 1.6, 50);
			// Drainage follows a coherent joint from high on the wall down to the foot.
			Band channel = band(seed, u + 0.07 * v + 0.3 * cachedNoise(5, y / 48, v / 48, 51), joint * 1.5, 52);
			double channelWidth = 0.9 + 0.8 * unit(hash(seed, channel.boundary, 0, 53), 0);
			double active = unit(hash(seed, channel.boundary, 0, 57), 0) < 0.65 ? 1 : 0.65;
			double face = -0.15 - 0.7 * broad - 0.25 * unit(hash(seed, layer.index, 0, 54), 0);
			face -= 1.6 * active * Math.pow(1 - smooth(channel.distance / channelWidth), 2);
			face -= 0.1 * (1 - smooth(layer.distance / 0.4));
			// Occasional meter-scale alcoves near joints, surrounded by otherwise intact rock.
			Band cavern = band(seed, y + dipU * u * 0.4, 13, 55);
			long pocket = hash(seed, channel.boundary, cavern.index, 56);
			if (active == 1 && unit(pocket, 0) < 0.18) {
				double vertical = (cavern.fraction - (0.35 + 0.3 * unit(pocket, 1))) * cavern.width;
				double horizontal = channel.distance - (0.6 + unit(pocket, 2));
				double ellipse = horizontal * horizontal / 5 + vertical * vertical / 6;
				face -= 0.9 * (1 - smooth(ellipse));
			}
			return face;
		}

		private double basalt(double u, double y, double v, double broad) {
			double spacing = 2.6 + 1.2 * unit(seed, 60);
			double px = (u + y * 0.025) / spacing, pz = (v - y * 0.018) / spacing;
			long row = floor(pz / 0.8660254037844386), column = floor(px);
			double best = Double.POSITIVE_INFINITY, sx = 0, sz = 0;
			long chosenX = 0, chosenZ = 0;
			int bi = 0;
			for (long dz = -1; dz <= 1; dz++) for (long dx = -1; dx <= 1; dx++, bi++) {
				long iz = row + dz, ix = column + dx;
				double cx = ix + (iz & 1) * 0.5 + 0.14 * (unit(hash(seed, ix, iz, 61), 0) - 0.5);
				double cz = iz * 0.8660254037844386 + 0.14 * (unit(hash(seed, ix, iz, 62), 0) - 0.5);
				double distance = (cx - px) * (cx - px) + (cz - pz) * (cz - pz);
				bx[bi] = cx; bz[bi] = cz; bd[bi] = distance;
				if (distance < best) { best = distance; sx = cx; sz = cz; chosenX = ix; chosenZ = iz; }
			}
			double edge = Double.POSITIVE_INFINITY;
			// Exact distance to the Voronoi edges, rather than circular grooves around each column.
			for (long dz = -1; dz <= 1; dz++) for (long dx = -1; dx <= 1; dx++) {
				long iz = chosenZ + dz, ix = chosenX + dx;
				if (dx == 0 && dz == 0) continue;
				long ox = ix - column + 1, oz = iz - row + 1;
				double cx, cz, distance;
				if (ox >= 0 && ox <= 2 && oz >= 0 && oz <= 2) {
					int k = (int) (oz * 3 + ox);
					cx = bx[k]; cz = bz[k]; distance = bd[k];
				} else {
					cx = ix + (iz & 1) * 0.5 + 0.14 * (unit(hash(seed, ix, iz, 61), 0) - 0.5);
					cz = iz * 0.8660254037844386 + 0.14 * (unit(hash(seed, ix, iz, 62), 0) - 0.5);
					distance = (cx - px) * (cx - px) + (cz - pz) * (cz - pz);
				}
				edge = Math.min(edge, (distance - best) / (2 * Math.hypot(cx - sx, cz - sz)) * spacing);
			}
			long columnSeed = hash(seed, chosenX, chosenZ, 63);
			double face = 0.15 - 0.6 * unit(columnSeed, 0) - 0.55 * broad;
			face -= 0.65 * (1 - smooth(edge / 0.22));
			Band broken = band(seed, y + 0.05 * u, 8 + 3 * unit(seed, 64), 65);
			face -= 0.22 * (1 - smooth(broken.distance / 0.16));
			// A few columns have a long missing section, rather than an independent break every block.
			if (unit(hash(columnSeed, broken.index, 0, 66), 0) < 0.13) face -= 1.1;
			return face;
		}

		private double crack(Band band, double width, double depth, long layer, long salt) {
			if (unit(hash(seed, band.boundary, layer, salt), 0) > 0.5) return 0;
			return depth * (1 - smooth(band.distance / width));
		}
	}

	private record Band(long index, long boundary, double above, double width, double fraction, double distance) { }

	/** Unequal but ordered intervals. Adjacent strata and joints use exactly the same boundary. */
	private static Band band(long seed, double coordinate, double spacing, long salt) {
		long index = floor(coordinate / spacing);
		double low = boundary(seed, index, spacing, salt);
		if (coordinate < low) { index--; low = boundary(seed, index, spacing, salt); }
		double high = boundary(seed, index + 1, spacing, salt);
		if (coordinate >= high) { index++; low = high; high = boundary(seed, index + 1, spacing, salt); }
		double above = coordinate - low, width = high - low;
		boolean lower = above < high - coordinate;
		return new Band(index, lower ? index : index + 1, above, width, above / width, Math.min(above, high - coordinate));
	}

	private static double boundary(long seed, long index, double spacing, long salt) {
		return (index + (unit(hash(seed, index, 0, salt), 0) - 0.5) * 0.55) * spacing;
	}

	private static double noise(long seed, double x, double y, long salt) {
		long ix = floor(x), iy = floor(y);
		double fx = smooth(x - ix), fy = smooth(y - iy);
		return lerp(lerp(unit(hash(seed, ix, iy, salt), 0), unit(hash(seed, ix + 1, iy, salt), 0), fx),
				lerp(unit(hash(seed, ix, iy + 1, salt), 0), unit(hash(seed, ix + 1, iy + 1, salt), 0), fx), fy);
	}

	private static long floor(double value) { return (long) Math.floor(value); }
	private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
	private static double smooth(double t) { t = dev.microvoxel.MathCompat.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
	private static double unit(long seed, long salt) { return (hash(seed, 0, 0, salt) >>> 11) * 0x1.0p-53; }
	private static long hash(long seed, long a, long b, long salt) { return CliffRelief.hash(a, b, seed, salt); }
}
