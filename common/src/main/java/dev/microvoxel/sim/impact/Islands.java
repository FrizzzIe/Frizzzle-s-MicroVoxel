package dev.microvoxel.sim.impact;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * Terrain that nothing holds up any more, knowing only what each block is to it. Cells are as in QuarterMask, a mask
 * of them a block, and blocks are as {@link BlockPos#asLong} has them. Terrain is held up if its cells, each to the
 * next across a face, reach something that holds, or reach far enough down or are many enough that it is ground.
 */
public final class Islands {
	/** Cells along each side of a block, as in QuarterMask a cell is x + 4z + 16y. */
	static final long X0 = 0x1111111111111111L, X3 = 0x8888888888888888L;
	static final long Z0 = 0x000F000F000F000FL, Z3 = 0xF000F000F000F000L;
	static final long Y0 = 0xFFFFL, Y3 = 0xFFFF000000000000L;
	/** Terrain that reaches so many blocks below where it was looked from is ground. */
	static final int DEPTH = 8;
	/** At most so many cells fall together, at most so many blocks across and high. */
	public static final int MAX_CELLS = 8192, SPAN = 48, HEIGHT = 24;

	public interface Terrain {
		/** The cells of a block that are terrain that may fall, 0 if it has none or they may not be moved. */
		long loose(long block);

		/**
		 * Whether a block with no loose cells holds up terrain that touches it: from below it or beside it, or when
		 * {@code hanging} from above it.
		 */
		boolean holds(long block, boolean hanging);

		/** The cells of a block that falling terrain comes down on, among them its loose ones. */
		long solid(long block);
	}

	private Islands() {
	}

	/**
	 * The terrain joined to some cells of a block, if nothing holds it up, as the cells of each block of it; or null
	 * if it is held up, when all of it that was gone through is put in {@code grounded}, which is also taken to be.
	 */
	@Nullable
	public static Long2LongOpenHashMap island(Terrain terrain, long block, long cells, Long2LongOpenHashMap grounded) {
		if ((cells & terrain.loose(block)) == 0) return null;
		Long2LongOpenHashMap visited = new Long2LongOpenHashMap(), pending = new Long2LongOpenHashMap();
		// Downward first, as that is where ground is found soonest.
		LongHeapPriorityQueue queue = new LongHeapPriorityQueue((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
		pending.put(block, cells);
		queue.enqueue(block);
		int floor = BlockPos.getY(block) - DEPTH, count = 0;
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		while (!queue.isEmpty()) {
			long at = queue.dequeueLong();
			long loose = terrain.loose(at), seen = visited.get(at);
			long found = pending.remove(at) & loose & ~seen;
			if (found == 0) continue;
			// All of the block's loose cells joined to these, which none seen before are.
			for (long grown = found; ; found = grown) {
				grown = (found | dilate(found)) & loose & ~seen;
				if (grown == found) break;
			}
			visited.put(at, seen | found);
			int x = BlockPos.getX(at), y = BlockPos.getY(at), z = BlockPos.getZ(at);
			minX = Math.min(minX, x);
			maxX = Math.max(maxX, x);
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y);
			minZ = Math.min(minZ, z);
			maxZ = Math.max(maxZ, z);
			count += Long.bitCount(found);
			if ((found & grounded.get(at)) != 0 || y < floor || count > MAX_CELLS
					|| maxX - minX >= SPAN || maxZ - minZ >= SPAN || maxY - minY >= HEIGHT) {
				return ground(visited, grounded);
			}
			for (Direction direction : Direction.values()) {
				long across = across(found, direction);
				if (across == 0) continue;
				long next = BlockPos.offset(at, direction);
				long nextLoose = terrain.loose(next);
				if (nextLoose == 0) {
					if (terrain.holds(next, direction == Direction.UP)) return ground(visited, grounded);
					continue;
				}
				long more = across & nextLoose & ~visited.get(next);
				if (more == 0) continue;
				long before = pending.get(next);
				if ((more & ~before) == 0) continue;
				if (before == 0) queue.enqueue(next);
				pending.put(next, before | more);
			}
		}
		return visited;
	}

	private static Long2LongOpenHashMap ground(Long2LongOpenHashMap visited, Long2LongOpenHashMap grounded) {
		for (Long2LongMap.Entry entry : visited.long2LongEntrySet()) {
			grounded.put(entry.getLongKey(), grounded.get(entry.getLongKey()) | entry.getLongValue());
		}
		return null;
	}

	/** The cells next to some cells across a face, within their block. */
	static long dilate(long cells) {
		return (cells & ~X3) << 1 | (cells & ~X0) >>> 1 | (cells & ~Z3) << 4 | (cells & ~Z0) >>> 4 | cells << 16 | cells >>> 16;
	}

	/** The cells of the next block along a direction that are next to some cells of a block. */
	static long across(long cells, Direction direction) {
		return switch (direction) {
			case EAST -> (cells & X3) >>> 3;
			case WEST -> (cells & X0) << 3;
			case SOUTH -> (cells & Z3) >>> 12;
			case NORTH -> (cells & Z0) << 12;
			case UP -> (cells & Y3) >>> 48;
			case DOWN -> (cells & Y0) << 48;
		};
	}

	/** The cells next to some cells, across a face, in their blocks and those next to them, without them. */
	public static Long2LongOpenHashMap around(Long2LongMap cells) {
		Long2LongOpenHashMap around = new Long2LongOpenHashMap();
		for (Long2LongMap.Entry entry : cells.long2LongEntrySet()) {
			long block = entry.getLongKey(), mask = entry.getLongValue();
			around.put(block, around.get(block) | dilate(mask));
			for (Direction direction : Direction.values()) {
				long across = across(mask, direction);
				if (across != 0) {
					long next = BlockPos.offset(block, direction);
					around.put(next, around.get(next) | across);
				}
			}
		}
		for (Long2LongMap.Entry entry : cells.long2LongEntrySet()) {
			long block = entry.getLongKey();
			around.put(block, around.get(block) & ~entry.getLongValue());
		}
		return around;
	}

	/**
	 * How many cells, at most {@code most}, an island can fall before the first of its cells comes down on
	 * something; its own cells are not in the way, as they fall with it.
	 */
	public static int drop(Terrain terrain, Long2LongMap island, int most) {
		int best = most;
		for (Long2LongMap.Entry entry : island.long2LongEntrySet()) {
			long block = entry.getLongKey(), mask = entry.getLongValue();
			long below = island.get(BlockPos.offset(block, Direction.DOWN));
			// Those of its cells with none of it under them.
			long bottom = mask & ~(mask << 16 | (below & Y3) >>> 48);
			int bx = BlockPos.getX(block), by = BlockPos.getY(block), bz = BlockPos.getZ(block);
			for (long left = bottom; left != 0 && best > 0; left &= left - 1) {
				int cell = Long.numberOfTrailingZeros(left);
				int column = cell & 15, y = by * 4 + (cell >> 4);
				for (int fall = 1; fall <= best; fall++) {
					int cy = y - fall;
					long at = BlockPos.asLong(bx, cy >> 2, bz);
					long bit = 1L << (column + 16 * (cy & 3));
					if ((terrain.solid(at) & bit) != 0 && (island.get(at) & bit) == 0) {
						best = fall - 1;
						break;
					}
				}
			}
		}
		return best;
	}

	/** Where cells are when moved down by some, which may take them into the blocks below. */
	public static Long2LongOpenHashMap lower(Long2LongMap cells, int by) {
		Long2LongOpenHashMap lowered = new Long2LongOpenHashMap();
		int blocks = by >> 2, rest = by & 3;
		for (Long2LongMap.Entry entry : cells.long2LongEntrySet()) {
			long block = BlockPos.offset(entry.getLongKey(), 0, -blocks, 0), mask = entry.getLongValue();
			long stays = mask >>> 16 * rest;
			if (stays != 0) lowered.put(block, lowered.get(block) | stays);
			if (rest > 0) {
				long under = BlockPos.offset(block, 0, -1, 0), goes = mask << 16 * (4 - rest);
				if (goes != 0) lowered.put(under, lowered.get(under) | goes);
			}
		}
		return lowered;
	}
}
