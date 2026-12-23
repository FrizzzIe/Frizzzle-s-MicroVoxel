package dev.microvoxel.worldgen.cave;

import java.util.Random;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.feature.TreeShape;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

/**
 * The shapes of what water leaves in a cave as it drips: the stone that hangs from the roof, the stone that stands
 * under it, the two grown into one, and the sheets that hang where the water has run along the roof before it fell.
 *
 * <p>Lengths are in quarter cells. Any number of shapes are grown into one, about a place whose block has the cells
 * 0 to 3 each way, and where two of them are in each other's way they are one stone, as they are in a cave. Each is
 * round a line that goes straight up, as the water falls: none of them leans.
 *
 * <p>What hangs is thin and what stands is thick. The water of a drip leaves a little stone where it hangs, all of
 * it at one place, and the rest where it lands, which is spread over the floor about there. So a stone that hangs
 * comes to a point, a long one where it has grown fast, and one that stands has a round top, and is as thick near
 * that as at its foot where it has grown evenly, or is a pile of plates where it has not.
 *
 * <p>Each is grown out of the rock that is there, which {@link Rock} tells of: where it is thickest it spreads, and
 * what of it would be short of an uneven roof or floor is carried on until it is at that.
 */
public final class DripstoneShape {
	/** What is rock already where shapes are grown, that they may be grown out of it. */
	@FunctionalInterface
	public interface Rock {
		boolean at(int x, int y, int z);
	}

	/** What a stone that hangs is like. */
	public enum Hang {
		/** As long as a few times its width, and no thinner sooner than it is shorter. */
		CONE(4, 7),
		/** Thick only at the roof, and most of it a needle. */
		ICICLE(8, 14),
		/** Thicker a little under the roof than at it, and then quickly thin. */
		BULB(4, 6);

		/** How long one is for how thick it is at the roof, at the least and at the most. */
		final double least, most;

		Hang(double least, double most) {
			this.least = least;
			this.most = most;
		}
	}

	/** What a stone that stands is like. */
	public enum Stand {
		/** Thinner all the way up. */
		CONE(2.5, 5),
		/** As thick nearly all the way up as at the floor. */
		CANDLE(4, 9),
		/** A candle of plates, one on another, each broadest at its rim. */
		PLATES(4, 8),
		/** No higher than it is broad. */
		DOME(0.8, 1.5);

		/** How high one is for how thick it is at the floor, at the least and at the most. */
		final double least, most;

		Stand(double least, double most) {
			this.least = least;
			this.most = most;
		}
	}

	/** How much thicker than this a stone has to be to be longer one way than the other, as one is that has grown along a crack. */
	private static final double BLADE = 1.75;
	/** How thick a stone has to be to have ribs down it. */
	private static final double RIBBED = 5;
	/** How thick a stone has to be for its plates and swellings to be seen. */
	private static final double RINGED = 2.25;
	/** How deep the furrows between the ribs of a stone are, in cells, at the most. */
	private static final double FURROW = 1.75;
	/** How far a stone is carried on to rock that it is short of, in cells, for one that is as thin as can be. */
	private static final int SHORT = 3;
	/** The furthest that any is. */
	private static final int SHORTEST = 16;

	private final Rock rock;
	private final Long2LongOpenHashMap cells = new Long2LongOpenHashMap();
	/** The block that was last put into, and its cells, which are not among the others yet. */
	private long last = Long.MIN_VALUE, mask;

	public DripstoneShape(Rock rock) {
		this.rock = rock;
	}

	/** The quarter cells of each block that has any, by {@link TreeShape#block}. */
	public Long2LongMap cells() {
		if (last != Long.MIN_VALUE && mask != 0) {
			cells.put(last, mask);
		}
		return cells;
	}

