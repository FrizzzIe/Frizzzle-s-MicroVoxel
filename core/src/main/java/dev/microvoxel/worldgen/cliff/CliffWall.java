package dev.microvoxel.worldgen.cliff;

import java.util.Arrays;

/** Tall coherent walls have angular, intact faces rather than the fine relief of mountain slopes. */
public final class CliffWall {
	public static final double CUT = 6;
	private static final double WIDTH = 32, HEIGHT = 56;
	private static final double[] DISTANCE_STEPS = {4, 8, 16, 32, 64};
	private final long seed;
	private final CliffEnvelope envelope;
	private final double cosine, sine, phaseX, phaseY, phaseZ;
	private final Cache nodes = new Cache();
	private final Cache weights = new Cache();
	private static final int CELL_CACHE_SIZE = 64, CELL_CACHE_MASK = CELL_CACHE_SIZE - 1;
	private final double[] corners = new double[8];
	private long cornersKey;
	private boolean cornersKnown;
	private boolean cornersAllZero;
	private final long[] cellKeys = new long[CELL_CACHE_SIZE];
	private final boolean[] cellKnown = new boolean[CELL_CACHE_SIZE];
	private final boolean[] cellZero = new boolean[CELL_CACHE_SIZE];
	private final double[] cellCorners = new double[CELL_CACHE_SIZE * 8];
	/** The corners of the facets' cell that was last asked after, as far as they are known. */
	private final double[] facet = new double[8];
	private long facetKey;
	private int facetKnown;
	private double fieldValue, fieldX, fieldY, fieldZ;

	public CliffWall(long seed, CliffEnvelope envelope) {
		this.seed = seed;
		this.envelope = envelope;
		double angle = unit(0, 110) * Math.PI * 2;
		cosine = Math.cos(angle); sine = Math.sin(angle);
		phaseX = WIDTH * unit(0, 111); phaseY = HEIGHT * unit(0, 112); phaseZ = WIDTH * unit(0, 113);
	}

	/** Follow the actual original face, checking 24 blocks of height and a backed, exposed wall. */
	double weight(double x, double y, double z, double slope) {
		double steepness = steep(slope);
		if (steepness == 0) return 0;
		int ix = (int) Math.floor(x), iy = (int) Math.floor(y / 4), iz = (int) Math.floor(z);
		// The quarter cells of a block mostly meet the face within adjacent cells of the grid.
		long key = key(ix, iy, iz);
		if (!cornersKnown || key != cornersKey) {
			long hash = mix64(key);
			int slot = (int) (hash ^ hash >>> 32) & CELL_CACHE_MASK;
			if (cellKnown[slot] && cellKeys[slot] == key) {
				cornersAllZero = cellZero[slot];
				if (!cornersAllZero) {
					System.arraycopy(cellCorners, slot << 3, corners, 0, 8);
				}
			} else {
				double c0 = classified(ix, iy, iz), c1 = classified(ix + 1, iy, iz);
				double c2 = classified(ix, iy, iz + 1), c3 = classified(ix + 1, iy, iz + 1);
				double c4 = classified(ix, iy + 1, iz), c5 = classified(ix + 1, iy + 1, iz);
				double c6 = classified(ix, iy + 1, iz + 1), c7 = classified(ix + 1, iy + 1, iz + 1);
				boolean zero = (c0 == 0 && c1 == 0 && c2 == 0 && c3 == 0
						&& c4 == 0 && c5 == 0 && c6 == 0 && c7 == 0);
				cellKeys[slot] = key;
				cellKnown[slot] = true;
				cellZero[slot] = zero;
				cornersAllZero = zero;
				int base = slot << 3;
				cellCorners[base] = corners[0] = c0;
				cellCorners[base + 1] = corners[1] = c1;
				cellCorners[base + 2] = corners[2] = c2;
				cellCorners[base + 3] = corners[3] = c3;
				cellCorners[base + 4] = corners[4] = c4;
				cellCorners[base + 5] = corners[5] = c5;
				cellCorners[base + 6] = corners[6] = c6;
				cellCorners[base + 7] = corners[7] = c7;
			}
			cornersKey = key;
			cornersKnown = true;
		}
		if (cornersAllZero) return 0;
		double fx = x - ix, fy = y / 4 - iy, fz = z - iz;
		double low = lerp(lerp(corners[0], corners[1], fx), lerp(corners[2], corners[3], fx), fz);
		double high = lerp(lerp(corners[4], corners[5], fx), lerp(corners[6], corners[7], fx), fz);
		return steepness * lerp(low, high, fy);
	}

