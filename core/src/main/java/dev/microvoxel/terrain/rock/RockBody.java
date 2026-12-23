package dev.microvoxel.terrain.rock;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A stone that lies at an angle: a convex solid, which is what is left of space once it has been cut along
 * some planes and its edges and corners have been worn round, wherever it is in the world and however it is
 * turned.
 *
 * <p>It is worn by softening the greatest of how far a place is outside each plane: all the planes that a place
 * is near count, so where two or three of them meet the stone is round, and it is inside the planes
 * everywhere. How round it is depends on how thick the stone is; and it is hollowed a little more over its faces,
 * shallowly and broadly, see {@link RockWear}. So it is nearly convex, though not quite.
 *
 * <p>The world is of quarter cells still, and a stone is in it as the cells that are wholly inside the solid,
 * by {@link #INSET} more: those are ordinary terrain, to stand on and to dig. The solid itself is only how they
 * are drawn, instead of their steps. So the stone that is seen is a little larger than the one that is stood
 * on, and nothing of the cells is ever seen through it.
 *
 * <p>A stone is the same as another that is cut the same in the same place, which is how the parts of it that
 * are kept with different sections are known to be one stone.
 */
public final class RockBody {
	public static final RockBody[] NONE = {};
	public static final int MIN_PLANES = 4, MAX_PLANES = 16;
	/** How far from its middle a stone may reach, in blocks. */
	public static final double MAX_REACH = 8;
	/** How many stones a section may have cells of. */
	public static final int MAX_PER_SECTION = 255;
	/** The cell in the middle of a block, which is left out of one that is all stone so that it is not a whole block. */
	public static final long HEART = 1L << (1 + 4 * 1 + 16 * 1);
	private static final double EPSILON = 1.0E-9;
	/**
	 * How far the cells of a stone are inside it at the least, which is more than the flat pieces that it is drawn
	 * with cut into it between their corners, see {@link RockRound}.
	 */
	public static final double INSET = 0.14;
	/** Planes further out than this many times as round as the one a place is furthest out of change nothing that can be told. */
	private static final double FAR = 12;

	/** A flat side of a stone, its corners in the world and in order anticlockwise as seen from outside it. */
	public record Face(double nx, double ny, double nz, double[] ring) {
		public int corners() {
			return ring.length / 3;
		}
	}

	private final double x, y, z;
	/** For each plane the way out of the stone, of length one, and how far along it from the middle the plane is. */
	private final float[] planes;
	private final int material;
	private final Face[] faces;
	private final double[] corners;
	private final int minX, minY, minZ, sizeX, sizeY, sizeZ;
	private final double minXd, minYd, minZd, maxXd, maxYd, maxZd;
	private final double reach, reachSq;
	private final RockWear wear;
	private final int hash;
	private volatile long[] cells;
	private volatile double[] worn;
	/** Large, and only wanted while the stone is being drawn anew. */
	private volatile SoftReference<RockSkin> skin;

	/**
	 * @param planes   four numbers for each plane: the way out of the stone and how far from the middle it is cut
	 * @param material which rock it is of, as {@link RockMaterials} numbers them
	 * @throws IllegalArgumentException if the planes do not close a solid around the middle that is small enough
	 */
	public RockBody(double x, double y, double z, float[] planes, int material) {
		int count = planes.length / 4;
		if (planes.length % 4 != 0 || count < MIN_PLANES || count > MAX_PLANES) {
			throw new IllegalArgumentException("A stone has between " + MIN_PLANES + " and " + MAX_PLANES + " planes");
		}
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || material < 0 || material > 255) {
			throw new IllegalArgumentException("Invalid stone");
		}
		this.x = x;
		this.y = y;
		this.z = z;
		this.material = material;
		this.planes = planes.clone();
		for (int i = 0; i < count; i++) {
			float nx = planes[i * 4], ny = planes[i * 4 + 1], nz = planes[i * 4 + 2], d = planes[i * 4 + 3];
			double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (!(Math.abs(length - 1) < 1.0E-3) || !(d > 0) || !(d < MAX_REACH)) {
				throw new IllegalArgumentException("Invalid stone plane");
			}
		}
		List<Face> made = new ArrayList<>();
		List<double[]> points = new ArrayList<>();
		double far = 0;
		double[] low = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE }, high = { -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
		for (int i = 0; i < count; i++) {
			double[] ring = ring(i);
			if (ring == null) {
				continue;
			}
			for (int at = 0; at < ring.length; at += 3) {
				double distance = Math.sqrt(ring[at] * ring[at] + ring[at + 1] * ring[at + 1] + ring[at + 2] * ring[at + 2]);
				far = Math.max(far, distance);
				for (int axis = 0; axis < 3; axis++) {
					low[axis] = Math.min(low[axis], ring[at + axis]);
					high[axis] = Math.max(high[axis], ring[at + axis]);
				}
				boolean known = false;
				for (double[] point : points) {
					known |= Math.abs(point[0] - ring[at]) + Math.abs(point[1] - ring[at + 1]) + Math.abs(point[2] - ring[at + 2]) < 1.0E-6;
				}
				if (!known) {
					points.add(new double[] { ring[at], ring[at + 1], ring[at + 2] });
				}
				ring[at] += x;
				ring[at + 1] += y;
				ring[at + 2] += z;
			}
			made.add(new Face(planes[i * 4], planes[i * 4 + 1], planes[i * 4 + 2], ring));
		}
		if (made.size() < 4 || !(far < MAX_REACH)) {
			throw new IllegalArgumentException("The planes of a stone do not close it");
		}
		faces = made.toArray(Face[]::new);
		corners = new double[points.size() * 3];
		for (int i = 0; i < points.size(); i++) {
			corners[i * 3] = points.get(i)[0] + x;
			corners[i * 3 + 1] = points.get(i)[1] + y;
			corners[i * 3 + 2] = points.get(i)[2] + z;
		}
		reach = far;
		reachSq = far * far;
		wear = RockWear.of(this.planes);
		minXd = x + low[0];
		minYd = y + low[1];
		minZd = z + low[2];
		maxXd = x + high[0];
		maxYd = y + high[1];
		maxZd = z + high[2];
		minX = (int) Math.floor(minXd);
		minY = (int) Math.floor(minYd);
		minZ = (int) Math.floor(minZd);
		sizeX = (int) Math.floor(maxXd) - minX + 1;
		sizeY = (int) Math.floor(maxYd) - minY + 1;
		sizeZ = (int) Math.floor(maxZd) - minZ + 1;
		hash = (31 * (31 * (31 * Double.hashCode(x) + Double.hashCode(y)) + Double.hashCode(z)) + material) * 31 + Arrays.hashCode(this.planes);
	}

	/**
	 * How far a place is outside the worn stone that some planes cut about its middle, or less than nothing inside it.
	 * It is about how far the place is from the stone near the surface.
	 *
	 * @param way if not null, has the way out of the stone there, which is about one long
	 */
	static double field(float[] planes, RockWear wear, double px, double py, double pz, double[] way) {
		double round = wear.round;
		double most = -Double.MAX_VALUE;
		for (int i = 0; i < planes.length; i += 4) {
			most = Math.max(most, px * planes[i] + py * planes[i + 1] + pz * planes[i + 2] - planes[i + 3]);
		}
		double sum = 0, wx = 0, wy = 0, wz = 0;
		for (int i = 0; i < planes.length; i += 4) {
			double out = px * planes[i] + py * planes[i + 1] + pz * planes[i + 2] - planes[i + 3] - most;
			if (out > -FAR * round) {
				double weight = Math.exp(out / round);
				sum += weight;
				wx += weight * planes[i];
				wy += weight * planes[i + 1];
				wz += weight * planes[i + 2];
			}
		}
		if (way != null) {
			way[0] = wx / sum;
			way[1] = wy / sum;
			way[2] = wz / sum;
		}
		return most + round * Math.log(sum) + wear.hollow(px, py, pz, way);
	}

	/**
	 * How far along a way from the middle the worn stone that some planes cut ends, as a share of the way.
	 *
	 * @param way has the way out of the stone there, about one long
	 */
	static double along(float[] planes, RockWear wear, double dx, double dy, double dz, double[] way) {
		// From where the stone ends before it is worn, which the worn stone is inside of, in to where it does.
		double t = Double.MAX_VALUE;
		for (int i = 0; i < planes.length; i += 4) {
			double toward = dx * planes[i] + dy * planes[i + 1] + dz * planes[i + 2];
			if (toward > 1.0E-12) {
				t = Math.min(t, planes[i + 3] / toward);
			}
		}
		for (int step = 0; step < 24; step++) {
			double out = field(planes, wear, t * dx, t * dy, t * dz, way);
			double slope = way[0] * dx + way[1] * dy + way[2] * dz;
			if (Math.abs(out) < 1.0E-7 || !(slope > 1.0E-12)) {
				break;
			}
			t -= out / slope;
		}
		return t;
	}

	/** The side that a plane leaves of the stone, about the middle of it, or null if the others cut all of it away. */
	private double[] ring(int plane) {
		double nx = planes[plane * 4], ny = planes[plane * 4 + 1], nz = planes[plane * 4 + 2], d = planes[plane * 4 + 3];
		// Two ways along the plane that are square to each other, and turn to the way out as a screw does.
		double ux, uy, uz;
		if (Math.abs(ny) < 0.9) {
			ux = nz;
			uy = 0;
			uz = -nx;
		} else {
			ux = 0;
			uy = -nz;
			uz = ny;
		}
		double length = Math.sqrt(ux * ux + uy * uy + uz * uz);
		ux /= length;
		uy /= length;
		uz /= length;
		double vx = ny * uz - nz * uy, vy = nz * ux - nx * uz, vz = nx * uy - ny * ux;
		double size = MAX_REACH * 4;
		double[] ring = new double[12];
		for (int corner = 0; corner < 4; corner++) {
			double s = corner == 0 || corner == 3 ? -size : size, t = corner < 2 ? -size : size;
			ring[corner * 3] = nx * d + ux * s + vx * t;
			ring[corner * 3 + 1] = ny * d + uy * s + vy * t;
			ring[corner * 3 + 2] = nz * d + uz * s + vz * t;
		}
		for (int other = 0; other < planes.length / 4 && ring != null; other++) {
			if (other != plane) {
				ring = clip(ring, planes[other * 4], planes[other * 4 + 1], planes[other * 4 + 2], planes[other * 4 + 3]);
			}
		}
		return ring;
	}

	/** What of a flat ring of corners is on the near side of a plane, or null if next to nothing is. */
	static double[] clip(double[] ring, double nx, double ny, double nz, double d) {
		int count = ring.length / 3;
		double[] kept = new double[ring.length + 3];
		int size = 0;
		for (int i = 0; i < count; i++) {
			int next = (i + 1) % count;
			double ax = ring[i * 3], ay = ring[i * 3 + 1], az = ring[i * 3 + 2];
			double bx = ring[next * 3], by = ring[next * 3 + 1], bz = ring[next * 3 + 2];
			double a = ax * nx + ay * ny + az * nz - d, b = bx * nx + by * ny + bz * nz - d;
			if (a <= 0) {
				kept[size++] = ax;
				kept[size++] = ay;
				kept[size++] = az;
			}
			if (a < 0 && b > 0 || a > 0 && b < 0) {
				double along = a / (a - b);
				kept[size++] = ax + (bx - ax) * along;
				kept[size++] = ay + (by - ay) * along;
				kept[size++] = az + (bz - az) * along;
			}
		}
		// Corners that are one are counted once, and a side has to be a side: wider than a hair.
		double[] tidy = new double[size];
		int left = 0;
		for (int i = 0; i < size; i += 3) {
			int before = left == 0 ? -1 : left - 3;
			if (before >= 0 && near(kept, i, tidy, before)) {
				continue;
			}
			tidy[left++] = kept[i];
			tidy[left++] = kept[i + 1];
			tidy[left++] = kept[i + 2];
		}
		if (left > 3 && near(tidy, left - 3, tidy, 0)) {
			left -= 3;
		}
		if (left < 9) {
			return null;
		}
		double[] result = Arrays.copyOf(tidy, left);
		return area(result) < 1.0E-6 ? null : result;
	}

	private static boolean near(double[] a, int at, double[] b, int other) {
		return Math.abs(a[at] - b[other]) + Math.abs(a[at + 1] - b[other + 1]) + Math.abs(a[at + 2] - b[other + 2]) < 1.0E-7;
	}

	static double area(double[] ring) {
		double x = 0, y = 0, z = 0;
		for (int i = 3; i + 3 < ring.length; i += 3) {
			double ax = ring[i] - ring[0], ay = ring[i + 1] - ring[1], az = ring[i + 2] - ring[2];
			double bx = ring[i + 3] - ring[0], by = ring[i + 4] - ring[1], bz = ring[i + 5] - ring[2];
			x += ay * bz - az * by;
			y += az * bx - ax * bz;
			z += ax * by - ay * bx;
		}
		return Math.sqrt(x * x + y * y + z * z) / 2;
	}

	public double x() {
		return x;
	}

	public double y() {
		return y;
	}

	public double z() {
		return z;
	}

	public int material() {
		return material;
	}

	public int planeCount() {
		return planes.length / 4;
	}

	/** One of the four numbers of a plane: the way out of the stone, and then how far from the middle it is cut. */
	public float plane(int plane, int part) {
		return planes[plane * 4 + part];
	}

	/** The sides of the stone. Not to be changed. */
	public Face[] faces() {
		return faces;
	}

	/** The corners of the stone in the world, three numbers for each, of the planes it is cut with before it is worn. Not to be changed. */
	public double[] corners() {
		return corners;
	}

	/** Where its {@link #corners} are once the stone is worn round: as far from its middle as it reaches that way. Not to be changed. */
	public double[] worn() {
		double[] made = worn;
		if (made == null) {
			made = new double[corners.length];
			double[] way = new double[3];
			for (int i = 0; i < corners.length; i += 3) {
				double dx = corners[i] - x, dy = corners[i + 1] - y, dz = corners[i + 2] - z;
				double t = along(planes, wear, dx, dy, dz, way);
				made[i] = x + dx * t;
				made[i + 1] = y + dy * t;
				made[i + 2] = z + dz * t;
			}
			worn = made;
		}
		return made;
	}

	/** How round its edges and corners are worn, about. */
	public double round() {
		return wear.round;
	}

	/** How it is worn. */
	RockWear wear() {
		return wear;
	}

	/** The planes it is cut with, four numbers each. Not to be changed. */
	float[] planes() {
		return planes;
	}

	/** How far the stone reaches from its middle at most. */
	public double reach() {
		return reach;
	}

	double reachSq() {
		return reachSq;
	}

	boolean withinBounds(double px, double py, double pz) {
		return px >= minXd && px <= maxXd && py >= minYd && py <= maxYd && pz >= minZd && pz <= maxZd;
	}

	/** How far inside the worn stone a place is, about, and less than nothing outside it: no further than it is from the surface. */
	public double depth(double px, double py, double pz) {
		return -field(planes, wear, px - x, py - y, pz - z, null);
	}

	/**
	 * As {@link #depth}, only along the way out of the stone there, and quickly where the place is not inside the
	 * planes the stone is cut with: how far inside those it is then.
	 *
	 * @param way has the way out of the stone, of length one, where the place is inside the planes
	 */
	public double depth(double px, double py, double pz, double[] way) {
		px -= x;
		py -= y;
		pz -= z;
		return depth(planes, wear, px, py, pz, way);
	}

	/** As the other, from the middle of a stone of some planes. */
	static double depth(float[] planes, RockWear wear, double px, double py, double pz, double[] way) {
		double flat = Double.MAX_VALUE;
		for (int i = 0; i < planes.length; i += 4) {
			flat = Math.min(flat, planes[i + 3] - (px * planes[i] + py * planes[i + 1] + pz * planes[i + 2]));
		}
		if (flat <= 0) {
			return flat;
		}
		double out = field(planes, wear, px, py, pz, way), size = Math.sqrt(way[0] * way[0] + way[1] * way[1] + way[2] * way[2]);
		way[0] /= size;
		way[1] /= size;
		way[2] /= size;
		return -out / size;
	}

	/** Fast positive-only depth for collision checks: tests temporal separating-plane hint first and avoids redundant dot products and allocations. */
	double positiveDepth(double px, double py, double pz, double[] way, double[] planeOut, double[] slopeBuf, byte[] sepHint, int hintSlot) {
		return positiveDepth(planes, wear, px - x, py - y, pz - z, way, planeOut, slopeBuf, sepHint, hintSlot);
	}

	double positiveDepth(double px, double py, double pz, double[] way, double[] planeOut, double[] slopeBuf) {
		return positiveDepth(planes, wear, px - x, py - y, pz - z, way, planeOut, slopeBuf, null, 0);
	}

	static double positiveDepth(float[] planes, RockWear wear, double px, double py, double pz, double[] way, double[] planeOut, double[] slopeBuf) {
		return positiveDepth(planes, wear, px, py, pz, way, planeOut, slopeBuf, null, 0);
	}

	static double positiveDepth(float[] planes, RockWear wear, double px, double py, double pz, double[] way, double[] planeOut, double[] slopeBuf, byte[] sepHint, int hintSlot) {
		int count = planes.length >> 2;
		int hint = sepHint != null ? (sepHint[hintSlot] & 0xFF) : -1;
		double most = -Double.MAX_VALUE;
		if (hint >= 0 && hint < count) {
			int hi = hint << 2;
			double hout = px * planes[hi] + py * planes[hi + 1] + pz * planes[hi + 2] - planes[hi + 3];
			if (hout >= 0) {
				return -hout;
			}
			planeOut[hint] = hout;
			most = hout;
		}
		for (int p = 0, i = 0; p < count; p++, i += 4) {
			if (p == hint) continue;
			double out = px * planes[i] + py * planes[i + 1] + pz * planes[i + 2] - planes[i + 3];
			if (out >= 0) {
				if (sepHint != null) sepHint[hintSlot] = (byte) p;
				return -out;
			}
			planeOut[p] = out;
			if (out > most) {
				most = out;
			}
		}
		double round = wear.round, invRound = 1.0 / round, cutoff = -FAR * round;
		// count <= MAX_PLANES (16) < exp(2.8), so sum >= exp(-most/round) is only possible when -most < 2.8 * round.
		double limit = -most < round * 2.8 ? Math.exp(-most * invRound) : Double.POSITIVE_INFINITY;
		double sum = 0, wx = 0, wy = 0, wz = 0;
		for (int p = 0, i = 0; p < count; p++, i += 4) {
			double out = planeOut[p] - most;
			if (out > cutoff) {
				double weight = out == 0.0 ? 1.0 : Math.exp(out * invRound);
				sum += weight;
				if (sum >= limit) {
					return -1.0;
				}
				wx += weight * planes[i];
				wy += weight * planes[i + 1];
				wz += weight * planes[i + 2];
			}
		}
		double base = sum == 1.0 ? most : most + round * Math.log(sum);
		if (base >= 0) {
			return -base;
		}
		if (sum == 1.0) {
			way[0] = wx;
			way[1] = wy;
			way[2] = wz;
		} else {
			double invSum = 1.0 / sum;
			way[0] = wx * invSum;
			way[1] = wy * invSum;
			way[2] = wz * invSum;
		}
		double out = base + wear.hollow(px, py, pz, way, slopeBuf);
		if (out >= 0) {
			return -out;
		}
		double size = Math.sqrt(way[0] * way[0] + way[1] * way[1] + way[2] * way[2]);
		way[0] /= size;
		way[1] /= size;
		way[2] /= size;
		return -out / size;
	}

	public int minX() {
		return minX;
	}

	public int minY() {
		return minY;
	}

	public int minZ() {
		return minZ;
	}

	public int maxX() {
		return minX + sizeX - 1;
	}

	public int maxY() {
		return minY + sizeY - 1;
	}

	public int maxZ() {
		return minZ + sizeZ - 1;
	}

	/** Where a block is among those the stone reaches into, or less than nothing if it is not one of them. */
	public int index(int blockX, int blockY, int blockZ) {
		int dx = blockX - minX, dy = blockY - minY, dz = blockZ - minZ;
		return dx < 0 || dy < 0 || dz < 0 || dx >= sizeX || dy >= sizeY || dz >= sizeZ ? -1 : dx + sizeX * (dz + sizeZ * dy);
	}

	/** How many blocks the stone reaches into, counting all of the box around it. */
	public int blocks() {
		return sizeX * sizeY * sizeZ;
	}

	/** The quarter cells of a block that are wholly inside the stone, by {@link #INSET}, which are the ones that are of it in the world. */
	public long cells(int blockX, int blockY, int blockZ) {
		int index = index(blockX, blockY, blockZ);
		if (index < 0) {
			return 0;
		}
		long[] all = cells;
		if (all == null) {
			cells = all = solid();
		}
		return all[index];
	}

	private long[] solid() {
		long[] all = new long[blocks()];
		int count = planes.length / 4;
		double[] base = new double[count];
		// Whether each corner of the cells of a block is inside, and how far inside the planes a corner surely is.
		boolean[] in = new boolean[125];
		double sure = wear.round * Math.log(count) + wear.deep + INSET;
		for (int dy = 0; dy < sizeY; dy++) {
			for (int dz = 0; dz < sizeZ; dz++) {
				block: for (int dx = 0; dx < sizeX; dx++) {
					// The middle of the block's first cell, from the middle of the stone.
					double cx = minX + dx + 0.125 - x, cy = minY + dy + 0.125 - y, cz = minZ + dz + 0.125 - z;
					for (int i = 0; i < count; i++) {
						float nx = planes[i * 4], ny = planes[i * 4 + 1], nz = planes[i * 4 + 2];
						// A cell is inside a plane if the corner of it that is furthest out is.
						base[i] = cx * nx + cy * ny + cz * nz + 0.125 * (Math.abs(nx) + Math.abs(ny) + Math.abs(nz)) - planes[i * 4 + 3] + INSET;
						if (base[i] + 0.75 * (Math.min(nx, 0) + Math.min(ny, 0) + Math.min(nz, 0)) > EPSILON) {
							continue block;
						}
					}
					// The worn stone is as good as convex over a cell, so a cell is in it if all of its corners are.
					double ox = minX + dx - x, oy = minY + dy - y, oz = minZ + dz - z;
					double round = wear.round, invRound = 1.0 / round, cutoff = -FAR * round, deep = wear.deep;
					for (int corner = 0; corner < 125; corner++) {
						double px = ox + corner % 5 * 0.25, pz = oz + corner / 5 % 5 * 0.25, py = oy + corner / 25 * 0.25;
						double flat = -Double.MAX_VALUE;
						for (int i = 0; i < planes.length; i += 4) {
							double out = px * planes[i] + py * planes[i + 1] + pz * planes[i + 2] - planes[i + 3];
							base[i >> 2] = out;
							if (out > flat) flat = out;
						}
						if (flat + INSET > EPSILON) {
							in[corner] = false;
						} else if (flat + sure <= 0) {
							in[corner] = true;
						} else {
							double sum = 0;
							for (int p = 0; p < count; p++) {
								double out = base[p] - flat;
								if (out > cutoff) {
									sum += out == 0.0 ? 1.0 : Math.exp(out * invRound);
								}
							}
							double smooth = sum == 1.0 ? flat : flat + round * Math.log(sum);
							if (smooth + INSET > EPSILON) {
								in[corner] = false;
							} else if (smooth + deep + INSET <= EPSILON) {
								in[corner] = true;
							} else {
								in[corner] = smooth + wear.hollow(px, py, pz, null, null) + INSET <= EPSILON;
							}
						}
					}
					long mask = 0;
					for (int cell = 0; cell < 64; cell++) {
						int at = (cell & 3) + 5 * (cell >> 2 & 3) + 25 * (cell >> 4);
						if (in[at] && in[at + 1] && in[at + 5] && in[at + 6] && in[at + 25] && in[at + 26] && in[at + 30] && in[at + 31]) {
							mask |= 1L << cell;
						}
					}
					all[dx + sizeX * (dz + sizeZ * dy)] = mask;
				}
			}
		}
		return all;
	}

	/**
	 * How the stone is drawn.
	 *
	 * @param cubes whether as small cubes that are turned as it is, rather than smooth
	 */
	public RockSkin skin(boolean cubes) {
		SoftReference<RockSkin> kept = skin;
		RockSkin made = kept == null ? null : kept.get();
		if (made == null || made.cubes() != cubes) {
			made = new RockSkin(this, cubes);
			skin = new SoftReference<>(made);
		}
		return made;
	}

	@Override
	public boolean equals(Object other) {
		return other == this || other instanceof RockBody body && body.hash == hash && body.x == x && body.y == y && body.z == z
				&& body.material == material && Arrays.equals(body.planes, planes);
	}

	@Override
	public int hashCode() {
		return hash;
	}

	@Override
	public String toString() {
		return "RockBody[" + x + ", " + y + ", " + z + ", " + planes.length / 4 + " planes]";
	}
}
