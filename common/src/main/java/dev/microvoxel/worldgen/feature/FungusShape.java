package dev.microvoxel.worldgen.feature;

import dev.microvoxel.terrain.geometry.QuarterMask;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * The shape of one of the nether's huge fungi, in quarter cells about the block that it grows from, whose cells
 * are those from 0 to 3 on each axis.
 *
 * <p>A stem rises from roots that spread over the ground and down into it, narrowing as it goes, and bends as a
 * tree's trunk does: it may lean, start upright and kink, sweep up from aside, bow, or snake. Its cap sits on it
 * tilted the way its top goes. A crimson fungus has a bell for a cap whose rim flares out like a skirt, with
 * lights set in it underneath and vines hanging from the rim. A warped fungus's stem twists about itself besides,
 * and has two or three flat shelves one under another, each wider than the one over it and tilted as the stem is
 * where it leaves it, with lights under them. A giant is the same, larger.
 *
 * <p>The overworld's huge mushrooms grow the same way, from a round bulb in place of roots: a red one has a dome
 * for a cap, hollow underneath and curling in a little at its rim, and a brown one a wide flat cap, a little
 * higher in the middle.
 */
public final class FungusShape {
	/** The cells of each block, by {@link TreeShape#block}; a block is of one of these, see {@link #resolve}. */
	public final Long2LongOpenHashMap stem = new Long2LongOpenHashMap(), cap = new Long2LongOpenHashMap(), lights = new Long2LongOpenHashMap();
	/** The blocks of the rim of a cap that vines hang from, by {@link TreeShape#block}. */
	public final LongArrayList vines = new LongArrayList();

	private FungusShape() {
	}

	/** @param height how many blocks the stem rises, as vanilla's fungus would be tall */
	public static FungusShape crimson(RandomSource random, int height, boolean giant) {
		FungusShape shape = new FungusShape();
		double k = giant ? height / 9.0 : 1;
		int depth = giant ? 4 * (7 + random.nextInt(4)) : 4 * Math.min(4 + random.nextInt(1 + height / 4), height);
		double radius = giant ? 22 + random.nextInt(8) : 10 + random.nextInt(3) + (depth > 24 ? 2 : 0);
		int thick = giant ? 4 : 3;
		Line line = new Line(random, 4 * (height + 1) - thick, giant, 0);
		shape.stem(random, line, 2.4 * k * (giant ? 1.2 : 1), 1.7 * k, 2.6 * k, 6 * k, true);
		int top = line.top + thick;
		Tilt tilt = line.tilt(line.top, 0.75);
		Bell bell = new Bell(line.x(line.top), line.z(line.top), top, depth, radius, thick, random);
		int reach = Mth.ceil(radius * 1.1) + 1;
		fill(shape.cap, tilt, bell.x - reach, top - Mth.ceil(depth * 1.12), bell.z - reach, bell.x + reach, top, bell.z + reach, bell::inside);
		int pearls = giant ? 8 + random.nextInt(6) : 2 + random.nextInt(3);
		double[] at = new double[3];
		for (int i = 0; i < pearls; i++) {
			double angle = random.nextDouble() * Math.PI * 2, y = top - (0.3 + 0.5 * random.nextDouble()) * depth;
			double inner = bell.radius(y + thick, angle) - thick;
			if (inner < 2) continue;
			tilt.world(bell.x + (inner - 0.5) * Math.cos(angle), y, bell.z + (inner - 0.5) * Math.sin(angle), at);
			shape.light(at[0], at[1], at[2], giant ? 2.4 : 1.7);
		}
		shape.resolve();
		shape.rims(random, giant ? 12 : 3 + random.nextInt(3), tilt, top - depth / 2.0);
		return shape;
	}

