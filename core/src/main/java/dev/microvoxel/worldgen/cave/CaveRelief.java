package dev.microvoxel.worldgen.cave;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.cliff.CliffRelief;

/**
 * Makes the floors and roofs of caves uneven, where the terrain alone would have them as even as the ground
 * above them.
 *
 * <p>Most of a cave is left as it is. It is rough for a stretch here and there, and there rubble lies on the
 * floor in low mounds with shallow hollows between them, the roof has pockets cut up into it and lumps left on
 * it, and rock a quarter of a block thick hangs from the roof and stands on the floor under it, as dripstone
 * does. None of that is more than three quarters of a block high, and most of it is a quarter.
 *
 * <p>A floor or a roof is only ever moved up or down, and by how much is decided where it is, not at the place
 * that is asked after: the density changes evenly with height through a block, so all the quarter cells of a
 * column are told the same. So whatever is brought out of the rock reaches all the way back to it, and the
 * blocks of a cave agree with one another without knowing of each other, as those of a cliff do. Walls are
 * left to {@link CliffRelief}, and this fades out as a face gets steep.
 *
 * <p>That holds as far as the density is spanned evenly through a cell of the noise. The narrowest of caves are
 * the lesser of several such densities, and where one takes over from another two blocks may differ about a
 * floor between them. What that leaves in the air is taken away by {@link dev.microvoxel.worldgen.FloatingTerrain}.
 *
 * <p>A block's samples say what the density is as far as it is spanned between the same values, which is to the
 * top and the bottom of the cell of the noise that the block is in. Rock is only brought out of a floor or a
 * roof that is known to be there, see {@link #mask}. Cutting back needs no such care: what it leaves is still
 * joined to the rock behind it.
 *
 * <p>Near the surface nothing is done. The ground there is the soil's to cover, and is meant to be even.
 */
public final class CaveRelief {
	/** How far a floor or a roof is cut back at most, and how far it is brought out, in blocks. */
	public static final double CARVE = 0.5, REACH = 0.75;
	/** How many blocks a face rises to the block across where the relief begins to leave it to the cliffs, and where it has. */
	private static final double LEVEL = 0.8, STEEP = 1.2;
	/** How many blocks under the surface the relief sets in, and where it is all there. */
	private static final double SHALLOW = 8, DEEP = 12;
	/** How many blocks across and how many high the stretches are that are rough or not. */
	private static final double ROUGH_ACROSS = 9, ROUGH_HIGH = 7;
	/** How far above the middle the roughness has to be for any relief, and for all of it. */
	private static final double ROUGH_FROM = 0.03, ROUGH_ALL = 0.13;
	/** How many blocks across a mound or a hollow is, about, and the unevenness of its outline. */
	private static final double LUMP = 1.7, GRAIN = 0.6;
	/** How many quarters across the squares are that have one place each for rock to hang and stand at. */
	private static final int SPIKES = 8;

	/** The height of the surface over the cell's corners, and the highest of those. */
	private double surface00, surface10, surface01, surface11, highest = Double.NEGATIVE_INFINITY;
	private int cellWidth = 1;
	private boolean touched;

	/**
	 * To be told of every cell before its blocks are asked after.
	 *
	 * @param surface00 how high the surface is over the cell's first corner, and the others' over those along x,
	 *                  along z and along both
	 */
	public void surface(int surface00, int surface10, int surface01, int surface11, int cellWidth) {
		this.surface00 = surface00;
		this.surface10 = surface10;
		this.surface01 = surface01;
		this.surface11 = surface11;
		this.highest = Math.max(Math.max(surface00, surface10), Math.max(surface01, surface11));
		this.cellWidth = cellWidth;
	}

	/**
	 * Whether a block may be other than its density alone makes it: it is far enough under the surface, and some
	 * of it is near a floor or a roof.
	 *
	 * @param samples the density at the centres of the block's octants from {@code offset}, in the order of
	 *                their bits
	 */
	public boolean reaches(double[] samples, int offset, int blockY) {
		// A floor or a roof that moves any of the block is no lower than this.
		if (!(highest - (blockY + 0.125 - REACH) > SHALLOW)) {
			return false;
		}
		double alongX = 0, alongY = 0, alongZ = 0, mean = 0;
		for (int bit = 0; bit < 8; bit++) {
			double value = samples[offset + bit];
			alongX += (bit & 1) == 0 ? -value : value;
			alongY += (bit & 2) == 0 ? -value : value;
			alongZ += (bit & 4) == 0 ? -value : value;
			mean += value;
		}
		// The differences between samples half a block apart, as density to the block.
		alongX /= 2;
		alongY = Math.abs(alongY) / 2;
		alongZ /= 2;
		mean /= 8;
		if (!(alongX * alongX + alongZ * alongZ < alongY * alongY * STEEP * STEEP * 2.25)) {
			return false;
		}
		// As for the cliffs': the quarter cells are at most three eighths of a block from the middle.
		double spread = 0.375 * (Math.abs(alongX) + alongY + Math.abs(alongZ)) * 1.5;
		return mean - spread < CARVE * alongY * 1.5 && mean + spread > -REACH * alongY * 1.5;
	}

