package dev.microvoxel.terrain.rock;

import java.util.ArrayList;
import java.util.List;

/**
 * A tilted stone drawn smooth: its worn surface, see {@link RockBody}, laid over with a grid of pieces.
 *
 * <p>The grid is that of a box about the stone, along the ways it is longest, broadest and thinnest, put out
 * from the middle onto the surface, so that the pieces are about as wide everywhere and none of them is long and
 * thin. Each corner of a piece has the way out of the surface where it is, so that the stone is shaded as round
 * and not piece by piece.
 *
 * <p>A piece is flat between its corners, which are on the surface, so it is a little inside the surface between
 * them where the stone is round: the cells of the stone are inside that by {@link RockBody#INSET}, which is more.
 * Where the stone is rounder than pieces so wide allow, it is laid over with smaller pieces instead.
 *
 * <p>Each side of the box has the texture laid over it as a whole, turned some way of its own, so that it goes
 * on from one piece to the next of it; the texture is to be busy enough that where two sides meet is not seen.
 */
final class RockRound {
	/** How wide a piece is, at most and about, in blocks. */
	static final double EDGE = 0.7;
	/** How many pieces wide a block of a texture is. */
	private static final int PARTS = 2;
	/** How far in from the surface the middle of a piece may be, which leaves the cells inside it. */
	private static final double SAG = RockBody.INSET * 0.9;

	private RockRound() {
	}

	static List<RockSkin.Piece> pieces(RockBody body) {
		double[] axes = axes(body), half = new double[3];
		double[] corners = body.corners();
		for (int axis = 0; axis < 3; axis++) {
			for (int i = 0; i < corners.length; i += 3) {
				double at = (corners[i] - body.x()) * axes[axis * 3] + (corners[i + 1] - body.y()) * axes[axis * 3 + 1] + (corners[i + 2] - body.z()) * axes[axis * 3 + 2];
				half[axis] = Math.max(half[axis], Math.abs(at));
			}
		}
		int[] parts = new int[3];
		for (int axis = 0; axis < 3; axis++) {
			parts[axis] = Math.max(2, (int) Math.ceil(2 * half[axis] / EDGE));
		}
		for (int tries = 0;; tries++) {
			List<RockSkin.Piece> pieces = pieces(body, axes, half, parts);
			double most = 0;
			for (RockSkin.Piece piece : pieces) {
				double[] at = piece.positions();
				most = Math.max(most, body.depth((at[0] + at[3] + at[6] + at[9]) / 4, (at[1] + at[4] + at[7] + at[10]) / 4, (at[2] + at[5] + at[8] + at[11]) / 4));
			}
			if (most <= SAG || tries == 3) {
				return pieces;
			}
			// How far in a piece is grows as the square of how wide it is.
			double finer = Math.min(2, Math.sqrt(most / SAG) * 1.05);
			for (int axis = 0; axis < 3; axis++) {
				parts[axis] = (int) Math.ceil(parts[axis] * finer);
			}
		}
	}

