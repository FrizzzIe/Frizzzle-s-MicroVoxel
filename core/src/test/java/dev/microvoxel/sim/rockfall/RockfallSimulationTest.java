package dev.microvoxel.sim.rockfall;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import org.junit.jupiter.api.Test;

class RockfallSimulationTest {
	private static RockfallSimulation.Grid grid() {
		long[] masks = new long[10 * 18 * 10]; boolean[] writable = new boolean[masks.length]; Arrays.fill(writable, true);
		Arrays.fill(masks, 0, 100, -1L);
		return new RockfallSimulation.Grid(10, 18, 10, masks, writable);
	}
	@Test void stonesDetachInOrderBounceAndConserveEveryQuarterCell() {
		var grid = grid(); List<Cell> sources = new ArrayList<>();
		for (int y = 40; y < 48; y++) for (int x = 16; x < 32; x++) { Cell cell = new Cell(x, y, 16); grid.set(cell, true); sources.add(cell); }
		var authoritative = grid();
		var tracks = RockfallSimulation.simulate(grid, sources, 0, 1, 42);
		assertEquals(128, tracks.size()); assertEquals(128, new HashSet<>(tracks.stream().map(t -> t.target()).toList()).size());
		for (var track : tracks.stream().sorted(java.util.Comparator.comparingDouble(RockfallSimulation.Track::end).thenComparingInt(t -> t.target().y())).toList()) {
			assertTrue(authoritative.canDeposit(track.target()), "Landing needs terrain that actually exists after the whole source cut");
			authoritative.set(track.target(), true);
		}
		for (int i = 0; i < tracks.size(); i++) {
			var track = tracks.get(i);
			assertFalse(grid.occupied(track.source())); assertTrue(grid.occupied(track.target()));
			assertEquals(track.target().center(track.end()), track.points().get(track.points().size() - 1));
			assertTrue(track.points().size() <= RockfallSimulation.MAX_POINTS);
			assertTrue(track.end() < 15); assertTrue(track.target().y() < track.source().y());
			if (i > 0) assertEquals(i * .05f, track.points().get(1).time(), .00001f);
			// A post-impact upward segment demonstrates that these are collision trajectories, not a tween to the floor.
		}
		assertTrue(tracks.stream().anyMatch(t -> {
			for (int i = 3; i < t.points().size(); i++) if (t.points().get(i - 1).y() < t.points().get(i - 2).y() && t.points().get(i).y() > t.points().get(i - 1).y()) return true;
			return false;
		}));
	}
	@Test void aThinQuarterFloorCannotBeTunnelledThrough() {
		long[] masks = new long[10 * 18 * 10]; boolean[] writable = new boolean[masks.length]; Arrays.fill(writable, true);
		Arrays.fill(masks, 0, 100, 0xFFFF000000000000L);
		var grid = new RockfallSimulation.Grid(10, 18, 10, masks, writable); Cell source = new Cell(18, 66, 18); grid.set(source, true);
		var tracks = RockfallSimulation.simulate(grid, List.of(source), 1, 0, 9);
		assertEquals(4, tracks.get(0).target().y());
		for (var p : tracks.get(0).points()) assertTrue(p.y() >= 1.125f - .0001f);
	}
	@Test void deterministicTracksAndInputSnapshotIsolation() {
		long[] masks = new long[6 * 10 * 6]; boolean[] writable = new boolean[masks.length]; Arrays.fill(writable, true);
		Arrays.fill(masks, 0, 36, -1L); masks[6 * 6 * 7 + 6 * 2 + 2] = -1L;
		long[] before = masks.clone(); var a = new RockfallSimulation.Grid(6, 10, 6, masks, writable); var b = new RockfallSimulation.Grid(6, 10, 6, masks, writable);
		List<Cell> sources = List.of(new Cell(8, 29, 11));
		assertEquals(RockfallSimulation.simulate(a, sources, 0, 1, 99), RockfallSimulation.simulate(b, sources, 0, 1, 99)); assertArrayEquals(before, masks);
	}
	@Test void obstaclesAndInvalidInputsAreBounded() {
		var grid = grid(); assertTrue(grid.occupied(new Cell(-1, 0, 0))); assertFalse(grid.canDeposit(new Cell(-1, 4, 0)));
		assertThrows(IllegalArgumentException.class, () -> RockfallSimulation.simulate(grid, List.of(new Cell(4, 9, 4)), 1, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> RockfallSimulation.simulate(grid, List.of(), 1, 0, 0));
	}
	@Test void aDensePileSettlesAcrossSeedsWithoutGettingStuckInsideNewDeposits() {
		for (int seed = 0; seed < 20; seed++) {
			var grid = grid(); var sources = new ArrayList<Cell>();
			for (int y = 40; y < 48; y++) for (int x = 16; x < 32; x++) { var cell = new Cell(x, y, 16); grid.set(cell, true); sources.add(cell); }
			var tracks = RockfallSimulation.simulate(grid, sources, 0, 1, seed);
			assertEquals(128, tracks.stream().map(t -> t.target()).distinct().count());
		}
	}
	@Test void aMaximumBatchReleasesWithinEightSecondsAndDepositsEveryStoneOnRealSupport() {
		for (int seed = 0; seed < 3; seed++) {
			var grid = largeGrid(); var sources = new ArrayList<Cell>();
			for (int y = 32; y < 125 && sources.size() < RockfallSimulation.MAX_STONES; y++) for (int x = 16; x < 109 && sources.size() < RockfallSimulation.MAX_STONES; x++) {
				var cell = new Cell(x, y, 40); grid.set(cell, true); sources.add(cell);
			}
			var tracks = RockfallSimulation.simulate(grid, sources, 0, 1, seed);
			assertEquals(RockfallSimulation.MAX_STONES, tracks.size());
			assertEquals(tracks.size(), tracks.stream().map(t -> t.target()).distinct().count());
			assertEquals(8, tracks.get(tracks.size() - 1).points().get(1).time(), .00001f);
			var authoritative = largeGrid();
			for (var track : tracks.stream().sorted(java.util.Comparator.comparingDouble(RockfallSimulation.Track::end).thenComparingInt(t -> t.target().y())).toList()) {
				assertTrue(authoritative.canDeposit(track.target()), "Large batches must settle in authoritative support order");
				authoritative.set(track.target(), true);
				assertTrue(track.end() < 17); assertTrue(track.points().size() <= RockfallSimulation.MAX_POINTS);
			}
			assertTrue(tracks.get(1).points().get(1).time() > 0);
			for (int i = 2; i < tracks.size(); i++) assertTrue(tracks.get(i).points().get(1).time() > tracks.get(i - 1).points().get(1).time());
		}
	}
	@Test void topSurfacesScatterOutwardsAndConserveAMaximumBatch() {
		var grid = largeGrid(); var sources = new ArrayList<Cell>();
		for (int z = 16; z < 109 && sources.size() < RockfallSimulation.MAX_STONES; z++) for (int x = 16; x < 109 && sources.size() < RockfallSimulation.MAX_STONES; x++) {
			var cell = new Cell(x, 80, z); grid.set(cell, true); sources.add(cell);
		}
		var tracks = RockfallSimulation.simulate(grid, sources, 0, 0, 42);
		assertEquals(RockfallSimulation.MAX_STONES, tracks.size());
		assertEquals(tracks.size(), tracks.stream().map(t -> t.target()).distinct().count());
		var authoritative = largeGrid();
		for (var track : tracks.stream().sorted(java.util.Comparator.comparingDouble(RockfallSimulation.Track::end).thenComparingInt(t -> t.target().y())).toList()) {
			assertTrue(authoritative.canDeposit(track.target())); authoritative.set(track.target(), true);
			assertTrue(track.target().y() < track.source().y()); assertTrue(track.end() < 17);
		}
		assertTrue(tracks.stream().anyMatch(t -> t.target().x() < t.source().x()));
		assertTrue(tracks.stream().anyMatch(t -> t.target().x() > t.source().x()));
		assertTrue(tracks.stream().anyMatch(t -> t.target().z() < t.source().z()));
		assertTrue(tracks.stream().anyMatch(t -> t.target().z() > t.source().z()));
	}
	private static RockfallSimulation.Grid largeGrid() {
		long[] masks = new long[32 * 40 * 32]; boolean[] writable = new boolean[masks.length]; Arrays.fill(writable, true);
		Arrays.fill(masks, 0, 32 * 32, -1L);
		return new RockfallSimulation.Grid(32, 40, 32, masks, writable);
	}
}
