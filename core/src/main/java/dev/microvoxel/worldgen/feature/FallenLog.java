package dev.microvoxel.worldgen.feature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * A tree that has come down: a length of its trunk, lying as the ground lets it, and what may be left standing
 * of it.
 *
 * <p>The log is stiff and does not follow the ground. It lies on the two highest places under it that its
 * weight is between, and is clear of whatever is lower than the line from the one to the other: over a hollow,
 * off the edge of a bank, up on its own stump, or on a limb that it came down on.
 *
 * <p>Lengths are in quarter cells from the least corner of the block at the origin, as for {@link TreeShape}.
 */
public final class FallenLog {
	/** How high the ground is where a log may come to lie, to the quarter cell. */
	@FunctionalInterface
	public interface Ground {
		/** Where no log is to lie: water, another tree, what is not to be written to. */
		int NONE = Integer.MIN_VALUE;

		/** @return the lowest cell that is not ground of a column of cells, or {@link #NONE} */
		int top(int x, int z);
	}

	/** How steeply a log may lie, up to along. */
	private static final double STEEPEST = 0.75;
	/** How far over the ground any of it may be. */
	private static final double HIGHEST = 14;
	/** How far over the ground it is to be somewhere, to be seen to be clear of it. */
	private static final double CLEAR = 3;
	/** How far over or under where the tree stood the end of the log may be that is nearest to there. */
	private static final double APART = 12;
	private static final int OFFSET = 2048;

	/**
	 * @param from the height of the middle of the log where it starts
	 * @param to   and where it ends, {@code length} along the ground from there
	 * @param gap  the most that the ground is under it
	 */
	private record Pose(double x, double z, double alongX, double alongZ, double length, double from, double to, double gap) {
	}

	private final TreeShape shape;
	private final SplittableRandom random;
	private final Ground ground;
	/** Where the tree stood, and how high the ground is there. */
	private double footX, footZ;
	private int stood;
	/** How far from its middle the stump goes, and how high it is where the log is on it; nothing if it is not. */
	private double stumpWide, stumpTop;
	/** How far along the log the limb is that it came down on, of its length, or less than nothing; and how high that holds it. */
	private double limbAt = -1, limbLift;
	private double gap;

	private FallenLog(TreeShape shape, Ground ground) {
		this.shape = shape;
		this.random = shape.random;
		this.ground = ground;
	}

	/**
	 * @param blocks how high the tree was, in blocks
	 * @param size   as for {@link TreeShape#grow}
	 * @return the log, or null if there is nowhere about the origin for it to lie
	 */
	@Nullable
	public static FallenLog lay(TreeShape.Kind kind, long seed, int blocks, int size, Ground ground) {
		FallenLog log = new FallenLog(new TreeShape(seed, blocks, size, 0, 0), ground);
		return log.lay(kind, blocks * 4.0, size) ? log : null;
	}

	/** Its wood. What is left standing is the foot of it; it has no leaves. */
	public TreeShape shape() {
		return shape;
	}

	/** The most that the ground is under the log. */
	public double gap() {
		return gap;
	}

