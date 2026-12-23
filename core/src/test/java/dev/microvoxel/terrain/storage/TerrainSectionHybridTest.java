package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.rock.RockBody;

class TerrainSectionHybridTest {
	private static final long LOWER = 0xffffffffL, LOWEST = 0xffffL;

	@Test
	void secondMaterialsAreKeptWithTheirSection() throws IOException {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, -1L).with(900, LOWER)
				.withHybrid(7, new TerrainHybrid(LOWER, 3)).withHybrid(900, new TerrainHybrid(LOWEST, 12));
		byte[] bytes = TerrainSectionCodec.encode(section);
		assertEquals(TerrainSectionCodec.HYBRID_VERSION, bytes[0]);
		assertEquals(12 + 2 * 10 + 1 + 2 + 2 * 11, bytes.length);
		TerrainSectionSnapshot read = TerrainSectionCodec.decode(bytes);
		assertEquals(section.revision(), read.revision());
		assertEquals(2, read.hybridCount());
		assertEquals(new TerrainHybrid(LOWER, 3), read.hybrid(7));
		assertEquals(new TerrainHybrid(LOWEST, 12), read.hybrid(900));
		assertNull(read.hybrid(8));
		// Without them, it is written as it was before there were any.
		byte[] plain = TerrainSectionCodec.encode(read.withHybrid(7, null).withHybrid(900, null));
		assertEquals(TerrainSectionCodec.FORMAT_VERSION, plain[0]);
		assertEquals(12 + 2 * 10, plain.length);
	}

	@Test
	void stonesAndSecondMaterialsAreKeptTogether() throws IOException {
		RockBody body = new RockBody(4.5, 70.5, 3.25, new float[] { 1, 0, 0, 2, -1, 0, 0, 2, 0, 1, 0, 1, 0, -1, 0, 1, 0, 0, 1, 1.5f, 0, 0, -1, 1.5f }, 1);
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, -1L).withBodies(new RockBody[] { body })
				.withHybrid(7, new TerrainHybrid(LOWEST, 0));
		TerrainSectionSnapshot read = TerrainSectionCodec.decode(TerrainSectionCodec.encode(section));
		assertArrayEquals(section.bodies(), read.bodies());
		assertEquals(new TerrainHybrid(LOWEST, 0), read.hybrid(7));
	}

	@Test
	void aSecondMaterialKeepsWhatIsLeftOfItsCells() {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, -1L).withHybrid(7, new TerrainHybrid(LOWER, 3));
		// Taking away cells of the first material: the second is now more than half, and is dropped.
		assertNull(section.with(7, LOWER | 1L << 40).hybrid(7));
		// Taking away cells of the second: what is left of it stays.
		assertEquals(new TerrainHybrid(LOWEST, 3), section.with(7, ~(LOWER ^ LOWEST)).hybrid(7));
		assertNull(section.with(7, 0).hybrid(7));
		assertEquals(0, section.with(7, 0).hybridCount());
		// Other blocks leave it be.
		assertEquals(section.hybrid(7), section.with(8, 1).hybrid(7));
		TerrainSectionSnapshot.Builder builder = section.edit();
		builder.set(7, ~LOWEST);
		assertEquals(new TerrainHybrid(LOWER & ~LOWEST, 3), builder.build().hybrid(7));
	}

	@Test
	void secondMaterialsMustFit() {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, LOWER);
		assertThrows(IllegalArgumentException.class, () -> section.withHybrid(7, new TerrainHybrid(LOWER, 1)));
		assertThrows(IllegalArgumentException.class, () -> section.withHybrid(7, new TerrainHybrid(1L << 40, 1)));
		assertThrows(IllegalArgumentException.class, () -> section.withHybrid(8, new TerrainHybrid(1, 1)));
		assertThrows(IllegalArgumentException.class, () -> new TerrainHybrid(0, 1));
		assertThrows(IllegalArgumentException.class, () -> new TerrainHybrid(1, 256));
		assertTrue(TerrainHybrid.fits(LOWER, LOWEST));
		assertFalse(TerrainHybrid.fits(LOWER, LOWER));
	}

	@Test
	void secondMaterialsThatDoNotFitAreRefused() {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, -1L).with(9, -1L)
				.withHybrid(7, new TerrainHybrid(LOWER, 3)).withHybrid(9, new TerrainHybrid(LOWEST, 4));
		byte[] bytes = TerrainSectionCodec.encode(section);
		int hybrids = 12 + 2 * 10 + 1 + 2;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
		byte[] twice = bytes.clone();
		System.arraycopy(twice, hybrids, twice, hybrids + 11, 2);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(twice));
		byte[] elsewhere = bytes.clone();
		elsewhere[hybrids + 1] = 8;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(elsewhere));
		byte[] most = bytes.clone();
		Arrays.fill(most, hybrids + 2, hybrids + 10, (byte) -1);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(most));
		byte[] parts = bytes.clone();
		parts[12 + 2 * 10] = 1;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(parts));
	}
}