	public static FungusShape warped(RandomSource random, int height, boolean giant) {
		FungusShape shape = new FungusShape();
		double k = giant ? height / 9.0 : 1;
		// It twists about itself, by most of a turn, as well as bending.
		Line line = new Line(random, 4 * (height + 1) - 2, giant, (giant ? 2 : 0.8) + 0.05 * height);
		shape.stem(random, line, 2.4 * k * (giant ? 1.2 : 1), 1.7 * k, 2.6 * k, 6 * k, true);
		int top = line.top + 2;
		int tiers = giant ? 3 + random.nextInt(2) : 2 + random.nextInt(2);
		double radius = giant ? 13 + random.nextInt(3) : 6 + random.nextInt(3), widening = giant ? 7 : 3 + random.nextInt(2);
		int spacing = giant ? 14 + random.nextInt(5) : 7 + random.nextInt(3);
		double[] at = new double[3];
		for (int tier = 0; tier < tiers; tier++) {
			int y = top - tier * spacing;
			if (y < 8) break;
			int from = Math.min(y, line.top);
			Tilt tilt = line.tilt(from, 0.6);
			Shelf shelf = new Shelf(line.x(from), line.z(from), y, radius + tier * widening, giant ? 7 : 4, giant ? 4 : 2, random);
			int reach = Mth.ceil(shelf.radius * 1.1) + 1;
			fill(shape.cap, tilt, shelf.x - reach, Mth.floor(y - shelf.droop - shelf.thick) - 1, shelf.z - reach, shelf.x + reach, y, shelf.z + reach, shelf::inside);
			// Lights hang under each shelf but the lowest, over the next.
			if (tier < tiers - 1) {
				int lights = giant ? 3 + random.nextInt(3) : 1 + random.nextInt(2);
				for (int i = 0; i < lights; i++) {
					double angle = random.nextDouble() * Math.PI * 2, d = shelf.radius * (0.3 + 0.45 * random.nextDouble());
					tilt.world(shelf.x + d * Math.cos(angle), shelf.bottom(d) - 0.5, shelf.z + d * Math.sin(angle), at);
					shape.light(at[0], at[1], at[2], giant ? 2.4 : 1.7);
				}
			}
		}
		shape.resolve();
		return shape;
	}

	/** @param height how many blocks the stem rises, as vanilla's mushroom would be tall */
	static FungusShape red(RandomSource random, int height) {
		FungusShape shape = new FungusShape();
		int thick = 3;
		Line line = new Line(random, 4 * (height + 1) - thick, false, 0);
		shape.stem(random, line, 2.1, 1.6, 1.6, 5, false);
		int top = line.top + thick;
		Dome dome = new Dome(line.x(line.top), line.z(line.top), top, 10 + random.nextInt(3), thick, random);
		int reach = Mth.ceil(dome.radius * 1.1) + 1;
		fill(shape.cap, line.tilt(line.top, 0.75), dome.x - reach, top - Mth.ceil(dome.height * 1.3), dome.z - reach, dome.x + reach, top, dome.z + reach,
				dome::inside);
		shape.resolve();
		return shape;
	}

	static FungusShape brown(RandomSource random, int height) {
		FungusShape shape = new FungusShape();
		Line line = new Line(random, 4 * (height + 1) - 2, false, 0);
		shape.stem(random, line, 2.3, 1.8, 1.4, 5, false);
		int top = line.top + 2;
		Shelf shelf = new Shelf(line.x(line.top), line.z(line.top), top, 13 + random.nextInt(3), 3.5, 2.5, random);
		int reach = Mth.ceil(shelf.radius * 1.1) + 1;
		fill(shape.cap, line.tilt(line.top, 0.6), shelf.x - reach, Mth.floor(top - shelf.droop - shelf.thick) - 1, shelf.z - reach, shelf.x + reach, top,
				shelf.z + reach, shelf::inside);
		shape.resolve();
		return shape;
	}

