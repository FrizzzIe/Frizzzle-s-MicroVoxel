package dev.microvoxel.worldgen.feature;

import java.util.Arrays;
import java.util.SplittableRandom;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * One colony of coral, grown from a seed so that no two are alike: pipes that stand together, a boulder with
 * furrows all over it, a bunch of balls, sheets that stand up as flames do, a fan of lace, antlers, a table on a
 * stem, broad antlers that reach out flat as an elk's do, leaves that go round and up a stem as a rose's petals do,
 * rods that turn up as the arms of a candelabra do, pillars, and tentacles that end as hammers do. And a mound, which
 * is what many of them have built, each on what the last left, and has a garden of them on it. And the small one that
 * grows about the others: a disc that lies free on the ground with ridges all over it, as the gills of a mushroom are.
 *
 * <p>Lengths are in quarter cells. The colony stands in the block at the origin, whose cells are 0 to 3 each way,
 * about the middle of that block, and its foot is at the bottom of it. It goes on under its foot, for ground
 * that falls away from it. What it is made of is kept as the quarter cells of each block that has any, by
 * {@link TreeShape#block}.
 *
 * <p>A colony other than a mound may be grown of eighth cells instead, which it is then made of as it grows, all its
 * lengths in those, so that what is thin of it is thinner. Its quarter cells are then those that it has any eighths
 * in, and its eighths are kept as well, as how it looks.
 */
public final class CoralShape {
	/** How a colony grows. Which coral it is of is another matter, and any of them may be of any. */
	public enum Form {
		// The mound is after the others that grow on their own, as it is not one that grows on a mound, and those
		// after it are small, and grow about another colony.
		PIPES(0, REACH, TALLEST),
		BOULDER(1, REACH, 34),
		GRAPES(2, 42, TALLEST),
		FLAMES(3, 32, 58),
		FAN(3, FAN_REACH, FAN_TOP),
		ANTLERS(4, REACH, TALLEST),
		TABLE(4, REACH, 52),
		ELKHORN(4, REACH, 56),
		PAGODA(2, 18, 44),
		CANDELABRA(2, 28, 54),
		PILLARS(1, 32, TALLEST),
		HAMMERS(0, 18, 24),
		MOUND(1, REACH, TALLEST),
		MUSHROOM(1, 10, 6);

		/** Which of the corals its shape is the likeness of. */
		public final int likeness;
		/** Maximum horizontal reach and vertical top (in quarter cells) that this form can occupy. */
		final int maxReach, maxTop;

		Form(int likeness, int maxReach, int maxTop) {
			this.likeness = likeness;
			this.maxReach = maxReach;
			this.maxTop = maxTop;
		}

		/** Whether it is too small to be a colony on its own, and grows about one that is. */
		public boolean small() {
			return ordinal() > MOUND.ordinal();
		}
	}

	/** How many corals there are for a colony to be of. */
	public static final int CORALS = 5;
	/** How far to a side of its foot a colony may go, so that it stays within the chunks it may be put in. */
	static final int REACH = 56;
	/** How far a mound may go, and how far what grows on it may go from where it stands: that far together. */
	private static final int HILL = 28, NEAR = 28;
	/** How far under its foot it goes on. */
	static final int UNDER = 8;
	/** How high one may be. */
	static final int TALLEST = 72;
	/** How much water there is to be over the ground for anything to grow in it. */
	static final int LEAST = 6;
	/** How many cells of it there are to be for it to be a colony. */
	private static final int FEWEST = 12;
	/** How far a fan goes at the most, to a side and up, which is all there need be room for. */
	private static final int FAN_REACH = 16, FAN_TOP = 16;
	private static final Form[] FORMS = Form.values();
	private static final int[][] SIDES = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };

	/** Thread-local reusable bitmap scratch buffers with re-entrancy guard (for {@link Form#MOUND} gardening). */
	private static final class Scratch {
		long[] rows = new long[0];
		long[] held = new long[0];
		boolean inUse;
	}

	private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

	/** Its cells while it grows: those of a row along x are the bits of as many of these as it is wide. */
	private long[] rows;
	/** Active word count inside {@link #rows} (may be smaller than {@code rows.length} when reusing scratch). */
	private final int rowWords;
	/** Borrowed thread-local scratch holder, or null for nested allocations inside {@link #garden}. */
	@Nullable
	private final Scratch scratch;
	private final Long2LongOpenHashMap cells = new Long2LongOpenHashMap();
	/** The eighth cells of each block, by layer, where it is grown of those. */
	private final Long2ObjectOpenHashMap<long[]> fine = new Long2ObjectOpenHashMap<>();
	/** Which coral a block of it is of, where that is not the one that the colony is of. */
	private final Long2ByteOpenHashMap tints = new Long2ByteOpenHashMap();
	private final SplittableRandom random;
	/** How many of the cells that it grows of there are to a quarter cell: one, or two where it is of eighths. */
	private final int scale;
	/** The height that it is to stay under, and how far under its foot it goes. */
	private final int top, under;
	/** How far to a side of its foot it may go, and how its cells are kept by that. */
	private final int reach, side, middle, words;
	/** Where the middle of the block of its foot is, each way across. */
	private final int centre;
	/** Which way the water goes, as an angle about the upright. */
	private final double current;
	/** How much of its full size it has grown to, which is more than all of it for one that is older than most. */
	private final double grown;
	/** How wide a mound is, for what grows on it. */
	private double wide;
	/** How many of the cells of a block of a mound are of what grows on it. */
	private final Long2IntOpenHashMap theirs = new Long2IntOpenHashMap();

	/**
	 * @param young whether it is not to grow old, as one on a mound is not
	 * @param scale see {@link #scale}; the height and reach are in quarter cells
	 */
	private CoralShape(long seed, int top, double current, int reach, boolean young, int scale) {
		this.random = new SplittableRandom(seed);
		this.scale = scale;
		this.top = top * scale;
		this.under = UNDER * scale;
		this.current = current;
		this.reach = reach * scale;
		this.centre = 2 * scale;
		this.middle = this.reach + centre;
		this.side = this.reach * 2 + 8 * scale;
		this.words = side + 63 >> 6;
		this.rowWords = (this.top + under) * side * words;
		Scratch local = SCRATCH.get();
		if (!local.inUse) {
			local.inUse = true;
			this.scratch = local;
			if (local.rows.length < rowWords) {
				local.rows = new long[rowWords];
			} else {
				Arrays.fill(local.rows, 0, rowWords, 0L);
			}
			this.rows = local.rows;
		} else {
			this.scratch = null;
			this.rows = new long[rowWords];
		}
		this.tints.defaultReturnValue((byte) -1);
		// Most are of a size, some are young, and a few are older than all that is about them.
		double age = random.nextDouble();
		double size = age < 0.2 ? between(0.5, 0.7) : age < 0.7 ? between(0.8, 1.1) : age < 0.92 ? between(1.25, 1.7) : between(1.9, 2.5);
		this.grown = young ? Math.min(size, 1.1) : size;
	}

	private void releaseScratch() {
		this.rows = null;
		if (scratch != null) {
			scratch.inUse = false;
		}
	}

	/** Number of {@code long} words required in the working bitmap for a colony of {@code form}. */
	static int bitmapLongs(Form form, int room, int reach, boolean fine) {
		int scale = fine && form != Form.MOUND ? 2 : 1;
		int top = Math.min(room, form.maxTop) * scale;
		int under = UNDER * scale;
		int r = Math.min(reach, form.maxReach) * scale;
		int side = r * 2 + 8 * scale;
		int words = side + 63 >> 6;
		return (top + under) * side * words;
	}

	/**
	 * @param room    how high the water is over its foot that it may grow in, in cells
	 * @param current which way the water goes, as an angle about the upright
	 * @return the colony, or null where there is no room for one
	 */
	@Nullable
	public static CoralShape grow(Form form, long seed, int room, double current) {
		return grow(form, seed, room, current, 0);
	}

	/** @param sunk how far its foot is under the bottom of the block that it is told from, in cells */
	@Nullable
	public static CoralShape grow(Form form, long seed, int room, double current, int sunk) {
		return grow(form, seed, room, current, sunk, REACH, false);
	}

	/** @param fine whether it is to be grown of eighth cells, which a mound is not; see {@link #fine()} */
	@Nullable
	public static CoralShape grow(Form form, long seed, int room, double current, int sunk, boolean fine) {
		return grow(form, seed, room, current, sunk, REACH, fine);
	}

	@Nullable
	private static CoralShape grow(Form form, long seed, int room, double current, int sunk, int reach, boolean fine) {
		if (room < LEAST) {
			return null;
		}
		// A mound is not, as it is too large for its eighths to be seen, and what grows on it is of its quarter cells.
		CoralShape coral = new CoralShape(seed, Math.min(room, form.maxTop), current, Math.min(reach, form.maxReach), reach < REACH,
				fine && form != Form.MOUND ? 2 : 1);
		try {
			switch (form) {
				case PIPES -> coral.pipes();
				case BOULDER -> coral.boulder();
				case GRAPES -> coral.grapes();
				case FLAMES -> coral.flames();
				case FAN -> coral.fan();
				case ANTLERS -> coral.antlers();
				case TABLE -> coral.table();
				case ELKHORN -> coral.elkhorn();
				case PAGODA -> coral.pagoda();
				case CANDELABRA -> coral.candelabra();
				case PILLARS -> coral.pillars();
				case HAMMERS -> coral.hammers();
				case MUSHROOM -> coral.mushroom();
				case MOUND -> {
					coral.mound();
					coral.garden(sunk);
				}
			}
			coral.hold();
			// Its ribs are threads, so that there are only as many more of its cells as each is shorter.
			if (coral.pack(sunk) < FEWEST * coral.scale) {
				return null;
			}
		} finally {
			coral.releaseScratch();
		}
		if (form == Form.MOUND) {
			coral.paint();
		}
		return coral;
	}

	/** The quarter cells that are coral, of each block that has any, by {@link TreeShape#block}. */
	public Long2LongMap cells() {
		return cells;
	}

	/** How each block of it looks of eighth cells, by {@link TreeShape#block}, if it is grown of those; or none. */
	public Long2ObjectMap<long[]> fine() {
		return fine;
	}

	/** How a block of it looks of eighth cells, or null if it is not grown of those or looks as its quarter cells do. */
	@Nullable
	public TerrainFine fine(long block) {
		long[] layers = fine.get(block);
		return layers == null ? null : TerrainFine.of(layers);
	}

	/** Which coral a block of it is of, or less than nothing for the one that the colony is of. */
	public int coral(long block) {
		return tints.get(block);
	}

	// The corals.

	/** Pipes that stand together, the thick ones open at the top. */
	private void pipes() {
		boolean row = random.nextDouble() < 0.22;
		double big = Math.sqrt(Math.max(1, grown));
		int count = (int) ((4 + random.nextInt(row ? 4 : 8)) * big);
		double tall = Math.min(top - 1, between(10, 26) * grown * scale), apart = between(3, 4.2) * big * scale, splay = between(0.02, 0.26);
		double turn = between(0, dev.microvoxel.MathCompat.TAU), bow = between(-0.07, 0.07) / scale, drift = between(0.02, 0.1);
		// Of eighths, each has a lip about it every so often, where it was open at the top before it grew on.
		int every = scale == 1 ? 0 : 5 + random.nextInt(4), at = scale == 1 ? 0 : random.nextInt(every);
		for (int pipe = 0; pipe < count; pipe++) {
			double x, z, share;
			if (row) {
				// Side by side and each shorter than the last, as the pipes of a pan flute are.
				double along = apart * 0.85 * (pipe - (count - 1) / 2.0), aside = bow * along * along;
				x = Math.cos(turn) * along - Math.sin(turn) * aside;
				z = Math.sin(turn) * along + Math.cos(turn) * aside;
				share = 1 - 0.7 * pipe / count;
			} else {
				// About the oldest of them, which is the tallest.
				double out = apart * 0.8 * Math.sqrt(pipe), angle = turn + pipe * 2.4 + between(-0.3, 0.3);
				x = Math.cos(angle) * out;
				z = Math.sin(angle) * out;
				share = 1 - 0.6 * Math.pow(pipe / (double) count, 0.7);
			}
			double high = dev.microvoxel.MathCompat.clamp(tall * share * between(0.8, 1.1), 3 * scale, top), size = high / scale;
			int width = size >= 36 && random.nextDouble() < 0.6 ? 6 : size >= 24 && random.nextDouble() < 0.6 ? 5
					: size >= 13 && random.nextDouble() < 0.6 ? 4 : size >= 6 && random.nextDouble() < 0.75 ? 3 : 2;
			// They part as they go up, and the water has them all over a little.
			double far = Math.hypot(x, z), lean = far < 0.5 ? 0 : splay * high / far;
			pipe(centre + x, centre + z, high, width * scale, x * lean + Math.cos(current) * drift * high, z * lean + Math.sin(current) * drift * high, every, at);
		}
	}

	/**
	 * @param width how many cells across it is: two to six quarters
	 * @param awayX how far its top is to the side of its foot
	 * @param every how far apart its rings are, or nothing for none; and {@code at} where they start
	 */
	private void pipe(double x, double z, double high, int width, double awayX, double awayZ, int every, int at) {
		// Of eighths its wall is as thin as a cell, so that it is open at the top from as narrow as it is of quarters.
		int last = (int) Math.round(high) - 1, bore = width == 2 ? 0 : Math.min(last, (2 + random.nextInt(3)) * scale);
		double half = width / 2.0, snap = width % 2 == 0 ? 0 : 0.5;
		for (int y = -under; y <= last; y++) {
			// It turns upright as it goes up, and is upright where it is open.
			double up = dev.microvoxel.MathCompat.clamp(y / (double) Math.max(1, last - bore), 0, 1), out = 1 - (1 - up) * (1 - up);
			// Its middle is at the middle of a cell or at a corner of one, so that it is as wide all the way up.
			double middleX = Math.floor(x + awayX * out - snap + 0.5) + snap, middleZ = Math.floor(z + awayZ * out - snap + 0.5) + snap;
			boolean ring = every > 0 && y > scale && y < last - 1 && (y + at) % every == 0;
			int wider = y <= 0 ? scale : ring ? 1 : 0;
			for (int stepZ = -wider; stepZ < width + wider; stepZ++) {
				for (int stepX = -wider; stepX < width + wider; stepX++) {
					double offX = stepX + 0.5 - half, offZ = stepZ + 0.5 - half;
					// Round, as far as so few cells are, and wider where it is on the ground.
					boolean corner = width > 4 ? offX * offX + offZ * offZ > (half + wider) * (half + wider) * 0.8
							: Math.abs(offX) > half - (wider > 0 || width == 4 ? 1 : 0) && Math.abs(offZ) > half - (wider > 0 || width == 4 ? 1 : 0);
					boolean open = y > last - bore && Math.abs(offX) < half - 0.99 && Math.abs(offZ) < half - 0.99;
					if (!corner && !open) {
						set((int) Math.floor(middleX + offX), y, (int) Math.floor(middleZ + offZ));
					}
				}
			}
		}
	}

	/** A boulder, or a few that have grown into one, with furrows that wander all over it. */
	private void boulder() {
		int lobes = 1 + pick(0.55, 0.32);
		double[] x = new double[lobes], z = new double[lobes], wide = new double[lobes], deep = new double[lobes], high = new double[lobes],
				lift = new double[lobes], cos = new double[lobes], sin = new double[lobes];
		double first = Math.min(24, (between(5.5, 10) + (random.nextDouble() < 0.25 ? between(1, 3.5) : 0)) * grown) * scale;
		for (int lobe = 0; lobe < lobes; lobe++) {
			wide[lobe] = Math.max(2.6 * scale, lobe == 0 ? first : first * between(0.5, 0.8));
			double away = lobe == 0 ? 0 : (first + wide[lobe]) * between(0.5, 0.72), way = between(0, dev.microvoxel.MathCompat.TAU);
			x[lobe] = centre + Math.cos(way) * away;
			z[lobe] = centre + Math.sin(way) * away;
			deep[lobe] = wide[lobe] * between(0.8, 1);
			high[lobe] = Math.min(top - 1, wide[lobe] * between(0.7, 1.1));
			// An old one is wider over the ground than it is on it.
			lift[lobe] = high[lobe] * between(0, 0.38);
			double turn = between(0, Math.PI);
			cos[lobe] = Math.cos(turn);
			sin[lobe] = Math.sin(turn);
		}
		double lumps = between(0.03, 0.1), lumpX = between(0, dev.microvoxel.MathCompat.TAU), lumpZ = between(0, dev.microvoxel.MathCompat.TAU), lumpWide = between(2.5, 4.5) * scale;
		// As far as any of it goes, with the lumps on it.
		int reach = 0, tall = 0;
		for (int lobe = 0; lobe < lobes; lobe++) {
			reach = Math.max(reach, (int) Math.ceil(Math.hypot(x[lobe] - centre, z[lobe] - centre) + wide[lobe] * 1.1) + centre);
			tall = Math.max(tall, (int) Math.ceil(high[lobe] * 1.1) + scale);
		}
		reach = Math.min(this.reach + centre, reach);
		tall = Math.min(top, tall);
		for (int cellY = -under; cellY < tall; cellY++) {
			for (int cellZ = centre - reach; cellZ < centre + reach; cellZ++) {
				for (int cellX = centre - reach; cellX < centre + reach; cellX++) {
					double lump = Double.NaN;
					for (int lobe = 0; lobe < lobes; lobe++) {
						double offX = cellX + 0.5 - x[lobe], offZ = cellZ + 0.5 - z[lobe];
						double along = (offX * cos[lobe] + offZ * sin[lobe]) / wide[lobe];
						double across = (offZ * cos[lobe] - offX * sin[lobe]) / deep[lobe];
						// Under its foot it is as wide as at it.
						double over = (Math.max(0, cellY + 0.5) - lift[lobe]) / (high[lobe] - lift[lobe]);
						double far = along * along + across * across + over * over;
						if (far > 1 + lumps * 2) {
							continue;
						}
						if (far > 1 - lumps * 2 && lump != lump) {
							// Only at its skin is it to be known how the skin lies.
							lump = lumps * (Math.sin(cellX / lumpWide + lumpX + cellY * 0.3 / scale) + Math.sin(cellZ / lumpWide + lumpZ - cellY * 0.2 / scale));
						}
						if (far <= 1 - lumps * 2 || far <= 1 + lump) {
							set(cellX, cellY, cellZ);
							break;
						}
					}
				}
			}
		}

		// The furrows are where waves that go three ways cancel each other, which is along lines that wander and
		// close on themselves. They are one cell deep, and so are cut from the cells that have water next to them. Of
		// eighths they are as fine as those, and closer together than they could be of quarters.
		double length = dev.microvoxel.MathCompat.TAU / between(5.5, 8.5) * (scale == 1 ? 1 : 0.7), narrow = between(0.42, 0.6);
		double[] wave = new double[12];
		for (int each = 0; each < 3; each++) {
			double around = between(0, dev.microvoxel.MathCompat.TAU), up = between(-0.9, 0.9), level = Math.sqrt(1 - up * up);
			wave[each * 4] = Math.cos(around) * level * length;
			wave[each * 4 + 1] = up * length;
			wave[each * 4 + 2] = Math.sin(around) * level * length;
			wave[each * 4 + 3] = between(0, dev.microvoxel.MathCompat.TAU);
		}
		IntArrayList furrowed = new IntArrayList();
		for (int cellY = scale; cellY < tall; cellY++) {
			for (int cellZ = centre - reach; cellZ < centre + reach; cellZ++) {
				for (int cellX = centre - reach; cellX < centre + reach; cellX++) {
					if (!has(cellX, cellY, cellZ)) {
						continue;
					}
					boolean outer = false;
					for (int[] side : SIDES) {
						outer |= !has(cellX + side[0], cellY + side[1], cellZ + side[2]);
					}
					double sum = 0;
					for (int each = 0; each < 12; each += 4) {
						sum += Math.sin(wave[each] * cellX + wave[each + 1] * cellY + wave[each + 2] * cellZ + wave[each + 3]);
					}
					if (outer && Math.abs(sum) < narrow) {
						furrowed.add(code(cellX, cellY, cellZ));
					}
				}
			}
		}
		for (int furrow : furrowed) {
			rows[furrow >> 6] &= ~(1L << (furrow & 63));
		}
	}

	/** Balls that have grown one on another, as grapes are in a bunch. */
	private void grapes() {
		// Some go up more than out.
		boolean tower = random.nextDouble() < 0.35;
		// An old bunch is of more of them, and of larger.
		double big = Math.sqrt(Math.max(1, grown));
		int count = (int) ((5 + random.nextInt(13)) * grown), number = 1;
		double[] x = new double[count], y = new double[count], z = new double[count];
		int[] across = new int[count];
		across[0] = (int) ((6 + random.nextInt(3)) * big * scale);
		x[0] = z[0] = across[0] % 2 == 0 ? centre : centre + 0.5;
		y[0] = Math.floor(across[0] * 0.32) + (across[0] % 2 == 0 ? 0 : 0.5);
		for (int tries = count * 14; tries > 0 && number < count; tries--) {
			int on = tower ? Math.max(0, number - 1 - random.nextInt(2)) : random.nextInt(number);
			// The later ones are smaller.
			int size = (int) ((4 + random.nextInt(number * 3 < count ? 4 : 3)) * big * scale);
			double around = between(0, dev.microvoxel.MathCompat.TAU), up = between(tower ? 0.25 : -0.35, 1), level = Math.sqrt(1 - up * up);
			double away = (across[on] + size) / 2.0 * between(0.7, 0.88), snap = size % 2 == 0 ? 0 : 0.5;
			// Each is about the middle of a cell or a corner of one, which is what makes it round.
			double nextX = Math.floor(x[on] + Math.cos(around) * level * away - snap + 0.5) + snap;
			double nextY = Math.floor(y[on] + up * away - snap + 0.5) + snap;
			double nextZ = Math.floor(z[on] + Math.sin(around) * level * away - snap + 0.5) + snap;
			boolean fits = nextY - size / 2.0 >= -1.5 * scale && nextY + size / 2.0 <= top
					&& Math.hypot(nextX - centre, nextZ - centre) + size / 2.0 <= Math.min(reach - centre, 15 * big * big * scale);
			for (int other = 0; other < number && fits; other++) {
				// Not so far into another that it is not a ball of its own.
				double apart = Math.sqrt((nextX - x[other]) * (nextX - x[other]) + (nextY - y[other]) * (nextY - y[other]) + (nextZ - z[other]) * (nextZ - z[other]));
				fits = apart >= (across[other] + size) / 2.0 * 0.66;
			}
			if (fits) {
				x[number] = nextX;
				y[number] = nextY;
				z[number] = nextZ;
				across[number++] = size;
			}
		}
		for (int ball = 0; ball < number; ball++) {
			double radius = across[ball] / 2.0;
			ball(x[ball], y[ball], z[ball], radius);
			if (y[ball] - radius < 1.5 * scale) {
				// It is on the ground, and goes on into it.
				limb(x[ball], -under, z[ball], radius * 0.7, x[ball], y[ball], z[ball], radius * 0.7);
			}
		}
		if (scale != 1) {
			// Each has a mouth at the top of it, where the polyp was, of the cells at its middle that are as small as eighths.
			for (int ball = 0; ball < number; ball++) {
				int even = across[ball] % 2 == 0 ? 1 : 0;
				for (int mouthZ = floor(z[ball]) - even; mouthZ <= floor(z[ball]) && across[ball] >= 6; mouthZ++) {
					for (int mouthX = floor(x[ball]) - even; mouthX <= floor(x[ball]); mouthX++) {
						int mouthY = height(mouthX, mouthZ);
						if (mouthY > y[ball] && mouthY <= y[ball] + across[ball] / 2.0) {
							int cell = code(mouthX, mouthY, mouthZ);
							rows[cell >> 6] &= ~(1L << (cell & 63));
						}
					}
				}
			}
		}
	}

	/** Sheets that stand up from one place and wave as they go out from it, with tops as flames have. */
	private void flames() {
		int blades = 3 + random.nextInt(4) + (grown > 1.2 ? 2 : 0);
		// Of eighths its sheets are as thin as those, and wave as they do of quarters.
		double tall = Math.min(top - 1, between(10, 22) * grown * scale), turn = between(0, dev.microvoxel.MathCompat.TAU);
		ball(centre, 0.5 * scale, centre, 1.6 * scale);
		limb(centre, -under, centre, 1.6 * scale, centre, 0, centre, 1.6 * scale);
		for (int blade = 0; blade < blades; blade++) {
			double way = turn + dev.microvoxel.MathCompat.TAU * blade / blades + between(-0.35, 0.35), length = between(5, 11) * Math.max(0.5 + 0.5 * grown, grown) * scale;
			double wave = between(4, 7.5) * scale, swing = between(0.3, 0.9) * scale, curl = between(-0.11, 0.11) / scale, roll = between(-0.45, 0.45) / scale;
			double phase = between(0, dev.microvoxel.MathCompat.TAU), tips = between(2.6, 4.6) * scale, tipPhase = between(0, dev.microvoxel.MathCompat.TAU), high = tall * between(0.6, 1);
			int steps = (int) Math.ceil(length / 0.5), most = (int) Math.ceil(high) + under + 1, before = 0;
			double[] lastX = new double[most], lastZ = new double[most];
			double x = centre + Math.cos(way) * 0.6 * scale, z = centre + Math.sin(way) * 0.6 * scale;
			for (int step = 0; step <= steps; step++) {
				double far = step * 0.5, along = far / length, heading = way + curl * far;
				x += Math.cos(heading) * 0.5;
				z += Math.sin(heading) * 0.5;
				// Highest some way out, and with points all along its top.
				double crest = high * Math.pow(Math.sin(Math.PI * (0.14 + 0.78 * along)), 0.7) * (0.68 + 0.32 * Math.abs(Math.sin(far / tips * Math.PI + tipPhase)));
				int cells = dev.microvoxel.MathCompat.clamp((int) Math.round(crest), 1, top) + under;
				double belowX = 0, belowZ = 0;
				for (int cell = 0; cell < cells; cell++) {
					int y = cell - under;
					// It waves more the higher up it is, and not at the same places as under that.
					double aside = (0.15 + 1.5 * Math.max(0, y) / tall) * swing * Math.sin(dev.microvoxel.MathCompat.TAU * far / wave + roll * y + phase);
					double atX = x - Math.sin(heading) * aside, atZ = z + Math.cos(heading) * aside;
					// A sheet is one cell thick, and is of a piece: each place on it is gone to from the one before
					// it and from the one under it.
					if (cell < before) {
						thread(lastX[cell], y + 0.5, lastZ[cell], atX, y + 0.5, atZ);
					}
					if (cell > 0) {
						thread(belowX, y - 0.5, belowZ, atX, y + 0.5, atZ);
					}
					set(floor(atX), y, floor(atZ));
					lastX[cell] = belowX = atX;
					lastZ[cell] = belowZ = atZ;
				}
				before = cells;
			}
		}
	}

	/** A fan of lace on a stem: ribs that go out from it and part as they get far from each other, and are tied across. */
	private void fan() {
		// Across the way the water goes, as it is the water that feeds it.
		double across = current + Math.PI / 2 + between(-0.3, 0.3), sideX = Math.cos(across), sideZ = Math.sin(across);
		// A block or two high, a few for an old one. It is as fine as its cells are whatever its size, as the
		// ribs are as far apart as they are wherever there are as many cells between them.
		double tall = Math.min(top - 1, dev.microvoxel.MathCompat.clamp(between(7, 10) * grown, 7, 12) * scale);
		double stem = Math.min(tall * 0.2, between(1, 2) * scale), far = tall - stem;
		double spread = between(0.9, 1.3), lean = between(-0.2, 0.2);
		// It is not flat, but hollow as a hand is that is held out.
		double cup = between(-0.15, 0.15) / far, tilt = between(-0.12, 0.12);
		// How far apart ribs are at the least, how far along them it is from one tie to the next, and how they wave.
		double apart = between(1.9, 2.5), sway = between(0.02, 0.07), wave = between(2.5, 5) * scale, phase = between(0, dev.microvoxel.MathCompat.TAU);
		int ties = 3 + random.nextInt(2);
		// Its edge is not round, but goes in and out.
		double three = between(0, dev.microvoxel.MathCompat.TAU), five = between(0, dev.microvoxel.MathCompat.TAU), deep = between(0.08, 0.2);
		double thick = scale == 1 ? 1.1 : 1.6;
		limb(centre, -under, centre, thick, centre, 0, centre, thick);
		limb(centre, 0, centre, thick, centre, stem, centre, thick * 0.75);

		// Each rib has the part of the fan from one angle to another, and where it has got to.
		int most = 192, ribs = 1;
		double[] from = new double[most], to = new double[most], side = new double[most], up = new double[most];
		from[0] = Math.PI / 2 + lean - spread;
		to[0] = Math.PI / 2 + lean + spread;
		up[0] = stem;
		for (int out = 1; out <= far && ribs > 0; out++) {
			// One that has too much to itself is two from here on.
			for (int rib = ribs - 1; rib >= 0; rib--) {
				if (out * (to[rib] - from[rib]) > apart * 2 && ribs < most) {
					for (int later = ribs++; later > rib; later--) {
						from[later] = from[later - 1];
						to[later] = to[later - 1];
						side[later] = side[later - 1];
						up[later] = up[later - 1];
					}
					to[rib] = from[rib + 1] = (from[rib] + to[rib]) / 2;
				}
			}
			int left = 0;
			for (int rib = 0; rib < ribs; rib++) {
				double middle = (from[rib] + to[rib]) / 2, angle = middle + sway * Math.sin(out / wave + phase + rib * 0.7);
				double nextSide = Math.cos(angle) * out, nextUp = stem + Math.sin(angle) * out, turned = (middle - Math.PI / 2 - lean) / spread;
				double edge = far * (1 - 0.15 * turned * turned) * (1 - deep + deep * Math.sin(3 * middle + three) * Math.sin(5 * middle + five));
				if (out > edge || nextUp < 1 || nextUp > top - 0.5) {
					continue;
				}
				sheet(side[rib], up[rib], nextSide, nextUp, sideX, sideZ, cup, tilt);
				if (left > 0 && (out + (left & 1) * (ties / 2)) % ties == 0) {
					sheet(side[left - 1], up[left - 1], nextSide, nextUp, sideX, sideZ, cup, tilt);
				}
				from[left] = from[rib];
				to[left] = to[rib];
				side[left] = nextSide;
				up[left++] = nextUp;
			}
			ribs = left;
		}
	}

	/** A thread from one place on a fan to another. */
	private void sheet(double side, double up, double nextSide, double nextUp, double sideX, double sideZ, double cup, double tilt) {
		thread(place(side, up, sideX, -sideZ, cup, tilt), up, place(side, up, sideZ, sideX, cup, tilt), place(nextSide, nextUp, sideX, -sideZ, cup, tilt), nextUp,
				place(nextSide, nextUp, sideZ, sideX, cup, tilt));
	}

	/**
	 * Where a place on a fan is, one way.
	 *
	 * @param along how far that way one cell to the side of the stem is
	 * @param off   how far that way one cell off the flat of the fan is
	 */
	private double place(double side, double up, double along, double off, double cup, double tilt) {
		return centre + side * along + (cup * side * side + tilt * up) * off;
	}

	/** Limbs that go up and out and part, each turning up to the light, as a stag's antlers do. */
	private void antlers() {
		// An old one is a thicket: more stems, thicker, that part more often.
		double big = Math.sqrt(Math.max(1, grown));
		int stems = 3 + random.nextInt(3) + (grown > 1.5 ? 2 : 0), more = grown > 1.5 ? 1 : 0;
		// Of eighths it thins to tips as fine as those.
		double tall = Math.min(top - 1, between(11, 24) * grown * scale), turn = between(0, dev.microvoxel.MathCompat.TAU);
		ball(centre, 0.6 * big * scale, centre, 2 * big * scale);
		limb(centre, -under, centre, 1.7 * big * scale, centre, 0, centre, 1.7 * big * scale);
		for (int stem = 0; stem < stems; stem++) {
			antler(centre, 0.5 * scale, centre, turn + dev.microvoxel.MathCompat.TAU * stem / stems + between(-0.4, 0.4), between(0.5, 1), tall * between(0.75, 1.1),
					between(1.05, 1.35) * big * scale, 2 + random.nextInt(2) + more);
		}
	}

	/**
	 * @param way   which way it goes, as an angle about the upright
	 * @param pitch how far up from level it starts
	 * @param forks how many times it and what leaves it may part yet
	 */
	private void antler(double x, double y, double z, double way, double pitch, double length, double radius, int forks) {
		int steps = Math.max(2, (int) Math.ceil(length / (1.5 * scale)));
		double step = length / steps, thick = radius;
		int first = forks > 0 ? (int) (steps * between(0.25, 0.5)) : -1, second = forks > 1 ? (int) (steps * between(0.55, 0.8)) : -1;
		int side = random.nextBoolean() ? 1 : -1;
		for (int i = 0; i < steps; i++) {
			// Up, to the light, and a little with the water.
			pitch += (1.4 - pitch) * 0.17;
			way += between(-0.14, 0.14) + Math.sin(current - way) * 0.04;
			double level = Math.cos(pitch) * step;
			double nextX = x + Math.cos(way) * level, nextY = y + Math.sin(pitch) * step, nextZ = z + Math.sin(way) * level;
			if (nextY > top - 0.5) {
				break;
			}
			double thinner = Math.max(0.45, radius * (1 - 0.65 * (i + 1) / steps));
			limb(x, y, z, thick, nextX, nextY, nextZ, thinner);
			x = nextX;
			y = nextY;
			z = nextZ;
			thick = thinner;
			if (i == first || i == second) {
				antler(x, y, z, way + side * between(0.7, 1.25), Math.max(0.12, pitch - between(0.3, 0.65)), (length - (i + 1) * step) * between(0.6, 0.9) + 2 * scale,
						Math.max(0.5, thinner * 0.9), forks - 1);
				side = -side;
			}
		}
	}

	/** A plate on a stem, wide and thin, with ribs under it that hold it up. */
	private void table() {
		double big = Math.sqrt(Math.max(1, grown));
		double stem = dev.microvoxel.MathCompat.clamp(between(5, 11) * grown * scale, 4 * scale, Math.max(4 * scale, top - 3 * scale)), thick = between(1.1, 1.9) * big * scale;
		double leaning = between(0, dev.microvoxel.MathCompat.TAU), lean = between(0, 0.25) * stem;
		double overX = centre + Math.cos(leaning) * lean, overZ = centre + Math.sin(leaning) * lean;
		limb(centre, -under, centre, thick + 0.6 * scale, centre, 0, centre, thick + 0.6 * scale);
		limb(centre, 0, centre, thick + 0.5 * scale, overX, stem, overZ, thick);
		// Not with its stem under the middle of it, more often than not.
		double wide = Math.min(30, between(6, 12.5) * grown) * scale, off = between(0, 0.3) * wide, offWay = between(0, dev.microvoxel.MathCompat.TAU);
		plate(overX + Math.cos(offWay) * off, stem, overZ + Math.sin(offWay) * off, wide, overX, overZ);
		if (random.nextDouble() < (grown > 1.2 ? 0.5 : 0.2) && stem + 6 * scale < top) {
			// A second one over the first, and smaller.
			double higher = stem + between(3.5, 5.5) * big * scale, nextX = overX + between(-2, 2) * scale, nextZ = overZ + between(-2, 2) * scale;
			limb(overX, stem, overZ, thick * 0.8, nextX, higher, nextZ, thick * 0.7);
			plate(nextX, higher, nextZ, wide * between(0.45, 0.65), nextX, nextZ);
		}
	}

	/** @param stemX where the stem is that it is on, which is not where its middle is */
	private void plate(double x, double y, double z, double wide, double stemX, double stemZ) {
		// Hollow as a dish, or the other way up, and not level.
		double dish = between(-0.8, 2.4) * scale, tilted = between(0, dev.microvoxel.MathCompat.TAU), tilt = between(0, 0.1);
		double two = between(0, dev.microvoxel.MathCompat.TAU), three = between(0, dev.microvoxel.MathCompat.TAU), five = between(0, dev.microvoxel.MathCompat.TAU);
		int span = (int) Math.ceil(wide * 1.35) + 1, across = span * 2 + 1, none = Integer.MIN_VALUE;
		int[] level = new int[across * across];
		for (int stepZ = -span; stepZ <= span; stepZ++) {
			for (int stepX = -span; stepX <= span; stepX++) {
				double offX = floor(x) + stepX + 0.5 - x, offZ = floor(z) + stepZ + 0.5 - z, far = Math.hypot(offX, offZ), angle = Math.atan2(offZ, offX);
				double edge = wide * (1 + 0.16 * Math.sin(2 * angle + two) + 0.1 * Math.sin(3 * angle + three) + 0.06 * Math.sin(5 * angle + five));
				level[stepX + span + (stepZ + span) * across] = far > edge ? none
						: floor(y + dish * far * far / (wide * wide) + tilt * (offX * Math.cos(tilted) + offZ * Math.sin(tilted)));
			}
		}
		for (int stepZ = -span; stepZ <= span; stepZ++) {
			for (int stepX = -span; stepX <= span; stepX++) {
				int at = stepX + span + (stepZ + span) * across, high = level[at];
				if (high == none) {
					continue;
				}
				// As far down as what is next to it, so that it is of a piece with that, and thicker about its middle. Of
				// eighths it is thinner, and at its edge as thin as an eighth.
				int low = Math.hypot(stepX, stepZ) < wide * 0.3 ? high - scale : high;
				for (int[] side : SIDES) {
					int next = at + side[0] + side[2] * across;
					if (side[1] == 0 && Math.abs(stepX + side[0]) <= span && Math.abs(stepZ + side[2]) <= span && level[next] != none) {
						low = Math.min(low, level[next]);
					}
				}
				int cellX = floor(x) + stepX, cellZ = floor(z) + stepZ;
				for (int cellY = Math.max(low, high - 2 * scale); cellY <= high; cellY++) {
					set(cellX, cellY, cellZ);
				}
				// What grows on it is small yet: of eighths, a little more of it, and that smaller.
				if (random.nextDouble() < (scale == 1 ? 0.06 : 0.1)) {
					set(cellX, high + 1, cellZ);
				}
			}
		}
		int ribs = 4 + random.nextInt(4);
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int rib = 0; rib < ribs; rib++) {
			double way = turn + dev.microvoxel.MathCompat.TAU * rib / ribs + between(-0.3, 0.3), out = wide * between(0.4, 0.75);
			int stepX = floor(Math.cos(way) * out), stepZ = floor(Math.sin(way) * out);
			int under = level[dev.microvoxel.MathCompat.clamp(stepX, -span, span) + span + (dev.microvoxel.MathCompat.clamp(stepZ, -span, span) + span) * across];
			if (under != none) {
				limb(stemX, y - between(2, 4) * scale, stemZ, 0.8, floor(x) + stepX + 0.5, under - 0.5, floor(z) + stepZ + 0.5, 0.45);
			}
		}
	}

	/** Broad flat limbs on a short trunk, that reach out with the water, part, and turn up at their ends, as an elk's antlers do. */
	private void elkhorn() {
		double big = Math.sqrt(Math.max(1, grown));
		double trunk = dev.microvoxel.MathCompat.clamp(between(2, 5) * big * scale, scale, Math.max(scale, top - 3 * scale)), thick = between(1.1, 1.5) * big * scale;
		limb(centre, -under, centre, thick + 0.5 * scale, centre, 0, centre, thick + 0.5 * scale);
		limb(centre, 0, centre, thick + 0.4 * scale, centre, trunk, centre, thick);
		int limbs = 2 + random.nextInt(3) + (grown > 1.3 ? 1 : 0), forks = grown > 1.2 ? 3 : 2;
		double turn = between(0, dev.microvoxel.MathCompat.TAU);
		for (int each = 0; each < limbs; each++) {
			// All round, and over a little to where the water goes.
			double way = turn + dev.microvoxel.MathCompat.TAU * each / limbs + between(-0.3, 0.3);
			way += Math.sin(current - way) * 0.4;
			paddle(centre, trunk, centre, way, between(0.45, 0.8), Math.min(26, between(6, 11) * grown) * scale, between(1.3, 1.7) * scale,
					between(0.9, 1.2) * big * scale, between(2.6, 3.2) * big * scale, forks);
		}
	}

	/**
	 * One limb of an elkhorn, flat: as wide as it is from its middle to either edge, and as thick up and down. It is
	 * wider as it goes out, until it parts.
	 *
	 * @param widest how wide it may get before it parts
	 */
	private void paddle(double x, double y, double z, double way, double pitch, double length, double thick, double wide, double widest, int forks) {
		int steps = Math.max(2, (int) Math.ceil(length / (1.5 * scale)));
		double step = length / steps, thinnest = Math.max(1.6, 0.8 * scale);
		int fork = forks > 0 ? (int) (steps * between(0.4, 0.7)) : -1;
		for (int i = 0; i < steps; i++) {
			// Up and out, nearer level as it goes, and up again at its end to the light.
			pitch += (((i + 1) / (double) steps > 0.7 ? 0.85 : 0.25) - pitch) * 0.2;
			way += between(-0.1, 0.1) + Math.sin(current - way) * 0.05;
			double level = Math.cos(pitch) * step;
			double nextX = x + Math.cos(way) * level, nextY = y + Math.sin(pitch) * step, nextZ = z + Math.sin(way) * level;
			if (nextY > top - 0.5) {
				break;
			}
			// Round at its end.
			double nextWide = i == steps - 1 ? wide * 0.55 : Math.min(widest, wide * 1.1), nextThick = Math.max(thinnest, thick * 0.94);
			ribbon(x, y, z, wide, thick, nextX, nextY, nextZ, nextWide, nextThick);
			x = nextX;
			y = nextY;
			z = nextZ;
			wide = nextWide;
			thick = nextThick;
			if (i == fork) {
				// In two, that go on apart, each as wide as there is room for.
				double apart = between(0.45, 0.75), left = (length - (i + 1) * step) * between(0.8, 1.1) + scale;
				paddle(x, y, z, way + apart, pitch, left, thick, wide * 0.65, widest * 0.8, forks - 1);
				paddle(x, y, z, way - apart, pitch, left, thick, wide * 0.65, widest * 0.8, forks - 1);
				return;
			}
		}
	}

	/** A flat of coral from one place to another, level across the way it goes, and thinner at its edges than at its middle. */
	private void ribbon(double fromX, double fromY, double fromZ, double fromWide, double fromThick, double toX, double toY, double toZ, double toWide, double toThick) {
		double alongX = toX - fromX, alongY = toY - fromY, alongZ = toZ - fromZ, length = alongX * alongX + alongY * alongY + alongZ * alongZ;
		double flat = Math.hypot(alongX, alongZ), sideX = flat == 0 ? 1 : -alongZ / flat, sideZ = flat == 0 ? 0 : alongX / flat;
		double reach = Math.max(fromWide, toWide) + Math.max(fromThick, toThick), high = Math.max(fromThick, toThick) + 1;
		int endX = floor(Math.max(fromX, toX) + reach), endY = floor(Math.max(fromY, toY) + high), endZ = floor(Math.max(fromZ, toZ) + reach);
		for (int y = floor(Math.min(fromY, toY) - high); y <= endY; y++) {
			for (int z = floor(Math.min(fromZ, toZ) - reach); z <= endZ; z++) {
				for (int x = floor(Math.min(fromX, toX) - reach); x <= endX; x++) {
					double offX = x + 0.5 - fromX, offY = y + 0.5 - fromY, offZ = z + 0.5 - fromZ;
					double along = length == 0 ? 0 : dev.microvoxel.MathCompat.clamp((offX * alongX + offY * alongY + offZ * alongZ) / length, 0, 1);
					double awayX = offX - along * alongX, awayY = offY - along * alongY, awayZ = offZ - along * alongZ;
					double wide = fromWide + along * (toWide - fromWide), across = (awayX * sideX + awayZ * sideZ) / wide;
					if (Math.abs(across) > 1) {
						continue;
					}
					// What is left of how far it is from the middle is up and down, and it is as thick as a cell at the least.
					double half = Math.max(0.8, (fromThick + along * (toThick - fromThick)) / 2 * (1 - 0.5 * across * across));
					if (awayX * awayX + awayY * awayY + awayZ * awayZ - across * across * wide * wide <= half * half) {
						set(x, y, z);
					}
				}
			}
		}
	}

	/**
	 * Leaves that go round and up a stem, each a little round from the one under it, as a rose's petals do. Some are
	 * wider as they go up, as a vase is, and some narrower, as the roofs of a pagoda are.
	 */
	private void pagoda() {
		double big = Math.sqrt(Math.max(1, grown));
		int leaves = (int) ((6 + random.nextInt(7)) * big);
		double rise = between(0.7, 1.3) * scale, low = between(0.5, 1.5) * scale;
		double small = between(2.5, 4) * scale, large = Math.min(14 * scale, between(5.5, 9) * grown * scale);
		boolean vase = random.nextBoolean();
		// The golden angle, or near it, so that no leaf is over another for long.
		double turn = between(0, dev.microvoxel.MathCompat.TAU), spin = between(2.2, 2.6) * (random.nextBoolean() ? 1 : -1);
		double cup = between(0.15, 0.45), curl = between(0.4, 1.2), across = between(0.8, 1.25);
		double highest = low;
		for (int leaf = 0; leaf < leaves; leaf++) {
			double y = low + leaf * rise, share = leaves == 1 ? 1 : leaf / (leaves - 1.0);
			if (y + 2 * scale > top - 1) {
				break;
			}
			double far = vase ? small + (large - small) * share : large - (large - small) * share;
			petal(y, turn + spin * leaf, far, across * between(0.85, 1.15), cup, curl);
			highest = y;
		}
		limb(centre, -under, centre, 1.1 * scale, centre, 0, centre, scale);
		limb(centre, 0, centre, scale, centre, highest + 0.5 * scale, centre, 0.7 * scale);
	}

	/**
	 * One leaf of a pagoda: from its stem out, wider and then round, and up at its edges as a hand is that holds water.
	 * It is as thin as a cell but where it is next to its stem.
	 *
	 * @param across how wide it is, of how long
	 * @param cup    how much higher it is as it goes out
	 * @param curl   how much it turns up at its end and its sides
	 */
	private void petal(double y, double way, double far, double across, double cup, double curl) {
		double cos = Math.cos(way), sin = Math.sin(way), half = far * across / 2, wavy = between(0, dev.microvoxel.MathCompat.TAU), waves = 5 + random.nextInt(4);
		int span = (int) Math.ceil(far) + 1, wide = span * 2 + 1, none = Integer.MIN_VALUE;
		int[] level = new int[wide * wide];
		for (int stepZ = -span; stepZ <= span; stepZ++) {
			for (int stepX = -span; stepX <= span; stepX++) {
				double offX = stepX + 0.5, offZ = stepZ + 0.5, along = offX * cos + offZ * sin, aside = offZ * cos - offX * sin;
				// Its edge is ruffled, more so as it is further out.
				double out = (along - far * 0.45) / (far * 0.55), side = aside / half, edge = 1 + 0.08 * Math.max(0, out) * Math.sin(waves * Math.atan2(side, out) + wavy);
				double from = Math.hypot(offX, offZ), end = Math.max(0, from / far - 0.55);
				level[stepX + span + (stepZ + span) * wide] = out * out + side * side > edge * edge ? none
						: floor(y + cup * from + curl * (far * end * end + 0.4 * scale * side * side));
			}
		}
		for (int stepZ = -span; stepZ <= span; stepZ++) {
			for (int stepX = -span; stepX <= span; stepX++) {
				int at = stepX + span + (stepZ + span) * wide, high = level[at];
				if (high == none) {
					continue;
				}
				// As far down as what is next to it, so that it is of a piece with that.
				int lowest = Math.hypot(stepX + 0.5, stepZ + 0.5) < 1.5 * scale ? high - scale : high;
				for (int[] side : SIDES) {
					int next = at + side[0] + side[2] * wide;
					if (side[1] == 0 && Math.abs(stepX + side[0]) <= span && Math.abs(stepZ + side[2]) <= span && level[next] != none) {
						lowest = Math.min(lowest, level[next]);
					}
				}
				for (int cellY = Math.max(lowest, high - 2 * scale); cellY <= high; cellY++) {
					set(centre + stepX, cellY, centre + stepZ);
				}
			}
		}
	}

	/**
	 * Rods as round as a finger from a short trunk, that go out to a side, turn up at an elbow and go on straight up,
	 * each with more that do the same out of it, as the arms of a candelabra do. Most stand across the water as a fan
	 * does, and some are a bush. Of eighths they are rough with polyps.
	 */
	private void candelabra() {
		double big = Math.sqrt(Math.max(1, grown));
		boolean bush = random.nextDouble() < 0.3;
		double tall = Math.min(top - 1, between(9, 20) * grown * scale), trunk = Math.min(tall * 0.3, between(1.5, 3.5) * scale), radius = Math.min(1.1, between(0.6, 0.85) * Math.sqrt(big)) * scale;
		// Across the water, that each rod has as much of what it brings as it may.
		double across = current + Math.PI / 2;
		limb(centre, -under, centre, radius + 0.5 * scale, centre, 0, centre, radius + 0.5 * scale);
		limb(centre, 0, centre, radius + 0.4 * scale, centre, trunk, centre, radius * 1.15);
		int arms = 2 + random.nextInt(2) + (grown > 1.3 ? 1 : 0), forks = grown > 1.2 ? 3 : 2;
		for (int arm = 0; arm < arms; arm++) {
			double way = bush ? across + dev.microvoxel.MathCompat.TAU * arm / arms + between(-0.4, 0.4) : across + (arm % 2) * Math.PI + between(-0.3, 0.3);
			rod(centre, trunk, centre, way, between(1.5, 4) * big * scale, tall * between(0.7, 1), radius, forks, bush, across);
		}
		// And the trunk goes on up between them.
		rod(centre, trunk, centre, across, 0, tall, radius * 1.05, forks, bush, across);
	}

	/**
	 * @param out  how far it goes out before it turns up
	 * @param high how high it goes up to
	 */
	private void rod(double x, double y, double z, double way, double out, double high, double radius, int forks, boolean bush, double across) {
		double pitch = out == 0 ? Math.PI / 2 : between(0.05, 0.25), gone = 0, next = Double.MAX_VALUE;
		int side = random.nextBoolean() ? 1 : -1;
		while (y < high - 0.5) {
			// Out, then up at an elbow, and on up nearly straight.
			pitch += gone < out ? 0 : (Math.PI / 2 - pitch) * 0.45;
			way += between(-0.08, 0.08);
			double level = Math.cos(pitch) * scale;
			double nextX = x + Math.cos(way) * level, nextY = Math.min(high, y + Math.max(0.05, Math.sin(pitch)) * scale), nextZ = z + Math.sin(way) * level;
			limb(x, y, z, radius, nextX, nextY, nextZ, radius);
			if (scale != 1) {
				polyps(nextX, nextY, nextZ, radius, 2);
			}
			gone += level;
			x = nextX;
			y = nextY;
			z = nextZ;
			if (next == Double.MAX_VALUE && pitch > 1.3) {
				next = y + (high - y) * between(0.1, 0.4);
			}
			if (forks > 0 && y >= next && high - y > 3 * scale) {
				// To one side and then the other.
				double branch = bush ? between(0, dev.microvoxel.MathCompat.TAU) : across + (side > 0 ? 0 : Math.PI) + between(-0.3, 0.3);
				rod(x, y, z, branch, out == 0 ? between(1.5, 3) * scale : out * between(0.5, 0.8), y + (high - y) * between(0.55, 0.9), radius * 0.92, forks - 1, bush, across);
				side = -side;
				forks--;
				next = y + (high - y) * between(0.25, 0.5);
			}
		}
		// Blunt at its end.
		ball(x, y, z, radius * 1.1);
	}

	/** Polyps about a rod where it is, a cell out of it here and there. */
	private void polyps(double x, double y, double z, double radius, int count) {
		for (int each = 0; each < count; each++) {
			double angle = between(0, dev.microvoxel.MathCompat.TAU), out = radius + 0.4;
			set(floor(x + Math.cos(angle) * out), floor(y + between(-0.5, 0.5)), floor(z + Math.sin(angle) * out));
		}
	}

	/**
	 * Pillars that stand up together from a crust on the ground, round at their tops, as thick as an arm and some
	 * taller than a man. Of eighths they are furred all over with their polyps, as they are by day.
	 */
	private void pillars() {
		double big = Math.sqrt(Math.max(1, grown));
		int count = (int) ((2 + random.nextInt(6)) * big);
		double tall = Math.min(top - 1, between(10, 28) * grown * scale), thickest = between(1.5, 2.3) * scale, turn = between(0, dev.microvoxel.MathCompat.TAU);
		double apart = thickest * between(2, 2.6), lean = between(0, 0.05);
		for (int pillar = 0; pillar < count; pillar++) {
			// About the oldest of them, which is the tallest and the thickest.
			double out = apart * 0.8 * Math.sqrt(pillar), angle = turn + pillar * 2.4 + between(-0.3, 0.3), share = 1 - 0.6 * Math.pow(pillar / (double) count, 0.8);
			double x = centre + Math.cos(angle) * out, z = centre + Math.sin(angle) * out, radius = Math.max(scale, thickest * between(0.75, 1) * (1 - 0.3 * pillar / count));
			column(x, z, dev.microvoxel.MathCompat.clamp(tall * share * between(0.8, 1.1), Math.min(3 * scale, top - 1), top - 1), radius, lean);
		}
	}

	/** @param lean how far over it is with the water, of how high */
	private void column(double x, double z, double high, double radius, double lean) {
		double wobble = between(0, dev.microvoxel.MathCompat.TAU), every = between(10, 18) * scale, fur = scale == 1 ? 0 : 0.3;
		int span = (int) Math.ceil(radius + 2 + lean * high + 0.4 * scale);
		for (int y = -under; y < high; y++) {
			// Over a little with the water, and not quite straight.
			double up = Math.max(0, y), wave = 0.4 * scale * Math.sin(up / every * dev.microvoxel.MathCompat.TAU + wobble);
			double middleX = x + Math.cos(current) * lean * up + Math.cos(wobble) * wave, middleZ = z + Math.sin(current) * lean * up + Math.sin(wobble) * wave;
			// Wider at its foot, and round at its top.
			double dome = y + 0.5 - (high - radius), round = dome > 0 ? Math.sqrt(Math.max(0, radius * radius - dome * dome)) : y < scale ? radius + 0.5 * scale : radius;
			for (int cellZ = floor(z) - span; cellZ <= floor(z) + span; cellZ++) {
				for (int cellX = floor(x) - span; cellX <= floor(x) + span; cellX++) {
					double far = Math.hypot(cellX + 0.5 - middleX, cellZ + 0.5 - middleZ);
					if (far <= round || far <= round + 1 && random.nextDouble() < fur) {
						set(cellX, y, cellZ);
					}
				}
			}
		}
	}

	/**
	 * Tentacles out of a fleshy middle, each out from the rest so that they are a dome, that end in a bar across, as a
	 * hammer's head is, or one that is bent back as an anchor is.
	 */
	private void hammers() {
		double big = Math.sqrt(Math.max(1, grown));
		int tentacles = (int) ((9 + random.nextInt(7)) * big);
		double foot = 0.5 * scale, middle = Math.min(top - 4 * scale, 1.5 * big * scale), turn = between(0, dev.microvoxel.MathCompat.TAU);
		ball(centre, foot, centre, 1.3 * big * scale);
		limb(centre, -under, centre, 1.3 * big * scale, centre, 0, centre, 1.3 * big * scale);
		limb(centre, foot, centre, 1.2 * big * scale, centre, middle, centre, big * scale);
		for (int tentacle = 0; tentacle < tentacles; tentacle++) {
			// Each as far round from the last as the golden angle, and further down as there are more of them, from upright
			// to a little over level.
			double down = Math.acos(1 - 0.92 * (tentacle + 0.5) / tentacles) + between(-0.12, 0.12), round = turn + tentacle * 2.4 + between(-0.2, 0.2);
			double alongX = Math.sin(down) * Math.cos(round), alongY = Math.cos(down), alongZ = Math.sin(down) * Math.sin(round);
			double reach = between(3.5, 6) * big * scale, tipX = centre + alongX * reach, tipY = Math.min(top - 1.5 * scale, middle + alongY * reach), tipZ = centre + alongZ * reach;
			limb(centre, middle, centre, 0.5 * scale, tipX, tipY, tipZ, 0.4 * scale);
			head(tipX, tipY, tipZ, alongX, alongY, alongZ);
		}
	}

	/** The end of a tentacle that goes the way it is told: a bar across that way, bent back at its ends or not. */
	private void head(double x, double y, double z, double alongX, double alongY, double alongZ) {
		// Across the way it goes, about any way round that.
		double otherX = between(-1, 1), otherY = between(-1, 1), otherZ = between(-1, 1);
		double acrossX = alongY * otherZ - alongZ * otherY, acrossY = alongZ * otherX - alongX * otherZ, acrossZ = alongX * otherY - alongY * otherX;
		double size = Math.sqrt(acrossX * acrossX + acrossY * acrossY + acrossZ * acrossZ);
		if (size < 1e-3) {
			acrossX = 1;
			acrossY = 0;
			acrossZ = 0;
			size = 1;
		}
		double half = between(1.4, 2.2) * scale, bent = random.nextDouble() < 0.3 ? 0 : between(0.35, 0.8) * half;
		for (int end = -1; end <= 1; end += 2) {
			double endX = x + end * acrossX / size * half - alongX * bent, endY = y + end * acrossY / size * half - alongY * bent, endZ = z + end * acrossZ / size * half - alongZ * bent;
			limb(x, y, z, 0.5 * scale, endX, endY, endZ, 0.5 * scale);
			ball(endX, endY, endZ, 0.7 * scale);
		}
	}

	/**
	 * A disc that lies free on the ground, higher at its middle, with a mouth there and ridges all over it that go out
	 * from that, a long one and a short one by turns, as the gills of a mushroom do. Some are long and narrow.
	 */
	private void mushroom() {
		double big = Math.sqrt(Math.max(1, grown));
		boolean slipper = random.nextDouble() < 0.25;
		double wide = dev.microvoxel.MathCompat.clamp(between(2.2, 3.8) * big * (slipper ? 1.35 : 1), 2.2, 6.5) * scale, narrow = wide * (slipper ? between(0.55, 0.65) : between(0.8, 1));
		double turn = between(0, Math.PI), cos = Math.cos(turn), sin = Math.sin(turn), dome = between(0.55, 0.95) * scale;
		// Three or four cells apart at its edge, and as many long ones as short.
		int ridges = 2 * Math.max(5, (int) Math.round(Math.PI * (wide + narrow) / 2 / 3.5 * between(0.9, 1.1)));
		double phase = between(0, dev.microvoxel.MathCompat.TAU);
		limb(centre, -under, centre, scale, centre, 0, centre, scale);
		int span = (int) Math.ceil(wide) + 1;
		for (int cellZ = centre - span; cellZ <= centre + span; cellZ++) {
			for (int cellX = centre - span; cellX <= centre + span; cellX++) {
				double offX = cellX + 0.5 - centre, offZ = cellZ + 0.5 - centre;
				double along = (offX * cos + offZ * sin) / wide, aside = (offZ * cos - offX * sin) / narrow, far = Math.hypot(along, aside), angle = Math.atan2(aside, along);
				// Toothed at its edge, where each ridge comes to it.
				if (far > 1 - (scale == 1 ? 0 : 0.05 * (1 - Math.cos(ridges * angle + phase)))) {
					continue;
				}
				int high = floor(dome * (1 - far * far));
				boolean mouth = scale != 1 && Math.abs(along * wide) < wide * 0.28 && Math.abs(aside * narrow) < 0.6 * scale;
				for (int cellY = 0; cellY <= high - (mouth ? 1 : 0); cellY++) {
					set(cellX, cellY, cellZ);
				}
				if (scale != 1 && !mouth) {
					// How far it is round from the ridge nearest it, in cells there.
					double around = (ridges * angle + phase) / dev.microvoxel.MathCompat.TAU, nearest = Math.rint(around);
					boolean longer = ((long) nearest & 1) == 0;
					if (Math.abs(around - nearest) * dev.microvoxel.MathCompat.TAU / ridges * far * (wide + narrow) / 2 < 0.55 && far > (longer ? 0.15 : 0.45)) {
						set(cellX, high + 1, cellZ);
					}
				}
			}
		}
	}

	/**
	 * A hill that corals have built, each on what the last left: wider at its shoulders than at its waist, with ridges
	 * down it and ledges about it, and now and then a way through under it.
	 */
	private void mound() {
		double high = dev.microvoxel.MathCompat.clamp(top * between(0.35, 0.85), 4, Math.max(4, top - 8));
		wide = Math.min(16, between(8, 13) + high * between(0.08, 0.28));
		double waist = hill(2, 2, high, wide);
		// And lower ones against it, as it was not built all at once, nor from one place.
		for (int more = random.nextInt(4); more > 0; more--) {
			double way = between(0, dev.microvoxel.MathCompat.TAU), far = wide * between(0.55, 1);
			hill(2 + Math.cos(way) * far, 2 + Math.sin(way) * far, Math.max(4, high * between(0.25, 0.7)), wide * between(0.5, 0.8));
		}
		if (wide * waist >= 8 && high >= 22 && random.nextDouble() < 0.3) {
			// A way through under it, that a fish may go by.
			double bore = between(4.5, Math.min(7, wide * waist - 3.5)), way = between(0, dev.microvoxel.MathCompat.TAU), at = bore * between(0.5, 0.8);
			double cos = Math.cos(way), sin = Math.sin(way);
			for (int cellY = 0; cellY <= at + bore; cellY++) {
				for (int cellZ = 2 - HILL; cellZ < 2 + HILL; cellZ++) {
					for (int cellX = 2 - HILL; cellX < 2 + HILL; cellX++) {
						double across = (cellZ - 1.5) * cos - (cellX - 1.5) * sin, over = cellY + 0.5 - at;
						if (across * across + over * over <= bore * bore && has(cellX, cellY, cellZ)) {
							int cell = code(cellX, cellY, cellZ);
							rows[cell >> 6] &= ~(1L << (cell & 63));
						}
					}
				}
			}
		}
	}

	/**
	 * One of the hills that a mound is of.
	 *
	 * @return how wide its waist is, of how wide it is
	 */
	private double hill(double atX, double atZ, double high, double wide) {
		double waist = between(0.6, 0.95), crown = between(0.9, 1.12), shoulder = between(0.5, 0.8);
		double two = between(0.05, 0.18), three = between(0.04, 0.14), five = between(0.02, 0.08), twist = between(-0.05, 0.05);
		double twoAt = between(0, dev.microvoxel.MathCompat.TAU), threeAt = between(0, dev.microvoxel.MathCompat.TAU), fiveAt = between(0, dev.microvoxel.MathCompat.TAU);
		double ledge = between(0, 3), every = between(6, 11), ledgeAt = between(0, dev.microvoxel.MathCompat.TAU);
		double sway = between(0, 3), swayAt = between(0, dev.microvoxel.MathCompat.TAU), swayWay = between(0, dev.microvoxel.MathCompat.TAU);
		for (int cellY = -UNDER; cellY < high; cellY++) {
			double up = Math.max(0, cellY + 0.5) / high, low = up / shoulder, over = (up - shoulder) / (1 - shoulder);
			if (up >= 1) {
				break;
			}
			// In to its waist and out again to its shoulders, and over those it is all but flat.
			double round = up < shoulder ? waist + (1.05 - waist) * Math.pow(1 - low, 3) + (crown - waist) * low * low : crown * Math.sqrt(1 - over * over * over);
			double lean = sway * up * Math.sin(up * 4 + swayAt), x = atX + Math.cos(swayWay) * lean, z = atZ + Math.sin(swayWay) * lean;
			// No ridge is further out than the furthest of them, nor a furrow further in than the deepest.
			double most = wide * round * (1 + two + three + five) + ledge, least = wide * round * (1 - two - three - five);
			int span = (int) most + 5;
			for (int cellZ = Math.max(2 - HILL, floor(atZ) - span); cellZ < Math.min(2 + HILL, floor(atZ) + span); cellZ++) {
				for (int cellX = Math.max(2 - HILL, floor(atX) - span); cellX < Math.min(2 + HILL, floor(atX) + span); cellX++) {
					double offX = cellX + 0.5 - x, offZ = cellZ + 0.5 - z, away = offX * offX + offZ * offZ;
					if (away > most * most || (cellX - 1.5) * (cellX - 1.5) + (cellZ - 1.5) * (cellZ - 1.5) > (HILL - 4) * (HILL - 4)) {
						continue;
					}
					if (away <= least * least) {
						set(cellX, cellY, cellZ);
						continue;
					}
					double far = Math.sqrt(away), angle = Math.atan2(offZ, offX);
					double ridged = 1 + two * Math.sin(2 * angle + twoAt + twist * cellY) + three * Math.sin(3 * angle + threeAt - twist * cellY)
							+ five * Math.sin(5 * angle + fiveAt);
					// A ledge is where it goes out as it goes up, and then is as it was.
					double step = (Math.max(0, cellY) + 2 * Math.sin(2 * angle + ledgeAt)) / every, shelf = step - Math.floor(step);
					if (far <= wide * round * ridged + (shelf > 0.75 ? ledge * (shelf - 0.75) * 4 : 0)) {
						set(cellX, cellY, cellZ);
					}
				}
			}
		}
		return waist;
	}

	/**
	 * The colonies that grow on a mound. They are of it, so that one of them that is over the side of it, with nothing
	 * under some part of it, is without that part.
	 *
	 * @param sunk how far down the mound is to be, by which a cell is of one block or of another
	 */
	private void garden(int sunk) {
		int most = dev.microvoxel.MathCompat.clamp((int) (wide * wide / 22), 4, 12), fed = 0;
		long[] feet = new long[most];
		CoralShape[] colonies = new CoralShape[most];
		byte[] of = new byte[most];
		for (int tries = most * 6; tries > 0 && fed < most; tries--) {
			double way = between(0, dev.microvoxel.MathCompat.TAU), far = wide * 1.6 * Math.sqrt(random.nextDouble());
			int blockX = floor((2 + Math.cos(way) * far) / 4), blockZ = floor((2 + Math.sin(way) * far) / 4), low = Integer.MAX_VALUE;
			boolean taken = false;
			for (int other = 0; other < fed; other++) {
				taken |= TreeShape.blockX(feet[other]) == blockX && TreeShape.blockZ(feet[other]) == blockZ;
			}
			for (int corner = 0; corner < 4 && !taken; corner++) {
				low = Math.min(low, height(blockX * 4 + 1 + (corner & 1), blockZ * 4 + 1 + (corner >> 1)));
			}
			// It stands at the middle of a block, on the lowest of what is under it there, that no side of its foot is
			// over water. And on the mound: none stands on another, as they are not yet there to stand on.
			int foot = low + 1;
			if (taken || low < 0 || top - foot < LEAST) {
				continue;
			}
			Form form = FORMS[random.nextInt(Form.MOUND.ordinal())];
			CoralShape colony = grow(form, random.nextLong(), top - foot, current + between(-0.35, 0.35), 0, NEAR, false);
			if (colony == null) {
				continue;
			}
			colonies[fed] = colony;
			of[fed] = (byte) (random.nextBoolean() ? form.likeness : random.nextInt(CORALS));
			feet[fed++] = TreeShape.block(blockX, foot, blockZ);
		}
		for (int each = 0; each < fed; each++) {
			int atX = TreeShape.blockX(feet[each]) * 4, foot = TreeShape.blockY(feet[each]), atZ = TreeShape.blockZ(feet[each]) * 4;
			for (Long2LongMap.Entry entry : colonies[each].cells.long2LongEntrySet()) {
				long block = entry.getLongKey();
				for (long left = entry.getLongValue(); left != 0; left &= left - 1) {
					int bit = Long.numberOfTrailingZeros(left);
					int x = atX + TreeShape.blockX(block) * 4 + (bit & 3), y = foot + TreeShape.blockY(block) * 4 + (bit >> 4), z = atZ + TreeShape.blockZ(block) * 4 + (bit >> 2 & 3);
					if (within(x, y, z) && !has(x, y, z)) {
						set(x, y, z);
						long at = TreeShape.block(x >> 2, y - sunk >> 2, z >> 2);
						theirs.addTo(at, 1);
						tints.put(at, of[each]);
					}
				}
			}
		}
	}

	/** Has each block of a mound be of a coral: of that of what grows there, or of one of the few that the mound is of. */
	private void paint() {
		// Each of those where it got the better of the others.
		int first = random.nextInt(CORALS), second = (first + 1 + random.nextInt(CORALS - 1)) % CORALS, third = random.nextInt(CORALS);
		double alongX = between(0.5, 0.9), alongZ = between(0.5, 0.9), atX = between(0, dev.microvoxel.MathCompat.TAU), atY = between(0, dev.microvoxel.MathCompat.TAU), atZ = between(0, dev.microvoxel.MathCompat.TAU);
		for (Long2LongMap.Entry entry : cells.long2LongEntrySet()) {
			long block = entry.getLongKey();
			// A block is of whichever has the most of it.
			if (theirs.get(block) * 2 > Long.bitCount(entry.getLongValue())) {
				continue;
			}
			int x = TreeShape.blockX(block), y = TreeShape.blockY(block), z = TreeShape.blockZ(block);
			double patch = Math.sin(x * alongX + y * 0.5 + atX) + Math.sin(z * alongZ - y * 0.4 + atZ) + Math.sin((x - z) * 0.45 + y * 0.9 + atY);
			tints.put(block, (byte) (patch > 1.3 ? third : patch < -0.5 ? second : first));
		}
	}

	// What they are made of.

	private void ball(double x, double y, double z, double radius) {
		for (int cellY = floor(y - radius); cellY <= floor(y + radius); cellY++) {
			for (int cellZ = floor(z - radius); cellZ <= floor(z + radius); cellZ++) {
				for (int cellX = floor(x - radius); cellX <= floor(x + radius); cellX++) {
					double offX = cellX + 0.5 - x, offY = cellY + 0.5 - y, offZ = cellZ + 0.5 - z;
					if (offX * offX + offY * offY + offZ * offZ <= radius * radius) {
						set(cellX, cellY, cellZ);
					}
				}
			}
		}
	}

	/** A round of coral from one place to another. */
	private void limb(double fromX, double fromY, double fromZ, double fromRadius, double toX, double toY, double toZ, double toRadius) {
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
						set(x, y, z);
					}
				}
			}
		}
		if (Math.min(fromRadius, toRadius) < 0.9) {
			// A thin one goes between the middles of cells. Those it goes through are coral all the same.
			thread(fromX, fromY, fromZ, toX, toY, toZ);
		}
	}

	/** The cells that a line goes through, each next to the last by a side. */
	private void thread(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
		int x = floor(fromX), y = floor(fromY), z = floor(fromZ);
		double alongX = toX - fromX, alongY = toY - fromY, alongZ = toZ - fromZ;
		int stepX = alongX > 0 ? 1 : -1, stepY = alongY > 0 ? 1 : -1, stepZ = alongZ > 0 ? 1 : -1;
		// How far along the line the next cell is, each way, and how far apart cells are.
		double nextX = alongX == 0 ? Double.MAX_VALUE : (x + (stepX > 0 ? 1 : 0) - fromX) / alongX, everyX = alongX == 0 ? 0 : stepX / alongX;
		double nextY = alongY == 0 ? Double.MAX_VALUE : (y + (stepY > 0 ? 1 : 0) - fromY) / alongY, everyY = alongY == 0 ? 0 : stepY / alongY;
		double nextZ = alongZ == 0 ? Double.MAX_VALUE : (z + (stepZ > 0 ? 1 : 0) - fromZ) / alongZ, everyZ = alongZ == 0 ? 0 : stepZ / alongZ;
		set(x, y, z);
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
			set(x, y, z);
		}
	}

	private boolean within(int x, int y, int z) {
		return Math.abs(x - centre) <= reach && Math.abs(z - centre) <= reach && y >= -under && y < top;
	}

	/** A cell as a number: which of the numbers of its row it is in, and which bit of that it is. */
	private int code(int x, int y, int z) {
		return (((y + under) * side + z + middle) * words + (x + middle >> 6)) << 6 | x + middle & 63;
	}

	private void set(int x, int y, int z) {
		if (within(x, y, z)) {
			int cell = code(x, y, z);
			rows[cell >> 6] |= 1L << (cell & 63);
		}
	}

	private boolean has(int x, int y, int z) {
		if (!within(x, y, z)) {
			return false;
		}
		int cell = code(x, y, z);
		return (rows[cell >> 6] >>> (cell & 63) & 1) != 0;
	}

	/** How high it is over a cell of the level of its foot, or less than nothing where it is not over that at all. */
	private int height(int x, int z) {
		for (int y = top - 1; y >= -under; y--) {
			if (has(x, y, z)) {
				return y;
			}
		}
		return Integer.MIN_VALUE;
	}

	/** Leaves only what is of a piece with what is on the ground, cell by cell. */
	private void hold() {
		long[] held;
		if (scratch != null) {
			if (scratch.held.length < rowWords) {
				scratch.held = new long[rowWords];
			} else {
				Arrays.fill(scratch.held, 0, rowWords, 0L);
			}
			held = scratch.held;
		} else {
			held = new long[rowWords];
		}
		IntArrayList next = new IntArrayList();
		for (int row = 0; row < (under + scale) * side * words; row++) {
			for (long left = rows[row]; left != 0; left &= left - 1) {
				next.add(row << 6 | Long.numberOfTrailingZeros(left));
			}
			held[row] = rows[row];
		}
		while (!next.isEmpty()) {
			int cell = next.removeInt(next.size() - 1), row = (cell >> 6) / words;
			int x = ((cell >> 6) % words << 6 | cell & 63) - middle, z = row % side - middle, y = row / side - under;
			for (int[] side : SIDES) {
				int nextX = x + side[0], nextY = y + side[1], nextZ = z + side[2];
				if (has(nextX, nextY, nextZ)) {
					int other = code(nextX, nextY, nextZ);
					if ((held[other >> 6] >>> (other & 63) & 1) == 0) {
						held[other >> 6] |= 1L << (other & 63);
						next.add(other);
					}
				}
			}
		}
		rows = held;
	}

	/** @return how many cells of it are over the ground, of those that it is grown of */
	private int pack(int sunk) {
		int over = 0, block = 4 * scale, shift = Integer.numberOfTrailingZeros(block);
		for (int row = 0; row < rowWords; row++) {
			int line = row / words, y = line / side - under, z = line % side - middle, down = y - sunk * scale;
			for (long left = rows[row]; left != 0; left &= left - 1) {
				int x = (row % words << 6 | Long.numberOfTrailingZeros(left)) - middle;
				long at = TreeShape.block(x >> shift, down >> shift, z >> shift);
				int inX = x & block - 1, inY = down & block - 1, inZ = z & block - 1;
				cells.put(at, cells.get(at) | 1L << QuarterMask.index(inX / scale, inY / scale, inZ / scale));
				if (scale != 1) {
					fine.computeIfAbsent(at, key -> new long[TerrainFine.SIZE])[inY] |= 1L << TerrainFine.index(inX, inZ);
				}
				over += y >= 0 ? 1 : 0;
			}
		}
		return over;
	}

	private double between(double least, double most) {
		return least + (most - least) * random.nextDouble();
	}

	/** How many of the chances, taken one after the other, did not come up. */
	private int pick(double... chances) {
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

	private static int floor(double value) {
		return (int) Math.floor(value);
	}
}