	private boolean lay(TreeShape.Kind kind, double height, int size) {
		int width = switch (kind) {
			case OAK -> size == 1 ? 5 + random.nextInt(3) : height < 30 ? 4 : 4 + shape.pick(0.5, 0.33);
			case BIRCH -> 3 + shape.pick(0.5);
			case SPRUCE -> height < 44 ? 3 + shape.pick(0.4) : 3 + shape.pick(0.25, 0.55);
			case JUNGLE -> height < 44 ? 3 + shape.pick(0.5) : 3 + shape.pick(0.2, 0.6);
			case ACACIA -> height < 36 ? 3 + shape.pick(0.6) : 3 + shape.pick(0.25, 0.5);
			case DARK_OAK -> 5 + random.nextInt(2);
			case CHERRY -> 3 + shape.pick(0.3, 0.45);
			case MANGROVE -> height < 44 ? 3 + shape.pick(0.7) : 3 + shape.pick(0.3, 0.45);
			case AZALEA -> 3 + shape.pick(0.75);
			case PINE -> height < 64 ? 3 : height < 96 ? 3 + shape.pick(0.5) : 4 + shape.pick(0.4);
		};
		double thick = TreeShape.thick(width), thin = Math.max(1, thick * shape.between(0.62, 0.88));
		double length = dev.microvoxel.MathCompat.clamp(height * shape.between(0.45, 0.8), 14, 40);
		footX = 2 + (width % 2 == 0 ? 0 : random.nextBoolean() ? 0.5 : -0.5);
		footZ = 2 + (width % 2 == 0 ? 0 : random.nextBoolean() ? 0.5 : -0.5);
		stood = ground.top(TreeShape.floor(footX), TreeShape.floor(footZ));
		if (stood == Ground.NONE || stood > 1 || stood < -6) {
			return false;
		}

		// Half of them broke and are on their stumps yet, some lie by them and the others came up by the roots.
		double chance = random.nextDouble();
		boolean stump = chance < 0.7, propped = chance < 0.5, hollow = thick >= 2 && random.nextDouble() < 0.35;
		int high = propped ? 4 + random.nextInt(6) : 2 + random.nextInt(5);
		if (random.nextDouble() < 0.4) {
			limbAt = shape.between(0.55, 0.85);
			limbLift = shape.between(2.5, 6);
		}
		stumpWide = thick;
		stumpTop = propped ? high : Double.NaN;
		Pose pose = choose(length, thick, thin, stump, propped);
		if (pose == null && propped) {
			propped = false;
			stumpTop = Double.NaN;
			pose = choose(length, thick, thin, true, false);
		}
		if (pose == null) {
			return false;
		}
		gap = pose.gap;

		log(pose, thick, thin, hollow);
		if (whole() < 30) {
			return false;
		}
		if (stump) {
			stump(high, pose.alongX, pose.alongZ, propped);
		}
		return true;
	}

	/** Looks all round for ways that it may lie, and takes one that has room under it sooner than one that has not. */
	@Nullable
	private Pose choose(double length, double thick, double thin, boolean stump, boolean propped) {
		List<Pose> all = new ArrayList<>(), clear = new ArrayList<>();
		double turn = shape.between(0, dev.microvoxel.MathCompat.TAU);
		int ways = 12;
		for (int way = 0; way < ways; way++) {
			double towards = turn + dev.microvoxel.MathCompat.TAU * way / ways + shape.between(-0.2, 0.2), alongX = Math.cos(towards), alongZ = Math.sin(towards);
			// On the stump, past it, or about where the tree was.
			double back = propped ? thick * 0.4 : stump ? -thick - shape.between(2, 7) : length * shape.between(0.3, 0.7);
			double aside = propped ? 0 : shape.between(-2.5, 2.5);
			Pose pose = rest(footX - alongX * back - alongZ * aside, footZ - alongZ * back + alongX * aside, alongX, alongZ, length, thick, thin);
			// One that is at the foot of a cliff is not the tree that stood at the top of it.
			if (pose != null && Math.abs(pose.from - thick - stood) <= APART) {
				all.add(pose);
				if (pose.gap >= CLEAR) {
					clear.add(pose);
				}
			}
		}
		if (all.isEmpty()) {
			return null;
		}
		List<Pose> from = !clear.isEmpty() && random.nextDouble() < 0.8 ? clear : all;
		return from.get(random.nextInt(from.size()));
	}

	/** How high whatever a log would be on is: the ground, or the stump if it is on that. */
	private int under(double x, double z) {
		int top = ground.top(TreeShape.floor(x), TreeShape.floor(z));
		if (top != Ground.NONE && stumpTop == stumpTop && Math.hypot(x - footX, z - footZ) <= stumpWide) {
			return Math.max(top, (int) stumpTop);
		}
		return top;
	}