	/**
	 * What a stone is like through, at any height.
	 *
	 * @param x     the middle
	 * @param cos   which way it is longest
	 * @param longer how many times longer it is that way than if it were round, and thinner the other way
	 * @param ribs  how many ribs go down it, or none
	 * @param deep  how deep the furrows between them are, of how thick it is
	 * @param turn  where round it the ribs are
	 */
	private record Cross(double x, double z, double cos, double sin, double longer, int ribs, double deep, double turn) {
		/**
		 * @param radius how thick it is at its thickest, as half of that
		 * @param along  which way the cracks of the rock go, as an angle
		 */
		static Cross of(Random random, int x, int z, double radius, double along) {
			// One of an even number of cells across is about a corner of a cell, and of an odd number about the middle of one.
			double middle = random.nextBoolean() ? 0.5 : 1;
			double blade = radius > BLADE && random.nextInt(3) != 0 ? 1 + random.nextDouble() * Math.min(0.3, (radius - BLADE) * 0.2) : 1;
			int ribs = radius >= RIBBED && random.nextInt(4) != 0 ? Math.max(4, (int) (radius * (0.6 + random.nextDouble() * 0.5))) : 0;
			return new Cross(x + middle, z + middle, Math.cos(along), Math.sin(along), blade, ribs, 0.08 + random.nextDouble() * 0.08, random.nextDouble() * Math.PI * 2);
		}
	}

	/**
	 * A stone that hangs from the roof.
	 *
	 * @param y      the highest cell under the roof
	 * @param length how far down it comes, in cells
	 * @param radius how thick it is at the roof, as half of that; half a cell for a straw
	 * @param along  which way the cracks of the rock go, as an angle, which a thick stone is longest along
	 */
	public void stalactite(long seed, Hang hang, int x, int y, int z, int length, double radius, double along) {
		Random random = new Random(seed);
		Cross cross = Cross.of(random, x, z, radius, along);
		double wave = 0.9 + random.nextDouble() * 1.2, phase = random.nextDouble() * 6, swell = radius >= RINGED && random.nextBoolean() ? Math.min(0.2, 0.5 / radius) : 0;
		for (int down = 0; down < length; down++) {
			double part = (down + 0.5) / length, taper = switch (hang) {
				case CONE -> Math.pow(1 - part, 1.15);
				case ICICLE -> 0.3 * (1 - part) + 0.7 * Math.pow(1 - part, 5);
				case BULB -> Math.pow(1 - part, 0.7) * (0.8 + 0.5 * Math.sin(Math.PI * Math.min(1, part * 2.4)));
			};
			double thick = radius * taper * (1 + swell * Math.sin(down / wave + phase)) + spread(radius, down);
			disc(cross, y - down, thick, down == 0 ? 1 : 0);
		}
	}

	/**
	 * A stone that stands on the floor.
	 *
	 * @param y      the lowest cell over the floor
	 * @param height how high it stands, in cells
	 * @param radius how thick it is at the floor, as half of that
	 */
	public void stalagmite(long seed, Stand stand, int x, int y, int z, int height, double radius, double along) {
		Random random = new Random(seed);
		Cross cross = Cross.of(random, x, z, radius, along);
		Plates plates = Plates.of(random, stand == Stand.PLATES ? radius : 0);
		// The top of it is round, over as much of it as it is thick there.
		double thin = stand == Stand.CANDLE || stand == Stand.PLATES ? 0.2 + random.nextDouble() * 0.2 : 0, cap = Math.min(0.5, radius * (1 - thin) / height);
		for (int up = 0; up < height; up++) {
			double part = (up + 0.5) / height, taper = switch (stand) {
				case CONE -> Math.pow(1 - part, 0.6);
				case CANDLE, PLATES -> (1 - thin * part) * (part > 1 - cap ? Math.sqrt(1 - square((part - (1 - cap)) / cap)) : 1);
				case DOME -> Math.sqrt(1 - part * part);
			};
			disc(cross, y + up, radius * taper * plates.at(up) + spread(radius, up), up == 0 ? -1 : 0);
		}
	}

