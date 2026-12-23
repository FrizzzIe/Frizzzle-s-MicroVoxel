package dev.microvoxel.client.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.config.MicrovoxelConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * The trenches that skis leave in deep snow, as this client sees them: how far the fitted surface of the snow is
 * drawn down, on a grid finer than the quarter columns, {@link #FINE} points to a block. Nothing of the world is
 * changed for them, nothing holds anyone up, and nothing is saved: they are only drawn, by {@link SnowSheets}, and
 * are forgotten with the level, or when there are too many of them, the furthest first. See
 * {@code docs/realistic-snow.md}.
 *
 * <p>A trench is laid by whoever skis, each tick, from where its last part ended to where it goes on to. The points
 * of the grid are kept by block, each point with the height of the snow that was dug at it, as a slope is of other
 * heights from one side of a block to the other; a surface far from that height, of a cave under it or a ledge over
 * it, is drawn down less and less, and not at all once it is {@link #FAR} from it.
 */
public final class SnowTrenches {
	/** How many points of the grid there are along a block. */
	public static final int FINE = 16;
	/** How much a point is drawn down by for each step of what is kept of it, in blocks. */
	private static final float UNIT = 1 / 128F;
	/** The deepest that a trench is drawn, in blocks. */
	private static final double DEEPEST = 0.6;
	/** How much of the middle of a trench is all as deep as it is, of the way out from the middle to its edge. */
	private static final double FLOOR = 0.3;
	/**
	 * How far past its edge the snow that a trench was dug out of lies along it, of the way out to that edge; and
	 * how high it is for how deep the trench is, and at the most, in blocks.
	 */
	private static final double LIP = 0.5, LIP_HIGH = 0.12, LIP_MOST = 0.05;
	/**
	 * How far above or below the snow that a trench was dug at a surface may be and still be drawn down all the way
	 * by it, and how far before it is not at all: which is more than skis go on ahead down the steepest slope, and
	 * less than the floor of a cave under the snow is from its top.
	 */
	private static final float NEAR = 1.5F, FAR = 2.5F;
	/** How many steps to a block the height that each point was dug at is kept in, from that of its block. */
	private static final float HEIGHTS = 16;
	/** The most blocks that are kept; past that, those furthest from the camera are forgotten, down to {@link #KEPT}. */
	private static final int MOST = 24_000, KEPT = 18_000;

	private static final Map<Long, Patch> PATCHES = new ConcurrentHashMap<>();
	/** The level that the trenches are in. */
	private static volatile Object owner;

	private SnowTrenches() {
	}

	/**
	 * A block's points of the grid, from its least corner on, and the height of the snow that was dug at each: in
	 * steps of {@link #HEIGHTS} from that at the first of them.
	 */
	private static final class Patch {
		final byte[] dips = new byte[FINE * FINE], heights = new byte[FINE * FINE];
		final float y;

		Patch(float y) {
			this.y = y;
		}
	}

	/** Whether any trench is drawn at all. */
	static boolean any() {
		return !PATCHES.isEmpty() && owner == Minecraft.getInstance().level;
	}

	/** Whether a trench may be drawn in a block or beside it, as far as any point of its grid or a ring about it goes. */
	static boolean near(int blockX, int blockZ) {
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				if (PATCHES.containsKey(key(blockX + dx, blockZ + dz))) return true;
			}
		}
		return false;
	}

	/**
	 * How far a point of the grid is drawn down, in blocks, where the top of the snow is about at a height; less
	 * than none where the snow is heaped up beside a trench.
	 *
	 * @param x the point, in points of the grid from the origin of the world
	 */
	static float dip(int x, int z, float y) {
		Patch patch = PATCHES.get(key(Math.floorDiv(x, FINE), Math.floorDiv(z, FINE)));
		if (patch == null) return 0;
		int at = Math.floorMod(x, FINE) + FINE * Math.floorMod(z, FINE);
		byte dip = patch.dips[at];
		if (dip == 0) return 0;
		float off = Math.abs(patch.y + patch.heights[at] / HEIGHTS - y);
		if (off >= FAR) return 0;
		return dip * UNIT * (off <= NEAR ? 1 : (FAR - off) / (FAR - NEAR));
	}

	/**
	 * Draws a trench along a stretch, as wide and as deep as it is in the middle, in a level of this client; or does
	 * nothing and answers false if no such trench is drawn there: on a server, or with the snow not drawn smooth, or
	 * without deep snow.
	 *
	 * @param y about where the top of the snow is
	 */
	public static boolean dig(Level level, double fromX, double fromZ, double toX, double toZ, double y, double width, double depth) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!(level instanceof ClientLevel) || level != minecraft.level || !MicrovoxelConfig.view().smoothSnow()
				|| !MicrovoxelConfig.terrain().deepSnow() || !Double.isFinite(fromX + fromZ + toX + toZ + y + width + depth)) {
			return false;
		}
		if (owner != level) {
			PATCHES.clear();
			owner = level;
		}
		double half = width / 2, deep = Mth.clamp(depth, 0, DEEPEST);
		if (half <= 0 || deep * FINE * 8 < 1) return true;
		double lip = Math.min(LIP_MOST, deep * LIP_HIGH), reach = half * (1 + LIP);
		int leastX = Mth.floor((Math.min(fromX, toX) - reach) * FINE), mostX = Mth.ceil((Math.max(fromX, toX) + reach) * FINE);
		int leastZ = Mth.floor((Math.min(fromZ, toZ) - reach) * FINE), mostZ = Mth.ceil((Math.max(fromZ, toZ) + reach) * FINE);
		double alongX = toX - fromX, alongZ = toZ - fromZ, length = alongX * alongX + alongZ * alongZ;
		float height = (float) y;
		int changedLeastX = Integer.MAX_VALUE, changedLeastZ = Integer.MAX_VALUE, changedMostX = Integer.MIN_VALUE, changedMostZ = Integer.MIN_VALUE;
		for (int z = leastZ; z <= mostZ; z++) {
			for (int x = leastX; x <= mostX; x++) {
				double px = (double) x / FINE - fromX, pz = (double) z / FINE - fromZ;
				double t = length > 1.0E-9 ? Mth.clamp((px * alongX + pz * alongZ) / length, 0, 1) : 0;
				double ox = px - t * alongX, oz = pz - t * alongZ, out = Math.sqrt(ox * ox + oz * oz) / half;
				double drawn = shape(out, deep, lip);
				int step = (int) Math.round(drawn / UNIT);
				if (step == 0) continue;
				int blockX = Math.floorDiv(x, FINE), blockZ = Math.floorDiv(z, FINE);
				long key = key(blockX, blockZ);
				Patch patch = PATCHES.computeIfAbsent(key, unused -> new Patch(height));
				int above = Math.round((height - patch.y) * HEIGHTS);
				// Snow far enough from where this block was first dug to be out of what a point keeps is let be.
				if (above < -127 || above > 127) continue;
				int at = Math.floorMod(x, FINE) + FINE * Math.floorMod(z, FINE);
				byte was = patch.dips[at];
				// Snow of another height than was dug at the point before is other snow, which is dug as it is.
				boolean other = was != 0 && Math.abs(patch.heights[at] - above) > NEAR * HEIGHTS;
				byte now = (byte) Mth.clamp(other ? step : was > 0 || step > 0 ? Math.max(was, step) : Math.min(was, step), -127, 127);
				if (now == was) continue;
				if (was == 0 || other) patch.heights[at] = (byte) above;
				patch.dips[at] = now;
				changedLeastX = Math.min(changedLeastX, blockX);
				changedMostX = Math.max(changedMostX, blockX);
				changedLeastZ = Math.min(changedLeastZ, blockZ);
				changedMostZ = Math.max(changedMostZ, blockZ);
			}
		}
		if (changedLeastX <= changedMostX) {
			// A point is drawn by the blocks that it is a corner of, and lights the blocks beside them.
			int blockY = Mth.floor(y);
			minecraft.levelRenderer.setBlocksDirty(changedLeastX - 1, blockY - 3, changedLeastZ - 1, changedMostX + 1, blockY + 2, changedMostZ + 1);
		}
		if (PATCHES.size() > MOST) forget(minecraft);
		return true;
	}

	/**
	 * How far down a trench is drawn at a way out from its middle, of the way to its edge: all of it over its floor,
	 * then up its wall as a half wave, and past its edge the snow heaped up a little, which is less than none.
	 */
	static double shape(double out, double deep, double lip) {
		if (out <= FLOOR) return deep;
		if (out < 1) return deep * 0.5 * (1 + Math.cos(Math.PI * (out - FLOOR) / (1 - FLOOR)));
		if (out < 1 + LIP) return -lip * Math.sin(Math.PI * (out - 1) / LIP);
		return 0;
	}

	/** Forgets the blocks furthest from the camera, as many as there are past {@link #KEPT}, and draws them again. */
	private static void forget(Minecraft minecraft) {
		var eye = minecraft.gameRenderer.getMainCamera().getPosition();
		List<Map.Entry<Long, Patch>> all = new ArrayList<>(PATCHES.entrySet());
		all.sort(Comparator.comparingDouble(entry -> -distance(entry.getKey(), eye.x, eye.z)));
		for (int i = 0; i < all.size() - KEPT; i++) {
			long key = all.get(i).getKey();
			int blockX = (int) (key >> 32), blockZ = (int) key, blockY = Mth.floor(all.get(i).getValue().y);
			PATCHES.remove(key);
			minecraft.levelRenderer.setBlocksDirty(blockX - 1, blockY - 11, blockZ - 1, blockX + 1, blockY + 10, blockZ + 1);
		}
	}

	private static double distance(long key, double x, double z) {
		double dx = (int) (key >> 32) + 0.5 - x, dz = (int) key + 0.5 - z;
		return dx * dx + dz * dz;
	}

	private static long key(int blockX, int blockZ) {
		return (long) blockX << 32 | blockZ & 0xFFFFFFFFL;
	}
}