	/**
	 * How a log lies that starts at a place and goes a way from there, if it may.
	 *
	 * <p>Along it, how high its middle would have to be at the least for it to be clear of the ground there is a
	 * line that goes up and down. A stiff log is on the hull of that, on the stretch of it that its weight is
	 * over.
	 */
	@Nullable
	private Pose rest(double x, double z, double alongX, double alongZ, double length, double thick, double thin) {
		int count = (int) Math.ceil(length * 2);
		double[] needed = new double[count + 1], bare = new double[count + 1];
		int[] hull = new int[count + 1];
		double weight = 0, middle = 0;
		for (int i = 0; i <= count; i++) {
			double radius = thick + (thin - thick) * i / count;
			weight += radius * radius;
			middle += i * radius * radius;
		}
		middle /= weight;
		double endX = x + alongX * length, endZ = z + alongZ * length, reach = thick + 1;
		int lastX = TreeShape.floor(Math.max(x, endX) + reach), lastZ = TreeShape.floor(Math.max(z, endZ) + reach);
		double lean = 0, from = 0, rise = 0;
		// More than once, as one that leans is higher from top to bottom than one that is level: until it is found
		// to lean as it was taken to.
		for (int pass = 0;; pass++) {
			double stretch = Math.sqrt(1 + lean * lean), taken = lean;
			Arrays.fill(bare, Double.NaN);
			Arrays.fill(needed, Double.NaN);
			// By the columns of cells that it is over, each at its middle, as that is how it is made of cells.
			for (int cellZ = TreeShape.floor(Math.min(z, endZ) - reach); cellZ <= lastZ; cellZ++) {
				for (int cellX = TreeShape.floor(Math.min(x, endX) - reach); cellX <= lastX; cellX++) {
					double offX = cellX + 0.5 - x, offZ = cellZ + 0.5 - z, along = offX * alongX + offZ * alongZ, side = offZ * alongX - offX * alongZ;
					double radius = thick + (thin - thick) * dev.microvoxel.MathCompat.clamp(along / length, 0, 1), high = radius * radius - side * side;
					if (along < -0.25 || along > length + 0.25 || high < 0) {
						continue;
					}
					int top = under(cellX + 0.5, cellZ + 0.5);
					if (top == Ground.NONE) {
						return null;
					}
					// The edge of it is so thin that there may be no cell of it in a column, and it is not on that.
					if (high < 0.25) {
						continue;
					}
					int i = dev.microvoxel.MathCompat.clamp(Math.round(along * count / length), 0, count);
					double least = top + stretch * Math.sqrt(high), cut = Math.abs(lean) * radius;
					if (!(bare[i] >= least)) {
						bare[i] = least;
					}
					// Nor is it on what is under the very end of it: a log that leans is cut across and not straight
					// down, and its underside stops short of its lower end.
					if (along >= cut && along <= length - cut && !(needed[i] >= least)) {
						needed[i] = least;
					}
				}
			}
			int size = 0;
			for (int i = 0; i <= count; i++) {
				if (limbAt >= 0 && Math.abs(i - limbAt * count) <= 1) {
					double along = length * i / count, held = under(x + alongX * along, z + alongZ * along) + limbLift + thick + (thin - thick) * i / count;
					if (!(needed[i] >= held)) {
						needed[i] = held;
					}
				}
				if (needed[i] != needed[i]) {
					continue;
				}
				while (size >= 2) {
					int before = hull[size - 2], last = hull[size - 1];
					if ((needed[last] - needed[before]) * (i - before) > (needed[i] - needed[before]) * (last - before)) {
						break;
					}
					size--;
				}
				hull[size++] = i;
			}
			if (size < 2) {
				return null;
			}
			int edge = 0;
			while (edge < size - 2 && hull[edge + 1] < middle) {
				edge++;
			}
			rise = (needed[hull[edge + 1]] - needed[hull[edge]]) / (hull[edge + 1] - hull[edge]);
			from = needed[hull[edge]] - rise * hull[edge];
			lean = rise * count / length;
			if (Math.abs(lean - taken) < 0.04) {
				break;
			}
			// It is on the brink of something, and would go over.
			if (pass == 5) {
				return null;
			}
		}

		double most = 0;
		int first = -1, last = -1;
		for (int i = 0; i <= count; i++) {
			double at = from + rise * i;
			if (bare[i] == bare[i]) {
				most = Math.max(most, at - bare[i]);
			}
			if (at - needed[i] <= 0.6) {
				first = first < 0 ? i : first;
				last = i;
			}
		}
		// One that is on a single place, with both its ends in the air, would not have come to rest so.
		if (Math.abs(lean) > STEEPEST || most > HIGHEST || last - first < count * 0.4) {
			return null;
		}
		// Into what it is on by a little: the lowest cell of it there is the one that is on the ground, and not
		// the one over that.
		from -= 0.35;
		return new Pose(x, z, alongX, alongZ, length, from, from + rise * count, most);
	}