	/**
	 * Whether the block last asked after has a floor or a roof at it that is moved. One that has not is as well
	 * given whatever shape it would have had; one that has is to have this one, even if it is none other than
	 * its density makes it, since the blocks over and under it count on that.
	 */
	public boolean touched() {
		return touched;
	}

	/**
	 * @param samples as for {@link #reaches}
	 * @param inCellX which of the cell's blocks along x this is, from none, and {@code inCellZ} likewise
	 * @param below   how many quarter cells under the block its samples say what the density is as well as
	 *                they do in it, and for the block that has those to go by the same density; {@code above}
	 *                likewise
	 * @return the quarter cells of the block that are rock
	 */
	public long mask(double[] samples, int offset, int blockX, int blockY, int blockZ, int inCellX, int inCellZ, int below, int above) {
		touched = false;
		double s000 = samples[offset], s100 = samples[offset + 1], s010 = samples[offset + 2], s110 = samples[offset + 3];
		double s001 = samples[offset + 4], s101 = samples[offset + 5], s011 = samples[offset + 6], s111 = samples[offset + 7];
		long mask = 0;
		for (int z = 0; z < 4; z++) {
			// Where the column's centre lies between the octants' centres, which are at a quarter and three quarters.
			double tz = z * 0.5 - 0.25;
			for (int x = 0; x < 4; x++) {
				double tx = x * 0.5 - 0.25;
				// The density in the column at the height of the lower octants' centres and of the upper ones'.
				double low = lerp(lerp(s000, s100, tx), lerp(s001, s101, tx), tz);
				double high = lerp(lerp(s010, s110, tx), lerp(s011, s111, tx), tz);
				double rise = high - low;
				double shift = 0, face = 0;
				if (rise != 0) {
					// How high in the block the density is nothing, were it to go on as it does in the column.
					double part = low / (low - high);
					face = 0.25 + 0.5 * part;
					// Rock is brought out further than it is cut back, and a floor has its rock under it.
					if (face > 0.125 - (rise < 0 ? REACH : CARVE) && face < 0.875 + (rise < 0 ? CARVE : REACH)) {
						double alongX = lerp(lerp(s100 - s000, s110 - s010, part), lerp(s101 - s001, s111 - s011, part), tz);
						double alongZ = lerp(lerp(s001 - s000, s011 - s010, part), lerp(s101 - s100, s111 - s110, part), tx);
						double weight = level(Math.sqrt(alongX * alongX + alongZ * alongZ) / Math.abs(rise));
						if (weight != 0) {
							double u = (inCellX + 0.125 + 0.25 * x) / cellWidth, v = (inCellZ + 0.125 + 0.25 * z) / cellWidth;
							weight *= deep(lerp(lerp(surface00, surface10, u), lerp(surface01, surface11, u), v) - (blockY + face));
						}
						if (weight != 0) {
							shift = weight * relief(blockX + 0.125 + 0.25 * x, blockY + face, blockZ + 0.125 + 0.25 * z, rise < 0);
						}
					}
				}
				if (shift == 0) {
					for (int y = 0; y < 4; y++) {
						if (low + rise * (y * 0.5 - 0.25) > 0) {
							mask |= 1L << QuarterMask.index(x, y, z);
						}
					}
					continue;
				}
				touched = true;
				// The cell that is rock by its density and next to the floor or the roof: what is brought out of
				// that stands on it or hangs from it, and so is only there if this is known to be.
				double next = (face - 0.125) * 4;
				boolean held = rise < 0 ? Math.ceil(next) - 1 >= -below : Math.floor(next) + 1 <= 3 + above;
				for (int y = 0; y < 4; y++) {
					double value = low + rise * (y * 0.5 - 0.25);
					// How far into the rock the cell is, going up or down; the samples are half a block apart.
					double depth = value / (2 * Math.abs(rise));
					if (depth > -shift && (value > 0 || held)) {
						mask |= 1L << QuarterMask.index(x, y, z);
					}
				}
			}
		}
		return mask;
	}

	/** How much of the relief a face has that rises so many blocks to the block across. */
	static double level(double slope) {
		return slope >= STEEP ? 0 : 1 - smooth((slope - LEVEL) / (STEEP - LEVEL));
	}

