package dev.microvoxel.sim.impact;

import it.unimi.dsi.fastutil.longs.Long2FloatLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.util.Mth;

/**
 * The quarter cells a shot takes away, knowing only how hard each one is. Coordinates are of quarter cells, four to
 * a block. A shot spends its energy on the cells along its path, each costing more the deeper it is, and leaves what
 * it could not spend on the cell that stopped it; the first cell it takes away also breaks off some of the surface
 * around it, raggedly. A blast is as many weaker shots out from one point.
 */
public final class Crater {
	/** How far a shot goes on through the ground, in cells. */
	static final int REACH = 16;
	/** How much more each cell costs than the one before it. */
	static final float DEEPER = 0.5f;
	/** How much of a shot breaks the surface around where it goes in, and how far from it. */
	static final float SPALL = 0.4f;
	static final int SPALL_REACH = 2;
	/** What a blast's rays have for each block of its radius, and lose to each cell they cross. */
	static final float BLAST = 2.5f, AIR = 0.47f;
	/** A blast is spent as if it were no greater than this, in blocks, however great it is. */
	static final float MAX_RADIUS = 8;
	static final int RAYS = 2048;
	private static final double GOLDEN = Math.PI * (3 - Math.sqrt(5));

	public interface Cells {
		/** What it costs to take a cell away: 0 if nothing is there, infinite if nothing may take it away. */
		float hardness(int x, int y, int z);

		/** What earlier shots have spent on a cell that is still there. */
		float chipped(int x, int y, int z);

		void chip(int x, int y, int z, float spent);

		void remove(int x, int y, int z);
	}

	private Crater() {
	}

	/** Spends a shot from a point in blocks along a direction; returns how many cells it took away. */
	public static int carve(double x, double y, double z, double dx, double dy, double dz, float energy, long seed, Cells cells) {
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (!(length > 1e-9) || !(energy > 0)) return 0;
		Walk walk = new Walk(x, y, z, dx / length, dy / length, dz / length);
		float left = energy;
		int removed = 0, depth = 0;
		for (int step = 0; step < REACH && left > 0; step++, walk.next()) {
			int cx = walk.x, cy = walk.y, cz = walk.z;
			float hardness = cells.hardness(cx, cy, cz);
			if (hardness == Float.POSITIVE_INFINITY) break;
			if (hardness > 0) {
				float cost = hardness * (1 + DEEPER * depth), chipped = cells.chipped(cx, cy, cz);
				if (left + chipped < cost) {
					cells.chip(cx, cy, cz, chipped + left);
					break;
				}
				cells.remove(cx, cy, cz);
				left -= Math.max(0, cost - chipped);
				removed++;
				if (depth++ == 0) {
					removed += spall(cx, cy, cz, walk.axis, walk.sign(), energy * SPALL, seed, cells);
				}
			}
		}
		return removed;
	}

	/**
	 * Spends a blast of a radius in blocks from a point, as rays out from it every way, each of about as much as
	 * {@link #BLAST} times the radius; returns how many cells it took away. A ray loses some of itself to each cell
	 * it crosses, more to one it takes away, and stops at one it cannot, which is left chipped by the most any ray
	 * had left at it. Every ray goes through the ground as it was before the blast, as each is of the same moment.
	 */
	public static int blast(double x, double y, double z, float radius, long seed, Cells cells) {
		if (!(radius > 0) || radius == Float.POSITIVE_INFINITY) return 0;
		float energy = BLAST * Math.min(radius, MAX_RADIUS);
		int reach = Mth.ceil(energy * 1.3f / AIR);
		int rays = Mth.clamp((int) (4 * Math.PI * reach * reach * 0.6), 64, RAYS);
		Long2FloatOpenHashMap hardness = new Long2FloatOpenHashMap(), chipped = new Long2FloatOpenHashMap();
		Long2FloatLinkedOpenHashMap stopped = new Long2FloatLinkedOpenHashMap();
		LongLinkedOpenHashSet taken = new LongLinkedOpenHashSet();
		for (int ray = 0; ray < rays; ray++) {
			// Evenly about the sphere, as the leaves of a plant are about its stem.
			double dy = 1 - 2 * (ray + 0.5) / rays, across = Math.sqrt(1 - dy * dy), turn = ray * GOLDEN;
			Walk walk = new Walk(x, y, z, across * Math.cos(turn), dy, across * Math.sin(turn));
			float left = energy * (0.7f + (jitter(seed, ray, -ray, 7) - 0.4f) / 2);
			for (int step = 0; step < reach; step++, walk.next()) {
				left -= AIR;
				if (left <= 0) break;
				long key = key(walk.x, walk.y, walk.z);
				if (!hardness.containsKey(key)) {
					float hard = cells.hardness(walk.x, walk.y, walk.z);
					hardness.put(key, hard);
					if (hard > 0 && hard != Float.POSITIVE_INFINITY) chipped.put(key, cells.chipped(walk.x, walk.y, walk.z));
				}
				float hard = hardness.get(key);
				if (hard == Float.POSITIVE_INFINITY) break;
				if (hard > 0) {
					float spent = chipped.get(key);
					if (left + spent < hard) {
						stopped.put(key, Math.max(stopped.get(key), left));
						break;
					}
					taken.add(key);
					left -= Math.max(0, hard - spent);
				}
			}
		}
		for (long key : taken) cells.remove(x(key), y(key), z(key));
		for (Long2FloatMap.Entry entry : stopped.long2FloatEntrySet()) {
			long key = entry.getLongKey();
			// What another ray took away is not chipped.
			if (!taken.contains(key)) cells.chip(x(key), y(key), z(key), chipped.get(key) + entry.getFloatValue());
		}
		return taken.size();
	}