	/**
	 * The stem: its foot layer by layer, from a block down in the ground up to where its roots no longer stand
	 * out from it, and all of it as rounds along its line.
	 *
	 * @param base   how thick it is at the ground, and {@code narrow} at its top
	 * @param flare  how much wider still its foot is, and {@code flareHeight} how far up that goes
	 * @param roots  whether its foot is of roots that spread out from it, or a round bulb
	 */
	private void stem(RandomSource random, Line line, double base, double narrow, double flare, double flareHeight, boolean roots) {
		int lobes = 4 + random.nextInt(3);
		double phase = random.nextDouble() * Math.PI * 2;
		for (int y = -4; y < flareHeight; y++) {
			double up = Math.max(y, 0) / flareHeight;
			double r = radius(line, y, base, narrow), f = flare * (roots ? Mth.square(1 - up) : Math.sqrt(1 - up * up));
			double x = line.x(y), z = line.z(y), reach = r + f;
			for (int qx = Mth.floor(x - reach); qx <= Mth.floor(x + reach); qx++) {
				for (int qz = Mth.floor(z - reach); qz <= Mth.floor(z + reach); qz++) {
					double dx = qx + 0.5 - x, dz = qz + 0.5 - z, d2 = dx * dx + dz * dz;
					if (d2 >= reach * reach) continue;
					// The roots stand out from it as buttresses.
					double limit = roots ? r + f * (0.45 + 0.55 * Math.cos(lobes * Math.atan2(dz, dx) + phase)) : reach;
					if (d2 < limit * limit) add(stem, qx, y, qz);
				}
			}
		}
		for (int y = 0; y < line.top; y += 2) {
			int next = Math.min(y + 2, line.top);
			round(stem, line.x(y), y, line.z(y), radius(line, y, base, narrow), line.x(next), next, line.z(next), radius(line, next, base, narrow));
		}
	}

	private static double radius(Line line, int y, double base, double narrow) {
		return narrow + (base - narrow) * (1 - Math.max(y, 0) / (double) line.top);
	}

	/** A round from one place to another, thinning or thickening from the one to the other. */
	private static void round(Long2LongOpenHashMap blocks, double fromX, double fromY, double fromZ, double fromRadius, double toX, double toY, double toZ,
			double toRadius) {
		double reach = Math.max(fromRadius, toRadius);
		double alongX = toX - fromX, alongY = toY - fromY, alongZ = toZ - fromZ, length = alongX * alongX + alongY * alongY + alongZ * alongZ;
		int endX = Mth.floor(Math.max(fromX, toX) + reach), endY = Mth.floor(Math.max(fromY, toY) + reach), endZ = Mth.floor(Math.max(fromZ, toZ) + reach);
		for (int y = Mth.floor(Math.min(fromY, toY) - reach); y <= endY; y++) {
			for (int z = Mth.floor(Math.min(fromZ, toZ) - reach); z <= endZ; z++) {
				for (int x = Mth.floor(Math.min(fromX, toX) - reach); x <= endX; x++) {
					double offX = x + 0.5 - fromX, offY = y + 0.5 - fromY, offZ = z + 0.5 - fromZ;
					double along = length == 0 ? 0 : Math.clamp((offX * alongX + offY * alongY + offZ * alongZ) / length, 0, 1);
					double awayX = offX - along * alongX, awayY = offY - along * alongY, awayZ = offZ - along * alongZ;
					double radius = fromRadius + along * (toRadius - fromRadius);
					if (awayX * awayX + awayY * awayY + awayZ * awayZ < radius * radius) add(blocks, x, y, z);
				}
			}
		}
	}

	/**
	 * The cells of something tilted, which would be between two corners if it stood upright, and is wherever a
	 * test has it be, of where a place would be were it upright.
	 */
	private static void fill(Long2LongOpenHashMap blocks, Tilt tilt, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
			Inside inside) {
		double[] at = new double[3];
		double lowX = Double.MAX_VALUE, lowY = Double.MAX_VALUE, lowZ = Double.MAX_VALUE;
		double highX = -Double.MAX_VALUE, highY = -Double.MAX_VALUE, highZ = -Double.MAX_VALUE;
		for (int corner = 0; corner < 8; corner++) {
			tilt.world((corner & 1) == 0 ? minX : maxX, (corner & 2) == 0 ? minY : maxY, (corner & 4) == 0 ? minZ : maxZ, at);
			lowX = Math.min(lowX, at[0]);
			lowY = Math.min(lowY, at[1]);
			lowZ = Math.min(lowZ, at[2]);
			highX = Math.max(highX, at[0]);
			highY = Math.max(highY, at[1]);
			highZ = Math.max(highZ, at[2]);
		}
		for (int qy = Mth.floor(lowY); qy <= Mth.floor(highY); qy++) {
			for (int qx = Mth.floor(lowX); qx <= Mth.floor(highX); qx++) {
				for (int qz = Mth.floor(lowZ); qz <= Mth.floor(highZ); qz++) {
					tilt.upright(qx + 0.5, qy + 0.5, qz + 0.5, at);
					if (inside.at(at[0], at[1], at[2])) add(blocks, qx, qy, qz);
				}
			}
		}
	}

