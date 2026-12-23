package dev.microvoxel.worldgen.feature;

import dev.microvoxel.terrain.geometry.QuarterMask;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * A spike of packed ice in quarter cells about the block of ground it stands on, whose cells are those from 0 to 3
 * on each axis: a cone that flares out where it goes into the snow, and that no two are alike in. Each is
 * hollowed along its flanks or swollen by as much as another, and is no round thing across but lumpy and fluted,
 * as though it were grown of icicles that have run together, deeper on one side than on the other, and the flutes
 * wind about it as it goes up. Its axis wanders as it goes up, and it may lean; it may swell and narrow again, or
 * draw in at a shoulder, and some have their points broken off, or forked.
 *
 * <p>Now and then a smaller spike or a few grow out of the foot of one, leaning away from it, of any size and
 * anywhere about it. A huge one is a slender obelisk, as vanilla's are columns, with a few such spikes about its
 * foot.
 */
final class IceSpikeShape {
	/** How far up from the bottom of the block of ground the snow is taken to be, in cells. */
	private static final double GROUND = 2;
	/** How far down under that a spike goes, for ground that is lower about it. */
	private static final double ROOT = 8;
	/** How thick a spike is to be for what is drawn across it to show. */
	private static final double SHAPED = 2.5;
	private static final double TAU = Math.PI * 2;

	private IceSpikeShape() {
	}

	/**
	 * @param height how many blocks over the ground its point is
	 * @param width  how wide it is at its foot, as vanilla's {@code j}, from 1 to 3
	 * @param huge   whether it is one of the huge ones
	 * @return the cells of each block, by {@link TreeShape#block}
	 */
	static Long2LongOpenHashMap spike(RandomSource random, int height, int width, boolean huge) {
		Long2LongOpenHashMap blocks = new Long2LongOpenHashMap();
		double x = 2 + random.nextDouble() - 0.5, z = 2 + random.nextDouble() - 0.5, tall = height * 4;
		double radius = huge ? 6 + random.nextDouble() * 2.5 : (width + 0.5) * 3.6 * (0.75 + random.nextDouble() * 0.5);
		double power = huge ? 0.45 + random.nextDouble() * 0.25 : 0.8 + random.nextDouble() * 0.9;
		double heading = random.nextDouble() * TAU, tilt = random.nextDouble() * random.nextDouble() * (huge ? 0.06 : 0.16);
		double flare = radius * (huge ? 0.5 : 0.2) * (1 + random.nextDouble()), fall = huge ? 6 : 2 + random.nextDouble() * 2;
		// Its point broken off, or forked; never both.
		float tip = random.nextFloat();
		double broken = !huge && tip < 0.15F ? 0.7 + random.nextDouble() * 0.15 : 1;
		spike(blocks, random, x, z, 0, tall, radius, power, flare, fall, tilt * Math.cos(heading), tilt * Math.sin(heading), broken);
		if (!huge && tip > 0.85F) {
			// A fork out of it, from some way up.
			double from = tall * (0.45 + random.nextDouble() * 0.2), apart = heading + Math.PI * (0.6 + random.nextDouble() * 0.8);
			double lean = tilt + 0.2 + random.nextDouble() * 0.2;
			spike(blocks, random, x + tilt * Math.cos(heading) * from, z + tilt * Math.sin(heading) * from, from, (tall - from) * (0.6 + random.nextDouble() * 0.3),
					radius * Math.pow(1 - from / tall, power) * 0.7, 1.2, 0, 1, lean * Math.cos(apart), lean * Math.sin(apart), 1);
		}
		int others = huge ? 2 + random.nextInt(3) : random.nextFloat() < 0.45F ? 1 + random.nextInt(3) : 0;
		for (int i = 0; i < others; i++) {
			double angle = random.nextDouble() * TAU, out = radius * (0.4 + random.nextDouble() * 0.5), lean = 0.12 + random.nextDouble() * 0.4;
			double small = huge ? (4 + random.nextInt(7)) * 4 : tall * (0.2 + random.nextDouble() * 0.5);
			double thin = huge ? 3 + random.nextDouble() * 3 : radius * (0.3 + random.nextDouble() * 0.35);
			spike(blocks, random, x + out * Math.cos(angle), z + out * Math.sin(angle), 0, small, thin, 0.8 + random.nextDouble() * 0.8, thin * 0.3, 2,
					lean * Math.cos(angle), lean * Math.sin(angle), 1);
		}
		return blocks;
	}