	/** A cell as one number, of 21 bits a coordinate. */
	private static long key(int x, int y, int z) {
		return (x & 0x1FFFFFL) | (y & 0x1FFFFFL) << 21 | (long) z << 42;
	}

	private static int x(long key) {
		return (int) (key << 43 >> 43);
	}

	private static int y(long key) {
		return (int) (key << 22 >> 43);
	}

	private static int z(long key) {
		return (int) (key >> 42);
	}

	/** The cells a line from a point in blocks goes through, one after another, from the one it starts in. */
	private static final class Walk {
		int x, y, z;
		/** The axis across which it last went into a cell, or for the first, the one it goes along most. */
		int axis;
		private final int sx, sy, sz;
		private final double deltaX, deltaY, deltaZ;
		private double nextX, nextY, nextZ;

		Walk(double x, double y, double z, double dx, double dy, double dz) {
			double px = x * 4, py = y * 4, pz = z * 4;
			this.x = Mth.floor(px);
			this.y = Mth.floor(py);
			this.z = Mth.floor(pz);
			sx = dx > 0 ? 1 : -1;
			sy = dy > 0 ? 1 : -1;
			sz = dz > 0 ? 1 : -1;
			deltaX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
			deltaY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
			deltaZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
			nextX = dx == 0 ? Double.POSITIVE_INFINITY : (dx > 0 ? this.x + 1 - px : px - this.x) * deltaX;
			nextY = dy == 0 ? Double.POSITIVE_INFINITY : (dy > 0 ? this.y + 1 - py : py - this.y) * deltaY;
			nextZ = dz == 0 ? Double.POSITIVE_INFINITY : (dz > 0 ? this.z + 1 - pz : pz - this.z) * deltaZ;
			axis = Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz) ? 0 : Math.abs(dy) >= Math.abs(dz) ? 1 : 2;
		}

		/** Which way along its axis it went into the cell it is in. */
		int sign() {
			return axis == 0 ? sx : axis == 1 ? sy : sz;
		}

		void next() {
			if (nextX <= nextY && nextX <= nextZ) {
				x += sx;
				nextX += deltaX;
				axis = 0;
			} else if (nextY <= nextZ) {
				y += sy;
				nextY += deltaY;
				axis = 1;
			} else {
				z += sz;
				nextZ += deltaZ;
				axis = 2;
			}
		}
	}

	/** Breaks off the surface around a cell gone into through a face across an axis, going along it by a sign. */
	private static int spall(int x, int y, int z, int axis, int sign, float energy, long seed, Cells cells) {
		int removed = 0;
		for (int a = -SPALL_REACH; a <= SPALL_REACH; a++) {
			for (int b = -SPALL_REACH; b <= SPALL_REACH; b++) {
				if (a == 0 && b == 0) continue;
				int nx = x, ny = y, nz = z;
				switch (axis) {
					case 0 -> { ny += a; nz += b; }
					case 1 -> { nx += a; nz += b; }
					default -> { nx += a; ny += b; }
				}
				float hardness = cells.hardness(nx, ny, nz);
				if (!(hardness > 0) || hardness == Float.POSITIVE_INFINITY) continue;
				// Only the surface breaks off: a cell with ground before it toward the shot is inside.
				if (cells.hardness(nx - (axis == 0 ? sign : 0), ny - (axis == 1 ? sign : 0), nz - (axis == 2 ? sign : 0)) > 0) continue;
				float share = energy / (a * a + b * b) * jitter(seed, nx, ny, nz);
				if (share + cells.chipped(nx, ny, nz) >= hardness) {
					cells.remove(nx, ny, nz);
					removed++;
				}
			}
		}
		return removed;
	}

	/** From 0.4 to 1.6, the same for the same shot and cell. */
	static float jitter(long seed, int x, int y, int z) {
		long hash = Mth.getSeed(x, y, z) ^ seed * 0x9E3779B97F4A7C15L;
		hash ^= hash >>> 33;
		hash *= 0xFF51AFD7ED558CCDL;
		hash ^= hash >>> 33;
		return 0.4f + 1.2f * ((hash >>> 40) / (float) (1 << 24));
	}
}
