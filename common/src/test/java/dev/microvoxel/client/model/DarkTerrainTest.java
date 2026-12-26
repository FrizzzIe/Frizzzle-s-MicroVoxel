package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class DarkTerrainTest {
	private static double square(double distance) {
		return distance * distance;
	}

	@Test
	void distanceIsToTheNearestOfASection() {
		assertEquals(0, DarkTerrain.distance(8, 8, 8, 0, 0, 0));
		assertEquals(0, DarkTerrain.distance(-1, -16, -9, -1, -1, -1));
		assertEquals(square(4), DarkTerrain.distance(20, 8, 8, 0, 0, 0));
		assertEquals(square(4), DarkTerrain.distance(8, -4, 8, 0, 0, 0));
		assertEquals(square(3) + square(4), DarkTerrain.distance(-19, 0, 36, -1, 0, 1));
	}

	@Test
	void aSectionIsNotBuiltAgainWhereItWasBuilt() {
		assertTrue(0 < DarkTerrain.BUILT && DarkTerrain.BUILT < DarkTerrain.FAR);
		for (int near : new int[] {16, 32, 512}) {
			for (double distance = 0; distance < 2 * (near + DarkTerrain.FAR); distance += 0.25) {
				// However far the camera is when a section is built, it has to move before the section is built again.
				assertFalse(DarkTerrain.stale(square(distance), DarkTerrain.whole(square(distance), near), near), near + " at " + distance);
			}
		}
	}

	@Test
	void nearIsAsItIsAndFarIsWhole() {
		for (int near : new int[] {16, 32, 512}) {
			assertFalse(DarkTerrain.whole(square(near), near));
			assertTrue(DarkTerrain.whole(square(near + DarkTerrain.FAR), near));
			assertTrue(DarkTerrain.stale(square(near - 1), true, near));
			assertFalse(DarkTerrain.stale(square(near + 1), true, near));
			assertTrue(DarkTerrain.stale(square(near + DarkTerrain.FAR + 1), false, near));
			assertFalse(DarkTerrain.stale(square(near + DarkTerrain.FAR - 1), false, near));
		}
		// All of it as it is: nothing is whole however far.
		assertFalse(DarkTerrain.whole(square(100000), 0));
	}

	@Test
	void howFarOutTheSectionBesideIsIsAsTheGameCountsWhatItDraws() {
		// From the middle of a section those beside it are half of one away, on the level and above.
		assertEquals(square(8) + square(8), DarkTerrain.beside(8, 8, 8, 0, 0, 0));
		assertEquals(square(15) + square(15), DarkTerrain.beside(1, 8, 15, 0, 0, 0));
		// On the level it is round, and what is above or below is counted apart from it: a chunk farther each way.
		assertEquals(square(19) + square(20), DarkTerrain.beside(-19, 0, 36, -1, 0, 1));
		assertEquals(square(19) + square(20), DarkTerrain.beside(-19, 18, 36, -1, 0, 1));
		assertEquals(square(56), DarkTerrain.beside(-19, 56, 36, -1, 0, 1));
		// Straight out it is the next chunk, and aslant the one that is farther both ways.
		assertEquals(square(120) + square(8), DarkTerrain.beside(8, 8, 8, 7, 0, 0));
		assertEquals(square(88) + square(88), DarkTerrain.beside(8, 8, 8, 5, 0, -5));
	}

	@Test
	void theEdgeOfWhatIsDrawnIsWhole() {
		for (int far : new int[] {96, 192, 512}) {
			for (int edge : new int[] {16, 32, 128}) {
				// As many chunks as are asked for, and those that are asked to be built again are built as asked.
				assertTrue(DarkTerrain.edge(square(far - edge + 1), far, edge), far + " with " + edge);
				assertTrue(DarkTerrain.edge(square(far + 64), far, edge));
				assertFalse(far > edge && DarkTerrain.edge(square(far - edge - 1), far, edge));
				assertFalse(DarkTerrain.edge(0, far, edge));
				// A section with one beside it that is not drawn was whole from some way before that.
				assertTrue(DarkTerrain.stale(square(far - edge + DarkTerrain.BUILT + 1), false, far, edge));
				assertTrue(DarkTerrain.stale(square(far - DarkTerrain.BUILT + 1), false, far, edge));
				assertTrue(DarkTerrain.stale(0, true, far, edge) || far - edge - DarkTerrain.BUILT <= 0);
				for (double out = 0; out < 2 * far; out += 0.25) {
					// However far out a section is when it is built, the camera has to move before it is built again.
					assertFalse(DarkTerrain.stale(square(out), DarkTerrain.edge(square(out), far, edge), far, edge), far + " with " + edge + " at " + out);
				}
			}
		}
	}

	@Test
	void whereLittleIsDrawnAllOfItIsTheEdge() {
		// The edge is wider than what is drawn: whole from a little way off, and never built again for being near.
		assertTrue(DarkTerrain.edge(square(DarkTerrain.BUILT + 1), 32, 128));
		assertFalse(DarkTerrain.stale(0, true, 32, 128));
	}

	@Test
	void withoutAnEdgeNothingIsOfIt() {
		assertFalse(DarkTerrain.edge(square(100000), 192, 0));
		assertFalse(DarkTerrain.stale(square(100000), false, 192, 0));
		// What was built as of the edge is built again as it is.
		assertTrue(DarkTerrain.stale(square(100), true, 192, 0));
	}

	@Test
	void lodModsIncludeFrizzzlesDreamAndExposeDetectionState() {
		java.util.List<String> mods = java.util.List.of(DarkTerrain.LOD_MODS);
		assertTrue(mods.contains("voxy"));
		assertTrue(mods.contains("distanthorizons"));
		assertTrue(mods.contains("frizzzles_dream"));

		boolean prev = DarkTerrain.hasLodMod();
		try {
			DarkTerrain.lod(true);
			assertTrue(DarkTerrain.hasLodMod());
			DarkTerrain.lod(false);
			assertFalse(DarkTerrain.hasLodMod());
		} finally {
			DarkTerrain.lod(prev);
		}
	}

	@Test
	void chunkGridSnapshotEvaluatesArrivingWithoutTouchingClientLevel() {
		int size = 11; // covers [-5..5] x [-5..5]
		long[] bits = new long[(size * size + 63) >>> 6];
		for (int i = 0; i < size * size; i++) {
			bits[i >>> 6] |= 1L << (i & 63);
		}
		DarkTerrain.ChunkGrid full = new DarkTerrain.ChunkGrid(-5, -5, size, bits.clone());
		assertTrue(full.hasChunk(0, 0));
		assertFalse(full.hasChunk(6, 0));
		// Fully surrounded 5x5 neighborhood around (0, 0) -> not arriving even past ARRIVING distance.
		assertFalse(full.arriving(square(DarkTerrain.ARRIVING + 32), 0, 0));
		// Within ARRIVING distance -> never considered arriving even if missing chunks.
		int missingIdx = (0 - (-5)) * size + (2 - (-5)); // chunk (2, 0)
		bits[missingIdx >>> 6] &= ~(1L << (missingIdx & 63));
		DarkTerrain.ChunkGrid withHole = new DarkTerrain.ChunkGrid(-5, -5, size, bits);
		assertFalse(withHole.arriving(square(DarkTerrain.ARRIVING), 0, 0));
		assertTrue(withHole.arriving(square(DarkTerrain.ARRIVING + 1), 0, 0));
		// Farther than 2 chunks from the hole (e.g. (-2, 0)) -> still fully surrounded in 5x5.
		assertFalse(withHole.arriving(square(DarkTerrain.ARRIVING + 32), -2, 0));
	}
}
