package dev.microvoxel.terrain.rock;

import java.util.ArrayList;
import java.util.List;

/**
 * Stones let down one after another, each coming to lie on the ground and on those that lie already.
 *
 * <p>That is what makes a heap of them look like one: every stone rests on what is under it at three places or
 * more, leaning as those make it lean, and none hangs in the air or stands in another. Each is let go a little
 * over where it first touches something and then goes as a stone does, falling, turning about what it has struck
 * and slipping where it lies too steeply, until it is still. Those that lie are not moved by the ones that come
 * after: a stone of some tons is not, much, by another that is let down on it gently.
 *
 * <p>What a stone touches is found at its corners and at places along its edges and on its faces, and at the
 * corners of the others that are in it, all of them where wearing has left them. So two edges that cross can be
 * in each other by a little, which is not seen in stones.
 */
public final class StonePile {
	/** How far into the ground a stone sinks, in blocks: it is earth and rubble, not a floor. */
	public static final double SINK = 0.3;
	/** How long each of the steps is that a stone is moved by, in seconds, and how many of them it is given to lie still in. */
	private static final double STEP = 1.0 / 60;
	private static final int STEPS = 320, ROUNDS = 4, MOST = 192;
	/** How fast a stone falls faster, in blocks a second each second, and how much of its weight on a place holds it there. */
	private static final double GRAVITY = 9.81, FRICTION = 0.8;
	/** How slow a stone has to be to be still, in blocks a second, and for how many steps on end. */
	private static final double STILL = 0.03, SLOW = 0.4;
	private static final int RESTED = 18;

	private final StoneGround ground;
	private final List<RockBody> lying = new ArrayList<>();

	// The stone that is being let down: where its middle is, how it is turned, and the same a step ago.
	private double px, py, pz, qw, qx, qy, qz;
	private double ox, oy, oz, ow, oi, oj, ok;
	private final double[] turn = new double[9], before = new double[9], slope = new double[2];
	private double inverseX, inverseY, inverseZ;
	private StoneShape shape;
	// What it touches. Either a place of its own against a plane that stays, or a place that stays against a face of its own.
	private final boolean[] own = new boolean[MOST];
	private final double[] ax = new double[MOST], ay = new double[MOST], az = new double[MOST];
	private final double[] nx = new double[MOST], ny = new double[MOST], nz = new double[MOST], offset = new double[MOST];
	private final double[] pressed = new double[MOST], held = new double[MOST];
	private int touching;
	// Those that lie near enough to be touched as it comes down, and of them those that are as it is now.
	private final List<RockBody> about = new ArrayList<>(), near = new ArrayList<>();
	private final int[] nearAboutIdx = new int[64];
	private final double[] way = new double[3];
	private final double[] planeOut = new double[RockBody.MAX_PLANES];
	private final double[] wearSlope = new double[3];
	/** Temporal separating-plane hint per (sampleIndex, aboutIndex) — rejects 95%+ of non-penetrating points in 1 dot product. */
	private byte[] sepHint = new byte[0];
	private int sepStride;

	public StonePile(StoneGround ground) {
		this.ground = ground;
	}

	/** Has a stone that lies already be one that others come to lie on. */
	public void add(RockBody body) {
		lying.add(body);
	}

	/** Has a stone that was let down here lie no longer, as one that there turned out to be no place for. */
	public void remove(RockBody body) {
		int at = lying.lastIndexOf(body);
		if (at >= 0) {
			lying.remove(at);
		}
	}

	/** The stones that lie, those that were let down here after those that lay before. Not to be changed. */
	public List<RockBody> lying() {
		return lying;
	}

