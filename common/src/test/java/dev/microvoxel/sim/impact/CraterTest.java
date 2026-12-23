package dev.microvoxel.sim.impact;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CraterTest {
	/** Ground of one hardness wherever {@code solid} says, cells keyed by their coordinates. */
	static final class Ground implements Crater.Cells {
		interface Solid { boolean at(int x, int y, int z); }
		final float hardness;
		final Solid solid;
		final Set<Long> removed = new HashSet<>();
		final Map<Long, Float> chips = new HashMap<>();
		final Set<Long> immune = new HashSet<>();
		Ground(float hardness, java.util.function.IntPredicate solidX) { this(hardness, (x, y, z) -> solidX.test(x)); }
		Ground(float hardness, Solid solid) { this.hardness = hardness; this.solid = solid; }
		static long key(int x, int y, int z) { return ((long) x & 0xFFFFF) | ((long) y & 0xFFFFF) << 20 | ((long) z & 0xFFFFF) << 40; }
		@Override public float hardness(int x, int y, int z) {
			long key = key(x, y, z);
			if (!solid.at(x, y, z) || removed.contains(key)) return 0;
			return immune.contains(key) ? Float.POSITIVE_INFINITY : hardness;
		}
		@Override public float chipped(int x, int y, int z) { return chips.getOrDefault(key(x, y, z), 0f); }
		@Override public void chip(int x, int y, int z, float spent) { chips.put(key(x, y, z), spent); }
		@Override public void remove(int x, int y, int z) { assertTrue(removed.add(key(x, y, z)), "a cell taken away twice"); }
	}

	/** A wall from x = 2 blocks on, shot along +x from in front of it, at the middle of a cell. */
	static int shoot(Ground ground, float energy, long seed) {
		return Crater.carve(1.99, 10.125, 5.125, 1, 0, 0, energy, seed, ground);
	}

	@Test void aShotIntoDirtGoesInAndBreaksTheSurfaceAroundIt() {
		Ground dirt = new Ground(0.7f, x -> x >= 8);
		int removed = shoot(dirt, 3, 1);
		assertEquals(removed, dirt.removed.size());
		assertTrue(dirt.removed.contains(Ground.key(8, 40, 20)), "the cell it went into");
		assertTrue(dirt.removed.contains(Ground.key(9, 40, 20)), "deeper along it");
		// Nothing deeper than it had the energy for, and around the hole only the surface.
		for (long key : dirt.removed) {
			int x = (int) (key & 0xFFFFF), y = (int) (key >> 20 & 0xFFFFF), z = (int) (key >> 40 & 0xFFFFF);
			assertTrue(x >= 8 && x <= 11, "x " + x);
			if (y != 40 || z != 20) assertEquals(8, x, "spall below the surface");
			assertTrue(Math.abs(y - 40) <= Crater.SPALL_REACH && Math.abs(z - 20) <= Crater.SPALL_REACH);
		}
		assertTrue(removed > 2, "some of the surface broke off");
	}

	@Test void stoneIsChippedUntilEnoughShotsTakeACellAway() {
		Ground stone = new Ground(2.5f, x -> x >= 8);
		assertEquals(0, shoot(stone, 1.5f, 1));
		assertEquals(1.5f, stone.chipped(8, 40, 20), 1e-6);
		assertTrue(shoot(stone, 1.5f, 2) >= 1);
		assertTrue(stone.removed.contains(Ground.key(8, 40, 20)));
	}

	@Test void immuneCellsStopTheShot() {
		Ground ground = new Ground(0.25f, x -> x >= 8);
		ground.immune.add(Ground.key(8, 40, 20));
		assertEquals(0, shoot(ground, 10, 1));
		assertTrue(ground.chips.isEmpty());
	}

	@Test void aShotCrossesAirBeforeTheGroundAndNotBeyondItsReach() {
		Ground near = new Ground(0.7f, x -> x >= 12);
		assertTrue(shoot(near, 3, 1) > 0);
		Ground far = new Ground(0.7f, x -> x >= 8 + Crater.REACH);
		assertEquals(0, shoot(far, 3, 1));
	}

	@Test void theSameShotTakesTheSameCells() {
		Ground a = new Ground(0.7f, x -> x >= 8), b = new Ground(0.7f, x -> x >= 8);
		shoot(a, 4, 77);
		shoot(b, 4, 77);
		assertEquals(a.removed, b.removed);
		for (int at = 0; at < 1000; at++) {
			float jitter = Crater.jitter(at, at * 3, -at, at >> 1);
			assertTrue(jitter >= 0.4f && jitter <= 1.6f);
		}
	}

	@Test void nothingOrNowhereTakesNothing() {
		Ground dirt = new Ground(0.7f, x -> x >= 8);
		assertEquals(0, Crater.carve(1.99, 10.1, 5.1, 0, 0, 0, 3, 1, dirt));
		assertEquals(0, Crater.carve(1.99, 10.1, 5.1, 1, 0, 0, 0, 1, dirt));
		assertEquals(0, Crater.carve(1.99, 10.1, 5.1, 1, 0, 0, Float.NaN, 1, dirt));
	}

	/** Ground below y = 40 cells, blown from just above it, at the middle of a block. */
	static Ground blown(float hardness, float radius, long seed) {
		Ground ground = new Ground(hardness, (x, y, z) -> y < 40);
		Crater.blast(25.5, 10.05, 25.5, radius, seed, ground);
		return ground;
	}

	static int deepest(Ground ground) {
		int deepest = 0;
		for (long key : ground.removed) deepest = Math.max(deepest, 40 - (int) (key >> 20 & 0xFFFFF));
		return deepest;
	}

	@Test void aBlastDigsABowlAroundWhereItWas() {
		Ground dirt = blown(0.7f, 4, 1);
		assertTrue(dirt.removed.contains(Ground.key(102, 39, 102)), "the cell under it");
		int deepest = deepest(dirt);
		assertTrue(deepest >= 5 && deepest <= 12, "deepest " + deepest);
		for (long key : dirt.removed) {
			int x = (int) (key & 0xFFFFF), y = (int) (key >> 20 & 0xFFFFF), z = (int) (key >> 40 & 0xFFFFF);
			double far = Math.sqrt((x - 102) * (x - 102) + (y - 40) * (y - 40) + (z - 102) * (z - 102));
			assertTrue(far < 2.5f * 4 * 1.3f / Crater.AIR, "beyond its reach: " + far);
		}
		// Across, it goes further than down, as the rays along the surface cross the air above it.
		int widest = 0;
		for (long key : dirt.removed) widest = Math.max(widest, Math.abs((int) (key & 0xFFFFF) - 102));
		assertTrue(widest > deepest, "widest " + widest + " deepest " + deepest);
	}

	@Test void aBlastTakesLessOfHarderGroundAndChipsWhatItCannotTake() {
		Ground dirt = blown(0.7f, 4, 1), stone = blown(2.5f, 4, 1);
		assertTrue(stone.removed.size() * 2 < dirt.removed.size(), "stone " + stone.removed.size() + " dirt " + dirt.removed.size());
		assertTrue(deepest(stone) < deepest(dirt));
		assertFalse(stone.chips.isEmpty());
		for (long key : stone.chips.keySet()) assertFalse(stone.removed.contains(key), "chipped a cell it took away");
		Ground weak = blown(2.5f, 0.3f, 1);
		assertTrue(weak.removed.isEmpty());
	}

	@Test void aBlastStopsAtWhatMayNotBeTaken() {
		Ground ground = new Ground(0.7f, (x, y, z) -> y < 40);
		for (int x = 0; x < 200; x++) for (int z = 0; z < 200; z++) ground.immune.add(Ground.key(x, 39, z));
		assertEquals(0, Crater.blast(25.5, 10.05, 25.5, 6, 1, ground));
		assertTrue(ground.chips.isEmpty());
	}

	@Test void theSameBlastTakesTheSameCells() {
		assertEquals(blown(0.7f, 3, 9).removed, blown(0.7f, 3, 9).removed);
		Ground ground = new Ground(0.7f, (x, y, z) -> y < 40);
		assertEquals(0, Crater.blast(25.5, 10.05, 25.5, 0, 1, ground));
		assertEquals(0, Crater.blast(25.5, 10.05, 25.5, Float.NaN, 1, ground));
	}
}