	/** A light about some place, round, in the one block that place is in. */
	private void light(double x, double y, double z, double radius) {
		int bx = Mth.floor(x) >> 2, by = Mth.floor(y) >> 2, bz = Mth.floor(z) >> 2;
		long cells = 0;
		for (int i = 0; i < 64; i++) {
			int qx = i & 3, qz = i >> 2 & 3, qy = i >> 4;
			double dx = bx * 4 + qx + 0.5 - x, dy = by * 4 + qy + 0.5 - y, dz = bz * 4 + qz + 0.5 - z;
			if (dx * dx + dy * dy + dz * dz < radius * radius) cells |= 1L << QuarterMask.index(qx, qy, qz);
		}
		if (cells != 0) lights.merge(TreeShape.block(bx, by, bz), cells, (a, b) -> a | b);
	}

	/**
	 * Has each block one material. A light takes the block it is in with what else is there, and the stem gives
	 * the cap the blocks that are more cap than stem, where it goes up into it.
	 */
	private void resolve() {
		for (Long2LongMap.Entry entry : lights.long2LongEntrySet()) {
			long block = entry.getLongKey();
			entry.setValue(entry.getLongValue() | cap.remove(block) | stem.remove(block));
		}
		var it = stem.long2LongEntrySet().iterator();
		while (it.hasNext()) {
			Long2LongMap.Entry entry = it.next();
			long cells = cap.get(entry.getLongKey());
			if (cells != 0 && Long.bitCount(cells) >= Long.bitCount(entry.getLongValue())) {
				cap.put(entry.getLongKey(), cells | entry.getLongValue());
				it.remove();
			} else if (cells != 0) {
				entry.setValue(cells | entry.getLongValue());
				cap.remove(entry.getLongKey());
			}
		}
	}

	/**
	 * Picks blocks of the rim that vines hang from: those no higher than {@code highest}, as the cap would stand
	 * upright, that the cap comes down near the bottom of, with nothing of it under them, which are made flat
	 * underneath for a vine to hold to.
	 */
	private void rims(RandomSource random, int count, Tilt tilt, double highest) {
		LongArrayList candidates = new LongArrayList();
		double[] at = new double[3];
		for (Long2LongMap.Entry entry : cap.long2LongEntrySet()) {
			long block = entry.getLongKey();
			int x = TreeShape.blockX(block), y = TreeShape.blockY(block), z = TreeShape.blockZ(block);
			long below = TreeShape.block(x, y - 1, z);
			tilt.upright(x * 4 + 2, y * 4 + 2, z * 4 + 2, at);
			if (at[1] <= highest && Long.bitCount(entry.getLongValue() & 0xFFFFFFFFL) >= 4 && !cap.containsKey(below) && !stem.containsKey(below)
					&& !lights.containsKey(below)) {
				candidates.add(block);
			}
		}
		for (int i = 0; i < count && !candidates.isEmpty(); i++) {
			long block = candidates.removeLong(random.nextInt(candidates.size()));
			cap.put(block, cap.get(block) | 0xFFFFL);
			vines.add(block);
		}
	}

	private static void add(Long2LongOpenHashMap blocks, int qx, int qy, int qz) {
		blocks.merge(TreeShape.block(qx >> 2, qy >> 2, qz >> 2), 1L << QuarterMask.index(qx & 3, qy & 3, qz & 3), (a, b) -> a | b);
	}

	/** How a stem leaves the upright, as {@link TreeShape}'s trunks do. */
	private enum Bend { STRAIGHT, SLIGHT, LEAN, KINK, SWEEP, BOW, SNAKE }

	/** The line of a stem, through the middles of its layers from a block down in the ground up to its top. */
	private static final class Line {
		/** How high it rises, which is less for one that goes far aside. */
		final int top;
		private final double[] x, z;

