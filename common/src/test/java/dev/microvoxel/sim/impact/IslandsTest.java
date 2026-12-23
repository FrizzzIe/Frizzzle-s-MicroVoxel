package dev.microvoxel.sim.impact;

import static org.junit.jupiter.api.Assertions.*;
import dev.microvoxel.terrain.geometry.QuarterMask;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class IslandsTest {
	/** Loose terrain where it is put, blocks that hold all round or only what is on them or beside them, and air. */
	static final class World implements Islands.Terrain {
		final Map<Long, Long> loose = new HashMap<>();
		final Set<Long> holds = new HashSet<>(), floors = new HashSet<>();
		World terrain(int x, int y, int z, long cells) { loose.put(BlockPos.asLong(x, y, z), cells); return this; }
		World holding(int x, int y, int z) { holds.add(BlockPos.asLong(x, y, z)); return this; }
		World floor(int x, int y, int z) { floors.add(BlockPos.asLong(x, y, z)); return this; }
		@Override public long loose(long block) { return loose.getOrDefault(block, 0L); }
		@Override public boolean holds(long block, boolean hanging) { return holds.contains(block) || !hanging && floors.contains(block); }
		@Override public long solid(long block) { return holds.contains(block) || floors.contains(block) ? QuarterMask.FULL : loose(block); }
	}

	static Long2LongOpenHashMap island(World world, int x, int y, int z) {
		return Islands.island(world, BlockPos.asLong(x, y, z), QuarterMask.FULL, new Long2LongOpenHashMap());
	}

	@Test void aBlockInTheAirFallsToTheGround() {
		World world = new World().terrain(0, 10, 0, QuarterMask.FULL).holding(0, 4, 0);
		Long2LongOpenHashMap island = island(world, 0, 10, 0);
		assertNotNull(island);
		assertEquals(QuarterMask.FULL, island.get(BlockPos.asLong(0, 10, 0)));
		assertEquals(5 * 4, Islands.drop(world, island, 128));
		assertEquals(8, Islands.drop(world, island, 8));
	}

	@Test void terrainOnOrBesideWhatHoldsItStays() {
		assertNull(island(new World().terrain(0, 10, 0, QuarterMask.FULL).floor(0, 9, 0), 0, 10, 0));
		assertNull(island(new World().terrain(0, 10, 0, QuarterMask.FULL).floor(1, 10, 0), 0, 10, 0));
		// Hanging from it, only what always holds holds.
		assertNotNull(island(new World().terrain(0, 10, 0, QuarterMask.FULL).floor(0, 11, 0), 0, 10, 0));
		assertNull(island(new World().terrain(0, 10, 0, QuarterMask.FULL).holding(0, 11, 0), 0, 10, 0));
	}

	@Test void terrainJoinedToHeldTerrainThroughOthersStays() {
		World world = new World().floor(0, 9, 0);
		for (int x = 0; x < 5; x++) world.terrain(x, 10, 0, QuarterMask.FULL);
		world.terrain(4, 11, 0, QuarterMask.FULL);
		Long2LongOpenHashMap grounded = new Long2LongOpenHashMap();
		assertNull(Islands.island(world, BlockPos.asLong(4, 11, 0), QuarterMask.FULL, grounded));
		assertEquals(QuarterMask.FULL, grounded.get(BlockPos.asLong(4, 11, 0)));
		// What was found held up is known to be from then on, so no other way is needed to it.
		World cut = new World().terrain(4, 11, 0, QuarterMask.FULL).terrain(4, 10, 0, QuarterMask.FULL);
		assertNull(Islands.island(cut, BlockPos.asLong(4, 11, 0), QuarterMask.FULL, grounded));
	}

	@Test void cellsThatOnlyTouchAtAnEdgeAreNotJoined() {
		long corner = 1L << QuarterMask.index(3, 3, 0), other = 1L << QuarterMask.index(0, 0, 0);
		World world = new World().terrain(0, 10, 0, corner).terrain(1, 11, 0, other).floor(1, 11, -1);
		// The one in the block above and to the east touches the floor beside it; the corner only touches it at an edge.
		Long2LongOpenHashMap island = island(world, 0, 10, 0);
		assertNotNull(island);
		assertEquals(1, island.size());
	}

	@Test void cellsFallByCellsOntoWhatIsUnderThem() {
		// The top row of cells of a block over the ground: three cells down they lie on it.
		World world = new World().terrain(0, 10, 0, Islands.Y3).floor(0, 9, 0);
		Long2LongOpenHashMap island = island(world, 0, 10, 0);
		assertNotNull(island);
		assertEquals(3, Islands.drop(world, island, 128));
		assertEquals(Islands.Y0, Islands.lower(island, 3).get(BlockPos.asLong(0, 10, 0)));
	}

	@Test void loweringTakesCellsIntoTheBlocksBelow() {
		Long2LongOpenHashMap cells = new Long2LongOpenHashMap();
		cells.put(BlockPos.asLong(0, 10, 0), QuarterMask.FULL);
		Long2LongOpenHashMap lowered = Islands.lower(cells, 6);
		assertEquals(2, lowered.size());
		assertEquals(Islands.Y0 | Islands.Y0 << 16, lowered.get(BlockPos.asLong(0, 9, 0)));
		assertEquals(Islands.Y3 | Islands.Y3 >>> 16, lowered.get(BlockPos.asLong(0, 8, 0)));
		assertEquals(QuarterMask.FULL, Islands.lower(cells, 8).get(BlockPos.asLong(0, 8, 0)));
	}

	@Test void itsOwnCellsAreNotInItsWay() {
		// An arch: two legs and the block over them, with a gap under the middle.
		World world = new World().holding(0, 4, 0).holding(1, 4, 0).holding(2, 4, 0);
		world.terrain(0, 10, 0, QuarterMask.FULL).terrain(2, 10, 0, QuarterMask.FULL);
		for (int x = 0; x < 3; x++) world.terrain(x, 11, 0, QuarterMask.FULL);
		Long2LongOpenHashMap island = island(world, 1, 11, 0);
		assertNotNull(island);
		assertEquals(5, island.size());
		assertEquals(5 * 4, Islands.drop(world, island, 128));
	}

	@Test void terrainThatGoesFarDownOrIsTooGreatIsGround() {
		World deep = new World();
		for (int y = 0; y <= Islands.DEPTH + 2; y++) deep.terrain(0, 20 - y, 0, QuarterMask.FULL);
		assertNull(island(deep, 0, 20, 0));
		World wide = new World();
		for (int x = 0; x < Islands.SPAN + 1; x++) wide.terrain(x, 20, 0, QuarterMask.FULL);
		assertNull(island(wide, 0, 20, 0));
		World great = new World();
		for (int x = 0; x < 12; x++) for (int z = 0; z < 12; z++) great.terrain(x, 20, z, QuarterMask.FULL);
		assertNull(island(great, 0, 20, 0));
	}

	@Test void aroundIsTheCellsNextToThose() {
		Long2LongOpenHashMap cells = new Long2LongOpenHashMap();
		cells.put(BlockPos.asLong(0, 0, 0), 1L << QuarterMask.index(3, 0, 0));
		Long2LongOpenHashMap around = Islands.around(cells);
		assertEquals(1L << QuarterMask.index(0, 0, 0), around.get(BlockPos.asLong(1, 0, 0)));
		assertEquals(1L << QuarterMask.index(3, 3, 0), around.get(BlockPos.asLong(0, -1, 0)));
		assertEquals(1L << QuarterMask.index(3, 0, 3), around.get(BlockPos.asLong(0, 0, -1)));
		assertEquals(1L << QuarterMask.index(2, 0, 0) | 1L << QuarterMask.index(3, 1, 0) | 1L << QuarterMask.index(3, 0, 1),
				around.get(BlockPos.asLong(0, 0, 0)));
		for (Direction direction : Direction.values()) {
			long face = Islands.across(QuarterMask.FULL, direction);
			assertEquals(16, Long.bitCount(face), "" + direction);
			// Back across, the face is the side of the block it came from.
			assertEquals(16, Long.bitCount(Islands.across(face, direction.getOpposite())), "" + direction);
			assertEquals(0, Islands.across(face, direction), "" + direction);
		}
	}
}