	/** How much of the relief a floor or a roof has that is so many blocks under the surface. */
	static double deep(double under) {
		return smooth((under - SHALLOW) / (DEEP - SHALLOW));
	}

	/**
	 * How far a floor or a roof is brought out of the rock where it would otherwise be at a place, in blocks, or
	 * cut back into it if less than nothing.
	 *
	 * @param floor whether it is a floor rather than a roof
	 */
	static double relief(double x, double y, double z, boolean floor) {
		double amount = smooth((noise(x / ROUGH_ACROSS, y / ROUGH_HIGH, z / ROUGH_ACROSS, 1) - 0.5 - ROUGH_FROM) / (ROUGH_ALL - ROUGH_FROM));
		if (amount == 0) {
			return 0;
		}
		double relief = 0, side = floor ? 0 : 1;
		double lumps = 0.75 * noise(x / LUMP, side, z / LUMP, 2) + 0.25 * noise(x / GRAIN, side, z / GRAIN, 5);
		if (floor) {
			// Rubble, and the hollows between.
			relief = lumps > 0.73 ? 0.5 : lumps > 0.62 ? 0.25 : lumps < 0.34 ? -0.25 : 0;
		} else {
			// Pockets, which are the more common, and what is left hanging between them.
			relief = lumps > 0.72 ? -0.5 : lumps > 0.6 ? -0.25 : lumps < 0.33 ? 0.25 : 0;
		}
		long cellX = Math.round(Math.floor(x * 4)), cellZ = Math.round(Math.floor(z * 4));
		long squareX = Math.floorDiv(cellX, SPIKES), squareZ = Math.floorDiv(cellZ, SPIKES);
		long spike = CliffRelief.hash(squareX, 0, squareZ, 3);
		if ((spike & 15) < 8) {
			// Rock hangs from the roof here, and in most such places some has grown under it as well. It is the
			// same place whatever the height, so the two are in line.
			int length = floor ? (spike >>> 4 & 7) < 5 ? 2 + (int) (spike >>> 7 & 1) : 0 : Math.min(3, 1 + (int) (spike >>> 8 & 3));
			int fromX = (int) (cellX - squareX * SPIKES) - 1 - (int) ((spike >>> 10 & 0xFF) % 6);
			int fromZ = (int) (cellZ - squareZ * SPIKES) - 1 - (int) ((spike >>> 18 & 0xFF) % 6);
			int away = Math.abs(fromX) + Math.abs(fromZ);
			if (away == 0) {
				relief = Math.max(relief, length * 0.25);
			} else if (away == 1 && length == 3) {
				// The longest are thicker where they begin.
				relief = Math.max(relief, 0.25);
			} else if ((spike >>> 26 & 3) == 0 && length > 1 && fromX == ((spike >>> 28 & 1) == 0 ? 2 : -1)
					&& fromZ == ((spike >>> 29 & 1) == 0 ? -1 : 1)) {
				// A lesser one next to it.
				relief = Math.max(relief, (length - 1) * 0.25);
			}
		} else if ((CliffRelief.hash(cellX, floor ? 0 : 1, cellZ, 4) & 31) == 0) {
			// A stone lying about, or a knob.
			relief = Math.max(relief, 0.25);
		}
		return dev.microvoxel.MathCompat.clamp(relief * amount, -CARVE, REACH);
	}

	/** Something between nothing and one that changes evenly from place to place, and is another a block on. */
	private static double noise(double x, double y, double z, long salt) {
		long fromX = Math.round(Math.floor(x)), fromY = Math.round(Math.floor(y)), fromZ = Math.round(Math.floor(z));
		double partX = ease(x - fromX), partY = ease(y - fromY), partZ = ease(z - fromZ);
		return lerp(lerp(lerp(at(fromX, fromY, fromZ, salt), at(fromX + 1, fromY, fromZ, salt), partX),
				lerp(at(fromX, fromY + 1, fromZ, salt), at(fromX + 1, fromY + 1, fromZ, salt), partX), partY),
				lerp(lerp(at(fromX, fromY, fromZ + 1, salt), at(fromX + 1, fromY, fromZ + 1, salt), partX),
						lerp(at(fromX, fromY + 1, fromZ + 1, salt), at(fromX + 1, fromY + 1, fromZ + 1, salt), partX), partY),
				partZ);
	}

	private static double at(long x, long y, long z, long salt) {
		return (CliffRelief.hash(x, y, z, salt) >>> 11) * 0x1.0p-53;
	}

	private static double ease(double part) {
		return part * part * (3 - 2 * part);
	}

	private static double smooth(double part) {
		return part <= 0 ? 0 : part >= 1 ? 1 : ease(part);
	}

	private static double lerp(double from, double to, double part) {
		return from + (to - from) * part;
	}
}
