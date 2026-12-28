package dev.microvoxel.worldgen.cliff;

/** Thick resistant roofs above broad weak beds, sampled in world coordinates before fine joints. */
public final class CliffStructure {
	public static final double CUT = 4;
	private final long seed;
	private final CliffEnvelope envelope;
	private final CliffGeology geology;
	private final CliffPanels panels;
	private final CliffWall wall;
	/** How far up all the beds are moved. */
	private final double offset;
	private long lastDipIx, lastDipIz;
	private double dip00, dip10, dip01, dip11;
	private boolean hasDip;
	private long lastLayer, layerPocketSalt;
	private double layerCenter, layerHeight;
	private boolean hasLayer, layerWeathers;
	private long lastPocketLayer, lastPocketIx, lastPocketIz;
	private double p00, p10, p01, p11;
	private boolean hasPocket;
	private double bedCenter, bedProfile, bedDepth;

	public CliffStructure(long seed, CliffEnvelope envelope, CliffGeology geology) {
		this(seed,envelope,geology,envelope);
	}
	CliffStructure(long seed, CliffEnvelope envelope, CliffGeology geology, CliffEnvelope wallEnvelope) {
		this.seed = seed;
		this.envelope = envelope;
		this.geology = geology;
		this.panels = new CliffPanels(seed, envelope, geology);
		this.wall = new CliffWall(seed, wallEnvelope);
		this.offset = 64 * unit(seed, 81);
	}

	double wallWeight(double x, double y, double z, double slope) { return wall.weight(x, y, z, slope); }
	double wallRetreat(double x, double y, double z, double nx, double nz) { return wall.retreat(x, y, z, nx, nz); }
	double wallLimit(double x, double y, double z, double nx, double nz) { return wall.limit(x, y, z, nx, nz); }

	public double panelRetreat(double x, double y, double z, double inX, double inZ, double slope) {
		return panels.retreat(x, y, z, inX, inZ, slope);
	}

	/** The same bed boundaries are shared by all cells, chunks and geological provinces. */
	Bed bed(double x, double y, double z) {
		computeBed(x, y, z, false);
		return new Bed(bedCenter, bedProfile, bedDepth);
	}

	/** @param profiled whether the bed is only of use where it has a profile, so that its depth can be left out elsewhere */
	private void computeBed(double x, double y, double z, boolean profiled) {
		double dip = 0.035 * x - 0.018 * z + 5 * dipNoise(x / 192, z / 192);
		double coordinate = y + dip + offset;
		long layer = (long) Math.floor(coordinate / 64);
		if (!hasLayer || layer != lastLayer) {
			lastLayer = layer;
			layerCenter = (layer + 0.5) * 64 + (unit(layer, 82) - 0.5) * 16;
			layerHeight = 12 + 4 * unit(layer, 83);
			layerWeathers = unit(layer, 85) < 0.55;
			layerPocketSalt = 84 ^ CliffRelief.hash(layer, 0, seed, 86);
			hasLayer = true;
		}
		double center = layerCenter;
		double height = layerHeight;
		if (profiled && !layerWeathers) {
			bedProfile = 0;
			bedDepth = 0;
			return;
		}
		double above = coordinate - (center - height / 2);
		if (profiled && !(above > 0 && above < height)) {
			bedProfile = 0;
			bedDepth = 0;
			return;
		}
		double profile = smooth(above / 4) * smooth((height - above) / 2);
		if (profiled && profile == 0) {
			bedProfile = 0;
			bedDepth = 0;
			return;
		}
		bedCenter = center - dip - offset;
		bedProfile = profile;
		// Only some beds weather out, and each has its own broad, smoothly ending patches.
		// There is no minimum cut shared by every wall at this elevation.
		if (!layerWeathers) {
			bedDepth = 0;
			return;
		}
		double pocket = smooth((pocketNoise(x / 88, z / 88, layer, layerPocketSalt) - 0.48) / 0.28);
		// Without a pocket there is no depth, whatever the strength of the rock.
		if (pocket == 0) {
			bedDepth = 0;
			return;
		}
		bedDepth = 3.25 * pocket * geology.structureStrength(x, z);
	}

