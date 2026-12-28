package dev.microvoxel.worldgen.feature;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import dev.microvoxel.terrain.geometry.QuarterMask;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The wood and the leaves of one tree: a round trunk that may lean or bend, limbs that leave it and twigs that
 * leave those, grown from a seed so that no two are alike.
 *
 * <p>Lengths are in quarter cells unless they are said to be in blocks. The tree stands in the block at the
 * origin, whose cells are 0 to 3 each way, and its foot is at the bottom of that block. Wood is kept as the
 * quarter cells of each block that has any, leaves as whole blocks.
 */
public final class TreeShape {
	public enum Kind { OAK, BIRCH, SPRUCE, JUNGLE, ACACIA, DARK_OAK, CHERRY, MANGROVE, AZALEA, PINE }

	/** How a trunk leaves the upright. */
	private enum Bend { STRAIGHT, SLIGHT, LEAN, KINK, SWEEP, BOW, SNAKE }

	/** How a trunk meets the ground: as it is, wider, or with roots or boards that run out from it. */
	private enum Foot { PLAIN, SWELL, ROOTS }

	/**
	 * A clump of leaves as it was asked for, which the leaves in quarter cells are grown from.
	 *
	 * @param wide  how far it goes to the side, in blocks
	 * @param high  and up and down, or nothing for a layer of a conifer's
	 */
	private record Clump(double x, double y, double z, double wide, double high) {
		boolean layer() { return high == 0; }
	}

	/** The line of a trunk from the ground up, and how thick it is along it. */
	private record Stem(double[] x, double[] y, double[] z, double[] radius) {
		int last() { return x.length - 1; }
	}

	private static final int OFFSET = 512;
	/** How far a trunk may lean and a limb may reach, so that the tree stays within the chunks it may be put in. */
	private static final double FARTHEST = 22;
	/** How far under its foot a trunk goes on, for ground that falls away from it. */
	static final int UNDER = 8;

	private final Long2LongOpenHashMap wood = new Long2LongOpenHashMap(), foot = new Long2LongOpenHashMap();
	private final LongOpenHashSet leaves = new LongOpenHashSet();
	private final List<Clump> clumps = new ArrayList<>();
	/** The leaves in quarter cells, once they have been asked for. */
	private Long2LongOpenHashMap leafCells;
	/** The needles that hang from the branches of a pine, in quarter cells, which are grown with them. */
	private final Long2LongOpenHashMap sprays = new Long2LongOpenHashMap();
	/** The same needles in eighth cells, eight layers of each block from the bottom, bit {@code x + 8 * z}. */
	private final Long2ObjectOpenHashMap<long[]> needles = new Long2ObjectOpenHashMap<>();
	final SplittableRandom random;
	private final long seed;
	/** The trunk's height. */
	private final double height;
	/** 0 for a tree of one sapling, 1 for a large one of those, 2 for one of four saplings. */
	private final int size;
	private final double slopeX, slopeZ;

	TreeShape(long seed, int blocks, int size, double slopeX, double slopeZ) {
		this.seed = seed;
		this.random = new SplittableRandom(seed);
		this.height = blocks * 4.0;
		this.size = size;
		this.slopeX = slopeX;
		this.slopeZ = slopeZ;
	}

	/**
	 * @param blocks how high the trunk is, in blocks
	 * @param size   0 for a tree of one sapling, 1 for a large one of those, 2 for one that stands on four blocks,
	 *               the origin being the least of them
	 * @param crown  how much of a conifer's height has branches, from the top down
	 * @param slopeX how much the ground rises to the east, in blocks to the block
	 * @param slopeZ and to the south
	 */
	public static TreeShape grow(Kind kind, long seed, int blocks, int size, double crown, double slopeX, double slopeZ) {
		TreeShape tree = new TreeShape(seed, blocks, size, slopeX, slopeZ);
		switch (kind) {
			case OAK -> tree.oak();
			case BIRCH -> tree.birch();
			case SPRUCE -> tree.spruce(crown);
			case JUNGLE -> tree.jungle();
			case ACACIA -> tree.acacia();
			case DARK_OAK -> tree.darkOak();
			case CHERRY -> tree.cherry();
			case MANGROVE -> tree.mangrove();
			case AZALEA -> tree.azalea();
			case PINE -> tree.pine();
		}
		tree.leaves.removeAll(tree.wood.keySet());
		return tree;
	}

	/** The quarter cells that are wood, of each block that has any, by {@link #block}. */
	public Long2LongMap wood() {
		return wood;
	}

	/**
	 * Those of them that are the foot of the tree. Where the ground is already, they are no more than more
	 * ground: a block has one material.
	 */
	public Long2LongMap foot() {
		return foot;
	}

	/** The blocks that are leaves. None of them has wood. */
	public LongSet leaves() {
		return leaves;
	}

	/**
	 * The leaves grown in quarter cells instead, of each block that has any, by {@link #block}: clumps that are
	 * whole inside and ragged and porous at their edges, the layers of a conifer, thick at the trunk and
	 * drooping at their tips, and the needles that hang from the branches of a pine. None of them is a cell of
	 * wood, though a block may have both.
	 */
	public Long2LongMap leafCells() {
		if (leafCells == null) {
			leafCells = new Long2LongOpenHashMap();
			for (Clump clump : clumps) {
				if (clump.layer()) {
					layerCells(clump);
				} else {
					clumpCells(clump);
				}
			}
			for (Long2LongMap.Entry entry : sprays.long2LongEntrySet()) {
				leafCells.put(entry.getLongKey(), leafCells.get(entry.getLongKey()) | entry.getLongValue());
			}
			var entries = leafCells.long2LongEntrySet().iterator();
			while (entries.hasNext()) {
				Long2LongMap.Entry entry = entries.next();
				long left = entry.getLongValue() & ~wood.get(entry.getLongKey());
				if (left == 0) {
					entries.remove();
				} else {
					entry.setValue(left);
				}
			}
		}
		return leafCells;
	}

	/**
	 * The needles of a pine in eighth cells, of each block that has any, by {@link #block}: eight layers from the
	 * bottom, bit {@code x + 8 * z}, as a block of terrain that looks finer than its cells has them. The quarter
	 * cells that they are in are among {@link #leafCells}, but for those that are wood.
	 */
	public Long2ObjectMap<long[]> needles() {
		return needles;
	}

	public static long block(int x, int y, int z) {
		return x + OFFSET | (long) (z + OFFSET) << 10 | (long) (y + OFFSET) << 20;
	}

	public static int blockX(long block) {
		return (int) (block & 1023) - OFFSET;
	}

	public static int blockY(long block) {
		return (int) (block >> 20 & 1023) - OFFSET;
	}

	public static int blockZ(long block) {
		return (int) (block >> 10 & 1023) - OFFSET;
	}

	// The trees.