	/**
	 * A stone that hangs and one that stands, grown into one.
	 *
	 * @param floor  the lowest cell over the floor
	 * @param roof   the highest cell under the roof
	 * @param radius how thick it is at the floor, as half of that
	 */
	public void column(long seed, int x, int floor, int roof, int z, double radius, double along) {
		Random random = new Random(seed);
		Cross cross = Cross.of(random, x, z, radius, along);
		Plates plates = Plates.of(random, random.nextInt(3) == 0 ? radius : 0);
		int height = roof - floor + 1;
		// Where the two met, which is nearer the roof: what stands grows the faster.
		double met = 0.45 + random.nextDouble() * 0.3, waist = Math.max(Math.min(radius, 0.75), radius * (0.3 + random.nextDouble() * 0.35));
		double above = Math.max(waist, radius * (0.6 + random.nextDouble() * 0.35)), bend = 1.4 + random.nextDouble() * 1.4;
		for (int up = 0; up < height; up++) {
			double part = (up + 0.5) / height, from = part < met ? (met - part) / met : (part - met) / (1 - met);
			double thick = waist + ((part < met ? radius : above) - waist) * Math.pow(from, bend);
			disc(cross, floor + up, thick * (part < met ? plates.at(up) : 1) + spread(radius, Math.min(up, height - 1 - up)), up == 0 ? -1 : up == height - 1 ? 1 : 0);
		}
	}

	/**
	 * A sheet that hangs from the roof along a line, as a curtain does, a cell thick.
	 *
	 * @param y      a cell under the roof at the middle of it
	 * @param along  which way the line goes, as an angle
	 * @param length how long the line is, in cells
	 * @param drop   how far down the sheet comes where it is longest, in cells
	 */
	public void curtain(long seed, int x, int y, int z, double along, int length, int drop) {
		Random random = new Random(seed);
		double cos = Math.cos(along), sin = Math.sin(along);
		// It does not hang straight: it folds, and comes down further at one end than at the other.
		double folds = 5 + random.nextDouble() * 6, aside = 0.6 + random.nextDouble() * 1.2, turn = random.nextDouble() * 6;
		double skew = 0.6 + random.nextDouble() * 1.2, ragged = 2 + random.nextDouble() * 3, tear = random.nextDouble() * 6;
		int beforeX = 0, beforeZ = 0;
		for (int step = 0; step <= length * 2; step++) {
			double at = step / 2.0 - length / 2.0, fold = aside * Math.sin(at / folds * Math.PI * 2 + turn);
			int cellX = floor(x + 0.5 + at * cos - fold * sin), cellZ = floor(z + 0.5 + at * sin + fold * cos);
			if (step > 0 && cellX == beforeX && cellZ == beforeZ) {
				continue;
			}
			double part = Math.pow((step + 0.5) / (length * 2 + 1), skew);
			int deep = (int) Math.round(drop * Math.pow(Math.sin(Math.PI * part), 0.7) * (0.75 + 0.25 * Math.sin(at / ragged + tear)));
			if (step > 0 && cellX != beforeX && cellZ != beforeZ) {
				// Side to side with the last of it, and not corner to corner.
				hang(cellX, y, beforeZ, deep);
			}
			hang(cellX, y, cellZ, deep);
			beforeX = cellX;
			beforeZ = cellZ;
		}
	}

	/** A cell's width of a sheet, from the roof down, wherever about a height the roof is. */
	private void hang(int x, int y, int z, int deep) {
		int top = y;
		if (rock.at(x, top, z)) {
			do {
				top--;
			} while (y - top <= SHORTEST && rock.at(x, top, z));
		} else {
			while (top - y < SHORTEST && !rock.at(x, top + 1, z)) {
				top++;
			}
		}
		if (Math.abs(top - y) >= SHORTEST) {
			return;
		}
		for (int down = 0; down < deep && !rock.at(x, top - down, z); down++) {
			set(x, top - down, z);
		}
	}

	/** The plates that a stone is a pile of. */
	private record Plates(double high, double broad, double first) {
		static Plates of(Random random, double radius) {
			return new Plates(3 + random.nextInt(4), radius >= RINGED ? Math.min(0.45, 1.5 / radius) : 0, random.nextDouble());
		}

		/** How many times as thick the stone is for them, so high up. */
		double at(int up) {
			double part = up / high + first;
			return 1 + broad * (part - Math.floor(part) - 0.5);
		}
	}

