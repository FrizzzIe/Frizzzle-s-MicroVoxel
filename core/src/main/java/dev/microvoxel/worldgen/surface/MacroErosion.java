package dev.microvoxel.worldgen.surface;

import dev.microvoxel.worldgen.NativeWorldgen;
import dev.microvoxel.worldgen.cliff.CliffRelief;

/**
 * Branching ridges and gullies on mountain slopes, as a displacement of the surface along its normal.
 *
 * <p>The surface's height is only known at nodes {@link #SPACING} blocks apart, see {@link Heights}, and is spanned
 * between them by a cubic B-spline, so its slope is smooth. Each octave lays waves across that slope,
 * centred on jittered points: their crests run downhill, so they read as ridges and gullies. The next octave
 * follows the slope that the earlier ones leave, so smaller gullies bend around the larger ridges and branch off
 * them, which is what makes water-cut ground look like it does.
 *
 * <p>All of it goes by where in the world a place is, and the nodes do too, so every chunk finds the same
 * displacement at the same place without knowing of the others.
 */
public final class MacroErosion {
	/** The surface height of a column, the same whoever asks. */
	@FunctionalInterface
	public interface Heights { double at(int x, int z); }

	public static final int SPACING = 16;
	/** Wavelength of the first octave, in blocks, and how much each octave shrinks it. */
	private static final double WAVELENGTH = 72, LACUNARITY = 2.1;
	/** Peak displacement of the first octave on fully steep ground with full relief, and the ratio between octaves. */
	private static final double AMPLITUDE = 16, GAIN = 0.46;
	/** The generator samples the shift every four blocks, which the smallest waves are still twice as long as. */
	private static final int OCTAVES = 3;
	/** How strongly a smaller octave turns along the ridges and gullies of the larger ones. */
	private static final double BRANCH = 1.6;
	/** Slopes, as blocks up per block across, at which the gullies begin and where they are fully cut. */
	private static final double FLAT = 0.2, STEEP = 0.8;
	/** Relief over the neighbourhood at which the full amplitude applies. */
	private static final double RELIEF = 48;
	/** How far below the spline's height the displacement fades out, so caves and ground under overhangs keep theirs. */
	public static final double FADE_BELOW = 16;
	/** How much gullies are deepened and ridges lowered: more is cut than raised. */
	private static final double CUT = 1.3, RAISE = 0.7;
	/** How far a sloping surface may be raised or lowered for every block it is moved along its normal. */
	private static final double STRETCH = 2.5;
	/** The most the ground is raised or lowered, which is approached softly. */
	private static final double MAX_SHIFT = 36;
	/**
	 * How far over sea level the ground is left, for gullies not to open the sea into the feet of mountains, and
	 * over how many blocks above that they come in.
	 */
	private static final double SHORE = 3, SHORE_FADE = 24;
	private static final double RADIUS2 = 1.5 * 1.5;
	private static final double TAU = Math.PI * 2;

	private final long seed;
	private final Heights heights;

	public MacroErosion(long seed, Heights heights) {
		this.seed = seed;
		this.heights = heights;
	}

	/** The result of {@link #sample}, reused by its caller. */
	public static final class Sample {
		/** Outward displacement of the surface in blocks: negative is cut into the ground. */
		public double offset;
		/** The spline's height, its slope, and the relief over the sixteen nodes it is spanned between. */
		public double height, slope, relief;
	}

	/** How many blocks the surface of a column is moved up, for what {@link #sample} has found for it. */
	public static double shift(Sample sample, int seaLevel) {
		double above = sample.height - seaLevel - SHORE;
		if (sample.offset == 0 || above <= 0) return 0;
		double shift = sample.offset * Math.min(STRETCH, Math.sqrt(1 + sample.slope * sample.slope)) * smooth(above / SHORE_FADE);
		// A cut is no deeper than the ground is over the shore.
		double room = shift < 0 ? Math.min(MAX_SHIFT, above) : MAX_SHIFT;
		return room * Math.tanh(shift / room);
	}

	private final double[] node = new double[16];
	private final double[] wave = new double[3];
	private final double[] nativeOut = new double[4];
	private int lastNodeIx, lastNodeIz;
	private boolean hasNodes;