	/**
	 * One spike, its foot about a place {@code from} cells over the ground, and its point {@code tall} cells over
	 * that, leaning by as many cells across for each up as {@code leanX} and {@code leanZ}; it goes up no further
	 * than {@code broken} of the way, where it is broken off.
	 */
	private static void spike(Long2LongOpenHashMap blocks, RandomSource random, double x, double z, double from, double tall, double radius, double power,
			double flare, double fall, double leanX, double leanZ, double broken) {
		// Across: lumpy, and fluted, deeper on one side.
		double oval = random.nextDouble() * 0.2, ovalAt = random.nextDouble() * TAU, lobes = random.nextDouble() * 0.12, lobesAt = random.nextDouble() * TAU;
		int flutes = 4 + random.nextInt(5);
		double flute = 0.04 + random.nextDouble() * 0.12, fluteAt = random.nextDouble() * TAU, deepAt = random.nextDouble() * TAU;
		double twist = (random.nextDouble() - 0.5) * 0.06;
		// Along: it swells and narrows, and may draw in at a shoulder.
		double swell = random.nextDouble() * 0.12, swellEvery = 8 + random.nextDouble() * 12, swellAt = random.nextDouble() * TAU;
		double shoulder = random.nextFloat() < 0.35F ? tall * (0.3 + random.nextDouble() * 0.3) : Double.MAX_VALUE, drawn = 0.7 + random.nextDouble() * 0.15;
		// Its axis wanders, more the further up it is.
		double wander = random.nextDouble() * Math.min(2, tall / 16), wanderEvery = tall / (1.5 + random.nextDouble() * 2.5);
		double wanderX = random.nextDouble() * TAU, wanderZ = random.nextDouble() * TAU;
		double cut = tall * broken;
		int bottom = Mth.floor(GROUND + from - (from > 0 ? 0 : ROOT)), top = Mth.ceil(GROUND + from + cut + 2);
		for (int cy = bottom; cy < top; cy++) {
			double up = Math.max(0, cy + 0.5 - GROUND - from), t = up / tall;
			if (t >= 1) break;
			double r = radius * Math.pow(1 - t, power) * (1 + swell * Math.sin(TAU * up / swellEvery + swellAt));
			r *= drawn + (1 - drawn) / (1 + Math.exp((up - shoulder) / 1.2));
			r += flare * Math.exp(-up / fall);
			double ox = x + leanX * up + wander * t * Math.sin(up / wanderEvery + wanderX), oz = z + leanZ * up + wander * t * Math.sin(up / wanderEvery + wanderZ);
			double reach = r * 1.5;
			int minX = Mth.floor(ox - reach), maxX = Mth.floor(ox + reach), minZ = Mth.floor(oz - reach), maxZ = Mth.floor(oz + reach);
			for (int cx = minX; cx <= maxX; cx++) {
				for (int cz = minZ; cz <= maxZ; cz++) {
					double dx = cx + 0.5 - ox, dz = cz + 0.5 - oz, d = dx * dx + dz * dz;
					if (d > reach * reach) continue;
					double edge = r;
					double angle = 0;
					if (r > SHAPED || broken < 1) angle = Math.atan2(dz, dx);
					if (r > SHAPED) {
						double deep = flute * (0.5 + 0.5 * Math.cos(angle - deepAt));
						edge *= 1 + oval * Math.cos(2 * angle + ovalAt) + lobes * Math.cos(3 * angle + lobesAt) + deep * Math.cos(flutes * angle + fluteAt + twist * up);
					}
					if (d > edge * edge) continue;
					// Where it is broken, it is jagged.
					if (broken < 1 && up > cut - 2 + 2 * Math.sin(3 * angle + wanderX) * Math.sin(5 * angle + wanderZ)) continue;
					blocks.merge(TreeShape.block(cx >> 2, cy >> 2, cz >> 2), 1L << QuarterMask.index(cx & 3, cy & 3, cz & 3), (m, n) -> m | n);
				}
			}
		}
	}
}