		/**
		 * @param height how high it would rise if it were upright
		 * @param twist  how far it winds about its line, for one that twists
		 */
		Line(RandomSource random, int height, boolean giant, double twist) {
			double chance = random.nextDouble();
			Bend bend = chance < 0.15 ? Bend.STRAIGHT : chance < 0.4 ? Bend.SLIGHT : Bend.values()[2 + random.nextInt(5)];
			double far = switch (bend) {
				case STRAIGHT -> 0.04 * random.nextDouble();
				case SLIGHT -> 0.05 + 0.11 * random.nextDouble();
				case LEAN -> 0.28 + 0.27 * random.nextDouble();
				case KINK -> 0.35 + 0.35 * random.nextDouble();
				case SWEEP -> 0.18 + 0.2 * random.nextDouble();
				case BOW -> 0.15 + 0.15 * random.nextDouble();
				case SNAKE -> 0.12 + 0.1 * random.nextDouble();
			} * (bend.ordinal() >= 2 && random.nextDouble() < 0.15 ? 1.35 : 1);
			// No further than keeps it and its cap within the chunks it may be put in.
			double lean = Math.min(giant ? 26 : 22, far * height);
			double towards = random.nextDouble() * Math.PI * 2, kink = 0.25 + 0.25 * random.nextDouble();
			// One that goes far to the side does not go as far up.
			top = (int) Math.round(height * Math.sqrt(1 - Math.min(0.6, lean * lean / ((double) height * height) * 0.5)));
			double start = random.nextDouble() * Math.PI * 2, turns = (0.6 + 0.5 * random.nextDouble()) * Math.PI * 2 * (random.nextBoolean() ? 1 : -1);
			x = new double[top + 5];
			z = new double[top + 5];
			for (int y = -4; y <= top; y++) {
				double t = Math.max(y, 0) / (double) top, a = start + turns * t;
				double out = lean * switch (bend) {
					case STRAIGHT, SLIGHT -> Math.pow(t, 1.6);
					case LEAN -> 0.85 * t + 0.15 * t * t;
					case KINK -> t < kink ? 0.04 * t / kink : 0.04 + 0.96 * Math.pow((t - kink) / (1 - kink), 1.25);
					case SWEEP -> 1 - Math.pow(1 - t, 2.6);
					case BOW -> Math.sin(Math.PI * t);
					case SNAKE -> 0.6 * Math.sin(Math.PI * 2 * t) + 0.5 * t;
				};
				x[y + 4] = 2 + Math.cos(towards) * out + twist * (Math.cos(a) - Math.cos(start));
				z[y + 4] = 2 + Math.sin(towards) * out + twist * (Math.sin(a) - Math.sin(start));
			}
		}

		double x(int y) {
			return x[Math.clamp(y, -4, top) + 4];
		}

		double z(int y) {
			return z[Math.clamp(y, -4, top) + 4];
		}

		/** How what sits on the stem at a height is tilted: by a share of how far the stem is from upright there. */
		Tilt tilt(int y, double share) {
			int below = Math.max(y - 4, 0);
			double dx = x(y) - x(below), dz = z(y) - z(below);
			double angle = Math.min(0.6, share * Math.atan2(Math.sqrt(dx * dx + dz * dz), Math.max(y - below, 1)));
			return new Tilt(x(y), y, z(y), Math.atan2(dz, dx), angle);
		}
	}

	/** A tilt about a place, by an angle from the upright, towards a heading. */
	private static final class Tilt {
		private final double x, y, z, dirX, dirZ, cos, sin;

		Tilt(double x, double y, double z, double heading, double angle) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.dirX = Math.cos(heading);
			this.dirZ = Math.sin(heading);
			this.cos = Math.cos(angle);
			this.sin = Math.sin(angle);
		}

		/** Where a place of something upright is, once that is tilted. */
		void world(double px, double py, double pz, double[] at) {
			turn(px, py, pz, sin, at);
		}

		/** Where a place of something tilted would be, were that upright. */
		void upright(double px, double py, double pz, double[] at) {
			turn(px, py, pz, -sin, at);
		}