	private double classified(int x, int y, int z) {
		long key=key(x,y,z); int slot=weights.find(key);
		if(weights.present[slot]) return weights.values[slot];
		double value=classify(x,y*4.0,z); weights.put(slot,key,value); return value;
	}

	private double classify(double x, double y, double z) {
		// Central differences on the shared envelope remain continuous at coarse-grid boundaries.
		// Do not project grid nodes from deep inside saturated density and mistake them for the face.
		double gx = (envelope.sample(x + 1, y, z) - envelope.sample(x - 1, y, z)) / 2;
		double gz = (envelope.sample(x, y, z + 1) - envelope.sample(x, y, z - 1)) / 2;
		double horizontal = Math.hypot(gx, gz);
		if (!(horizontal > 1E-8)) return 0;
		double nx = gx / horizontal, nz = gz / horizontal;
		double shift = projection(x, y, z, nx, nz, 8);
		if (!Double.isFinite(shift)) return 0;
		x += nx * shift; z += nz * shift;
		double weight = probe(x, y, z, nx, nz, 0);
		if (weight == 0) return 0;
		weight = Math.min(weight, probe(x, y, z, nx, nz, -12));
		if (weight == 0) return 0;
		return Math.min(weight, probe(x, y, z, nx, nz, 12));
	}

	private double probe(double x, double y, double z, double nx, double nz, double dy) {
		y += dy;
		double shift = projection(x, y, z, nx, nz, 5);
		if (!Double.isFinite(shift) || !(Math.abs(shift) < 5)) return 0;
		x += nx * shift; z += nz * shift;
		double gx = (envelope.sample(x + 1, y, z) - envelope.sample(x - 1, y, z)) / 2;
		double gz = (envelope.sample(x, y, z + 1) - envelope.sample(x, y, z - 1)) / 2;
		double horizontal = Math.hypot(gx, gz);
		if (!(horizontal > 1E-8)) return 0;
		double alignment = (gx * nx + gz * nz) / horizontal;
		if (!(alignment > 0.75)) return 0;
		// A crest, opposite wall, cave ceiling, or short vertical step cannot establish a tall wall.
		double backing4 = envelope.sample(x + nx * 4, y, z + nz * 4);
		if (!(backing4 > 0)) return 0;
		double backing8 = envelope.sample(x + nx * 8, y, z + nz * 8);
		if (!(backing8 > 0)) return 0;
		double backing12 = envelope.sample(x + nx * 12, y, z + nz * 12);
		if (!(backing12 > 0)) return 0;
		double backing = Math.min(backing4, Math.min(backing8, backing12));
		double open = -envelope.sample(x - nx * 3, y, z - nz * 3) / horizontal;
		// Local steps and ripples do not disqualify a wall with coherent faces at both remote heights.
		return smooth((alignment - 0.75) / 0.2) * smooth((5 - Math.abs(shift)) / 2)
				* smooth(backing / (horizontal * 4)) * smooth(open / 2);
	}

	private double projection(double x, double y, double z, double nx, double nz, double range) {
		double low = -range, high = range;
		double a = envelope.sample(x + nx * low, y, z + nz * low);
		if (!(a <= 0)) return Double.NaN;
		double b = envelope.sample(x + nx * high, y, z + nz * high);
		if (!(b > 0)) return Double.NaN;
		for (int i=0;i<7;i++) {
			double middle=(low+high)*0.5;
			double value=envelope.sample(x+nx*middle,y,z+nz*middle);
			if(value>0) {high=middle;b=value;} else {low=middle;a=value;}
		}
		return low-a*(high-low)/(b-a);
	}

	/** The local interpolated face and the envelope's face need not coincide inside a noise cell. */
	double limit(double x, double y, double z, double nx, double nz) {
		double shift=projection(x,y,z,nx,nz,8);
		return Double.isFinite(shift)?envelope.protectedRetreat(x+nx*shift,y,z+nz*shift,nx,nz,CUT):0;
	}

