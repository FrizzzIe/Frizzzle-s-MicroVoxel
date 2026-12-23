package dev.microvoxel.terrain.rock;

import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * A stone as it is broken from the rock, before it lies anywhere: its faces about the middle of its weight.
 *
 * <p>The stones of a stone sea were split off along the joints of the rock long ago, and have lain out in the
 * weather since, under lichen: blocks that are worn round, see {@link RockBody}. They are cut here as that: a
 * block somewhat out of square, with a few of its corners broken off, which wearing has made lumps of.
 */
public final class StoneShape {
	/** How far apart, at the most, the places along an edge are that are tried against what a stone lies on. */
	private static final double APART = 0.6;
	private final float[] planes;
	private final double[] corners, samples;
	private final double halfX, halfY, halfZ, reach, length;
	private final RockWear wear;

	private StoneShape(float[] planes, RockBody body) {
		this.planes = planes;
		this.corners = body.corners();
		this.reach = body.reach();
		this.wear = body.wear();
		double x = 0, y = 0, z = 0, least = 0, most = 0;
		for (int i = 0; i < corners.length; i += 3) {
			least = Math.min(least, corners[i]);
			most = Math.max(most, corners[i]);
			x = Math.max(x, Math.abs(corners[i]));
			y = Math.max(y, Math.abs(corners[i + 1]));
			z = Math.max(z, Math.abs(corners[i + 2]));
		}
		halfX = x;
		halfY = y;
		halfZ = z;
		length = most - least;
		double[] points = new double[1024];
		int size = corners.length;
		System.arraycopy(corners, 0, points, 0, size);
		for (RockBody.Face face : body.faces()) {
			double[] ring = face.ring();
			double cx = 0, cy = 0, cz = 0;
			for (int i = 0; i < ring.length; i += 3) {
				cx += ring[i] * 3 / ring.length;
				cy += ring[i + 1] * 3 / ring.length;
				cz += ring[i + 2] * 3 / ring.length;
			}
			points = room(points, size + ring.length * 4);
			points[size++] = cx;
			points[size++] = cy;
			points[size++] = cz;
			for (int i = 0; i < ring.length; i += 3) {
				int next = (i + 3) % ring.length;
				double ax = ring[i], ay = ring[i + 1], az = ring[i + 2], bx = ring[next], by = ring[next + 1], bz = ring[next + 2];
				if (Math.sqrt((ax - cx) * (ax - cx) + (ay - cy) * (ay - cy) + (az - cz) * (az - cz)) > APART * 1.5) {
					points[size++] = (ax + cx) / 2;
					points[size++] = (ay + cy) / 2;
					points[size++] = (az + cz) / 2;
				}
				// Each edge is of two faces, and goes the other way round the other.
				if (ax < bx || ax == bx && (ay < by || ay == by && az < bz)) {
					int parts = (int) Math.ceil(Math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by) + (az - bz) * (az - bz)) / APART);
					points = room(points, size + parts * 3 + ring.length * 4);
					for (int part = 1; part < parts; part++) {
						double along = part / (double) parts;
						points[size++] = ax + (bx - ax) * along;
						points[size++] = ay + (by - ay) * along;
						points[size++] = az + (bz - az) * along;
					}
				}
			}
		}
		// Worn in to the surface, along the way from the middle.
		double[] way = new double[3];
		for (int i = 0; i < size; i += 3) {
			double t = RockBody.along(planes, wear, points[i], points[i + 1], points[i + 2], way);
			points[i] *= t;
			points[i + 1] *= t;
			points[i + 2] *= t;
		}
		samples = Arrays.copyOf(points, size);
	}

	private static double[] room(double[] points, int size) {
		return points.length >= size ? points : Arrays.copyOf(points, Math.max(size, points.length * 2));
	}

	/**
	 * A stone of some length. It is the longest along x and the thinnest along y.
	 *
	 * @param seed   what it is cut by: the same stone for the same
	 * @param length how long it is from end to end, in blocks
	 */
	public static StoneShape cut(long seed, double length) {
		SplittableRandom random = new SplittableRandom(seed);
		double[] half = { length / 2, 0, 0 };
		half[2] = half[0] * (0.55 + 0.35 * random.nextDouble());
		half[1] = Math.max(Math.min(0.5, half[2]), half[0] * (0.38 + 0.3 * random.nextDouble()));
		for (int attempt = 0;; attempt++) {
			int breaks = attempt > 8 ? 0 : 4 + random.nextInt(5);
			float[] planes = new float[(6 + breaks) * 4];
			for (int side = 0; side < 6; side++) {
				// Out of square by some twenty degrees at the most.
				double[] normal = new double[3];
				normal[side / 2] = side % 2 == 0 ? 1 : -1;
				normal[(side / 2 + 1) % 3] = attempt > 8 ? 0 : random.nextDouble() * 0.8 - 0.4;
				normal[(side / 2 + 2) % 3] = attempt > 8 ? 0 : random.nextDouble() * 0.8 - 0.4;
				put(planes, side, normal, half[side / 2] * (0.75 + 0.25 * random.nextDouble()));
			}
			for (int at = 0; at < breaks; at++) {
				// A corner or an edge broken off, deeply or only a little, by a face that looks more to the sides than up or down.
				double[] normal = { (random.nextBoolean() ? 1 : -1) * (0.35 + 0.65 * random.nextDouble()),
						(random.nextBoolean() ? 1 : -1) * (0.15 + 0.85 * random.nextDouble()) * 0.8,
						(random.nextBoolean() ? 1 : -1) * (0.35 + 0.65 * random.nextDouble()) };
				double size = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
				double support = (Math.abs(normal[0]) * half[0] + Math.abs(normal[1]) * half[1] + Math.abs(normal[2]) * half[2]) / size;
				put(planes, 6 + at, normal, support * (0.6 + 0.32 * random.nextDouble()));
			}
			try {
				// The breaking has taken some of its length and the leaning of its ends added some.
				StoneShape broken = of(planes);
				if (broken.halfY > broken.halfX && attempt <= 8) {
					// Leant so much that it is taller than long, which it is not to be.
					continue;
				}
				float[] sized = broken.planes.clone();
				for (int plane = 3; plane < sized.length; plane += 4) {
					sized[plane] *= (float) (length / broken.length);
				}
				return new StoneShape(sized, new RockBody(0, 0, 0, sized, 0));
			} catch (IllegalArgumentException odd) {
				// Broken to nothing that is a stone, which a block that is only out of square never is.
				if (attempt > 9) {
					throw odd;
				}
			}
		}
	}

	private static void put(float[] planes, int plane, double[] normal, double distance) {
		double size = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
		planes[plane * 4] = (float) (normal[0] / size);
		planes[plane * 4 + 1] = (float) (normal[1] / size);
		planes[plane * 4 + 2] = (float) (normal[2] / size);
		planes[plane * 4 + 3] = (float) distance;
	}

	/**
	 * The stone that some planes close in, about the middle of its weight and without those that are no face of it.
	 *
	 * @param planes four numbers each, as those of a {@link RockBody}
	 */
	public static StoneShape of(float[] planes) {
		RockBody rough = new RockBody(0, 0, 0, planes, 0);
		double volume = 0, x = 0, y = 0, z = 0;
		for (RockBody.Face face : rough.faces()) {
			double[] ring = face.ring();
			for (int i = 3; i + 3 < ring.length; i += 3) {
				double part = (ring[0] * (ring[i + 1] * ring[i + 5] - ring[i + 2] * ring[i + 4]) + ring[1] * (ring[i + 2] * ring[i + 3] - ring[i] * ring[i + 5])
						+ ring[2] * (ring[i] * ring[i + 4] - ring[i + 1] * ring[i + 3])) / 6;
				volume += part;
				x += part * (ring[0] + ring[i] + ring[i + 3]) / 4;
				y += part * (ring[1] + ring[i + 1] + ring[i + 4]) / 4;
				z += part * (ring[2] + ring[i + 2] + ring[i + 5]) / 4;
			}
		}
		if (!(volume > 1.0E-3)) {
			throw new IllegalArgumentException("A stone of no size");
		}
		x /= volume;
		y /= volume;
		z /= volume;
		float[] kept = new float[planes.length];
		int size = 0;
		for (int plane = 0; plane < planes.length; plane += 4) {
			for (RockBody.Face face : rough.faces()) {
				if (Math.abs(face.nx() - planes[plane]) + Math.abs(face.ny() - planes[plane + 1]) + Math.abs(face.nz() - planes[plane + 2]) < 1.0E-5) {
					kept[size++] = planes[plane];
					kept[size++] = planes[plane + 1];
					kept[size++] = planes[plane + 2];
					kept[size++] = (float) (planes[plane + 3] - planes[plane] * x - planes[plane + 1] * y - planes[plane + 2] * z);
					break;
				}
			}
		}
		kept = Arrays.copyOf(kept, size);
		return new StoneShape(kept, new RockBody(0, 0, 0, kept, 0));
	}

	/**
	 * The stone as it lies somewhere.
	 *
	 * @param turn how it is turned: the nine numbers of a rotation, row after row
	 */
	public RockBody at(double x, double y, double z, double[] turn, int material) {
		float[] turned = new float[planes.length];
		for (int plane = 0; plane < planes.length; plane += 4) {
			double nx = planes[plane], ny = planes[plane + 1], nz = planes[plane + 2];
			double tx = turn[0] * nx + turn[1] * ny + turn[2] * nz, ty = turn[3] * nx + turn[4] * ny + turn[5] * nz, tz = turn[6] * nx + turn[7] * ny + turn[8] * nz;
			double size = Math.sqrt(tx * tx + ty * ty + tz * tz);
			turned[plane] = (float) (tx / size);
			turned[plane + 1] = (float) (ty / size);
			turned[plane + 2] = (float) (tz / size);
			turned[plane + 3] = planes[plane + 3];
		}
		return new RockBody(x, y, z, turned, material);
	}

	public int planeCount() {
		return planes.length / 4;
	}

	/** One of the four numbers of a face: its normal, and how far it is from the middle. */
	public float plane(int plane, int part) {
		return planes[plane * 4 + part];
	}

	/**
	 * How far inside the worn stone a place is from its middle, as {@link RockBody#depth(double, double, double, double[])}.
	 *
	 * @param way has the way out of it, of length one, where the place is inside the planes the stone is cut with
	 */
	public double depth(double x, double y, double z, double[] way) {
		return RockBody.depth(planes, wear, x, y, z, way);
	}

	double positiveDepth(double x, double y, double z, double[] way, double[] planeOut, double[] slopeBuf) {
		return RockBody.positiveDepth(planes, wear, x, y, z, way, planeOut, slopeBuf);
	}

	/** The corners, three numbers each, from the middle of the stone's weight, before it is worn. Not to be changed. */
	public double[] corners() {
		return corners;
	}

	/** The corners and places along the edges and on the faces, close enough to find what the stone touches, worn in to its surface. */
	public double[] samples() {
		return samples;
	}

	/** Half of the box about the stone, along one of its own axes. */
	public double half(int axis) {
		return axis == 0 ? halfX : axis == 1 ? halfY : halfZ;
	}

	/** How long the stone is along its own first axis, from end to end. */
	public double length() {
		return length;
	}

	/** How far the furthest corner is from the middle. */
	public double reach() {
		return reach;
	}
}