	/** How much thicker a stone is near the rock that it is grown out of, which it spreads over; none for a straw. */
	private static double spread(double radius, int from) {
		return radius < 0.75 ? 0 : Math.min(3, 0.35 * radius + 0.45) * Math.exp(-from / Math.min(4, 0.8 + 0.25 * radius));
	}

	/**
	 * What of a stone is at one height.
	 *
	 * @param thick how thick it is there, as half of that
	 * @param to    which way the rock is that it is grown out of, if this of it is next to that: up or down
	 */
	private void disc(Cross cross, int y, double thick, int to) {
		int middleX = floor(cross.x - 0.25), middleZ = floor(cross.z - 0.25), reach = (int) Math.ceil(thick * cross.longer * (1 + cross.deep)) + 1, furthest = carried(thick);
		// The furrows are no deeper than can be told from none, nor than the ribs between them are broad.
		double ribbed = cross.ribs > 0 && thick >= RIBBED * 0.6 ? Math.min(cross.deep, FURROW / thick) : 0;
		for (int z = middleZ - reach; z <= middleZ + reach; z++) {
			for (int x = middleX - reach; x <= middleX + reach; x++) {
				if (!in(cross, thick, ribbed, x - middleX, z - middleZ)) {
					continue;
				}
				cell(x, y, z, to, furthest);
				// Side by side with what of it is nearer its middle, and not corner to corner, however thin a rib is.
				for (int nearX = x, nearZ = z;;) {
					if (Math.abs(nearX - middleX) >= Math.abs(nearZ - middleZ)) {
						nearX += Integer.signum(middleX - nearX);
					} else {
						nearZ += Integer.signum(middleZ - nearZ);
					}
					if (in(cross, thick, ribbed, nearX - middleX, nearZ - middleZ)) {
						break;
					}
					cell(nearX, y, nearZ, to, furthest);
				}
			}
		}
	}

	/** Whether a cell is of a stone at a height where that is so thick, as so far from the cell at its middle. */
	private static boolean in(Cross cross, double thick, double ribbed, int x, int z) {
		if (x == 0 && z == 0) {
			return true;
		}
		double offX = x + floor(cross.x - 0.25) + 0.5 - cross.x, offZ = z + floor(cross.z - 0.25) + 0.5 - cross.z, far = offX * offX + offZ * offZ;
		if (far <= square(thick * (1 - ribbed) / cross.longer)) {
			return true;
		}
		if (far > square(thick * cross.longer * (1 + ribbed))) {
			return false;
		}
		double one = (offX * cross.cos + offZ * cross.sin) / cross.longer, other = (offZ * cross.cos - offX * cross.sin) * cross.longer;
		double edge = ribbed == 0 ? thick : thick * (1 + ribbed * Math.cos(cross.ribs * Math.atan2(offZ, offX) + cross.turn));
		return one * one + other * other <= edge * edge;
	}

	/** A cell of a stone, and what there is to be of the stone between it and the rock, if it is next to that. */
	private void cell(int x, int y, int z, int to, int furthest) {
		set(x, y, z);
		if (to != 0) {
			root(x, y, z, to, furthest);
		}
	}

	/** How far a stone so thick is carried on to rock that it is short of, in cells. */
	static int carried(double thick) {
		return SHORT + (int) Math.min(SHORTEST - SHORT, thick * 2);
	}

	/** Carries a cell on to the rock over it or under it, if that is no further than so many cells from it. */
	private void root(int x, int y, int z, int to, int furthest) {
		for (int far = 1; far <= furthest; far++) {
			if (rock.at(x, y + to * far, z)) {
				while (--far > 0) {
					set(x, y + to * far, z);
				}
				return;
			}
		}
	}

	private void set(int x, int y, int z) {
		long block = TreeShape.block(x >> 2, y >> 2, z >> 2);
		if (block != last) {
			if (last != Long.MIN_VALUE && mask != 0) {
				cells.put(last, mask);
			}
			last = block;
			mask = cells.get(block);
		}
		mask |= 1L << QuarterMask.index(x & 3, y & 3, z & 3);
	}

	private static double square(double value) {
		return value * value;
	}

	private static int floor(double value) {
		return (int) Math.floor(value);
	}
}
