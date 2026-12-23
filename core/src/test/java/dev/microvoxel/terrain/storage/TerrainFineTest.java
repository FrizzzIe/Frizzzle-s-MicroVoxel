package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterMask;

class TerrainFineTest {
	/** A quarter cell's worth of eighths in the corner of a block, less one of them. */
	private static TerrainFine corner() {
		long[] layers = TerrainFine.whole(1L << QuarterMask.index(0, 0, 0));
		layers[1] &= ~(1L << TerrainFine.index(1, 1));
		return TerrainFine.of(layers);
	}

	@Test
	void eighthsAreOnlyKeptWhereTheyAreFinerThanTheQuarters() {
		assertNull(TerrainFine.of(TerrainFine.whole(0x00ff_0000_ffffL)));
		TerrainFine fine = corner();
		assertNotNull(fine);
		assertEquals(1L, fine.coarse());
		assertTrue(fine.fits(1L));
		assertTrue(fine.has(0, 0, 0));
		assertFalse(fine.has(1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> TerrainFine.of(new long[4]));
	}

	@Test
	void aBlockThatChangesKeepsItsEighthsWhereItKeepsItsQuarters() {
		TerrainFine fine = corner();
		// It gets a quarter: that is whole, and the one that it had is as it was.
		long more = 1L | 1L << QuarterMask.index(3, 3, 3);
		TerrainFine grown = fine.within(more);
		assertTrue(grown.fits(more));
		assertFalse(grown.has(1, 1, 1));
		assertTrue(grown.has(7, 7, 7));
		// It loses the quarter that was finer, and is no finer than its quarters.
		assertNull(grown.within(1L << QuarterMask.index(3, 3, 3)));
		assertSame(fine, fine.within(1L));
	}

	@Test
	void theSidesOfEighthsAreTheirQuartersWhereThoseAreFull() {
		TerrainFine fine = corner();
		// The face at x = 0 is all four of the corner quarter but for none, as the missing one is inside.
		long west = FineMask.boundary(fine, 0, false);
		assertEquals(0x0303L, west);
		assertEquals(1, FineMask.down(west));
		assertEquals(0, FineMask.down(west & ~1L));
		assertEquals(0x0303L, FineMask.up(1));
		assertEquals(-1L, FineMask.up(0xFFFF));
		assertEquals(0xFFFF, FineMask.down(-1L));
	}

	@Test
	void theFacesOfEighthsAreWhereTheyAreNotAgainstEachOther() {
		long[] layers = new long[TerrainFine.SIZE];
		// Two eighths one over the other, with nothing else.
		layers[0] = 1L;
		layers[1] = 1L;
		TerrainFine fine = TerrainFine.of(layers);
		List<int[]> faces = new ArrayList<>();
		FineMask.forEachFace(fine, null, (axis, positive, plane, u, v, width, height) -> faces.add(new int[] { axis, positive ? 1 : 0, plane, u, v, width, height }));
		// Four sides of two eighths each, which are one rectangle each, and a top and a bottom.
		assertEquals(6, faces.size());
		int area = 0;
		for (int[] face : faces) {
			area += face[5] * face[6];
			if (face[0] == 1) {
				assertEquals(face[1] == 1 ? 2 : 0, face[2]);
			}
		}
		assertEquals(10, area);
		// Against a neighbour that covers the side, there is no face there.
		long[] covered = new long[6];
		covered[0] = -1L;
		faces.clear();
		FineMask.forEachFace(fine, covered, (axis, positive, plane, u, v, width, height) -> faces.add(new int[] { axis }));
		assertEquals(5, faces.size());
	}

	@Test
	void eighthsAreReadAsTheyWereWritten() throws IOException {
		TerrainFine fine = corner();
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, 1L).withFine(7, fine).with(9, 0xffL);
		byte[] bytes = TerrainSectionCodec.encode(section);
		assertEquals(TerrainSectionCodec.V5_VERSION, bytes[0]);
		TerrainSectionSnapshot read = TerrainSectionCodec.decode(bytes);
		assertEquals(fine, read.fine(7));
		assertNull(read.fine(9));
		assertEquals(1, read.fineCount());
		// A block that loses the cells that were finer is no finer, and the section is written as it was before.
		TerrainSectionSnapshot lost = read.with(7, 0xff00L);
		assertNull(lost.fine(7));
		assertEquals(TerrainSectionCodec.FORMAT_VERSION, TerrainSectionCodec.encode(lost)[0]);
		// Eighths that are not of the block's cells are not taken.
		assertThrows(IllegalArgumentException.class, () -> section.edit().fine(9, fine));
	}
}
