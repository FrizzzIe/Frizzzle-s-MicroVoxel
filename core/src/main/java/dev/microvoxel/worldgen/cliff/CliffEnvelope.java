package dev.microvoxel.worldgen.cliff;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** A coarse, continuous view of the original mountain for reference faces and thin-ridge protection. */
public final class CliffEnvelope {
	@FunctionalInterface
	public interface Density { double at(int x, int y, int z); }
	@FunctionalInterface
	public interface Height2D { double at(int x, int z); }
	@FunctionalInterface
	interface Continuous { double at(double x, double y, double z); }

	private static final AtomicLong NEXT_ID = new AtomicLong(1L);
	private static final double[] STEPS = {0.5, 1, 2, 4, 7, 10, 16, 24, 32};
	final long nativeId = NEXT_ID.getAndIncrement();
	private final Density density;
	private final Continuous continuous;
	final int width, height;
	long heightWorldId;
	private Height2D height2D;
	double heightYOffset;
	private final boolean dyadicWidth, dyadicHeight;
	private final double inverseWidth, inverseHeight;
	// One envelope belongs to one NoiseChunk. Hot quarter-cell lookups allocate neither keys nor contexts. A node
	// costs a full evaluation of the density, so the table holds what a chunk of tall cliffs probes without being
	// emptied halfway through.
	private static final int NODES = 8192;
	private long[] keys;
	private double[] values;
	private boolean[] present;
	private int size;
	// Repeated ray probes in the same cell share its eight corners and preserve interpolation order.
	private static final int CELL_CACHE = 2048, CELL_MASK = CELL_CACHE - 1;
	private long[] cellKeys;
	private double[] cellValues;
	private boolean[] cellPresent;
	private long lastCellKey;
	private int lastCellSlot = -1;

	private void ensureJavaCache() {
		if (this.cellPresent == null) {
			this.keys = new long[NODES];
			this.values = new double[NODES];
			this.present = new boolean[NODES];
			this.cellKeys = new long[CELL_CACHE];
			this.cellValues = new double[CELL_CACHE * 8];
			this.cellPresent = new boolean[CELL_CACHE];
		}
	}
	private double lastRetreatX = Double.NaN, lastRetreatY, lastRetreatZ, lastRetreatInX, lastRetreatInZ;
	private double lastRetreatValue, lastRetreatLimit;
	private boolean lastRetreatExact;

	public CliffEnvelope(Density density, int width, int height) {
		this.density = density;
		this.continuous = null;
		this.width = width;
		this.height = height;
		dyadicWidth = width > 0 && (width & width - 1) == 0;
		dyadicHeight = height > 0 && (height & height - 1) == 0;
		inverseWidth = 1.0 / width; inverseHeight = 1.0 / height;
	}

	private CliffEnvelope(Continuous continuous) {
		this.continuous=continuous; density=null; width=height=0;
		dyadicWidth = dyadicHeight = false; inverseWidth = inverseHeight = 0;
	}
	static CliffEnvelope continuous(Continuous density) { return new CliffEnvelope(density); }

	/** Limit opposing cuts on a thin ridge, retaining its core rather than perforating the original silhouette. */
	public double retreat(double x, double y, double z, double inX, double inZ) {
		return retreat(x, y, z, inX, inZ, CliffRelief.CARVE);
	}

	double retreat(double x, double y, double z, double inX, double inZ, double maximum) {
		if (x == lastRetreatX && y == lastRetreatY && z == lastRetreatZ && inX == lastRetreatInX && inZ == lastRetreatInZ) {
			if (lastRetreatExact) {
				return dev.microvoxel.MathCompat.clamp(lastRetreatValue, 0, maximum);
			}
			if (maximum <= lastRetreatLimit) {
				return maximum;
			}
		}
		double previous = 0, last = Math.max(0, sample(x, y, z));
		for (double distance : STEPS) {
			double inside = sample(x + inX * distance, y, z + inZ * distance);
			if (!(inside > 0)) {
				double thickness = previous + (distance - previous) * last / (last - inside + 1.0E-12);
				double raw = Math.max(0, (thickness - 6) * 0.25);
				lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
				lastRetreatInX = inX; lastRetreatInZ = inZ;
				lastRetreatValue = raw;
				lastRetreatExact = true;
				return dev.microvoxel.MathCompat.clamp(raw, 0, maximum);
			}
			previous = distance;
			last = inside;
			if (distance >= maximum * 4 + 6) {
				lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
				lastRetreatInX = inX; lastRetreatInZ = inZ;
				lastRetreatLimit = maximum;
				lastRetreatExact = false;
				return maximum;
			}
		}
		lastRetreatX = x; lastRetreatY = y; lastRetreatZ = z;
		lastRetreatInX = inX; lastRetreatInZ = inZ;
		lastRetreatValue = Double.POSITIVE_INFINITY;
		lastRetreatExact = true;
		return maximum;
	}

