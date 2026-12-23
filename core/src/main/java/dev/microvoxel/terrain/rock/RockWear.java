package dev.microvoxel.terrain.rock;

/**
 * How a stone that some planes cut is worn by the weather: how round its edges and corners are, and the shallow
 * hollows and humps that are left over its faces, so that it is a lump and not a cushion.
 *
 * <p>The hollows are where a smooth noise is high, laid along the stone's own ways, which it has from its planes,
 * so that they turn as it does and it is the same stone wherever it lies. They only ever take from it: the stone
 * is inside its planes still, and how far in they take it is never more than {@link #deep}.
 */
final class RockWear {
	/** How round a stone is worn: this much of how far its nearest plane is from its middle, and this much at most. */
	private static final double ROUND = 0.13, MOST_ROUND = 0.2;
	/** How deep the hollows are at most: this much of how far its nearest plane is from its middle, and this much at most. */
	private static final double DEEP = 0.4, MOST_DEEP = 0.45;
	/** How far apart the hollows are, about, in blocks, and the smaller ones in them. */
	private static final double APART = 2.2, SMALLER = 1.1;
	/** How much of the depth is of the smaller ones. */
	private static final double SMALL = 0.2;

	final double round, deep;
	/** The stone's own ways, three numbers each, each of length one and square to the others. */
	private final double[] frame;
	private final int seed;

	private RockWear(double round, double deep, double[] frame, int seed) {
		this.round = round;
		this.deep = deep;
		this.frame = frame;
		this.seed = seed;
	}

	/** As the stone that some planes cut about its middle is worn. */
	static RockWear of(float[] planes) {
		double least = Double.MAX_VALUE;
		for (int i = 3; i < planes.length; i += 4) {
			least = Math.min(least, planes[i]);
		}
		double round = Math.min(MOST_ROUND, least * ROUND), sum = 0;
		// No rounder than leaves the middle well inside.
		for (int tries = 0; tries < 32; tries++) {
			sum = 0;
			for (int i = 3; i < planes.length; i += 4) {
				sum += Math.exp(-planes[i] / round);
			}
			if (sum <= 0.5) {
				break;
			}
			round *= 0.8;
		}
		// Nor so hollow that its middle is near the surface.
		double deep = Math.min(Math.min(MOST_DEEP, least * DEEP), -round * Math.log(sum) * 0.5);
		// Its ways are those of its first plane, of the next that is well across that, and of both.
		double[] frame = new double[9];
		frame[0] = planes[0];
		frame[1] = planes[1];
		frame[2] = planes[2];
		int across = 4;
		while (across + 4 < planes.length && Math.abs(planes[across] * frame[0] + planes[across + 1] * frame[1] + planes[across + 2] * frame[2]) > 0.8) {
			across += 4;
		}
		double dot = planes[across] * frame[0] + planes[across + 1] * frame[1] + planes[across + 2] * frame[2];
		double ux = planes[across] - dot * frame[0], uy = planes[across + 1] - dot * frame[1], uz = planes[across + 2] - dot * frame[2];
		double size = Math.sqrt(ux * ux + uy * uy + uz * uz);
		if (!(size > 0.1)) {
			// A stone of planes that are all one way is no stone, and is not hollowed.
			return new RockWear(round, 0, frame, 0);
		}
		frame[3] = ux / size;
		frame[4] = uy / size;
		frame[5] = uz / size;
		frame[6] = frame[1] * frame[5] - frame[2] * frame[4];
		frame[7] = frame[2] * frame[3] - frame[0] * frame[5];
		frame[8] = frame[0] * frame[4] - frame[1] * frame[3];
		// Which hollows it has is of how far its planes are, which turning it does not change.
		int seed = 0;
		for (int i = 3; i < planes.length; i += 4) {
			seed = seed * 31 + Float.floatToIntBits(planes[i]);
		}
		return new RockWear(round, deep, frame, seed);
	}

	/**
	 * How far in the hollows take the surface at a place from the middle, from nought to {@link #deep}.
	 *
	 * @param way if not null, has the way that this grows fastest added to it, as much as it does
	 */
	double hollow(double px, double py, double pz, double[] way) {
		return hollow(px, py, pz, way, way == null ? null : new double[3]);
	}