	/** Inward cuts only. The caller applies the shared thin-core and neighboring-crest guard afterwards. */
	double retreat(double x, double y, double z, double nx, double nz) {
		computeField(x, y, z);
		double horizontal = Math.hypot(fieldX, fieldZ), inward = fieldX * nx + fieldZ * nz;
		if (!(horizontal > 1E-8 && inward > horizontal * 0.75)) return 0;
		double fit = -fieldValue / inward;
		// A distant coarse facet must never authorize a deep triangular wedge through the mountain.
		double agreement = smooth((12 - Math.abs(fit)) / 4);
		double seam = joint(x, y, z, nx, nz);
		double cut = dev.microvoxel.MathCompat.clamp(fit + (3 + seam) * horizontal / inward, 0, CUT - 0.25);
		return cut * agreement * steep(horizontal / Math.max(1E-8, Math.abs(fieldY)));
	}

	/** Four shared corners form each planar tetrahedron; adjacent facets meet on the exact same edge. */
	Field field(double x, double y, double z) {
		computeField(x, y, z);
		return new Field(fieldValue, fieldX, fieldY, fieldZ);
	}

	private void computeField(double x, double y, double z) {
		double u = (cosine * x + sine * z + phaseX) / WIDTH;
		double v = (y + phaseY) / HEIGHT;
		double w = (-sine * x + cosine * z + phaseZ) / WIDTH;
		int ix = (int) Math.floor(u), iy = (int) Math.floor(v), iz = (int) Math.floor(w);
		double fx = u - ix, fy = v - iy, fz = w - iz;
		int a, b, c;
		// Sort fractions without allocating an array in the quarter-cell hot path.
		if (fx >= fy) { if (fy >= fz) { a=0; b=1; c=2; } else if (fx >= fz) { a=0; b=2; c=1; } else { a=2; b=0; c=1; } }
		else { if (fx >= fz) { a=1; b=0; c=2; } else if (fy >= fz) { a=1; b=2; c=0; } else { a=2; b=1; c=0; } }
		long key = key(ix, iy, iz);
		// A facet is far wider than a cliff's blocks, which mostly ask after the one they asked after last.
		if (key != facetKey) { facetKey = key; facetKnown = 0; }
		double n0 = corner(ix, iy, iz, 0), n1 = corner(ix, iy, iz, 1 << a);
		double n2 = corner(ix, iy, iz, (1 << a) | (1 << b)), n3 = corner(ix, iy, iz, 7);
		double da = n1 - n0, db = n2 - n1, dc = n3 - n2;
		double du = a==0 ? da : b==0 ? db : dc, dv = a==1 ? da : b==1 ? db : dc;
		double dw = a==2 ? da : b==2 ? db : dc;
		fieldValue = n0 + du * fx + dv * fy + dw * fz;
		fieldX = (cosine * du - sine * dw) / WIDTH;
		fieldY = dv / HEIGHT;
		fieldZ = (sine * du + cosine * dw) / WIDTH;
	}

	private double corner(int x, int y, int z, int bits) {
		if ((facetKnown & 1 << bits) == 0) { facet[bits] = node(x, y, z, bits); facetKnown |= 1 << bits; }
		return facet[bits];
	}

	private double node(int x, int y, int z, int bits) {
		x += bits & 1; y += bits >> 1 & 1; z += bits >> 2 & 1;
		long key = key(x, y, z);
		int slot = nodes.find(key);
		if (nodes.present[slot]) return nodes.values[slot];
		double u = x * WIDTH - phaseX, v = z * WIDTH - phaseZ;
		double value = distance(cosine * u - sine * v, y * HEIGHT - phaseY, sine * u + cosine * v);
		nodes.put(slot, key, value);
		return value;
	}