	private static List<RockSkin.Piece> pieces(RockBody body, double[] axes, double[] half, int[] parts) {
		float[] planes = body.planes();
		RockWear wear = body.wear();
		double[] way = new double[3], box = new double[3];
		List<RockSkin.Piece> pieces = new ArrayList<>();
		for (int side = 0; side < 6; side++) {
			int out = side / 2, across = (out + 1) % 3, up = (out + 2) % 3, sign = side % 2 == 0 ? 1 : -1;
			int wide = parts[across] + 1, high = parts[up] + 1;
			double[] positions = new double[wide * high * 3];
			float[] normals = new float[wide * high * 3];
			for (int j = 0; j < high; j++) {
				for (int i = 0; i < wide; i++) {
					box[out] = sign;
					box[across] = -1 + 2.0 * i / parts[across];
					box[up] = -1 + 2.0 * j / parts[up];
					// The same for the same place on the box from either side that meets there, so that nothing shows between them.
					double dx = 0, dy = 0, dz = 0;
					for (int axis = 0; axis < 3; axis++) {
						double length = box[axis] * half[axis];
						dx += axes[axis * 3] * length;
						dy += axes[axis * 3 + 1] * length;
						dz += axes[axis * 3 + 2] * length;
					}
					double t = RockBody.along(planes, wear, dx, dy, dz, way);
					int at = (i + wide * j) * 3;
					positions[at] = Math.rint((body.x() + dx * t) * RockSkin.GRID) / RockSkin.GRID;
					positions[at + 1] = Math.rint((body.y() + dy * t) * RockSkin.GRID) / RockSkin.GRID;
					positions[at + 2] = Math.rint((body.z() + dz * t) * RockSkin.GRID) / RockSkin.GRID;
					double size = Math.sqrt(way[0] * way[0] + way[1] * way[1] + way[2] * way[2]);
					normals[at] = (float) (way[0] / size);
					normals[at + 1] = (float) (way[1] / size);
					normals[at + 2] = (float) (way[2] / size);
				}
			}
			long mixed = (Double.doubleToLongBits(body.x()) * 0x9E3779B97F4A7C15L ^ Double.doubleToLongBits(body.z()) * 0xC2B2AE3D27D4EB4FL ^ (side + 1) * 0x165667B19E3779F9L)
					* 0xff51afd7ed558ccdL;
			mixed ^= mixed >>> 29;
			int turn = (int) (mixed >>> 61), squares = RockSkin.SPAN * PARTS, offsetS = (int) (mixed >>> 32 & 63), offsetT = (int) (mixed >>> 40 & 63);
			// Anticlockwise as seen from outside: across and then up is the way out on the sides that look along the axes.
			int[] order = sign > 0 ? new int[] { 0, 1, 3, 2 } : new int[] { 0, 2, 3, 1 };
			for (int j = 0; j + 1 < high; j++) {
				for (int i = 0; i + 1 < wide; i++) {
					double[] corner = new double[12];
					float[] texture = new float[8], normal = new float[12];
					for (int k = 0; k < 4; k++) {
						int di = order[k] & 1, dj = order[k] >> 1, at = (i + di + wide * (j + dj)) * 3;
						System.arraycopy(positions, at, corner, k * 3, 3);
						System.arraycopy(normals, at, normal, k * 3, 3);
						texture[k * 2] = di;
						texture[k * 2 + 1] = 1 - dj;
						RockSkin.place(texture, k * 2, i + offsetS, offsetT - j - 1, turn, squares);
					}
					pieces.add(new RockSkin.Piece(corner, texture, normal));
				}
			}
		}
		return pieces;
	}

	/** The ways the stone is longest, broadest and thinnest in, about, three numbers each, and each square to the others. */
	static double[] axes(RockBody body) {
		double[] spread = new double[9], ways = { 1, 0, 0, 0, 1, 0, 0, 0, 1 };
		double[] corners = body.corners();
		for (int i = 0; i < corners.length; i += 3) {
			double[] at = { corners[i] - body.x(), corners[i + 1] - body.y(), corners[i + 2] - body.z() };
			for (int a = 0; a < 3; a++) {
				for (int b = 0; b < 3; b++) {
					spread[a * 3 + b] += at[a] * at[b];
				}
			}
		}
		// Turned about one pair of ways after another until the spread is along the ways alone.
		for (int sweep = 0; sweep < 12; sweep++) {
			for (int p = 0; p < 2; p++) {
				for (int q = p + 1; q < 3; q++) {
					double both = spread[p * 3 + q];
					if (Math.abs(both) < 1.0E-12) {
						continue;
					}
					double theta = (spread[q * 3 + q] - spread[p * 3 + p]) / (2 * both);
					double t = (theta >= 0 ? 1 : -1) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
					double c = 1 / Math.sqrt(t * t + 1), s = t * c;
					for (int k = 0; k < 3; k++) {
						double kp = spread[k * 3 + p], kq = spread[k * 3 + q];
						spread[k * 3 + p] = c * kp - s * kq;
						spread[k * 3 + q] = s * kp + c * kq;
					}
					for (int k = 0; k < 3; k++) {
						double pk = spread[p * 3 + k], qk = spread[q * 3 + k];
						spread[p * 3 + k] = c * pk - s * qk;
						spread[q * 3 + k] = s * pk + c * qk;
					}
					for (int k = 0; k < 3; k++) {
						double kp = ways[k * 3 + p], kq = ways[k * 3 + q];
						ways[k * 3 + p] = c * kp - s * kq;
						ways[k * 3 + q] = s * kp + c * kq;
					}
				}
			}
		}
		// The ways are the columns; the third is had from the first two, so that they turn as a screw does.
		double[] axes = { ways[0], ways[3], ways[6], ways[1], ways[4], ways[7], 0, 0, 0 };
		axes[6] = axes[1] * axes[5] - axes[2] * axes[4];
		axes[7] = axes[2] * axes[3] - axes[0] * axes[5];
		axes[8] = axes[0] * axes[4] - axes[1] * axes[3];
		return axes;
	}
}