	double hollow(double px, double py, double pz, double[] way, double[] slope) {
		if (deep == 0) {
			return 0;
		}
		double[] f = frame;
		double ax = f[0] * px + f[1] * py + f[2] * pz, ay = f[3] * px + f[4] * py + f[5] * pz, az = f[6] * px + f[7] * py + f[8] * pz;
		if (slope != null) {
			slope[0] = 0;
			slope[1] = 0;
			slope[2] = 0;
		}
		double high = noise(ax / APART, ay / APART, az / APART, seed, (1 - SMALL) / APART, slope)
				+ noise(ax / SMALLER + 0.5, ay / SMALLER + 0.5, az / SMALLER + 0.5, seed ^ 0x5bd1e995, SMALL / SMALLER, slope) * SMALL / (1 - SMALL);
		if (way != null) {
			double half = deep * 0.5;
			double s0 = slope[0], s1 = slope[1], s2 = slope[2];
			way[0] += half * (s0 * f[0] + s1 * f[3] + s2 * f[6]);
			way[1] += half * (s0 * f[1] + s1 * f[4] + s2 * f[7]);
			way[2] += half * (s0 * f[2] + s1 * f[5] + s2 * f[8]);
		}
		return deep * 0.5 * (1 + high * (1 - SMALL));
	}

	/**
	 * Smooth noise from one to less than one, which is a lattice of numbers drawn between smoothly.
	 *
	 * @param slope if not null, has how fast it grows each way added to it, times {@code times}
	 */
	private static double noise(double x, double y, double z, int seed, double times, double[] slope) {
		int ix = (int) x;
		if (x < ix) ix--;
		int iy = (int) y;
		if (y < iy) iy--;
		int iz = (int) z;
		if (z < iz) iz--;
		double fx = x - ix, fy = y - iy, fz = z - iz;
		double u = fx * fx * fx * (fx * (fx * 6 - 15) + 10), v = fy * fy * fy * (fy * (fy * 6 - 15) + 10), w = fz * fz * fz * (fz * (fz * 6 - 15) + 10);
		int hx0 = seed ^ ix * 0x27d4eb2d, hx1 = seed ^ (ix + 1) * 0x27d4eb2d;
		int hy0 = iy * 0x165667b1, hy1 = (iy + 1) * 0x165667b1;
		int hz0 = iz * 0x9e3779b1, hz1 = (iz + 1) * 0x9e3779b1;
		double a = hashCorner(hx0 ^ hy0 ^ hz0), b = hashCorner(hx1 ^ hy0 ^ hz0);
		double c = hashCorner(hx0 ^ hy1 ^ hz0), d = hashCorner(hx1 ^ hy1 ^ hz0);
		double e = hashCorner(hx0 ^ hy0 ^ hz1), f = hashCorner(hx1 ^ hy0 ^ hz1);
		double g = hashCorner(hx0 ^ hy1 ^ hz1), h = hashCorner(hx1 ^ hy1 ^ hz1);
		double k1 = b - a, k2 = c - a, k3 = e - a, k4 = a - b - c + d, k5 = a - c - e + g, k6 = a - b - e + f, k7 = -a + b + c - d + e - f - g + h;
		if (slope != null) {
			double du = 30 * fx * fx * (fx - 1) * (fx - 1), dv = 30 * fy * fy * (fy - 1) * (fy - 1), dw = 30 * fz * fz * (fz - 1) * (fz - 1);
			slope[0] += times * du * (k1 + k4 * v + k6 * w + k7 * v * w);
			slope[1] += times * dv * (k2 + k5 * w + k4 * u + k7 * w * u);
			slope[2] += times * dw * (k3 + k6 * u + k5 * v + k7 * u * v);
		}
		return a + k1 * u + k2 * v + k3 * w + k4 * u * v + k5 * v * w + k6 * w * u + k7 * u * v * w;
	}

	private static double hashCorner(int h) {
		h ^= h >>> 15;
		h *= 0x85ebca6b;
		h ^= h >>> 13;
		h *= 0xc2b2ae35;
		h ^= h >>> 16;
		return (h >>> 8) * 0x1.0p-23 - 1;
	}
}