	/** Fit horizontal distances to the wall; a nearby summit must not round the face below it. */
	private double distance(double x, double y, double z) {
		double value = envelope.sample(x, y, z);
		if (Math.abs(value) < 1E-10) return 0;
		double nearest = Double.POSITIVE_INFINITY, result=64;
		for (int axis = 0; axis <= 2; axis+=2) {
			for (int sign=-1;sign<=1;sign+=2) {
				double previous = 0;
				for (double step : DISTANCE_STEPS) {
					double dx=axis==0?sign:0, dy=axis==1?sign:0, dz=axis==2?sign:0;
					if (envelope.sample(x+dx*step,y+dy*step,z+dz*step) * value <= 0) {
						double low=previous, high=step;
						for (int i=0;i<9;i++) {
							double middle=(low+high)*0.5;
							if (envelope.sample(x+dx*middle,y+dy*middle,z+dz*middle)*value>0) low=middle;
							else high=middle;
						}
						double a=envelope.sample(x+dx*low,y+dy*low,z+dz*low);
						double b=envelope.sample(x+dx*high,y+dy*high,z+dz*high);
						double root=low-a*(high-low)/(b-a);
						if(root<nearest) {
							nearest=root;
							double rx=x+dx*root, ry=y+dy*root, rz=z+dz*root;
							double gx=(envelope.sample(rx+1,ry,rz)-envelope.sample(rx-1,ry,rz))/2;
							double gz=(envelope.sample(rx,ry,rz+1)-envelope.sample(rx,ry,rz-1))/2;
							double norm=Math.hypot(gx,gz);
							result=norm>1E-8?root*Math.abs(gx*dx+gz*dz)/norm:root;
						}
						break;
					}
					previous=step;
				}
			}
		}
		return Math.copySign(result,value);
	}

	/** Unevenly spaced, mostly vertical open joints. No closed outlines around every face. */
	double joint(double x, double y, double z, double nx, double nz) {
		double a = Math.abs(cosine * nz - sine * nx), b = Math.abs(sine * nz + cosine * nx);
		return Math.max(seam(cosine * x + sine * z + 0.055 * y + phaseX, y, 48, 115) * smooth((a - 0.25) / 0.4),
				seam(-sine * x + cosine * z - 0.09 * y + phaseZ, y, 67, 116) * smooth((b - 0.25) / 0.4));
	}

	private double seam(double coordinate, double y, double spacing, long salt) {
		long nearest = Math.round(coordinate / spacing);
		double result = 0;
		for (long i = nearest - 1; i <= nearest + 1; i++) {
			if (unit(i, salt) > 0.55) continue;
			double position = (i + (unit(i, salt + 10) - 0.5) * 0.48) * spacing;
			double width = 0.35 + 0.45 * unit(i, salt + 20);
			double distance = Math.abs(coordinate - position);
			// Long seams vary slowly in depth; their width does not pulsate into a row of isolated holes.
			double depth = 0.65 + 0.45 * unit(i, salt + 30) + 0.12 * Math.sin(y / 23 + unit(i, salt + 40) * 6);
			result = Math.max(result, depth * (1 - smooth(distance / width)));
		}
		return result;
	}

	static double steep(double slope) { return smooth((slope - 4.5) / 2.5); }
	record Field(double value, double x, double y, double z) { }
	private double unit(long value, long salt) { return (CliffRelief.hash(value, seed, 0, salt) >>> 11) * 0x1.0p-53; }
	private static long key(int x, int y, int z) { return (x & 0xFFFFFFL) | (z & 0xFFFFFFL) << 24 | (y & 0xFFFFL) << 48; }
	private static long mix64(long key) { return (key ^ key >>> 33) * 0xC2B2AE3D27D4EB4FL; }
	private static double smooth(double t) { t = dev.microvoxel.MathCompat.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
	private static double lerp(double a, double b, double t) { return a + (b - a) * t; }

	private static final class Cache {
		private static final int SIZE = 8192, MASK = SIZE - 1, CLEAR = SIZE / 2;
		final long[] keys = new long[SIZE];
		final double[] values = new double[SIZE];
		final boolean[] present = new boolean[SIZE];
		int size;
		int lastSlot = -1;
		int find(long key) {
			int last = lastSlot;
			if (last >= 0 && present[last] && keys[last] == key) return last;
			long hash = mix64(key);
			int first = (int) (hash ^ hash >>> 32) & MASK, slot = first;
			while (present[slot] && keys[slot] != key) slot = slot + 1 & MASK;
			if (!present[slot] && size == CLEAR) { Arrays.fill(present, false); size = 0; lastSlot = -1; slot = first; }
			else if (present[slot]) lastSlot = slot;
			return slot;
		}
		void put(int slot, long key, double value) { keys[slot]=key; values[slot]=value; present[slot]=true; size++; lastSlot = slot; }
	}
}