	private void log(Pose pose, double thick, double thin, boolean hollow) {
		double rise = pose.to - pose.from, far = Math.hypot(pose.length, rise), level = pose.length / far, up = rise / far;
		// Along it, to its side, and out of the top of it.
		double alongX = pose.alongX * level, alongZ = pose.alongZ * level;
		double sideX = -pose.alongZ, sideZ = pose.alongX;
		double overX = -pose.alongX * up, overZ = -pose.alongZ * up;
		double endX = pose.x + pose.alongX * pose.length, endZ = pose.z + pose.alongZ * pose.length;
		double roughFrom = shape.between(0.4, 1.8), roughTo = shape.between(0.4, 1.8), reach = thick + 3;
		int lastX = TreeShape.floor(Math.max(pose.x, endX) + reach), lastY = TreeShape.floor(Math.max(pose.from, pose.to) + reach),
				lastZ = TreeShape.floor(Math.max(pose.z, endZ) + reach);
		for (int y = TreeShape.floor(Math.min(pose.from, pose.to) - reach); y <= lastY; y++) {
			for (int z = TreeShape.floor(Math.min(pose.z, endZ) - reach); z <= lastZ; z++) {
				for (int x = TreeShape.floor(Math.min(pose.x, endX) - reach); x <= lastX; x++) {
					double offX = x + 0.5 - pose.x, offY = y + 0.5 - pose.from, offZ = z + 0.5 - pose.z;
					double along = offX * alongX + offY * up + offZ * alongZ;
					double side = offX * sideX + offZ * sideZ, over = offX * overX + offY * level + offZ * overZ;
					double radius = thick + (thin - thick) * dev.microvoxel.MathCompat.clamp(along / far, 0, 1), away = side * side + over * over;
					if (away > radius * radius || hollow && radius > 1.25 && away < (radius - 1.25) * (radius - 1.25)) {
						continue;
					}
					// It broke, and no two of its fibres at the same place. They go on past where it is on the ground
					// at an end, and do not stop short of there.
					int fibre = (int) Math.round(side), other = (int) Math.round(over);
					if (along >= -shape.ragged(fibre, 77, other) * roughFrom && along <= far + shape.ragged(fibre, 78, other) * roughTo) {
						shape.cell(x, y, z, false);
					}
				}
			}
		}

		// What is left of its limbs, on the sides of it that are not on the ground.
		for (int stub = random.nextInt(3); stub > 0; stub--) {
			double at = shape.between(0.2, 0.9) * far, about = shape.between(-1.3, 1.3), on = shape.between(0, 0.6), out = shape.between(2, 5);
			double radius = thick + (thin - thick) * at / far, turnSide = Math.sin(about), turnOver = Math.cos(about);
			double wayX = sideX * turnSide + overX * turnOver + alongX * on, wayY = level * turnOver + up * on, wayZ = sideZ * turnSide + overZ * turnOver + alongZ * on;
			double startX = pose.x + alongX * at, startY = pose.from + up * at, startZ = pose.z + alongZ * at;
			shape.limb(startX + wayX * (radius - 1), startY + wayY * (radius - 1), startZ + wayZ * (radius - 1), shape.between(0.6, 0.85),
					startX + wayX * (radius + out), startY + wayY * (radius + out), startZ + wayZ * (radius + out), 0.5, false);
		}
		if (limbAt >= 0) {
			// The limbs that are under it go to the ground, to either side, whether it is they that hold it or not.
			double at = limbAt * far, startX = pose.x + alongX * at, startY = pose.from + up * at, startZ = pose.z + alongZ * at;
			double radius = thick + (thin - thick) * limbAt;
			for (int leg = -1; leg <= 1; leg += 2) {
				double aside = leg * (radius * 0.5 + shape.between(0.8, 3)), on = shape.between(-2, 3);
				double toX = startX + sideX * aside + pose.alongX * on, toZ = startZ + sideZ * aside + pose.alongZ * on;
				int top = ground.top(TreeShape.floor(toX), TreeShape.floor(toZ));
				if (top != Ground.NONE && top < startY && (leg < 0 || random.nextDouble() < 0.7)) {
					shape.limb(startX, startY, startZ, shape.between(0.65, 0.85), toX, top - 0.5, toZ, 0.55, false);
				}
			}
		}
	}