	private void oak() {
		boolean large = size == 1;
		int width = large ? 6 + random.nextInt(3) : height < 30 ? 4 : pick(0.5, 0.33) + 4;
		Stem[] stems = trunk(width, 0.42, 1.3, 0.2, 0.55, 1, 0.9, large ? 0.06 : 0.13,
				new double[] { 0.35, 0.3 }, large ? 0.6 : 0.35, false);
		double from = between(0.3, 0.48);
		int limbs = large ? 6 + random.nextInt(4) : 4 + random.nextInt(3);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			Stem stem = stems[limb % stems.length];
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.94 - from) * up;
			turn += 2.4 + between(-0.45, 0.45);
			double reach = Math.min(FARTHEST, height * between(0.3, 0.46) * (1 - 0.45 * up));
			bough(stem, at, turn, 0.22 + 0.75 * up + between(-0.2, 0.2), reach, Math.min(radius(stem, at) * 0.62, between(0.85, 1.3)),
					between(0.1, 0.6), 1 + random.nextInt(large ? 3 : 2), between(1.8, 2.5), 0.78);
		}
		for (Stem stem : stems) {
			leaf(stem.x[stem.last()], stem.y[stem.last()], stem.z[stem.last()], between(1.8, 2.5), between(1.4, 1.9));
		}
		if (random.nextDouble() < 0.3) {
			// What is left of a limb that the tree has lost.
			bough(stems[0], from * between(0.5, 0.9), between(0, dev.microvoxel.MathCompat.TAU), between(0.1, 0.6), between(3, 6), 0.6, 0, 0, 0, 0);
		}
	}

	private void birch() {
		int width = height < 44 ? pick(0.6) + 3 : pick(0.3) + 3;
		Stem[] stems = trunk(width, 0.4, 1.2, 0.18, 0.6, 1, 1.1, 0.08, new double[] { 0.6, 0.3 }, 0.2, false);
		double from = between(0.38, 0.55);
		int limbs = 5 + random.nextInt(4);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			Stem stem = stems[limb % stems.length];
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.96 - from) * up;
			turn += 2.4 + between(-0.5, 0.5);
			// Its twigs go up beside the trunk and hang over at their ends.
			bough(stem, at, turn, between(0.6, 1.1), height * between(0.13, 0.24) * (1 - 0.4 * up), between(0.5, 0.7),
					between(-0.9, -0.2), random.nextInt(2), between(1.2, 1.7), between(1.05, 1.3));
		}
		for (Stem stem : stems) {
			int last = stem.last(), under = Math.max(0, last - (int) (stem.last() * 0.18));
			leaf(stem.x[last], stem.y[last], stem.z[last], between(1.4, 1.9), between(1.7, 2.2));
			leaf(stem.x[under], stem.y[under], stem.z[under], between(1.5, 2), between(1.5, 2));
		}
	}

	private void spruce(double crown) {
		boolean giant = size == 2;
		int width = giant ? height > 100 ? 8 : 7 + random.nextInt(2) : height < 44 ? pick(0.4) + 3 : pick(0.25, 0.55) + 3;
		Stem stem = trunk(width, giant ? 0.16 : 0.22, 1, 0.07, 0.3, giant ? 0.35 : 0.6, 0.25, 0,
				giant ? new double[] { 0.1, 0.3 } : new double[] { 0.4, 0.35 }, giant ? 0.7 : 0.35, false)[0];
		double from = dev.microvoxel.MathCompat.clamp(1 - crown + between(-0.05, 0.05), 0.1, 0.75);
		double longest = giant ? dev.microvoxel.MathCompat.clamp(height * between(0.16, 0.22), 12, 20) : dev.microvoxel.MathCompat.clamp(height * between(0.2, 0.28), 6, 13);
		// A tree that has branches at its top only is not a cone: they are of a length.
		double evenness = from > 0.45 ? 0.5 : 0.9;
		double turn = between(0, dev.microvoxel.MathCompat.TAU), top = stem.y[stem.last()];
		for (double y = top * from; y < top - 5;) {
			double at = y / top, down = (1 - at) / (1 - from);
			double reach = 1.5 + longest * Math.pow(down, evenness);
			int branches = (giant ? 4 : 3) + random.nextInt(3);
			turn += between(0.4, 1.4);
			// The needles are a layer out past the ends of its branches, so that there is no way in to the trunk
			// between them: a block that has a branch in it has no leaves.
			for (int branch = 0; branch < branches; branch++) {
				bough(stem, at, turn + dev.microvoxel.MathCompat.TAU * branch / branches + between(-0.3, 0.3), between(-0.3, -0.05), reach * between(0.4, 0.65),
						giant && down > 0.6 ? 0.9 : 0.5, between(0.15, 0.5), 0, 0, 0);
			}
			double x = at(stem.x, at), z = at(stem.z, at), wide = reach / 4 + 0.55;
			disc(x, y, z, wide);
			// The tiers are of two widths, one over the other, and a tall tree has room between them.
			double gap = giant ? between(9, 13) : between(7, 9.5);
			disc(at(stem.x, (y + 4) / top), y + 4, at(stem.z, (y + 4) / top), Math.max(1.2, wide * between(0.5, 0.68)));
			if (gap > 11) {
				disc(at(stem.x, (y + 8) / top), y + 8, at(stem.z, (y + 8) / top), Math.max(1.2, wide * between(0.72, 0.9)));
			}
			y += gap;
		}
		disc(at(stem.x, 1 - 6 / top), top - 6, at(stem.z, 1 - 6 / top), 1.6);
		disc(stem.x[stem.last()], top - 2, stem.z[stem.last()], 1.3);
		leaf(stem.x[stem.last()], top + 2, stem.z[stem.last()], 0.8, 1.3);
		if (from > 0.3) {
			for (int stub = 2 + random.nextInt(4); stub > 0; stub--) {
				bough(stem, from * between(0.35, 0.95), between(0, dev.microvoxel.MathCompat.TAU), between(-0.2, 0.2), between(2, 5), 0.5, 0, 0, 0, 0);
			}
		}
	}

	private void jungle() {
		boolean giant = size == 2;
		int width = giant ? height > 100 ? 9 + random.nextInt(2) : 8 + random.nextInt(2) : height < 44 ? pick(0.5) + 3 : pick(0.2, 0.6) + 3;
		// Most grow for the light, straight and as thick far up as they are low down. Some have parted in two on
		// the way, and some were pushed over and have gone on as they lay.
		double style = random.nextDouble();
		boolean forked = style < 0.25, leaning = style > 0.84;
		Stem[] stems = giant
				? trunk(width, leaning ? 0.45 : 0.6, leaning ? 1.5 : 2.6, leaning ? 1 : 0.04, 0.35, leaning ? 0.85 : 0.3, 0.5, forked ? 1 : 0,
						new double[] { 0, 0.1 }, 1.4, true)
				: trunk(width, 0.55, leaning ? 1.5 : 2.2, leaning ? 1 : 0.1, 0.5, leaning ? 1 : 0.7, 0.8, forked ? 1 : 0,
						new double[] { leaning ? 0.1 : 0.3, 0.2 }, 0.3, true);
		if (forked || leaning) {
			pads(stems, forked ? between(0.36, 0.5) : between(0.5, 0.68), (forked ? 4 : 3) + random.nextInt(giant ? 4 : 2));
		} else {
			umbrella(stems[0]);
		}
	}

	/** The crown of a tree of the jungle that has gone straight up: no limbs under it, and wide over them. */
	private void umbrella(Stem stem) {
		boolean giant = size == 2;
		int last = stem.last();
		double from = giant ? between(0.58, 0.7) : between(0.66, 0.78);
		int limbs = giant ? 6 + random.nextInt(4) : 4 + random.nextInt(3);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.93 - from) * up;
			turn += 2.4 + between(-0.4, 0.4);
			// Up from the trunk and then out, as the ribs of an umbrella, with their leaves in a layer at their ends.
			if (giant) {
				double reach = Math.min(FARTHEST * 0.9, height * between(0.2, 0.3)) * (1 - 0.2 * up);
				bough(stem, at, turn, 0.25 + 0.45 * up + between(-0.15, 0.15), reach, Math.min(radius(stem, at) * 0.5, between(1.2, 1.8)),
						between(-0.5, -0.15), 2 + random.nextInt(2), between(2.5, 3.2), between(0.5, 0.62));
			} else {
				double reach = Math.min(FARTHEST * 0.8, height * between(0.2, 0.3)) * (1 - 0.45 * up);
				bough(stem, at, turn, between(0.7, 1.1), reach, Math.min(radius(stem, at) * 0.6, between(0.7, 1)),
						between(-1.1, -0.6), random.nextInt(2), between(1.9, 2.5), between(0.5, 0.62));
			}
		}
		if (giant) {
			leaf(stem.x[last], stem.y[last], stem.z[last], between(2.8, 3.5), between(1.5, 1.9));
			// The few that it has kept on the way up, each with a tuft of its own.
			for (int low = 1 + random.nextInt(3); low > 0; low--) {
				double at = between(0.3, from - 0.06);
				bough(stem, at, between(0, dev.microvoxel.MathCompat.TAU), between(0.1, 0.5), radius(stem, at) + between(5, 10), between(0.8, 1.1), between(0.2, 0.5), 0,
						between(1.4, 1.9), between(0.6, 0.75));
			}
		} else {
			leaf(stem.x[last], stem.y[last], stem.z[last], between(2.1, 2.7), between(1.2, 1.5));
		}
	}

	/**
	 * The leaves of a tree of the jungle that has not gone straight up: flat pads of them at the ends of limbs,
	 * one over the other up the tree, and one on the top of each trunk.
	 *
	 * @param from  where the lowest limb leaves the trunk, of the trunk's length
	 * @param limbs how many limbs there are
	 */
	private void pads(Stem[] stems, double from, int limbs) {
		boolean giant = size == 2;
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			Stem stem = stems[limb % stems.length], other = stems[(limb + 1) % stems.length];
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.9 - from) * up;
			turn += 2.4 + between(-0.4, 0.4);
			// Out from between two trunks, and not across from one to the other.
			double apartX = at(stem.x, at) - at(other.x, at), apartZ = at(stem.z, at) - at(other.z, at);
			double way = Math.hypot(apartX, apartZ) > 1 ? Math.atan2(apartZ, apartX) + between(-1.3, 1.3) : turn;
			bough(stem, at, way, between(0.15, 0.6), radius(stem, at) + (giant ? between(7, 13) : between(4, 7)),
					Math.min(radius(stem, at) * 0.55, giant ? between(1, 1.5) : between(0.7, 1)), between(-0.35, 0.15), giant ? random.nextInt(2) : 0,
					giant ? between(2.1, 2.8) : between(1.7, 2.3), between(0.45, 0.6));
		}
		for (Stem stem : stems) {
			int last = stem.last();
			if (giant || stems.length == 1) {
				// A few short ones under the pad of the top, which is the widest.
				for (int rib = (giant ? 3 : 2) + random.nextInt(2); rib > 0; rib--) {
					turn += dev.microvoxel.MathCompat.TAU / 3 + between(-0.5, 0.5);
					bough(stem, between(0.9, 0.97), turn, between(0.2, 0.6), giant ? between(7, 11) : between(3.5, 6), giant ? 0.9 : 0.6, between(-0.4, -0.1), 0,
							giant ? between(2.2, 2.9) : between(1.7, 2.2), between(0.45, 0.55));
				}
			}
			leaf(stem.x[last], stem.y[last], stem.z[last], giant ? between(2.6, 3.2) : between(2, 2.6), giant ? between(1.3, 1.7) : between(1.1, 1.4));
		}
	}

	private void acacia() {
		int width = height < 36 ? pick(0.6) + 3 : pick(0.25, 0.5) + 3;
		// It leans, and as often as not parts in two, and is flat on top: its limbs go up and out to a layer of leaves.
		Stem[] stems = trunk(width, 0.5, 1.3, 0.28, 0.35, 0.8, 1, 0.25, new double[] { 0.5, 0.3 }, 0.25, false);
		double from = between(0.5, 0.62);
		int limbs = 3 + random.nextInt(3);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			Stem stem = stems[limb % stems.length];
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.92 - from) * up;
			turn += 2.4 + between(-0.45, 0.45);
			bough(stem, at, turn, between(0.6, 0.95), Math.min(FARTHEST * 0.7, height * between(0.28, 0.42)) * (1 - 0.4 * up),
					Math.min(radius(stem, at) * 0.6, between(0.7, 1)), between(-0.8, -0.4), random.nextInt(2), between(2.2, 2.9), between(0.3, 0.38));
		}
		for (Stem stem : stems) {
			leaf(stem.x[stem.last()], stem.y[stem.last()], stem.z[stem.last()], between(2.3, 3), between(0.8, 1));
		}
	}

	private void darkOak() {
		int width = size == 2 ? 7 + random.nextInt(2) : 5 + random.nextInt(2);
		// Short for its thickness, with heavy limbs from low down and its leaves in one mass over them.
		Stem stem = trunk(width, 0.6, 1.6, 0.15, 0.4, 0.8, 0.6, 0, new double[] { 0.25, 0.35 }, 0.9, false)[0];
		double from = between(0.38, 0.5);
		int limbs = 7 + random.nextInt(4);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.85 - from) * up;
			turn += 2.4 + between(-0.4, 0.4);
			// Out more than up: the leaves of a wood of them are a roof over it.
			double reach = Math.min(FARTHEST * 0.8, height * between(0.32, 0.45)) * (1 - 0.35 * up);
			bough(stem, at, turn, 0.05 + 0.45 * up + between(-0.1, 0.1), reach, Math.min(radius(stem, at) * 0.5, between(1.1, 1.6)),
					between(0.05, 0.3), 1 + random.nextInt(2), between(2.4, 3), between(0.7, 0.8));
		}
		leaf(stem.x[stem.last()], stem.y[stem.last()], stem.z[stem.last()], between(2.8, 3.4), between(1.8, 2.2));
	}

	private void cherry() {
		int width = pick(0.3, 0.45) + 3;
		Stem[] stems = trunk(width, 0.5, 1.3, 0.2, 0.45, 0.8, 1, 0.2, new double[] { 0.4, 0.35 }, 0.3, false);
		double from = between(0.3, 0.42);
		int limbs = 3 + random.nextInt(3);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			Stem stem = stems[limb % stems.length];
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.8 - from) * up;
			turn += 2.4 + between(-0.45, 0.45);
			// Out from the trunk and then up, each to a cloud of blossom of its own.
			bough(stem, at, turn, between(-0.05, 0.3), Math.min(FARTHEST * 0.75, height * between(0.3, 0.44)) * (1 - 0.3 * up),
					Math.min(radius(stem, at) * 0.62, between(0.8, 1.15)), between(0.7, 1.2), 1 + random.nextInt(2), between(2.2, 2.9), between(0.7, 0.85));
		}
		for (Stem stem : stems) {
			leaf(stem.x[stem.last()], stem.y[stem.last()], stem.z[stem.last()], between(2.3, 2.9), between(1.6, 2));
		}
	}

	private void azalea() {
		// A small tree that has gone over to one side.
		Stem stem = trunk(pick(0.75) + 3, 0.5, 1.2, 1, 0, 1.1, 0.8, 0, new double[] { 0.5, 0.3 }, 0.2, false)[0];
		double from = between(0.45, 0.6);
		int limbs = 2 + random.nextInt(3);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int limb = 0; limb < limbs; limb++) {
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.92 - from) * up;
			turn += 2.4 + between(-0.5, 0.5);
			bough(stem, at, turn, between(0.2, 0.8), height * between(0.2, 0.34), 0.6, between(-0.3, 0.3), 0, between(1.5, 2.1), between(0.65, 0.8));
		}
		leaf(stem.x[stem.last()], stem.y[stem.last()], stem.z[stem.last()], between(1.8, 2.4), between(1.2, 1.5));
	}

	private void mangrove() {
		int width = height < 44 ? pick(0.7) + 3 : pick(0.3, 0.45) + 3;
		double thick = thick(width), footX = width % 2 == 0 ? 2 : 2.5, footZ = footX;
		// It stands over the water on its roots, and its trunk does not come down to the ground.
		double lift = Math.min(26, height * between(0.2, 0.34)), top = height - lift;
		double towards = between(0, dev.microvoxel.MathCompat.TAU), lean = Math.min(FARTHEST, top * (random.nextDouble() < 0.3 ? between(0.25, 0.5) : between(0, 0.12)));
		double strayX = between(0, dev.microvoxel.MathCompat.TAU), strayZ = between(0, dev.microvoxel.MathCompat.TAU), stray = between(0.3, 1);
		int count = (int) Math.ceil(top / 1.5);
		Stem stem = new Stem(new double[count + 1], new double[count + 1], new double[count + 1], new double[count + 1]);
		for (int i = 0; i <= count; i++) {
			double t = (double) i / count, out = lean * Math.pow(t, 1.4);
			stem.y[i] = lift + top * t;
			stem.x[i] = footX + Math.cos(towards) * out + stray * t * Math.sin(dev.microvoxel.MathCompat.TAU * t + strayX);
			stem.z[i] = footZ + Math.sin(towards) * out + stray * t * Math.sin(dev.microvoxel.MathCompat.TAU * t + strayZ);
			stem.radius[i] = Math.max(0.5, thick * (1 - 0.5 * Math.pow(t, 1.2)));
		}
		for (int i = 0; i < count; i++) {
			limb(stem.x[i], stem.y[i], stem.z[i], stem.radius[i], stem.x[i + 1], stem.y[i + 1], stem.z[i + 1], stem.radius[i + 1], false);
		}
		// The root under the middle of it, which is the one that it grew from.
		limb(footX, -UNDER, footZ, 0.75, footX, Math.min(lift, 4), footZ, 0.75, true);
		limb(footX, Math.min(lift, 4), footZ, 0.75, footX, lift, footZ, Math.min(thick, 1.2), false);
		int roots = 5 + random.nextInt(4);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int root = 0; root < roots; root++) {
			// Out of the trunk or of the root under it, in an arch, and down into the ground some way off.
			double way = turn + dev.microvoxel.MathCompat.TAU * root / roots + between(-0.35, 0.35), from = lift * between(0.45, 1.25), far = thick + lift * between(0.35, 0.75) + between(1, 3);
			double along = Math.max(0, (from - lift) / top), startX = from < lift ? footX : at(stem.x, along), startZ = from < lift ? footZ : at(stem.z, along);
			double kneeX = startX + Math.cos(way) * far * 0.6, kneeZ = startZ + Math.sin(way) * far * 0.6, endX = startX + Math.cos(way) * far, endZ = startZ + Math.sin(way) * far;
			double thickness = between(0.6, 0.8), knee = from * between(0.7, 0.9);
			limb(startX, from, startZ, thickness, kneeX, knee, kneeZ, thickness, false);
			limb(kneeX, knee, kneeZ, thickness, endX, 0, endZ, 0.6, true);
			limb(endX, 0, endZ, 0.6, endX + Math.cos(way) * 0.5, -UNDER / 2.0, endZ + Math.sin(way) * 0.5, 0.5, true);
		}
		double from = between(0.3, 0.45);
		int limbs = 3 + random.nextInt(height < 44 ? 2 : 4);
		for (int limb = 0; limb < limbs; limb++) {
			double up = (limb + between(0.1, 0.9)) / limbs, at = from + (0.9 - from) * up;
			turn += 2.4 + between(-0.45, 0.45);
			bough(stem, at, turn, between(0.45, 1), Math.min(FARTHEST * 0.7, top * between(0.3, 0.5)) * (1 - 0.35 * up),
					Math.min(radius(stem, at) * 0.6, between(0.7, 1)), between(-0.3, 0.3), random.nextInt(2), between(1.8, 2.5), between(0.75, 0.9));
		}
		leaf(stem.x[count], stem.y[count], stem.z[count], between(2.1, 2.7), between(1.5, 1.9));
	}

	/**
	 * A pine of the cold, or a fir: narrow and close, its branches from near the ground to the top in whorls,
	 * the lowest the longest. Each goes out and down from the trunk, sags under its own weight and turns up at
	 * its tip, and its needles hang from it on either side in a curtain, ragged at its edge. Some lean over at the
	 * top, where the leader has bent.
	 */
	private void pine() {
		int width = height < 64 ? 3 : height < 96 ? 3 + pick(0.5) : 4 + pick(0.4);
		Stem stem = trunk(width, 0.15, 0.9, 0.05, 0.3, 0.4, 0.3, 0, new double[] { 0.35, 0.4 }, 0.3, false)[0];
		double top = stem.y[stem.last()], from = between(0.04, 0.14);
		double longest = dev.microvoxel.MathCompat.clamp(height * between(0.25, 0.3), 8, 30);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		// The lowest are some way up, as they hang.
		for (double y = Math.max(top * from, 9); y < top - 4;) {
			// Down from the top, as far as the lowest whorl.
			double at = y / top, down = (1 - at) / (1 - from);
			double reach = 2 + longest * Math.pow(down, 0.85);
			int branches = 3 + random.nextInt(3);
			turn += between(0.5, 1.3);
			for (int branch = 0; branch < branches; branch++) {
				branch(stem, at, turn + dev.microvoxel.MathCompat.TAU * branch / branches + between(-0.25, 0.25), reach * between(0.7, 1.08), down);
			}
			// Closer together at the top, which has grown less in a year.
			y += between(6, 9) - 2 * (1 - down);
		}
		// The leader, and a tuft of needles about it.
		double x = stem.x[stem.last()], z = stem.z[stem.last()];
		for (int twig = 2 + random.nextInt(2); twig > 0; twig--) {
			turn += dev.microvoxel.MathCompat.TAU / 3 + between(-0.4, 0.4);
			branch(stem, 1 - between(1.5, 3.5) / top, turn, between(2, 3.5), 0);
		}
		if (random.nextDouble() < 0.4) {
			// It has bent over, and grows out to the side.
			double way = between(0, dev.microvoxel.MathCompat.TAU), tilt = Math.PI / 2 - between(0.1, 0.3), y = top;
			leaf(x, top - 1.5, z, 0.6, 0.8);
			for (int i = 3 + random.nextInt(3); i > 0; i--) {
				tilt -= between(0.3, 0.5);
				double nextX = x + Math.cos(way) * Math.cos(tilt) * 1.5, nextY = y + Math.sin(tilt) * 1.5, nextZ = z + Math.sin(way) * Math.cos(tilt) * 1.5;
				limb(x, y, z, 0.5, nextX, nextY, nextZ, 0.5, false);
				x = nextX;
				y = nextY;
				z = nextZ;
				leaf(x, y - 0.5, z, 0.5, 0.55);
			}
		} else {
			leaf(x, top - 1, z, 0.55, 1.15);
		}
		if (from > 0.08) {
			for (int stub = 1 + random.nextInt(3); stub > 0; stub--) {
				bough(stem, from * between(0.3, 0.9), between(0, dev.microvoxel.MathCompat.TAU), between(-0.3, 0), between(2, 4), 0.5, 0, 0, 0, 0);
			}
		}
		// Whole blocks of leaves where there are enough needles for one.
		for (Long2LongMap.Entry entry : sprays.long2LongEntrySet()) {
			if (Long.bitCount(entry.getLongValue()) >= 8) {
				leaves.add(entry.getLongKey());
			}
		}
	}

	/**
	 * A branch of a pine, with its needles. It is bare near the trunk, where it has no light, and out from there it
	 * has twigs on either side by turns, as the teeth of a comb, with the needles hanging from them and from it, so
	 * that the light comes through between them.
	 *
	 * @param at   where it leaves the trunk, of the trunk's length
	 * @param turn which way it goes, as an angle about the upright
	 * @param down how far down the crown it is: 0 at the top, which goes up, and 1 at the bottom, which hangs
	 */
	private void branch(Stem stem, double at, double turn, double length, double down) {
		double x = at(stem.x, at), y = at(stem.y, at), z = at(stem.z, at), trunk = radius(stem, at);
		double startX = x, startZ = z;
		// How far up from level it leaves the trunk, how far it has sagged to two thirds of the way out, and
		// where its tip points.
		double leave = 0.55 - 1.0 * down + between(-0.1, 0.1), sag = leave - 0.2 - 0.3 * down, tip = 0.7 - 0.5 * down + between(-0.1, 0.1);
		int steps = Math.max(3, (int) Math.ceil(length / 1.5));
		double step = length / steps, thick = down > 0.55 && length > 10 ? 0.75 : 0.5;
		double bare = trunk + length * (0.08 + 0.17 * down), hang = 0.8 + 2 * down;
		double every = between(2.6, 3.4), twig = bare + between(0, every), gone = 0;
		boolean left = random.nextBoolean();
		for (int i = 0; i < steps; i++) {
			double along = (i + 0.5) / steps;
			double tilt = along < 0.6 ? leave + (sag - leave) * smooth(along / 0.6) : sag + (tip - sag) * smooth((along - 0.6) / 0.4);
			turn += between(-0.1, 0.1);
			double level = Math.cos(tilt) * step;
			double nextX = x + Math.cos(turn) * level, nextY = y + Math.sin(tilt) * step, nextZ = z + Math.sin(turn) * level;
			double thinner = Math.max(0.5, thick * (1 - (i + 1.0) / steps));
			limb(x, y, z, thick, nextX, nextY, nextZ, thinner, false);
			double out = Math.hypot(nextX - startX, nextZ - startZ), end = (i + 1.0) / steps;
			if (out > bare) {
				spray(x, y, z, nextX, nextY, nextZ, 1.4 + 0.08 * out, 0.7, hang * (1 - 0.4 * end));
			}
			for (gone += step; gone >= twig && end < 0.97; twig += every * between(0.8, 1.2)) {
				// Shorter out towards the tip, and none at all where it is bare.
				double far = Math.min(6.5, 2 + 0.4 * out) * (1 - 0.55 * end);
				if (twig > bare && far > 1.2) {
					double way = turn + (left ? 1 : -1) * between(0.8, 1.2), place = (twig - gone + step) / step;
					twig(x + (nextX - x) * place, y + (nextY - y) * place, z + (nextZ - z) * place, way, Math.min(tilt, 0.3) - 0.2, far, hang);
					left = !left;
				}
			}
			x = nextX;
			y = nextY;
			z = nextZ;
			thick = thinner;
		}
	}

	/** A twig of a pine's branch, which bends down, with needles hanging from it that hide it. */
	private void twig(double x, double y, double z, double way, double tilt, double length, double hang) {
		for (int half = 0; half < 2; half++, tilt -= between(0.35, 0.6)) {
			double level = Math.cos(tilt) * length / 2;
			double nextX = x + Math.cos(way) * level, nextY = y + Math.sin(tilt) * length / 2, nextZ = z + Math.sin(way) * level;
			spray(x, y, z, nextX, nextY, nextZ, 1.6 - 0.3 * half, 0.6, hang * (1.2 - 0.3 * half));
			x = nextX;
			y = nextY;
			z = nextZ;
		}
	}

	/**
	 * The needles that hang from a stretch of a branch of a pine: over it a little, and out to either side,
	 * drooping, with strands that hang further at their edges.
	 *
	 * @param wide  how far they go to either side, in cells
	 * @param droop how far down they are at their edges
	 * @param hang  and how far the strands hang under that, at the most
	 */
	private void spray(double fromX, double fromY, double fromZ, double toX, double toY, double toZ, double wide, double droop, double hang) {
		double alongX = toX - fromX, alongZ = toZ - fromZ, length = alongX * alongX + alongZ * alongZ;
		double reach = wide * 1.15 + 1;
		// In eighth cells, half a cell each.
		int lowest = floor(2 * (Math.min(fromY, toY) - droop - 1.4 - hang * 1.6)) - 1, highest = floor(2 * (Math.max(fromY, toY) + 1.2)) + 1;
		for (int z = floor(2 * (Math.min(fromZ, toZ) - reach)); z <= floor(2 * (Math.max(fromZ, toZ) + reach)); z++) {
			for (int x = floor(2 * (Math.min(fromX, toX) - reach)); x <= floor(2 * (Math.max(fromX, toX) + reach)); x++) {
				double offX = (x + 0.5) / 2 - fromX, offZ = (z + 0.5) / 2 - fromZ;
				double along = length == 0 ? 0 : dev.microvoxel.MathCompat.clamp((offX * alongX + offZ * alongZ) / length, 0, 1);
				double away = Math.hypot(offX - along * alongX, offZ - along * alongZ);
				if (away > wide * 1.15) {
					continue;
				}
				// Each column of them is a strand, longer or shorter than those about it.
				double side = away / (wide * (0.85 + 0.3 * lumpy(x, 0, z, 0x5350524159L)));
				if (side > 1) {
					continue;
				}
				double middle = fromY + along * (toY - fromY);
				double over = middle + 1 - droop * Math.pow(side, 1.4);
				double under = over - 1.5 - hang * Math.pow(side, 1.3) * (0.3 + 1.4 * lumpy(x, 7, z, 0x5354524E44L));
				// Not into the ground.
				for (int y = Math.max(Math.max(lowest, 2), floor(2 * under)); y <= Math.min(highest, floor(2 * over)); y++) {
					double at = (y + 0.5) / 2;
					// Here and there a hole, and many left out at the edges, where the strands are apart.
					if (at >= under && at <= over && hash(x, y, z, 0x4E45454C45L) >= 0.1 + 0.35 * side
							&& lumpy(x >> 1, y >> 1, z >> 1, 0x484F4C4553L) >= 0.22) {
						needle(x, y, z);
					}
				}
			}
		}
	}

	/** An eighth cell of a pine's needles, and the quarter cell that it is in. */
	private void needle(int x, int y, int z) {
		long block = block(x >> 3, y >> 3, z >> 3);
		long[] layers = needles.get(block);
		if (layers == null) {
			needles.put(block, layers = new long[8]);
		}
		layers[y & 7] |= 1L << ((x & 7) + 8 * (z & 7));
		leafCell(sprays, x >> 1, y >> 1, z >> 1);
	}

	// What they are made of.

	/**
	 * Grows the trunk, and a second one beside it for a tree that forks.
	 *
	 * @param width   how many cells across it is at its foot
	 * @param tip     how thick it is at its top, of what it is at its foot
	 * @param taper   how late it thins: 1 evenly, more for one that is thick far up
	 * @param crooked how many of the trees are plainly not upright
	 * @param slight  and how many are only somewhat bent
	 * @param leaning how far such a tree goes from the upright, of what an oak does
	 * @param wander  how far the trunk strays from its line, in cells
	 * @param forked  how many of the trees have two trunks from some way up
	 * @param feet    how many of the trees have nothing at their foot, and how many are only wider there; the
	 *                others have roots
	 * @param roots   how far those run out, of what the largest do
	 * @param boards  whether they are boards that stand on edge against the trunk, and not round
	 */
	private Stem[] trunk(int width, double tip, double taper, double crooked, double slight, double leaning, double wander, double forked,
			double[] feet, double roots, boolean boards) {
		double thick = thick(width);
		double middle = size == 2 ? 4 : 2;
		double footX = middle + (width % 2 == 0 ? 0 : random.nextBoolean() ? 0.5 : -0.5);
		double footZ = middle + (width % 2 == 0 ? 0 : random.nextBoolean() ? 0.5 : -0.5);

		double steep = Math.hypot(slopeX, slopeZ), chance = random.nextDouble();
		crooked += Math.min(0.2, steep * 0.25);
		Bend bend;
		if (chance < crooked) {
			// On a slope a tree is pushed over as it starts and grows upright again.
			bend = steep > 0.25 && random.nextBoolean() ? Bend.SWEEP : Bend.values()[2 + random.nextInt(5)];
		} else {
			bend = chance < crooked + slight ? Bend.SLIGHT : Bend.STRAIGHT;
		}
		double far = switch (bend) {
			case STRAIGHT -> between(0, 0.04);
			case SLIGHT -> between(0.05, 0.16);
			case LEAN -> between(0.28, 0.55);
			case KINK -> between(0.35, 0.7);
			case SWEEP -> between(0.18, 0.38);
			case BOW -> between(0.15, 0.3);
			case SNAKE -> between(0.12, 0.22);
		} * (bend.ordinal() < 2 ? 1 : leaning * (random.nextDouble() < 0.15 ? 1.35 : 1));
		double lean = Math.min(FARTHEST, far * height);
		// Downhill, more often than not.
		double towards = steep > 0.25 && random.nextDouble() < 0.75 ? Math.atan2(-slopeZ, -slopeX) + between(-0.6, 0.6) : between(0, dev.microvoxel.MathCompat.TAU);
		double kink = between(0.25, 0.5);
		// A trunk that goes far to the side does not go as far up.
		double rise = height * Math.sqrt(1 - Math.min(0.6, lean * lean / (height * height) * 0.5));

		double strayX = between(0, dev.microvoxel.MathCompat.TAU), strayZ = between(0, dev.microvoxel.MathCompat.TAU), wavesX = between(0.6, 1.5), wavesZ = between(0.6, 1.5);
		double stray = wander * between(0.3, 1);
		int count = (int) Math.ceil(rise / 1.5);
		Stem stem = new Stem(new double[count + 1], new double[count + 1], new double[count + 1], new double[count + 1]);
		Foot kind = feet(feet);
		double swell = kind == Foot.SWELL ? between(0.25, 0.5) : kind == Foot.ROOTS ? between(0.1, 0.25) : 0;
		double swellHeight = between(3, 6) * (size == 2 ? 1.6 : 1);
		for (int i = 0; i <= count; i++) {
			double t = (double) i / count;
			double out = lean * switch (bend) {
				case STRAIGHT, SLIGHT -> Math.pow(t, 1.6);
				case LEAN -> 0.85 * t + 0.15 * t * t;
				case KINK -> t < kink ? 0.04 * t / kink : 0.04 + 0.96 * Math.pow((t - kink) / (1 - kink), 1.25);
				case SWEEP -> 1 - Math.pow(1 - t, 2.6);
				case BOW -> Math.sin(Math.PI * t);
				case SNAKE -> 0.6 * Math.sin(dev.microvoxel.MathCompat.TAU * t) + 0.5 * t;
			};
			stem.y[i] = rise * t;
			stem.x[i] = footX + Math.cos(towards) * out + stray * t * Math.sin(dev.microvoxel.MathCompat.TAU * wavesX * t + strayX);
			stem.z[i] = footZ + Math.sin(towards) * out + stray * t * Math.sin(dev.microvoxel.MathCompat.TAU * wavesZ * t + strayZ);
			double low = Math.max(0, 1 - stem.y[i] / swellHeight);
			stem.radius[i] = Math.max(0.5, thick * (1 - (1 - tip) * Math.pow(t, taper))) * (1 + swell * low * low);
		}

		Stem[] stems = { stem };
		if (random.nextDouble() < forked) {
			// Two trunks that part and go on side by side, each thinner than the one they were.
			int fork = (int) (count * between(0.3, 0.5));
			double side = towards + Math.PI / 2 + between(-0.5, 0.5), apart = Math.min(FARTHEST / 2, height * between(0.12, 0.22));
			Stem other = new Stem(stem.x.clone(), stem.y.clone(), stem.z.clone(), stem.radius.clone());
			for (int i = fork + 1; i <= count; i++) {
				double gone = apart * Math.pow((double) (i - fork) / (count - fork), 0.9), share = i == fork + 1 ? 0.9 : 0.78;
				stem.x[i] -= Math.cos(side) * gone;
				stem.z[i] -= Math.sin(side) * gone;
				other.x[i] += Math.cos(side) * gone;
				other.z[i] += Math.sin(side) * gone;
				stem.radius[i] = Math.max(0.5, stem.radius[i] * share);
				other.radius[i] = Math.max(0.5, other.radius[i] * share * between(0.85, 1));
			}
			for (int i = fork; i < count; i++) {
				limb(other.x[i], other.y[i], other.z[i], other.radius[i], other.x[i + 1], other.y[i + 1], other.z[i + 1], other.radius[i + 1], false);
			}
			stems = new Stem[] { stem, other };
		}
		limb(stem.x[0], -UNDER, stem.z[0], stem.radius[0], stem.x[0], 0, stem.z[0], stem.radius[0], true);
		for (int i = 0; i < count; i++) {
			limb(stem.x[i], stem.y[i], stem.z[i], stem.radius[i], stem.x[i + 1], stem.y[i + 1], stem.z[i + 1], stem.radius[i + 1], stem.y[i] < 4);
		}
		if (kind == Foot.ROOTS) {
			int number = (size == 2 ? 5 : 3) + random.nextInt(3);
			double turn = between(0, dev.microvoxel.MathCompat.TAU);
			for (int root = 0; root < number; root++) {
				double way = turn + dev.microvoxel.MathCompat.TAU * root / number + between(-0.35, 0.35);
				if (boards) {
					board(stem, way, Math.min(height * 0.22, between(6, 12) * (size == 2 ? 1.8 : 0.6)), between(3.5, 7) * (0.6 + roots), between(-0.5, 0.5));
					continue;
				}
				double from = between(2, 5) * (size == 2 ? 1.7 : 1), far2 = thick + between(2, 4.5) * (0.6 + roots);
				// From the trunk where it is at that height, which is not over its foot if it leans.
				double startX = at(stem.x, from / rise) + Math.cos(way) * thick * 0.6, startZ = at(stem.z, from / rise) + Math.sin(way) * thick * 0.6;
				double endX = footX + Math.cos(way) * far2, endZ = footZ + Math.sin(way) * far2;
				double thickness = size == 2 ? between(1, 1.4) : between(0.75, 1.1);
				// Out and down to the ground, and on into it for ground that is lower there.
				limb(startX, from, startZ, thickness, endX, 0, endZ, 0.6, true);
				limb(endX, 0, endZ, 0.6, endX + Math.cos(way), -UNDER / 2.0, endZ + Math.sin(way), 0.5, true);
			}
		}
		return stems;
	}

	/**
	 * A board of wood that stands on edge against the foot of a trunk and runs out from it, high at the trunk and
	 * low at its end, as the great trees of a jungle have in the place of roots. It is a cell thick, and goes on
	 * into the ground for ground that is lower there.
	 *
	 * @param way  which way it runs, as an angle about the upright
	 * @param high how far up the trunk it begins
	 * @param far  how far out from the side of the trunk it is on the ground
	 * @param bend how far it has turned aside by its end
	 */
	private void board(Stem stem, double way, double high, double far, double bend) {
		double top = stem.y[stem.last()];
		for (int y = -UNDER / 2; y < high; y++) {
			double up = Math.max(0, (y + 0.5) / top), middleX = at(stem.x, up), middleZ = at(stem.z, up), thick = radius(stem, up);
			// Its edge falls away from the trunk steeply and runs out long and low.
			double out = far * Math.pow(1 - Math.max(0, (y + 0.5) / high), 1.7), elbow = Math.min(out, far * 0.45);
			// From within the trunk, so that it is of a piece with it.
			double fromX = middleX + Math.cos(way) * (thick - 1), fromZ = middleZ + Math.sin(way) * (thick - 1);
			double elbowX = middleX + Math.cos(way) * (thick + elbow), elbowZ = middleZ + Math.sin(way) * (thick + elbow);
			thread(fromX, y + 0.5, fromZ, elbowX, y + 0.5, elbowZ, true);
			if (out > elbow) {
				thread(elbowX, y + 0.5, elbowZ, elbowX + Math.cos(way + bend) * (out - elbow), y + 0.5, elbowZ + Math.sin(way + bend) * (out - elbow), true);
			}
		}
	}

	/** How far from its middle a trunk goes that is so many cells across. */
	static double thick(int width) {
		// An odd number of cells are about the middle of one, an even number about a corner.
		return switch (width) {
			case 3 -> 1.5;
			case 5 -> 2.3;
			case 7 -> 3.2;
			default -> width / 2.0;
		};
	}

	private Foot feet(double[] feet) {
		double chance = random.nextDouble();
		return chance < feet[0] ? Foot.PLAIN : chance < feet[0] + feet[1] ? Foot.SWELL : Foot.ROOTS;
	}

	/**
	 * A limb that leaves a trunk, with leaves at its end and twigs of its own.
	 *
	 * @param at        where it leaves the trunk, of the trunk's length
	 * @param turn      which way it goes, as an angle about the upright
	 * @param tilt      how far up from level it starts
	 * @param lift      how much further up it has turned by its end; down, if less than nothing
	 * @param twigs     how many twigs it has
	 * @param leafWidth how far the leaves at its end go to the side, in blocks, or nothing for a bare one
	 * @param leafShape how far they go up and down, of that
	 */
	private void bough(Stem stem, double at, double turn, double tilt, double length, double radius, double lift, int twigs,
			double leafWidth, double leafShape) {
		bough(at(stem.x, at), at(stem.y, at), at(stem.z, at), turn, tilt, length, radius, lift, twigs, leafWidth, leafShape);
	}

	private void bough(double x, double y, double z, double turn, double tilt, double length, double radius, double lift, int twigs,
			double leafWidth, double leafShape) {
		int steps = Math.max(2, (int) Math.ceil(length / 1.5));
		double step = length / steps, thick = radius;
		int[] twigAt = new int[twigs];
		for (int twig = 0; twig < twigs; twig++) {
			twigAt[twig] = (int) (steps * between(0.4, 0.85));
		}
		for (int i = 0; i < steps; i++) {
			tilt += lift / steps;
			turn += between(-0.12, 0.12);
			double level = Math.cos(tilt) * step;
			double nextX = x + Math.cos(turn) * level, nextY = y + Math.sin(tilt) * step, nextZ = z + Math.sin(turn) * level;
			double thinner = Math.max(0.5, radius * (1 - 0.6 * (i + 1) / steps));
			limb(x, y, z, thick, nextX, nextY, nextZ, thinner, false);
			x = nextX;
			y = nextY;
			z = nextZ;
			thick = thinner;
			for (int twig = 0; twig < twigs; twig++) {
				if (twigAt[twig] == i) {
					double aside = (twig % 2 == 0 ? 1 : -1) * between(0.6, 1.2);
					bough(x, y, z, turn + aside, tilt + between(-0.1, 0.5), length * between(0.3, 0.5), 0.5, between(-0.2, 0.4), 0,
							leafWidth * between(0.72, 0.9), leafShape);
				}
			}
		}
		if (leafWidth > 0) {
			leaf(x, y, z, leafWidth, leafWidth * leafShape);
		}
	}

	/**
	 * A round of wood from one place to another.
	 *
	 * @param foot whether it is the foot of the tree, see {@link #foot()}
	 */
	void limb(double fromX, double fromY, double fromZ, double fromRadius, double toX, double toY, double toZ, double toRadius,
			boolean foot) {
		double reach = Math.max(fromRadius, toRadius);
		double alongX = toX - fromX, alongY = toY - fromY, alongZ = toZ - fromZ, length = alongX * alongX + alongY * alongY + alongZ * alongZ;
		int endX = floor(Math.max(fromX, toX) + reach), endY = floor(Math.max(fromY, toY) + reach), endZ = floor(Math.max(fromZ, toZ) + reach);
		for (int y = floor(Math.min(fromY, toY) - reach); y <= endY; y++) {
			for (int z = floor(Math.min(fromZ, toZ) - reach); z <= endZ; z++) {
				for (int x = floor(Math.min(fromX, toX) - reach); x <= endX; x++) {
					double offX = x + 0.5 - fromX, offY = y + 0.5 - fromY, offZ = z + 0.5 - fromZ;
					double along = length == 0 ? 0 : dev.microvoxel.MathCompat.clamp((offX * alongX + offY * alongY + offZ * alongZ) / length, 0, 1);
					double awayX = offX - along * alongX, awayY = offY - along * alongY, awayZ = offZ - along * alongZ;
					double radius = fromRadius + along * (toRadius - fromRadius);
					if (awayX * awayX + awayY * awayY + awayZ * awayZ <= radius * radius) {
						cell(x, y, z, foot);
					}
				}
			}
		}
		if (Math.min(fromRadius, toRadius) < 0.9) {
			// A thin one goes between the middles of cells. Those it goes through are wood all the same, each
			// next to the last by a side, so that the limb is of a piece.
			thread(fromX, fromY, fromZ, toX, toY, toZ, foot);
		}
	}

	/** The cells that a line goes through. */
	private void thread(double fromX, double fromY, double fromZ, double toX, double toY, double toZ, boolean foot) {
		int x = floor(fromX), y = floor(fromY), z = floor(fromZ);
		double alongX = toX - fromX, alongY = toY - fromY, alongZ = toZ - fromZ;
		int stepX = alongX > 0 ? 1 : -1, stepY = alongY > 0 ? 1 : -1, stepZ = alongZ > 0 ? 1 : -1;
		// How far along the line the next cell is, each way, and how far apart cells are.
		double nextX = alongX == 0 ? Double.MAX_VALUE : (x + (stepX > 0 ? 1 : 0) - fromX) / alongX, everyX = alongX == 0 ? 0 : stepX / alongX;
		double nextY = alongY == 0 ? Double.MAX_VALUE : (y + (stepY > 0 ? 1 : 0) - fromY) / alongY, everyY = alongY == 0 ? 0 : stepY / alongY;
		double nextZ = alongZ == 0 ? Double.MAX_VALUE : (z + (stepZ > 0 ? 1 : 0) - fromZ) / alongZ, everyZ = alongZ == 0 ? 0 : stepZ / alongZ;
		cell(x, y, z, foot);
		while (Math.min(nextX, Math.min(nextY, nextZ)) <= 1) {
			if (nextX <= nextY && nextX <= nextZ) {
				x += stepX;
				nextX += everyX;
			} else if (nextY <= nextZ) {
				y += stepY;
				nextY += everyY;
			} else {
				z += stepZ;
				nextZ += everyZ;
			}
			cell(x, y, z, foot);
		}
	}

	void cell(int x, int y, int z, boolean foot) {
		long block = block(x >> 2, y >> 2, z >> 2), cell = 1L << QuarterMask.index(x & 3, y & 3, z & 3);
		wood.put(block, wood.get(block) | cell);
		if (foot) {
			this.foot.put(block, this.foot.get(block) | cell);
		}
	}

	/**
	 * A clump of leaves about a place, ragged at its edge.
	 *
	 * @param wide how far it goes to the side, in blocks
	 * @param high and up and down
	 */
	private void leaf(double x, double y, double z, double wide, double high) {
		clumps.add(new Clump(x, y, z, wide, high));
		double middleX = x / 4, middleY = y / 4, middleZ = z / 4;
		for (int blockY = floor(middleY - high - 1); blockY <= floor(middleY + high + 1); blockY++) {
			for (int blockZ = floor(middleZ - wide - 1); blockZ <= floor(middleZ + wide + 1); blockZ++) {
				for (int blockX = floor(middleX - wide - 1); blockX <= floor(middleX + wide + 1); blockX++) {
					double offX = (blockX + 0.5 - middleX) / wide, offY = (blockY + 0.5 - middleY) / high, offZ = (blockZ + 0.5 - middleZ) / wide;
					if (offX * offX + offY * offY + offZ * offZ <= 0.73 + 0.45 * ragged(blockX, blockY, blockZ)) {
						leaves.add(block(blockX, blockY, blockZ));
					}
				}
			}
		}
	}

	/** One layer of leaves about a place, as a conifer has them. */
	private void disc(double x, double y, double z, double wide) {
		clumps.add(new Clump(x, y, z, wide, 0));
		double middleX = x / 4, middleZ = z / 4;
		int blockY = floor(y / 4);
		for (int blockZ = floor(middleZ - wide - 1); blockZ <= floor(middleZ + wide + 1); blockZ++) {
			for (int blockX = floor(middleX - wide - 1); blockX <= floor(middleX + wide + 1); blockX++) {
				double offX = (blockX + 0.5 - middleX) / wide, offZ = (blockZ + 0.5 - middleZ) / wide;
				if (offX * offX + offZ * offZ <= 0.75 + 0.4 * ragged(blockX, blockY, blockZ)) {
					leaves.add(block(blockX, blockY, blockZ));
				}
			}
		}
	}

	/** The cells of a clump of leaves, as {@link #leaf} has it in blocks. */
	private void clumpCells(Clump clump) {
		double wide = clump.wide * 4, high = clump.high * 4;
		for (int y = floor(clump.y - high * 1.2) - 1; y <= floor(clump.y + high * 1.2) + 1; y++) {
			double offY = (y + 0.5 - clump.y) / high;
			// Flatter under than over, as leaves are that reach for the light.
			if (offY < 0) {
				offY *= 1.2;
			}
			for (int z = floor(clump.z - wide * 1.2) - 1; z <= floor(clump.z + wide * 1.2) + 1; z++) {
				double offZ = (z + 0.5 - clump.z) / wide;
				for (int x = floor(clump.x - wide * 1.2) - 1; x <= floor(clump.x + wide * 1.2) + 1; x++) {
					double offX = (x + 0.5 - clump.x) / wide;
					double far = offX * offX + offY * offY + offZ * offZ;
					if (far > 1.35) {
						continue;
					}
					if (far > 0.55) {
						// Tufts and hollows at the edge, of a few cells each, and here and there a cell left out.
						double edge = 0.7 + 0.5 * lumpy(x, y, z, 0x4C454146L) + 0.12 * (ragged(x, y, z) - 0.5);
						if (far > edge || hash(x, y, z, 0x484F4C45L) < 0.14) {
							continue;
						}
					}
					leafCell(x, y, z);
				}
			}
		}
	}

	/** The cells of a layer of a conifer's leaves, as {@link #disc} has it in blocks: thick at the middle, drooping out to their tips. */
	private void layerCells(Clump clump) {
		double wide = clump.wide * 4;
		// The bottom of the block that the layer is of, where it is whole blocks.
		int base = floor(clump.y / 4) * 4;
		for (int z = floor(clump.z - wide * 1.15) - 1; z <= floor(clump.z + wide * 1.15) + 1; z++) {
			double offZ = (z + 0.5 - clump.z) / wide;
			for (int x = floor(clump.x - wide * 1.15) - 1; x <= floor(clump.x + wide * 1.15) + 1; x++) {
				double offX = (x + 0.5 - clump.x) / wide;
				double far = offX * offX + offZ * offZ;
				if (far > 0.7 + 0.45 * lumpy(x, base, z, 0x5350525543L)) {
					continue;
				}
				double out = Math.sqrt(far);
				double top = base + 3.6 - 3.2 * far + (lumpy(x, base + 8, z, 0x44524F4F50L) - 0.5);
				double thick = Math.max(1.2, 3.4 - 2 * out);
				for (int y = floor(top - thick); y <= floor(top); y++) {
					if (y + 0.5 >= top - thick && y + 0.5 <= top && (out < 0.6 || hash(x, y, z, 0x4E45454C45L) >= 0.1)) {
						leafCell(x, y, z);
					}
				}
			}
		}
	}

	private void leafCell(int x, int y, int z) {
		leafCell(leafCells, x, y, z);
	}

	private static void leafCell(Long2LongOpenHashMap cells, int x, int y, int z) {
		long block = block(x >> 2, y >> 2, z >> 2);
		cells.put(block, cells.get(block) | 1L << QuarterMask.index(x & 3, y & 3, z & 3));
	}

	/** Zero to one, smoothly from cell to cell, with a lump or a hollow every three cells or so. */
	private double lumpy(int x, int y, int z, long salt) {
		int ix = Math.floorDiv(x, 3), iy = Math.floorDiv(y, 3), iz = Math.floorDiv(z, 3);
		double tx = smooth((Math.floorMod(x, 3) + 0.5) / 3), ty = smooth((Math.floorMod(y, 3) + 0.5) / 3), tz = smooth((Math.floorMod(z, 3) + 0.5) / 3);
		double result = 0;
		for (int corner = 0; corner < 8; corner++) {
			int dx = corner & 1, dy = corner >> 1 & 1, dz = corner >> 2;
			result += hash(ix + dx, iy + dy, iz + dz, salt) * (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty) * (dz == 0 ? 1 - tz : tz);
		}
		return result;
	}

	private static double smooth(double t) {
		return t * t * (3 - 2 * t);
	}

	/** Zero to one, of the tree, a place and what it is asked for. */
	private double hash(int x, int y, int z, long salt) {
		return ragged(x ^ (int) salt, y + (int) (salt >>> 32), z ^ (int) (salt >>> 16));
	}

	/** Zero to one, the same for a block whichever clump asks. */
	double ragged(int x, int y, int z) {
		long mixed = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
		mixed = (mixed ^ mixed >>> 31) * 0xBF58476D1CE4E5B9L;
		mixed = (mixed ^ mixed >>> 29) * 0x94D049BB133111EBL;
		return ((mixed ^ mixed >>> 32) >>> 11) * 0x1.0p-53;
	}

	/** A place on a trunk's line, by how far along it is. */
	private static double at(double[] line, double along) {
		double place = dev.microvoxel.MathCompat.clamp(along, 0, 1) * (line.length - 1);
		int before = Math.min((int) place, line.length - 2);
		return line[before] + (place - before) * (line[before + 1] - line[before]);
	}

	private static double radius(Stem stem, double along) {
		return at(stem.radius, along);
	}

	double between(double least, double most) {
		return least + (most - least) * random.nextDouble();
	}

	/** How many of the chances, taken one after the other, did not come up. */
	int pick(double... chances) {
		double chance = random.nextDouble();
		int picked = 0;
		for (double each : chances) {
			if (chance < each) {
				break;
			}
			chance -= each;
			picked++;
		}
		return picked;
	}

	static int floor(double value) {
		return (int) Math.floor(value);
	}
}