	/** Conservative neighborhood protection for the final combined geometry, not only its deepest source. */
	double protectedRetreat(double x, double y, double z, double inX, double inZ, double maximum) {
		double limit = retreat(x, y, z, inX, inZ, maximum);
		if (limit == 0) return 0;
		limit = Math.min(limit, neighborRetreat(x, y - 2, z, inX, inZ, maximum));
		limit = Math.min(limit, neighborRetreat(x, y + 2, z, inX, inZ, maximum));
		limit = Math.min(limit, neighborRetreat(x - inZ * 2, y, z + inX * 2, inX, inZ, maximum));
		return Math.min(limit, neighborRetreat(x + inZ * 2, y, z - inX * 2, inX, inZ, maximum));
	}

	private double neighborRetreat(double x, double y, double z, double inX, double inZ, double maximum) {
		// Follow the neighboring original face, so a normal sloping wall is not mistaken for an empty roof.
		double value = sample(x, y, z);
		double gradient = (sample(x + inX, y, z + inZ) - sample(x - inX, y, z - inZ)) / 2;
		if (!(gradient > 1.0E-8) || Math.abs(value) > gradient * 2) return 0;
		double shift = -value / gradient;
		return retreat(x + inX * shift, y, z + inZ * shift, inX, inZ, maximum);
	}

	/** Interpolate the same world-aligned coarse grid everywhere, rather than extrapolating a local face. */
	double sample(double x, double y, double z) {
		if (continuous!=null) return continuous.at(x,y,z);
		ensureJavaCache();
		// Division by a power of two is exactly the same operation as multiplying its binary reciprocal.
		double gx = dyadicWidth ? x * inverseWidth : x / width, gy = dyadicHeight ? y * inverseHeight : y / height;
		double gz = dyadicWidth ? z * inverseWidth : z / width;
		int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy), iz = (int) Math.floor(gz);
		double fx = gx - ix, fy = gy - iy, fz = gz - iz;
		long key = key(ix, iy, iz);
		int slot;
		if (lastCellSlot >= 0 && lastCellKey == key) slot = lastCellSlot;
		else {
			slot = hash(key) & CELL_MASK;
			if (!cellPresent[slot] || cellKeys[slot] != key) {
				int base = slot * 8;
				cellValues[base] = node(ix, iy, iz); cellValues[base + 1] = node(ix + 1, iy, iz);
				cellValues[base + 2] = node(ix, iy, iz + 1); cellValues[base + 3] = node(ix + 1, iy, iz + 1);
				cellValues[base + 4] = node(ix, iy + 1, iz); cellValues[base + 5] = node(ix + 1, iy + 1, iz);
				cellValues[base + 6] = node(ix, iy + 1, iz + 1); cellValues[base + 7] = node(ix + 1, iy + 1, iz + 1);
				cellKeys[slot] = key; cellPresent[slot] = true;
			}
			lastCellKey = key; lastCellSlot = slot;
		}
		int base = slot * 8;
		double low = lerp(lerp(cellValues[base], cellValues[base + 1], fx),
				lerp(cellValues[base + 2], cellValues[base + 3], fx), fz);
		double high = lerp(lerp(cellValues[base + 4], cellValues[base + 5], fx),
				lerp(cellValues[base + 6], cellValues[base + 7], fx), fz);
		return lerp(low, high, fy);
	}

	private double node(int x, int y, int z) {
		long key = key(x, y, z);
		int first = hash(key) & NODES - 1, slot = first;
		while (present[slot]) {
			if (keys[slot] == key) return values[slot];
			slot = slot + 1 & NODES - 1;
		}
		if (size == NODES / 2) {
			Arrays.fill(present, false);
			size = 0;
			slot = first;
		}
		keys[slot] = key;
		present[slot] = true;
		size++;
		return values[slot] = density.at(x * width, y * height, z * width);
	}
	boolean isDiscrete() {
		return density != null;
	}

	/** Attaches a linear-in-Y 2D height provider {@code (h(x, z) - (y - yOffset)) * 0.03125} for fast native 2D caching. */
	public CliffEnvelope withHeight2D(long worldId, Height2D provider, double yOffset) {
		this.heightWorldId = worldId;
		this.height2D = provider;
		this.heightYOffset = yOffset;
		return this;
	}

	boolean hasHeight2D() {
		return height2D != null;
	}

	double evalHeight2D(int x, int z) {
		return height2D.at(x, z);
	}

	double evalNode(int x, int y, int z) {
		return density.at(x * width, y * height, z * width);
	}

	private static long key(int x, int y, int z) { return (x & 0xFFFFFFL) | (z & 0xFFFFFFL) << 24 | (y & 0xFFFFL) << 48; }
	private static int hash(long key) {
		long hash = (key ^ key >>> 33) * 0xC2B2AE3D27D4EB4FL;
		return (int) (hash ^ hash >>> 32);
	}

	private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
}
