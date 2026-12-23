package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSupport;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;

class QuarterLushTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	/** A floor that is two cells high on one half and three on the other. */
	private static long floor() {
		long mask = 0;
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
			int height = x < 2 ? 2 : 3;
			for (int y = 0; y < height; y++) mask |= 1L << QuarterMask.index(x, y, z);
		}
		return mask;
	}

	@Test
	void theEdgeOfAPatchIsOnlyOfCellsOpenToTheCaveAndAtMostHalf() {
		long mask = floor();
		long open = QuarterMask.exposed(mask, 1, true);
		for (int seed = 0; seed < 50; seed++) {
			long cells = QuarterLush.cover(mask, true, seed * 3, 40, -seed * 7, 1, seed);
			assertEquals(0, cells & ~open);
			assertTrue(cells == 0 || TerrainHybrid.fits(mask, cells));
		}
		// The whole of the open side, where all of it is the patch's.
		assertEquals(open, QuarterLush.cover(mask, true, 0, 0, 0, 1.01, 1) & open);
	}

	@Test
	void thereIsMoreOfAPatchAtItsEdgeTheFurtherInItIs() {
		long mask = floor();
		int less = 0, more = 0;
		for (int seed = 0; seed < 200; seed++) {
			less += Long.bitCount(QuarterLush.cover(mask, true, seed, 0, seed * 5, 0.3, seed));
			more += Long.bitCount(QuarterLush.cover(mask, true, seed, 0, seed * 5, 0.7, seed));
			// Of the same blots, what there is of the less is in the more.
			long a = QuarterLush.cover(mask, true, seed, 0, seed * 5, 0.3, seed), b = QuarterLush.cover(mask, true, seed, 0, seed * 5, 0.7, seed);
			assertEquals(a, a & b);
		}
		assertTrue(less < more, less + " " + more);
		assertEquals(0, QuarterLush.cover(mask, true, 0, 0, 0, 0, 1));
	}

	@Test
	void aRoofHasItsUndersideCovered() {
		// A roof hanging one cell lower on one side.
		long mask = 0;
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) for (int y = x < 2 ? 1 : 2; y < 4; y++) mask |= 1L << QuarterMask.index(x, y, z);
		long cells = QuarterLush.cover(mask, false, 3, 9, 3, 1.01, 7);
		assertEquals(QuarterMask.exposed(mask, 1, false), cells);
	}

	@Test
	void thePatchIsRoundWithAWanderingEdge() {
		assertTrue(QuarterLush.edge(1, 0, 0, 0, 0) < 0.5);
		assertTrue(QuarterLush.edge(1, 0, 0, 1.3, 0) >= 1);
		boolean inner = false, outer = false;
		for (int x = 0; x < 64; x++) {
			double edge = QuarterLush.edge(5, x, 0, 0.9, 0);
			inner |= edge < 0.9;
			outer |= edge > 0.9;
		}
		assertTrue(inner && outer);
	}

	@Test
	void theSideOfAPoolIsAWholePlane() {
		for (Direction face : Direction.values()) {
			long side = QuarterLush.side(face);
			assertEquals(16, Long.bitCount(side));
			assertEquals(0xFFFF, QuarterMask.boundary(side, face.getAxis().ordinal(), face.getAxisDirection() == Direction.AxisDirection.POSITIVE));
		}
	}

	/** How much of a pool is about each column of a block, the nine blocks about it being of the pool as the bits have them. */
	private static double[] shore(int pools) {
		double[] shore = new double[16];
		for (int column = 0; column < 16; column++) shore[column] = QuarterLush.near(pools, column);
		return shore;
	}

	@Test
	void theBedOfAPoolShelvesDownFromItsShore() {
		assertEquals(0, QuarterLush.basin(shore(0x1FF)));
		// The pool goes on to the east, and its shore is the block's west side.
		long bed = QuarterLush.basin(shore(0b110_110_110));
		for (int z = 0; z < 4; z++) {
			assertEquals(3, QuarterMask.height(bed, 0, z));
			assertEquals(0, QuarterMask.height(bed, 3, z));
			for (int x = 1; x < 4; x++) assertTrue(QuarterMask.height(bed, x, z) <= QuarterMask.height(bed, x - 1, z));
		}
	}

	@Test
	void aPoolOfOneBlockIsARoundPuddle() {
		long bed = QuarterLush.basin(shore(1 << 4));
		for (int x = 1; x < 3; x++) for (int z = 1; z < 3; z++) assertTrue(QuarterMask.height(bed, x, z) < 4);
		for (int corner : new int[] { 0, 3 }) {
			assertEquals(4, QuarterMask.height(bed, corner, 0));
			assertEquals(4, QuarterMask.height(bed, corner, 3));
		}
	}

	@Test
	void theGroundShelvesUpToABankAtTheWatersEdge() {
		long floor = 0xFFFFL;
		// The pool is to the east.
		long bank = QuarterLush.bank(floor, 0xFFFF, shore(0b100_100_100));
		assertEquals(floor, bank & floor);
		for (int z = 0; z < 4; z++) {
			assertEquals(4, QuarterMask.height(bank, 3, z));
			for (int x = 0; x < 3; x++) assertTrue(QuarterMask.height(bank, x, z) <= QuarterMask.height(bank, x + 1, z));
		}
		assertTrue(QuarterMask.height(bank, 0, 0) < 4);
		// Nothing is put where nothing is under it.
		assertEquals(0, QuarterLush.bank(0x000FL, 0, shore(0b100_100_100)) & ~0x000F000F000F000FL);
	}

	@Test
	void noWaterRunsOutBetweenAPoolAndItsBank() {
		long floor = 0xFFFFL;
		for (Direction toward : Direction.Plane.HORIZONTAL) {
			int axis = toward.getAxis().ordinal();
			boolean positive = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			long sealed = QuarterLush.seal(floor, 0, toward);
			assertEquals(0xFFFF, QuarterMask.boundary(sealed, axis, positive), toward.toString());
			assertEquals(floor, sealed & floor);
			// The other side is as it was.
			assertEquals(QuarterMask.boundary(floor, axis, !positive), QuarterMask.boundary(sealed, axis, !positive));
			// Where the pool's own land closes the side, the bank is left as it is.
			assertEquals(floor, QuarterLush.seal(floor, QuarterLush.side(toward.getOpposite()), toward));
		}
	}

	@Test
	void mossAndClayGiveWayToTheRockOfCaves() {
		for (int rock : new int[] { HybridMaterials.STONE, HybridMaterials.DEEPSLATE, HybridMaterials.TUFF, HybridMaterials.GRANITE }) {
			assertTrue(HybridMaterials.pairs(rock, HybridMaterials.MOSS));
			assertTrue(HybridMaterials.pairs(rock, HybridMaterials.CLAY));
		}
		assertTrue(HybridMaterials.pairs(HybridMaterials.MOSS, HybridMaterials.CLAY));
		assertEquals(HybridMaterials.DEEPSLATE, HybridMaterials.id(Blocks.DEEPSLATE));
		assertEquals(HybridMaterials.CLAY, HybridMaterials.id(Blocks.CLAY));
		// The woods have moss and nothing of a cave.
		assertFalse(HybridMaterials.pairs(Blocks.OAK_WOOD, HybridMaterials.CLAY));
		assertFalse(HybridMaterials.pairs(Blocks.OAK_WOOD, HybridMaterials.DEEPSLATE));
		assertTrue(HybridMaterials.pairs(Blocks.MANGROVE_WOOD, HybridMaterials.MOSS));
	}

	@Test
	void vinesHangFromTheLowestCellsOverThem() {
		long mask = 0;
		for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) for (int y = x < 2 ? 1 : 3; y < 4; y++) mask |= 1L << QuarterMask.index(x, y, z);
		assertEquals(0.25, QuarterSupport.depthAt(mask, 0.5, 0.5));
		assertEquals(0.75, QuarterSupport.depthAt(mask, 0.8, 0.5));
		assertEquals(0, QuarterSupport.depthAt(QuarterMask.FULL, 0.5, 0.5));
		assertEquals(-1, QuarterSupport.depthAt(0xFFFFL << 48 & ~(0x0660L << 48), 0.5, 0.5));
		assertTrue(QuarterSupport.reachesMiddle(mask, 1));
		assertFalse(QuarterSupport.reachesMiddle(0xF00FL, 1));
		assertTrue(QuarterSupport.reachesMiddle(0x0020L << 32, 1));
	}
}