	/**
	 * Takes away what of the log would be in the ground and what is no longer of a piece with the most of it.
	 *
	 * @return how many cells it is
	 */
	private int whole() {
		LongOpenHashSet cells = new LongOpenHashSet();
		for (Long2LongMap.Entry entry : shape.wood().long2LongEntrySet()) {
			long block = entry.getLongKey();
			for (int cell = 0; cell < 64; cell++) {
				if ((entry.getLongValue() >>> cell & 1) != 0) {
					int x = TreeShape.blockX(block) * 4 + (cell & 3), y = TreeShape.blockY(block) * 4 + (cell >> 4), z = TreeShape.blockZ(block) * 4 + (cell >> 2 & 3);
					int top = ground.top(x, z);
					if (top != Ground.NONE && y >= top) {
						cells.add(pack(x, y, z));
					}
				}
			}
		}
		LongOpenHashSet most = new LongOpenHashSet();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		while (cells.size() > most.size()) {
			LongOpenHashSet piece = new LongOpenHashSet();
			long start = cells.iterator().nextLong();
			cells.remove(start);
			piece.add(start);
			queue.enqueue(start);
			while (!queue.isEmpty()) {
				long cell = queue.dequeueLong();
				for (long step : new long[] { 1, 1L << 12, 1L << 24 }) {
					for (long next : new long[] { cell - step, cell + step }) {
						if (cells.remove(next)) {
							piece.add(next);
							queue.enqueue(next);
						}
					}
				}
			}
			if (piece.size() > most.size()) {
				most = piece;
			}
		}
		shape.wood().clear();
		for (long cell : most) {
			shape.cell((int) (cell & 4095) - OFFSET, (int) (cell >> 24 & 4095) - OFFSET, (int) (cell >> 12 & 4095) - OFFSET, false);
		}
		return most.size();
	}

	private static long pack(int x, int y, int z) {
		return x + OFFSET | (long) (z + OFFSET) << 12 | (long) (y + OFFSET) << 24;
	}

	/**
	 * What is left standing where the tree broke.
	 *
	 * @param high    how high it is
	 * @param awayX   which way the tree went
	 * @param propped whether the log is on it yet
	 */
	private void stump(int high, double awayX, double awayZ, boolean propped) {
		for (int z = TreeShape.floor(footZ - stumpWide); z <= TreeShape.floor(footZ + stumpWide); z++) {
			for (int x = TreeShape.floor(footX - stumpWide); x <= TreeShape.floor(footX + stumpWide); x++) {
				double offX = x + 0.5 - footX, offZ = z + 0.5 - footZ;
				if (offX * offX + offZ * offZ > stumpWide * stumpWide) {
					continue;
				}
				// It tore last at the side that the tree went from, which stands up in splinters. Under the log it is
				// as high as the log lets it be.
				double behind = -(offX * awayX + offZ * awayZ) / stumpWide, ragged = shape.ragged(x, 79, z);
				int top = high + (behind > 0.25 ? (int) (ragged * 4 * behind + 0.5) : propped ? 0 : (int) (ragged * 2.5));
				for (int y = -TreeShape.UNDER; y < top; y++) {
					shape.cell(x, y, z, true);
				}
			}
		}
	}
}
