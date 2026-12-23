package dev.microvoxel.worldgen.nether;

import java.util.function.IntBinaryOperator;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.feature.TreeShape;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * A cluster of crystals of glowstone that hang from a roof, in quarter cells about the block under the roof that
 * it grows from, whose cells are those from 0 to 3 on each axis: a spray of slender ones, of which none stands out
 * from the rest, those in the middle the longest and hanging nearly straight down, and those about them shorter
 * and splayed out the further out they are. Each is a hexagonal prism that tapers a long way to a sharp point,
 * and goes a little way up into the roof it hangs from.
 */
public final class CrystalShape {
	/** No roof, over a column. */
	static final int NONE = Integer.MIN_VALUE;
	private static final double COS30 = Math.sqrt(3) / 2;

	private CrystalShape() {
	}

	/**
	 * @param roof how many blocks over the block it grows from the roof is, over a column of blocks about that
	 *             block, or {@link #NONE}
	 * @return the cells of each block, by {@link TreeShape#block}
	 */
	public static Long2LongOpenHashMap cluster(RandomSource random, IntBinaryOperator roof) {
		Long2LongOpenHashMap blocks = new Long2LongOpenHashMap();
		double cx = 2 + random.nextDouble() - 0.5, cz = 2 + random.nextDouble() - 0.5;
		int count = 9 + random.nextInt(6);
		double spread = 6 + random.nextDouble() * 4, longest = 16 + random.nextInt(12), turn = random.nextDouble() * Math.PI * 2;
		for (int i = 0; i < count; i++) {
			// Spaced evenly over the roof, as the seeds of a sunflower are, so that none is crowded about another.
			double out = Math.sqrt((i + 0.5) / count), angle = turn + i * 2.39996 + (random.nextDouble() - 0.5) * 0.6;
			double away = spread * out;
			double x = cx + away * Math.cos(angle), z = cz + away * Math.sin(angle);
			int over = roof.applyAsInt(Mth.floor(x) >> 2, Mth.floor(z) >> 2);
			if (over == NONE) continue;
			double length = Math.max(3, longest * (1 - 0.6 * out) * (0.6 + 0.7 * random.nextDouble()));
			double radius = Math.min(2.2, 1 + 0.045 * length + random.nextDouble() * 0.3);
			double tilt = 0.1 + 0.75 * out + (random.nextDouble() - 0.5) * 0.25;
			double heading = angle + (random.nextDouble() - 0.5) * 0.5;
			crystal(blocks, x, 4 * over + 2, z, 4 * over + 3, tilt, heading, length, radius, random.nextDouble() * Math.PI / 3);
		}
		return blocks;
	}

	/**
	 * A crystal hanging from a place, leaning by {@code tilt} from straight down towards {@code heading}, and going
	 * up no further than the layer of cells {@code top}, which is in the block of the roof.
	 */
	private static void crystal(Long2LongOpenHashMap blocks, double x, double y, double z, int top, double tilt, double heading, double length, double radius, double turn) {
		double ax = Math.sin(tilt) * Math.cos(heading), ay = -Math.cos(tilt), az = Math.sin(tilt) * Math.sin(heading);
		// Two directions across it: u is level, and v is across both.
		double ul = Math.sqrt(az * az + ax * ax);
		double ux = ul < 1e-6 ? 1 : az / ul, uy = 0, uz = ul < 1e-6 ? 0 : -ax / ul;
		double vx = ay * uz - az * uy, vy = az * ux - ax * uz, vz = ax * uy - ay * ux;
		double c = Math.cos(turn), s = Math.sin(turn);
		double px = c * ux + s * vx, py = c * uy + s * vy, pz = c * uz + s * vz;
		double qx = -s * ux + c * vx, qy = -s * uy + c * vy, qz = -s * uz + c * vz;
		double point = Math.min(length, 3.5 * radius + 2), above = 2;
		double reach = radius + 1;
		int minX = Mth.floor(Math.min(x - ax * above, x + ax * length) - reach), maxX = Mth.floor(Math.max(x - ax * above, x + ax * length) + reach);
		int minY = Mth.floor(y + ay * length - reach), maxY = Math.min(Mth.floor(y - ay * above + reach), top);
		int minZ = Mth.floor(Math.min(z - az * above, z + az * length) - reach), maxZ = Mth.floor(Math.max(z - az * above, z + az * length) + reach);
		for (int cy = minY; cy <= maxY; cy++) {
			for (int cx = minX; cx <= maxX; cx++) {
				for (int cz = minZ; cz <= maxZ; cz++) {
					double dx = cx + 0.5 - x, dy = cy + 0.5 - y, dz = cz + 0.5 - z;
					double along = dx * ax + dy * ay + dz * az;
					if (along < -above || along > length) continue;
					double r = along < length - point ? radius : radius * (length - along) / point;
					double a = dx * px + dy * py + dz * pz, b = dx * qx + dy * qy + dz * qz;
					// The distance out to the sides of a hexagon, which has flat sides across b.
					double side = Math.max(Math.abs(b), Math.max(Math.abs(COS30 * a + 0.5 * b), Math.abs(COS30 * a - 0.5 * b)));
					if (side <= r) {
						blocks.merge(TreeShape.block(cx >> 2, cy >> 2, cz >> 2), 1L << QuarterMask.index(cx & 3, cy & 3, cz & 3), (m, n) -> m | n);
					}
				}
			}
		}
	}
}