	public Sample sample(double x, double z, Sample out) {
		double gx = x / SPACING, gz = z / SPACING;
		int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
		if (!hasNodes || ix != lastNodeIx || iz != lastNodeIz) {
			for (int j = 0; j < 4; j++) {
				int nz = (iz + j - 1) * SPACING;
				int rowBase = j * 4;
				for (int i = 0; i < 4; i++) {
					node[rowBase + i] = heights.at((ix + i - 1) * SPACING, nz);
				}
			}
			lastNodeIx = ix;
			lastNodeIz = iz;
			hasNodes = true;
		}
		if (NativeWorldgen.available()) {
			NativeWorldgen.erosionSample(seed, node, x, z, nativeOut);
			out.height = nativeOut[0];
			out.slope = nativeOut[1];
			out.relief = nativeOut[2];
			out.offset = nativeOut[3];
			return out;
		}
		return sampleJava(x, z, out);
	}

	/**
	 * Evaluates a batch of points that all lie within the same {@code SPACING x SPACING} spline cell
	 * {@code (ix, iz)} in a single native AVX2 JNI call (or Java fallback).
	 * Writes {@code [height, slope, relief, offset]} per point into {@code out4xCount}.
	 */
	public void sampleCellBatch(int ix, int iz, double[] xs, double[] zs, int count, double[] out4xCount) {
		if (count <= 0) return;
		if (!hasNodes || ix != lastNodeIx || iz != lastNodeIz) {
			for (int j = 0; j < 4; j++) {
				int nz = (iz + j - 1) * SPACING;
				int rowBase = j * 4;
				for (int i = 0; i < 4; i++) {
					node[rowBase + i] = heights.at((ix + i - 1) * SPACING, nz);
				}
			}
			lastNodeIx = ix;
			lastNodeIz = iz;
			hasNodes = true;
		}
		if (NativeWorldgen.available()) {
			NativeWorldgen.erosionSampleBatch(seed, node, xs, zs, count, out4xCount);
			return;
		}
		Sample tmp = new Sample();
		for (int i = 0; i < count; i++) {
			sampleJava(xs[i], zs[i], tmp);
			int b = i * 4;
			out4xCount[b] = tmp.height;
			out4xCount[b + 1] = tmp.slope;
			out4xCount[b + 2] = tmp.relief;
			out4xCount[b + 3] = tmp.offset;
		}
	}

	public Sample sampleJava(double x, double z, Sample out) {
		double gx = x / SPACING, gz = z / SPACING;
		int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
		double fx = gx - ix, fz = gz - iz;
		if (!hasNodes || ix != lastNodeIx || iz != lastNodeIz) {
			for (int j = 0; j < 4; j++) {
				int nz = (iz + j - 1) * SPACING;
				int rowBase = j * 4;
				for (int i = 0; i < 4; i++) {
					node[rowBase + i] = heights.at((ix + i - 1) * SPACING, nz);
				}
			}
			lastNodeIx = ix;
			lastNodeIz = iz;
			hasNodes = true;
		}
		double bx0 = bspline(fx, 0), bx1 = bspline(fx, 1), bx2 = bspline(fx, 2), bx3 = bspline(fx, 3);
		double bz0 = bspline(fz, 0), bz1 = bspline(fz, 1), bz2 = bspline(fz, 2), bz3 = bspline(fz, 3);
		// Relief from the spread of the nodes under B-spline weights, which are positive and change smoothly, unlike
		// the nodes' extremes, which jump from one cell to the next.
		double mean = 0, square = 0;
		for (int j = 0; j < 4; j++) {
			double wj = switch (j) { case 0 -> bz0; case 1 -> bz1; case 2 -> bz2; default -> bz3; };
			int rowBase = j * 4;
			double h0 = node[rowBase], h1 = node[rowBase + 1], h2 = node[rowBase + 2], h3 = node[rowBase + 3];
			double w0 = wj * bx0, w1 = wj * bx1, w2 = wj * bx2, w3 = wj * bx3;
			mean += w0 * h0; square += w0 * h0 * h0;
			mean += w1 * h1; square += w1 * h1 * h1;
			mean += w2 * h2; square += w2 * h2 * h2;
			mean += w3 * h3; square += w3 * h3 * h3;
		}
		double relief = 4 * Math.sqrt(Math.max(0, square - mean * mean));
		// A cubic B-spline along x for each row, then along z: value and both derivatives. It passes near the nodes
		// rather than through them, which keeps the jaggedness of single nodes out of the slope.
		double dbx0 = dbspline(fx, 0), dbx1 = dbspline(fx, 1), dbx2 = dbspline(fx, 2), dbx3 = dbspline(fx, 3);
		double dbz0 = dbspline(fz, 0), dbz1 = dbspline(fz, 1), dbz2 = dbspline(fz, 2), dbz3 = dbspline(fz, 3);
		double h = 0, dx = 0, dz = 0;
		for (int j = 0; j < 4; j++) {
			double a = node[j * 4], b = node[j * 4 + 1], c = node[j * 4 + 2], d = node[j * 4 + 3];
			double row = bx0 * a + bx1 * b + bx2 * c + bx3 * d;
			double rowDx = dbx0 * a + dbx1 * b + dbx2 * c + dbx3 * d;
			double wz = switch (j) { case 0 -> bz0; case 1 -> bz1; case 2 -> bz2; default -> bz3; };
			double dwz = switch (j) { case 0 -> dbz0; case 1 -> dbz1; case 2 -> dbz2; default -> dbz3; };
			h += wz * row;
			dx += wz * rowDx;
			dz += dwz * row;
		}
		dx /= SPACING;
		dz /= SPACING;
		double slope = Math.sqrt(dx * dx + dz * dz);
		out.height = h;
		out.slope = slope;
		out.relief = relief;
		double strength = smooth((slope - FLAT) / (STEEP - FLAT)) * smooth(relief / RELIEF);
		if (strength <= 0) {
			out.offset = 0;
			return out;
		}
		double sum = 0, sx = 0, sz = 0, amplitude = AMPLITUDE, wavelength = WAVELENGTH;
		for (int octave = 0; octave < OCTAVES; octave++) {
			// Waves vary along the contour, so their crests run down the slope.
			double ux = dx + BRANCH * sx, uz = dz + BRANCH * sz;
			double length = Math.sqrt(ux * ux + uz * uz);
			if (length < 1e-9) break;
			double cx = -uz / length, cz = ux / length;
			waves(x / wavelength, z / wavelength, cx, cz, octave);
			sum += amplitude * wave[0];
			// Its slope in blocks per block: the wave's gradient is per wavelength.
			sx += amplitude * wave[1] / wavelength;
			sz += amplitude * wave[2] / wavelength;
			amplitude *= GAIN;
			wavelength /= LACUNARITY;
		}
		out.offset = strength * sum * (sum < 0 ? CUT : RAISE);
		return out;
	}

