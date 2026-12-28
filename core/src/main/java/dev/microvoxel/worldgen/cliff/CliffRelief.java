package dev.microvoxel.worldgen.cliff;

import java.util.Arrays;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.NativeWorldgen;

/**
 * Rasterizes the facets of {@link CliffPanels}, macro beds of {@link CliffStructure}, and restrained
 * fine relief of {@link CliffGeology} into quarter cells on steep terrain.
 * Large continuous forms determine the silhouette; small cracks are confined to structural boundaries.
 *
 * <p>The face is only ever moved level, towards the open or into the rock, and by how much is decided where a
 * place meets the face going level, not at the place itself. So whatever stands out does so all the way from
 * the rock behind it, and nothing is left in the air: a quarter cell is only kept if those between it and the
 * rock are, see {@link #kept}.
 *
 * <p>All of it goes by where in the world a place is and by the density there, so the blocks of a cliff agree
 * with one another without knowing of each other. Ground that is not steep is left as the density has it.
 *
 * <p>A block only has the density at eight places in it to go by, and what it makes of the density elsewhere
 * holds as far as the density is spanned between the same values, which is to the sides of the cell of the
 * noise that the block is in. Beyond those the rock may well end where a block would have it go on, so nothing
 * is brought out of the face on the strength of rock that is not known to be there.
 */
public final class CliffRelief {
	/** Bounds for fine relief; macro beds have the separate inward bound {@link CliffStructure#CUT}. */
	public static final double CARVE = 3, REACH = 0.5;
	/** How many blocks a face rises to the block across where the relief sets in, and where it is all there. */
	private static final double GENTLE = 2.5, SHEER = 3.5;
	/** How little of the way into the rock a step along x or z may be for what stands out to hold on by it. */
	private static final double HOLD = 0.38;
	/** How many quarter cells beyond the block the way into the rock is followed. */
	private static final int MARGIN = 24, SPAN = 4 + 2 * MARGIN;
	private static final int KEPT = 1, GONE = 2;

	private final int[] known = new int[SPAN * SPAN * 4];
	private int stamp = 1;
	private final CliffGeology geology;
	private final CliffEnvelope envelope;
	private final CliffEnvelope wallEnvelope;
	private final CliffStructure structure;
	private final int[] nativeMissCoords = new int[24];
	private final double[] nativeMissValues = new double[8];
	private double[] samples;
	private int offset, blockX, blockY, blockZ;
	/** Between which quarter cells, counted from the block's own, the density is known. */
	private int fromX, toX, fromZ, toZ;

	public CliffRelief() { this(0, CliffGeology.Kind.SANDSTONE); }
	public CliffRelief(long seed) { this(seed, null); }
	public CliffRelief(long seed, CliffGeology.Kind kind) { this(seed, kind, null); }
	public CliffRelief(long seed, CliffGeology.Kind kind, CliffEnvelope envelope) {
		this(seed,kind,envelope,envelope);
	}
	public CliffRelief(long seed, CliffGeology.Kind kind, CliffEnvelope envelope, CliffEnvelope wallEnvelope) {
		geology = new CliffGeology(seed, kind);
		this.envelope = envelope;
		this.wallEnvelope = wallEnvelope;
		this.structure = envelope == null ? null : new CliffStructure(seed, envelope, geology, wallEnvelope);
	}

	/** Invoked by native {@code cliffMask} only when C++ node caches miss a coarse/wall envelope cell corner. */
	public static void fillEnvelopeNodes(CliffEnvelope env, int count, int[] coords, double[] out) {
		for (int i = 0, p = 0; i < count; i++, p += 3) {
			out[i] = env.evalNode(coords[p], coords[p + 1], coords[p + 2]);
		}
	}

	/** Invoked by native {@code cliffMask2D} only when C++ 2D height caches miss a world {@code (x, z)} column. */
	public static void fillHeightNodes(CliffEnvelope env, int count, int[] coords, double[] out) {
		for (int i = 0, p = 0; i < count; i++, p += 2) {
			out[i] = env.evalHeight2D(coords[p], coords[p + 1]);
		}
	}
	public CliffGeology.Kind kind(double x, double z) { return geology.kind(x, z); }

