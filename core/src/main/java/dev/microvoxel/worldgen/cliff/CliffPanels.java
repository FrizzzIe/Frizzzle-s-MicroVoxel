package dev.microvoxel.worldgen.cliff;

import java.util.Arrays;

/** Broad, gently bending rock faces fitted to the mountain, with widely spaced major joints. */
public final class CliffPanels {
	private static final double WIDTH = 48, HEIGHT = 48;
	static final double CUT = 1.5;
	private final long seed;
	private final CliffEnvelope envelope;
	private final CliffGeology geology;
	private final double cosine, sine, phaseX, phaseY, phaseZ;
	private final long[] keys = new long[1024];
	private final double[] values = new double[1024];
	private final boolean[] present = new boolean[1024];
	private int size;
	private final double[] cell = new double[8];
	private long cellKey;
	private boolean cellKnown;
	private double fieldValue, fieldX, fieldY, fieldZ;

	public CliffPanels(long seed, CliffEnvelope envelope, CliffGeology geology) {
		this.seed = seed;
		this.envelope = envelope;
		this.geology = geology;
		double angle = unit(seed, 100) * Math.PI * 2;
		cosine = Math.cos(angle); sine = Math.sin(angle);
		phaseX = WIDTH * unit(seed, 101); phaseY = HEIGHT * unit(seed, 102); phaseZ = WIDTH * unit(seed, 103);
	}

	/** Inward displacement from a local original face to a shared large facet. Never adds unsupported rock. */
	public double retreat(double x, double y, double z, double inX, double inZ, double slope) {
		if (CliffRelief.weight(slope) == 0) return 0;
		computeField(x, y, z);
		double horizontal = Math.hypot(fieldX, fieldZ);
		double inward = fieldX * inX + fieldZ * inZ;
		// A nearby opposite face or cave must not supply a plane pointing away from this cliff.
		if (!(horizontal > 1.0E-8 && inward > horizontal * 0.65)) return 0;
		double steepness = CliffRelief.weight(slope)
				* CliffRelief.weight(horizontal / Math.max(1.0E-8, Math.abs(fieldY)));
		double error = -fieldValue / inward;
		// A coarse fit is not permission to excavate a different mountain. Discard large mismatches smoothly.
		double fit = smooth((3 - Math.abs(error)) / 1.5);
		// Nothing is cut by a facet that does not fit or is not steep, however far it is set back.
		if (steepness == 0 || fit == 0) return 0;
		double setback = (0.45 + joint(x, y, z)) * geology.structureStrength(x, z);
		double cut = dev.microvoxel.MathCompat.clamp(error + setback * horizontal / inward, 0, CUT) * steepness * fit;
		if (!(cut > 0)) return 0;
		// Taper below crests; the coarse facet alone cannot establish that a thin summit has enough rock.
		double roof = envelope.sample(x + inX * (cut + 3), y + 6, z + inZ * (cut + 3));
		cut *= smooth(roof / (horizontal * 2));
		return Math.min(cut, envelope.retreat(x, y, z, inX, inZ, CUT));
	}

	/** Shared trilinear faces retain slow curvature instead of cutting every coarse cell into triangles. */
	Field field(double x, double y, double z) {
		computeField(x, y, z);
		return new Field(fieldValue, fieldX, fieldY, fieldZ);
	}

	private void computeField(double x, double y, double z) {
		double gx = (cosine * x + sine * z + phaseX) / WIDTH;
		double gy = (y + phaseY) / HEIGHT;
		double gz = (-sine * x + cosine * z + phaseZ) / WIDTH;
		int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy), iz = (int) Math.floor(gz);
		double fx = gx - ix, fy = gy - iy, fz = gz - iz;
		// A facet is far wider than a cliff's blocks, which mostly ask after the one they asked after last.
		long key = (ix & 0xFFFFFFL) | (iz & 0xFFFFFFL) << 24 | (iy & 0xFFFFL) << 48;
		if (!cellKnown || key != cellKey) {
			for (int bits = 0; bits < 8; bits++) cell[bits] = node(ix, iy, iz, bits);
			cellKey = key; cellKnown = true;
		}
		double v000 = cell[0], v100 = cell[1], v010 = cell[2], v110 = cell[3];
		double v001 = cell[4], v101 = cell[5], v011 = cell[6], v111 = cell[7];
		double low = lerp(lerp(v000, v100, fx), lerp(v001, v101, fx), fz);
		double high = lerp(lerp(v010, v110, fx), lerp(v011, v111, fx), fz);
		double du = lerp(lerp(v100 - v000, v110 - v010, fy), lerp(v101 - v001, v111 - v011, fy), fz) / WIDTH;
		double dy = (high - low) / HEIGHT;
		double dv = lerp(lerp(v001 - v000, v101 - v100, fx), lerp(v011 - v010, v111 - v110, fx), fy) / WIDTH;
		fieldValue = lerp(low, high, fy);
		fieldX = cosine * du - sine * dv;
		fieldY = dy;
		fieldZ = sine * du + cosine * dv;
	}

	private double node(int x, int y, int z, int bits) {
		x += bits & 1; y += bits >> 1 & 1; z += bits >> 2 & 1;
		long key = (x & 0xFFFFFFL) | (z & 0xFFFFFFL) << 24 | (y & 0xFFFFL) << 48;
		int first = (int) CliffRelief.hash(key, 0, 0, 104) & 1023, slot = first;
		while (present[slot]) {
			if (keys[slot] == key) return values[slot];
			slot = slot + 1 & 1023;
		}
		if (size == 512) { Arrays.fill(present, false); size = 0; slot = first; }
		keys[slot] = key; present[slot] = true; size++;
		double u = x * WIDTH - phaseX, v = z * WIDTH - phaseZ;
		return values[slot] = envelope.sample(cosine * u - sine * v, y * HEIGHT - phaseY, sine * u + cosine * v);
	}

	/** A few shallow long seams; no random decisions for individual quarter cells. */
	double joint(double x, double y, double z) {
		double u = cosine * x + sine * z + 0.11 * y + phaseX;
		double v = -sine * x + cosine * z - 0.07 * y + phaseZ;
		return Math.max(seam(u, 48, 105), seam(v, 63, 106));
	}

	private double seam(double coordinate, double spacing, long salt) {
		long boundary = Math.round(coordinate / spacing);
		if (unit(boundary, salt) > 0.4) return 0;
		double distance = Math.abs(coordinate - boundary * spacing);
		return 0.35 * (1 - smooth(distance / 0.7));
	}

	record Field(double value, double x, double y, double z) { }
	private double unit(long value, long salt) { return (CliffRelief.hash(value, seed, 0, salt) >>> 11) * 0x1.0p-53; }
	private static double smooth(double t) { t = dev.microvoxel.MathCompat.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
	private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
}