	/**
	 * Sum of waves from jittered points around {@code (px, pz)}, with its gradient. It is normalized by the root of
	 * the summed squared weights rather than by the weights, as waves of unrelated phase mostly cancel out and an
	 * average of them is much flatter than any one is.
	 */
	private void waves(double px, double pz, double cx, double cz, int octave) {
		int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
		double value = 0, gx = 0, gz = 0, total = 0;
		for (int oz = -1; oz <= 2; oz++) {
			for (int ox = -1; ox <= 2; ox++) {
				long hash = CliffRelief.hash(ix + ox, iz + oz, seed, 300 + octave);
				double qx = ix + ox + 0.25 + 0.5 * ((hash >>> 40) * 0x1.0p-24);
				double qz = iz + oz + 0.25 + 0.5 * ((hash >>> 16 & 0xFFFFFF) * 0x1.0p-24);
				double rx = px - qx, rz = pz - qz, d2 = rx * rx + rz * rz;
				if (d2 >= RADIUS2) continue;
				double t = 1 - d2 / RADIUS2, w = t * t * t;
				double phase = TAU * (rx * cx + rz * cz);
				double cos = Math.cos(phase), sin = Math.sin(phase);
				value += w * cos;
				gx -= w * sin * TAU * cx;
				gz -= w * sin * TAU * cz;
				total += w * w;
			}
		}
		total = Math.sqrt(total);
		wave[0] = value / total;
		wave[1] = gx / total;
		wave[2] = gz / total;
	}

	private static double bspline(double t, int i) {
		double u = 1 - t;
		return switch (i) {
			case 0 -> u * u * u / 6;
			case 1 -> (3 * t * t * t - 6 * t * t + 4) / 6;
			case 2 -> (-3 * t * t * t + 3 * t * t + 3 * t + 1) / 6;
			default -> t * t * t / 6;
		};
	}

	private static double dbspline(double t, int i) {
		double u = 1 - t;
		return switch (i) {
			case 0 -> -u * u / 2;
			case 1 -> (9 * t * t - 12 * t) / 6;
			case 2 -> (-9 * t * t + 6 * t + 3) / 6;
			default -> t * t / 2;
		};
	}

	private static double smooth(double t) {
		t = dev.microvoxel.MathCompat.clamp(t, 0, 1);
		return t * t * (3 - 2 * t);
	}
}