	private double dipNoise(double nx, double nz) {
		long ix = (long) Math.floor(nx), iz = (long) Math.floor(nz);
		if (!hasDip || ix != lastDipIx || iz != lastDipIz) {
			dip00 = unit(CliffRelief.hash(ix, iz, seed, 80), 0);
			dip10 = unit(CliffRelief.hash(ix + 1, iz, seed, 80), 0);
			dip01 = unit(CliffRelief.hash(ix, iz + 1, seed, 80), 0);
			dip11 = unit(CliffRelief.hash(ix + 1, iz + 1, seed, 80), 0);
			lastDipIx = ix;
			lastDipIz = iz;
			hasDip = true;
		}
		double fx = smooth(nx - ix), fz = smooth(nz - iz);
		return lerp(lerp(dip00, dip10, fx), lerp(dip01, dip11, fx), fz);
	}

	private double pocketNoise(double nx, double nz, long layer, long salt) {
		long ix = (long) Math.floor(nx), iz = (long) Math.floor(nz);
		if (!hasPocket || layer != lastPocketLayer || ix != lastPocketIx || iz != lastPocketIz) {
			p00 = unit(CliffRelief.hash(ix, iz, seed, salt), 0);
			p10 = unit(CliffRelief.hash(ix + 1, iz, seed, salt), 0);
			p01 = unit(CliffRelief.hash(ix, iz + 1, seed, salt), 0);
			p11 = unit(CliffRelief.hash(ix + 1, iz + 1, seed, salt), 0);
			lastPocketLayer = layer;
			lastPocketIx = ix;
			lastPocketIz = iz;
			hasPocket = true;
		}
		double fx = smooth(nx - ix), fz = smooth(nz - iz);
		return lerp(lerp(p00, p10, fx), lerp(p01, p11, fx), fz);
	}

	/** Retreat toward a common reference face through the middle of the bed, rather than copy every stair. */
	public double retreat(double x, double y, double z, double inX, double inZ, double slope) {
		double steepness = CliffRelief.weight(slope);
		if (steepness == 0) return 0;
		computeBed(x, y, z, true);
		if (bedProfile == 0 || bedDepth == 0) return 0;
		double center = bedCenter, profile = bedProfile, depth = bedDepth;
		double reference = envelope.sample(x, center, z);
		double gradient = (envelope.sample(x + inX * 2, center, z + inZ * 2)
				- envelope.sample(x - inX * 2, center, z - inZ * 2)) / 4;
		if (!(gradient > 1.0E-8)) return 0;
		// Align the recessed wall with the bed's middle. Bound the correction on strongly curved terrain.
		double shift = dev.microvoxel.MathCompat.clamp(-reference / gradient, -0.75, 0.75);
		// Fade the reference correction with the pocket too, so it cannot make its own horizontal slot.
		double cut = dev.microvoxel.MathCompat.clamp(depth + shift * Math.min(1, depth), 0, CUT) * profile * steepness;
		if (cut == 0) return 0;
		// There must be rock above the recess, and enough mountain behind both faces to retain a core.
		double roofY = center + 11;
		if (!(envelope.sample(x + inX * (cut + 1), roofY, z + inZ * (cut + 1)) > 0)) return 0;
		return Math.min(cut, envelope.retreat(x, y, z, inX, inZ, CUT));
	}

	private static final Bed EMPTY_BED = new Bed(0, 0, 0);

	record Bed(double center, double profile, double depth) { }

	private double noise(double x, double z, long salt) {
		long ix = (long) Math.floor(x), iz = (long) Math.floor(z);
		double fx = smooth(x - ix), fz = smooth(z - iz);
		return lerp(lerp(unit(CliffRelief.hash(ix, iz, seed, salt), 0), unit(CliffRelief.hash(ix + 1, iz, seed, salt), 0), fx),
				lerp(unit(CliffRelief.hash(ix, iz + 1, seed, salt), 0), unit(CliffRelief.hash(ix + 1, iz + 1, seed, salt), 0), fx), fz);
	}
	private double unit(long value, long salt) { return (CliffRelief.hash(value, seed, 0, salt) >>> 11) * 0x1.0p-53; }
	private static double smooth(double t) { t = dev.microvoxel.MathCompat.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
	private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
}