	/**
	 * Whether a block may be other than its density alone makes it: some of it is near a face that is steep.
	 *
	 * @param samples the density at the centres of the block's octants from {@code offset}, in the order of
	 *                their bits
	 */
	public static boolean reaches(double[] samples, int offset) {
		double alongX = 0, alongY = 0, alongZ = 0, mean = 0, spread = 0;
		for (int bit = 0; bit < 8; bit++) {
			double value = samples[offset + bit];
			alongX += (bit & 1) == 0 ? -value : value;
			alongY += (bit & 2) == 0 ? -value : value;
			alongZ += (bit & 4) == 0 ? -value : value;
			mean += value;
		}
		// The differences between samples half a block apart, as density to the block.
		alongX /= 2;
		alongY /= 2;
		alongZ /= 2;
		mean /= 8;
		double across = Math.sqrt(alongX * alongX + alongZ * alongZ);
		if (!(across > Math.abs(alongY) * GENTLE)) {
			return false;
		}
		// The quarter cells are at most three eighths of a block from the middle along each axis. The density
		// is not quite even over the block, which the half again allows for.
		spread = 0.375 * (Math.abs(alongX) + Math.abs(alongY) + Math.abs(alongZ)) * 1.5;
		return mean - spread < CliffWall.CUT * across * 1.5 && mean + spread > -REACH * across * 1.5;
	}

	/**
	 * @param samples as for {@link #reaches}
	 * @param west    how many blocks there are to the west of the block for which its samples say what the
	 *                density is as well as their own do, and so for the others
	 * @return the quarter cells of the block that are rock
	 */
	public long mask(double[] samples, int offset, int blockX, int blockY, int blockZ, int west, int east, int north, int south) {
		if (NativeWorldgen.available() && envelope != null && envelope.isDiscrete()
				&& (wallEnvelope == null || wallEnvelope.isDiscrete())) {
			CliffEnvelope we = wallEnvelope == null ? envelope : wallEnvelope;
			if (envelope.hasHeight2D() && we.hasHeight2D() && envelope.heightWorldId == we.heightWorldId) {
				return NativeWorldgen.cliffMask2D(
						geology.seed(), geology.forcedKindOrdinal(),
						envelope.heightWorldId, envelope, envelope.width, envelope.height, envelope.heightYOffset,
						we, we.width, we.height, we.heightYOffset,
						samples, offset, blockX, blockY, blockZ, west, east, north, south,
						nativeMissCoords, nativeMissValues);
			}
			return NativeWorldgen.cliffMask(
					geology.seed(), geology.forcedKindOrdinal(),
					envelope.nativeId, envelope, envelope.width, envelope.height,
					we.nativeId, we, we.width, we.height,
					samples, offset, blockX, blockY, blockZ, west, east, north, south,
					nativeMissCoords, nativeMissValues);
		}
		return maskJava(samples, offset, blockX, blockY, blockZ, west, east, north, south);
	}