		private void turn(double px, double py, double pz, double sin, double[] at) {
			double ox = px - x, oy = py - y, oz = pz - z;
			double along = ox * dirX + oz * dirZ, side = oz * dirX - ox * dirZ;
			double turned = along * cos + oy * sin, up = oy * cos - along * sin;
			at[0] = x + turned * dirX - side * dirZ;
			at[1] = y + up;
			at[2] = z + turned * dirZ + side * dirX;
		}
	}

	/** Whether a place is in something, as that would stand upright. */
	@FunctionalInterface
	private interface Inside {
		boolean at(double x, double y, double z);
	}

	/** The cap of a crimson fungus: round on top, wider below, flaring at the rim, and open underneath. */
	private static final class Bell {
		final double x, z;
		private final int top, depth, thick;
		private final double radius, dome, scallops, phase, wobble;

		Bell(double x, double z, int top, int depth, double radius, int thick, RandomSource random) {
			this.x = x;
			this.z = z;
			this.top = top;
			this.depth = depth;
			this.radius = radius;
			this.thick = thick;
			this.dome = radius * 0.78;
			this.scallops = 5 + random.nextInt(4);
			this.phase = random.nextDouble() * Math.PI * 2;
			this.wobble = random.nextDouble() * Math.PI * 2;
		}

		/** How far out the cap is at a height, in a direction, or less than nothing where it is not. */
		double radius(double y, double angle) {
			double t = (top - y) / depth;
			// The rim hangs lower in some places than in others.
			if (t < 0 || t > 1 + 0.12 * Math.cos(scallops * angle + phase)) return -1;
			double r = t < 0.45 ? dome * Math.sqrt(1 - Mth.square(1 - t / 0.45)) : dome + (radius - dome) * Mth.square((t - 0.45) / 0.55);
			return r * (1 + 0.05 * Math.cos(3 * angle + wobble));
		}

		boolean inside(double x, double y, double z) {
			double dx = x - this.x, dz = z - this.z, d = Math.sqrt(dx * dx + dz * dz), angle = Math.atan2(dz, dx);
			return d < radius(y, angle) && !(d < radius(y + thick, angle) - thick);
		}
	}

	/** The cap of a red mushroom: half of a round, a little flattened, hollow, and curling in a little at its rim. */
	private static final class Dome {
		final double x, z, radius, height;
		private final int top, thick;
		private final double wobble, rim, scallops, phase;

		Dome(double x, double z, int top, double radius, int thick, RandomSource random) {
			this.x = x;
			this.z = z;
			this.top = top;
			this.radius = radius;
			this.height = radius * (0.75 + 0.1 * random.nextDouble());
			this.thick = thick;
			this.wobble = random.nextDouble() * Math.PI * 2;
			this.rim = 0.15 + 0.1 * random.nextDouble();
			this.scallops = 4 + random.nextInt(3);
			this.phase = random.nextDouble() * Math.PI * 2;
		}

		boolean inside(double x, double y, double z) {
			double dx = x - this.x, dz = z - this.z, angle = Math.atan2(dz, dx);
			double middle = top - height, up = y - middle;
			// It comes down a little below its widest, unevenly.
			if (up < -height * (rim + 0.05 * Math.cos(scallops * angle + phase))) return false;
			double r = radius * (1 + 0.04 * Math.cos(3 * angle + wobble)), d2 = (dx * dx + dz * dz);
			return d2 / (r * r) + up * up / (height * height) < 1
					&& !(d2 / Mth.square(r - thick) + up * up / Mth.square(height - thick) < 1);
		}
	}

	/** A shelf of a warped fungus: flat, thick in the middle and thin at the edge, which droops a little. */
	private static final class Shelf {
		final double x, z, radius, thick, droop;
		private final int top;
		private final double lobes, phase;

		Shelf(double x, double z, int top, double radius, double thick, double droop, RandomSource random) {
			this.x = x;
			this.z = z;
			this.top = top;
			this.radius = radius;
			this.thick = thick;
			this.droop = droop;
			this.lobes = 4 + random.nextInt(3);
			this.phase = random.nextDouble() * Math.PI * 2;
		}

		/** How high the top of the shelf is, some way out from its middle. */
		double surface(double d) {
			return top - droop * Mth.square(d / radius);
		}

		/** How low its underside is there. */
		double bottom(double d) {
			return surface(d) - 1.5 - (thick - 1.5) * (1 - Mth.square(d / radius));
		}

		boolean inside(double x, double y, double z) {
			double dx = x - this.x, dz = z - this.z, d = Math.sqrt(dx * dx + dz * dz);
			if (d >= radius * (1 + 0.08 * Math.cos(lobes * Math.atan2(dz, dx) + phase))) return false;
			double e = Math.min(d, radius);
			return y < surface(e) && y > bottom(e);
		}
	}
}