	/**
	 * Lets a stone down, and has it lie with the others if it comes to.
	 *
	 * @param x     where it is let go, and {@code z}
	 * @param turn  how it is turned as it is: a quaternion, the real part first
	 * @param drift how far from there it may come to lie, level, in blocks
	 * @return the stone where it lies, or null if it would not lie still within that
	 */
	public RockBody drop(StoneShape shape, double x, double z, double[] turn, int material, double drift) {
		this.shape = shape;
		double size = Math.sqrt(turn[0] * turn[0] + turn[1] * turn[1] + turn[2] * turn[2] + turn[3] * turn[3]);
		qw = turn[0] / size;
		qx = turn[1] / size;
		qy = turn[2] / size;
		qz = turn[3] / size;
		px = x;
		pz = z;
		turned();
		// As a block of its size, which is near enough for how readily it turns about each of its axes.
		double a = shape.half(0), b = shape.half(1), c = shape.half(2);
		inverseX = 3 / (b * b + c * c);
		inverseY = 3 / (a * a + c * c);
		inverseZ = 3 / (a * a + b * b);
		about.clear();
		double far = shape.reach() + drift + 1, top = Double.NEGATIVE_INFINITY;
		for (RockBody other : lying) {
			double dx = other.x() - x, dz = other.z() - z, both = far + other.reach();
			if (dx * dx + dz * dz < both * both) {
				about.add(other);
				top = Math.max(top, other.y() + other.reach());
			}
		}
		// As low as the ground lets it be, or as low as it can be let straight down on the others.
		double[] samples = shape.samples();
		double floor = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < samples.length; i += 3) {
			double sx = this.turn[0] * samples[i] + this.turn[1] * samples[i + 1] + this.turn[2] * samples[i + 2];
			double sy = this.turn[3] * samples[i] + this.turn[4] * samples[i + 1] + this.turn[5] * samples[i + 2];
			double sz = this.turn[6] * samples[i] + this.turn[7] * samples[i + 1] + this.turn[8] * samples[i + 2];
			floor = Math.max(floor, ground.height(x + sx, z + sz) - SINK - sy);
		}
		py = floor;
		if (!about.isEmpty()) {
			int numSamples = samples.length / 3;
			sepStride = about.size();
			int need = numSamples * sepStride;
			if (sepHint.length < need) {
				sepHint = new byte[need];
			} else {
				java.util.Arrays.fill(sepHint, 0, need, (byte) 0);
			}
			py = Math.max(floor, top + shape.reach());
			while (py > floor) {
				py = Math.max(floor, py - 0.25);
				if (touch(false)) {
					py += 0.25;
					break;
				}
			}
		}
		double vx = 0, vy = 0, vz = 0, wx = 0, wy = 0, wz = 0, low = py - shape.reach() * 2 - 16;
		int rested = 0;
		boolean still = false;
		for (int step = 0; step < STEPS; step++) {
			ox = px;
			oy = py;
			oz = pz;
			ow = qw;
			oi = qx;
			oj = qy;
			ok = qz;
			System.arraycopy(this.turn, 0, before, 0, 9);
			vy -= GRAVITY * STEP;
			px += vx * STEP;
			py += vy * STEP;
			pz += vz * STEP;
			spin(wx * STEP, wy * STEP, wz * STEP);
			touch(true);
			for (int round = 0; round < ROUNDS; round++) {
				for (int at = 0; at < touching; at++) {
					part(at);
				}
			}
			vx = (px - ox) / STEP;
			vy = (py - oy) / STEP;
			vz = (pz - oz) / STEP;
			// What it has been turned by since the step began, which is small.
			double dw = qw * ow + qx * oi + qy * oj + qz * ok, sign = dw < 0 ? -2 / STEP : 2 / STEP;
			wx = (qx * ow - qw * oi - qy * ok + qz * oj) * sign;
			wy = (qy * ow - qw * oj - qz * oi + qx * ok) * sign;
			wz = (qz * ow - qw * ok - qx * oj + qy * oi) * sign;
			// The air and the grit under it take a little of its going, and more of its rolling where it lies.
			double keep = touching == 0 ? 0.999 : 0.994, roll = touching == 0 ? 0.998 : 0.9801;
			vx *= keep;
			vy *= keep;
			vz *= keep;
			wx *= roll;
			wy *= roll;
			wz *= roll;
			double speed = Math.sqrt(vx * vx + vy * vy + vz * vz) + Math.sqrt(wx * wx + wy * wy + wz * wz) * shape.reach() * 0.5;
			rested = touching != 0 && speed < STILL ? rested + 1 : 0;
			if (rested >= RESTED) {
				still = true;
				break;
			}
			if ((px - x) * (px - x) + (pz - z) * (pz - z) > drift * drift || py < low || !(speed < 60)) {
				return null;
			}
			if (step == STEPS - 1) {
				still = touching != 0 && speed < SLOW;
			}
		}
		if (!still) {
			return null;
		}
		RockBody body;
		try {
			body = shape.at(px, py, pz, this.turn, material);
		} catch (IllegalArgumentException odd) {
			return null;
		}
		lying.add(body);
		return body;
	}

	/** Has the nine numbers be those of how the stone is turned. */
	private void turned() {
		double size = Math.sqrt(qw * qw + qx * qx + qy * qy + qz * qz);
		qw /= size;
		qx /= size;
		qy /= size;
		qz /= size;
		turn[0] = 1 - 2 * (qy * qy + qz * qz);
		turn[1] = 2 * (qx * qy - qw * qz);
		turn[2] = 2 * (qx * qz + qw * qy);
		turn[3] = 2 * (qx * qy + qw * qz);
		turn[4] = 1 - 2 * (qx * qx + qz * qz);
		turn[5] = 2 * (qy * qz - qw * qx);
		turn[6] = 2 * (qx * qz - qw * qy);
		turn[7] = 2 * (qy * qz + qw * qx);
		turn[8] = 1 - 2 * (qx * qx + qy * qy);
	}

	/** Turns the stone about an axis by as much as the axis is long, which is to be little. */
	private void spin(double x, double y, double z) {
		double w = qw, i = qx, j = qy, k = qz;
		qw = w - 0.5 * (x * i + y * j + z * k);
		qx = i + 0.5 * (x * w + y * k - z * j);
		qy = j + 0.5 * (y * w + z * i - x * k);
		qz = k + 0.5 * (z * w + x * j - y * i);
		turned();
	}

	/**
	 * Finds what the stone is in, where it is.
	 *
	 * @param all whether all of it is to be kept, with the ground; otherwise only whether it is in another stone
	 * @return whether it is in anything
	 */
	private boolean touch(boolean all) {
		touching = 0;
		double[] samples = shape.samples();
		double reach = shape.reach();
		double reachSq = reach * reach;
		double px = this.px, py = this.py, pz = this.pz;
		double t0 = turn[0], t1 = turn[1], t2 = turn[2];
		double t3 = turn[3], t4 = turn[4], t5 = turn[5];
		double t6 = turn[6], t7 = turn[7], t8 = turn[8];
		near.clear();
		for (int at = 0, aboutSize = about.size(); at < aboutSize; at++) {
			RockBody other = about.get(at);
			double dx = other.x() - px, dy = other.y() - py, dz = other.z() - pz, both = reach + other.reach();
			if (dx * dx + dy * dy + dz * dz < both * both) {
				int idx = near.size();
				if (idx < nearAboutIdx.length) {
					nearAboutIdx[idx] = at;
				}
				near.add(other);
			}
		}
		int nearSize = near.size();
		int stride = sepStride;
		byte[] hints = sepHint;
		for (int i = 0, sIdx = 0; i < samples.length && touching < MOST; i += 3, sIdx++) {
			double lx = samples[i], ly = samples[i + 1], lz = samples[i + 2];
			double x = px + t0 * lx + t1 * ly + t2 * lz, y = py + t3 * lx + t4 * ly + t5 * lz,
					z = pz + t6 * lx + t7 * ly + t8 * lz;
			if (all) {
				double height = ground.slopeIfBelow(x, y, z, SINK, slope);
				if (y < height) {
					double sx = slope[0], sz = slope[1];
					double invSize = 1.0 / Math.sqrt(sx * sx + 1 + sz * sz);
					double ux = -sx * invSize, uy = invSize, uz = -sz * invSize;
					keep(true, lx, ly, lz, ux, uy, uz, ux * x + uy * y + uz * z + (height - y) * uy);
				}
			}
			int hintBase = sIdx * stride;
			for (int at = 0; at < nearSize && touching < MOST; at++) {
				RockBody other = near.get(at);
				if (!other.withinBounds(x, y, z)) {
					continue;
				}
				double dx = x - other.x(), dy = y - other.y(), dz = z - other.z();
				if (dx * dx + dy * dy + dz * dz >= other.reachSq()) {
					continue;
				}
				double depth = at < nearAboutIdx.length
						? other.positiveDepth(x, y, z, way, planeOut, wearSlope, hints, hintBase + nearAboutIdx[at])
						: other.positiveDepth(x, y, z, way, planeOut, wearSlope);
				if (depth > 0) {
					if (!all) {
						return true;
					}
					keep(true, lx, ly, lz, way[0], way[1], way[2], way[0] * x + way[1] * y + way[2] * z + depth);
				}
			}
		}
		for (int at = 0; at < nearSize && touching < MOST; at++) {
			RockBody other = near.get(at);
			double[] corners = other.worn();
			for (int i = 0; i < corners.length && touching < MOST; i += 3) {
				double cx = corners[i], cy = corners[i + 1], cz = corners[i + 2];
				double x = cx - px, y = cy - py, z = cz - pz;
				if (x * x + y * y + z * z >= reachSq) {
					continue;
				}
				double lx = t0 * x + t3 * y + t6 * z, ly = t1 * x + t4 * y + t7 * z, lz = t2 * x + t5 * y + t8 * z;
				double depth = shape.positiveDepth(lx, ly, lz, way, planeOut, wearSlope);
				if (depth > 0) {
					if (!all) {
						return true;
					}
					keep(false, cx, cy, cz, way[0], way[1], way[2], way[0] * lx + way[1] * ly + way[2] * lz + depth);
				}
			}
		}
		return touching != 0;
	}

	private void keep(boolean mine, double x, double y, double z, double ux, double uy, double uz, double plane) {
		int at = touching++;
		own[at] = mine;
		ax[at] = x;
		ay[at] = y;
		az[at] = z;
		nx[at] = ux;
		ny[at] = uy;
		nz[at] = uz;
		offset[at] = plane;
		pressed[at] = 0;
		held[at] = 0;
	}

	/** Has the stone out of one of the things it is in, if it still is, and not slip along it more than that holds it. */
	private void part(int at) {
		// Where on the stone it is, from its middle as the stone is turned and as it was cut, and which way it is pushed.
		double rx, ry, rz, lx, ly, lz, ux, uy, uz, depth;
		if (own[at]) {
			lx = ax[at];
			ly = ay[at];
			lz = az[at];
			rx = turn[0] * lx + turn[1] * ly + turn[2] * lz;
			ry = turn[3] * lx + turn[4] * ly + turn[5] * lz;
			rz = turn[6] * lx + turn[7] * ly + turn[8] * lz;
			ux = nx[at];
			uy = ny[at];
			uz = nz[at];
			depth = offset[at] - ux * (px + rx) - uy * (py + ry) - uz * (pz + rz);
		} else {
			rx = ax[at] - px;
			ry = ay[at] - py;
			rz = az[at] - pz;
			lx = turn[0] * rx + turn[3] * ry + turn[6] * rz;
			ly = turn[1] * rx + turn[4] * ry + turn[7] * rz;
			lz = turn[2] * rx + turn[5] * ry + turn[8] * rz;
			depth = offset[at] - nx[at] * lx - ny[at] * ly - nz[at] * lz;
			ux = -(turn[0] * nx[at] + turn[1] * ny[at] + turn[2] * nz[at]);
			uy = -(turn[3] * nx[at] + turn[4] * ny[at] + turn[5] * nz[at]);
			uz = -(turn[6] * nx[at] + turn[7] * ny[at] + turn[8] * nz[at]);
		}
		if (depth > 0) {
			pressed[at] += push(rx, ry, rz, ux, uy, uz, depth, Double.MAX_VALUE);
			if (!own[at]) {
				lx = turn[0] * (ax[at] - px) + turn[3] * (ay[at] - py) + turn[6] * (az[at] - pz);
				ly = turn[1] * (ax[at] - px) + turn[4] * (ay[at] - py) + turn[7] * (az[at] - pz);
				lz = turn[2] * (ax[at] - px) + turn[5] * (ay[at] - py) + turn[8] * (az[at] - pz);
			}
		}
		double left = FRICTION * pressed[at] - held[at];
		if (left <= 0) {
			return;
		}
		// How far that place of the stone has gone along what it lies on since the step began.
		rx = turn[0] * lx + turn[1] * ly + turn[2] * lz;
		ry = turn[3] * lx + turn[4] * ly + turn[5] * lz;
		rz = turn[6] * lx + turn[7] * ly + turn[8] * lz;
		double sx = px + rx - ox - before[0] * lx - before[1] * ly - before[2] * lz, sy = py + ry - oy - before[3] * lx - before[4] * ly - before[5] * lz,
				sz = pz + rz - oz - before[6] * lx - before[7] * ly - before[8] * lz;
		double along = sx * ux + sy * uy + sz * uz;
		sx -= along * ux;
		sy -= along * uy;
		sz -= along * uz;
		double slip = Math.sqrt(sx * sx + sy * sy + sz * sz);
		if (slip > 1.0E-9) {
			held[at] += push(rx, ry, rz, -sx / slip, -sy / slip, -sz / slip, slip, left);
		}
	}

	/**
	 * Moves and turns the stone so that a place of it goes some way.
	 *
	 * @param rx where the place is from the middle, as the stone is turned
	 * @param ux which way it is to go
	 * @param most no harder than this
	 * @return how hard that was
	 */
	private double push(double rx, double ry, double rz, double ux, double uy, double uz, double way, double most) {
		double cx = ry * uz - rz * uy, cy = rz * ux - rx * uz, cz = rx * uy - ry * ux;
		double lx = turn[0] * cx + turn[3] * cy + turn[6] * cz, ly = turn[1] * cx + turn[4] * cy + turn[7] * cz, lz = turn[2] * cx + turn[5] * cy + turn[8] * cz;
		double hard = Math.min(most, way / (1 + lx * lx * inverseX + ly * ly * inverseY + lz * lz * inverseZ));
		px += ux * hard;
		py += uy * hard;
		pz += uz * hard;
		lx *= inverseX * hard;
		ly *= inverseY * hard;
		lz *= inverseZ * hard;
		spin(turn[0] * lx + turn[1] * ly + turn[2] * lz, turn[3] * lx + turn[4] * ly + turn[5] * lz, turn[6] * lx + turn[7] * ly + turn[8] * lz);
		return hard;
	}
}