	public long maskJava(double[] samples, int offset, int blockX, int blockY, int blockZ, int west, int east, int north, int south) {
		this.samples = samples;
		this.offset = offset;
		this.blockX = blockX;
		this.blockY = blockY;
		this.blockZ = blockZ;
		this.fromX = -4 * west;
		this.toX = 4 + 4 * east;
		this.fromZ = -4 * north;
		this.toZ = 4 + 4 * south;
		if (stamp == 0x3FFFFFFF) {
			Arrays.fill(known, 0);
			stamp = 1;
		} else {
			stamp++;
		}
		long mask = 0;
		for (int y = 0; y < 4; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					if (kept(x, y, z)) {
						mask |= 1L << QuarterMask.index(x, y, z);
					}
				}
			}
		}
		return mask;
	}

	/**
	 * Whether a quarter cell is rock: the relief has it so, and it is joined to the rock that the relief cannot
	 * touch by cells that are level with it and further in, each of which is rock in the same way.
	 *
	 * @param x counted in quarters from the block's own, and so are the others; x and z may lie outside the block
	 */
	private boolean kept(int x, int y, int z) {
		if (x < -MARGIN || x >= 4 + MARGIN || z < -MARGIN || z >= 4 + MARGIN) {
			return false;
		}
		int at = (y * SPAN + z + MARGIN) * SPAN + x + MARGIN;
		int key = stamp << 2;
		int entry = known[at];
		if ((entry & ~3) != key) {
			// Until it is known, a cell does not hold up those that ask after it on its own behalf.
			known[at] = key | GONE;
			int state = rock(x, y, z) ? KEPT : GONE;
			known[at] = key | state;
			return state == KEPT;
		}
		return (entry & 3) == KEPT;
	}

	private boolean rock(int x, int y, int z) {
		// Where the cell's centre lies between the octants' centres, which are at a quarter and three quarters.
		double tx = x * 0.5 - 0.25, ty = y * 0.5 - 0.25, tz = z * 0.5 - 0.25;
		double s000 = samples[offset], s100 = samples[offset + 1], s010 = samples[offset + 2], s110 = samples[offset + 3];
		double s001 = samples[offset + 4], s101 = samples[offset + 5], s011 = samples[offset + 6], s111 = samples[offset + 7];
		double s00 = s000 + (s100 - s000) * tx, s10 = s010 + (s110 - s010) * tx;
		double s01 = s001 + (s101 - s001) * tx, s11 = s011 + (s111 - s011) * tx;
		double s0 = s00 + (s10 - s00) * ty, s1 = s01 + (s11 - s01) * ty;
		double value = s0 + (s1 - s0) * tz;
		// How the density changes to the block along each axis; the samples are half a block apart.
		double alongX = 2 * lerp(lerp(s100 - s000, s110 - s010, ty), lerp(s101 - s001, s111 - s011, ty), tz);
		double alongY = 2 * lerp(s10 - s00, s11 - s01, tz);
		double alongZ = 2 * (s1 - s0);
		double across2 = alongX * alongX + alongZ * alongZ;
		if (!(across2 > 0)) {
			return value > 0;
		}
		double across = Math.sqrt(across2);
		double weight = weight(across / Math.abs(alongY));
		if (weight == 0) {
			return value > 0;
		}
		// How far in from the face the cell is, going level.
		double depth = value / across;
		if (depth >= (structure == null ? CARVE * weight : CliffWall.CUT)) {
			return true;
		}
		if (depth <= -REACH * weight * 0.35) {
			return false;
		}
		double faceX = blockX + 0.125 + 0.25 * x - value * alongX / across2;
		double faceY = blockY + 0.125 + 0.25 * y;
		double faceZ = blockZ + 0.125 + 0.25 * z - value * alongZ / across2;
		double wall = structure == null ? 0 : structure.wallWeight(faceX, faceY, faceZ, across / Math.abs(alongY));
		if (depth <= -REACH * weight * 0.35 * (1 - wall)) {
			return false;
		}
		double retreat = 0;
		if (wall < 1) {
			// No cut goes deeper than its bound, and protection only lessens a cut, so a cell further in than
			// all of them stays whatever they would be. The fine relief keeps at most 0.35 of itself.
			double wallMax = CliffWall.CUT - 0.25;
			double rest = Math.max(CliffPanels.CUT, CARVE * weight * 0.35);
			double b0 = Math.max(CliffStructure.CUT, rest);
			if (depth > (wall == 0 ? b0 : lerp(b0, wallMax, wall))) return held(x, y, z, value, alongX, alongZ, across);
			double macro = structure == null ? 0 : structure.retreat(faceX, faceY, faceZ, alongX / across,
					alongZ / across, across / Math.abs(alongY));
			double b1 = Math.max(macro, rest);
			if (depth > (wall == 0 ? b1 : lerp(b1, wallMax, wall))) return held(x, y, z, value, alongX, alongZ, across);
			double panel = structure == null || macro >= CliffPanels.CUT ? 0 : structure.panelRetreat(faceX, faceY, faceZ, alongX / across,
					alongZ / across, across / Math.abs(alongY));
			double macroOrPanel = Math.max(macro, panel);
			double b2 = mostRetreat(macroOrPanel, weight);
			if (depth > (wall == 0 ? b2 : lerp(b2, wallMax, wall))) return held(x, y, z, value, alongX, alongZ, across);
			if (depth <= 0 && macroOrPanel >= 0.5) return false;
			retreat = combinedRetreat(macroOrPanel, geology.relief(faceX, faceY, faceZ), weight);
		} else if (depth <= 0) {
			return false;
		}
		if (wall > 0) {
			// Intact long walls use shared planar facets and sparse primary joints. Blend continuously
			// into the existing slope treatment at bends, short steps and the top of the cliff.
			retreat = lerp(retreat, structure.wallRetreat(faceX, faceY, faceZ, alongX / across, alongZ / across), wall);
		}
		if (retreat > 0 && envelope != null && !(depth > retreat)) {
			// Protect the combined cut, including neighboring heights and both sides along the wall.
			// A single normal can miss a thin crest, projecting fin or cave roof. The protection only ever
			// lessens the cut, so a cell left standing by the whole of it needs none.
			double limit = envelope.protectedRetreat(faceX, faceY, faceZ, alongX / across,
					alongZ / across, CliffStructure.CUT);
			if (wall > 0) limit=lerp(limit,structure.wallLimit(faceX,faceY,faceZ,alongX/across,alongZ/across),wall);
			retreat = Math.min(retreat, limit);
		}
		if (!(depth > retreat)) {
			return false;
		}
		return held(x, y, z, value, alongX, alongZ, across);
	}

	/** Whether a cell that the relief leaves is joined to rock further in. */
	private boolean held(int x, int y, int z, double value, double alongX, double alongZ, double across) {
		boolean facesX = alongX * alongX >= alongZ * alongZ;
		// Density rises into the rock.
		int inX = alongX > 0 ? 1 : -1, inZ = alongZ > 0 ? 1 : -1;
		boolean both = Math.min(Math.abs(alongX), Math.abs(alongZ)) >= HOLD * across;
		boolean own = value > 0;
		return facesX ? holds(x + inX, y, z, own) || both && holds(x, y, z + inZ, own)
				: holds(x, y, z + inZ, own) || both && holds(x + inX, y, z, own);
	}

	/**
	 * Whether there is rock at a quarter cell for the one next to it to hold on by.
	 *
	 * @param own whether that one is rock by the density, rather than brought out of the face. Such rock is
	 *            taken to be held by what cannot be known of, since it is there anyway
	 */
	private boolean holds(int x, int y, int z, boolean own) {
		if (x < fromX || x >= toX || z < fromZ || z >= toZ) {
			return own;
		}
		return kept(x, y, z);
	}

	/** How much of the relief a face has that rises so many blocks to the block across. */
	static double weight(double slope) {
		if (!(slope > GENTLE)) {
			return 0;
		}
		if (slope >= SHEER) {
			return 1;
		}
		double part = (slope - GENTLE) / (SHEER - GENTLE);
		return part * part * (3 - 2 * part);
	}

	/** Quiet intact faces keep shallow texture; macro edges fade that texture continuously. */
	static double combinedRetreat(double macro, double relief, double weight) {
		double fine = fine(macro);
		double retreat = -relief * weight * fine;
		double outward = dev.microvoxel.MathCompat.clamp(macro / 0.5, 0, 1);
		outward = 1 - outward * outward * (3 - 2 * outward);
		return Math.max(macro, Math.max(0, retreat)) + Math.min(0, retreat) * outward;
	}

	/**
	 * At least {@link #combinedRetreat} for any relief there is. The relief is no less than {@code -CARVE}, which
	 * rounding the same products keeps so, and an outward relief only lessens the retreat.
	 */
	static double mostRetreat(double macro, double weight) {
		return Math.max(macro, Math.max(0, CARVE * weight * fine(macro)));
	}

	/** How much of the fine relief a face keeps beside the macro cut. */
	private static double fine(double macro) {
		double part = dev.microvoxel.MathCompat.clamp(macro / 1.5, 0, 1);
		return 0.35 - 0.27 * part * part * (3 - 2 * part);
	}

	private static double lerp(double from, double to, double part) {
		return from + (to - from) * part;
	}

	public static long hash(long a, long b, long c, long salt) {
		long hash = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ c * 0x165667B19E3779F9L ^ salt * 0x27D4EB2F165667C5L;
		hash ^= hash >>> 32;
		hash *= 0xD6E8FEB86659FD93L;
		hash ^= hash >>> 32;
		hash *= 0xD6E8FEB86659FD93L;
		return hash ^ hash >>> 32;
	}
}
