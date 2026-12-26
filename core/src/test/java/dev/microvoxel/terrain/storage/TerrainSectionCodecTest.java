package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

class TerrainSectionCodecTest {
	@org.junit.jupiter.api.Test
	void compactPointEditsMatchBatchEditsAcrossSparseDenseTransitions() {
		var random = new java.util.Random(0x716e);
		TerrainSectionSnapshot point = TerrainSectionSnapshot.EMPTY;
		TerrainSectionSnapshot.Builder batch = new TerrainSectionSnapshot.Builder();
		for (int i = 0; i < 12_000; i++) {
			int index = i < 4096 ? i : random.nextInt(4096);
			long mask = i < 4096 || random.nextBoolean() ? random.nextLong() | 1L : 0;
			long old = point.mask(index), revision = point.revision();
			TerrainSectionSnapshot previous = point;
			point = point.with(index, mask);
			batch.set(index, mask);
			assertEquals(old, previous.mask(index));
			assertEquals(mask, point.mask(index));
			assertEquals(revision + (old == mask ? 0 : 1), point.revision());
			if ((i & 127) == 0) {
				TerrainSectionSnapshot reference = batch.build();
				assertEquals(reference.size(), point.size());
				for (int cell = 0; cell < 4096; cell++) {
					assertEquals(reference.mask(cell), point.mask(cell));
				}
			}
		}
		for (int i = 0; i < 4096; i++) {
			point = point.with(i, 0);
		}
		assertEquals(0, point.size());
		assertEquals(0, point.storedBytes());
		assertThrows(ArithmeticException.class, () -> TerrainSectionSnapshot.EMPTY.withRevision(Long.MAX_VALUE).with(0, 1));
	}
	@Test
	void sparseAndDenseSectionsRoundTripWithoutLosingSignBitsOrRevisions() throws Exception {
		Random random = new Random(20261009);
		for (int size : new int[] { 0, 1, 16, 256, 2048, 3276, 3277, 4096 }) {
			var builder = new TerrainSectionSnapshot.Builder();
			for (int i = 0; i < size; i++) {
				builder.set(i, i == 0 ? Long.MIN_VALUE : i == 1 ? -1 : random.nextLong() | 1L);
			}
			var original = builder.build().withRevision(3000);
			byte[] encoded = TerrainSectionCodec.encode(original);
			assertTrue(encoded.length <= TerrainSectionCodec.MAX_BYTES);
			var restored = TerrainSectionCodec.decode(encoded);
			assertEquals(original.revision(), restored.revision());
			assertEquals(size, restored.size());
			for (int i = 0; i < 4096; i++) {
				assertEquals(original.mask(i), restored.mask(i));
			}
			assertArrayEquals(encoded, TerrainSectionCodec.encode(restored));
		}
	}

	@Test
	void editsDoNotMutatePreviouslyPublishedSnapshots() {
		var builder = new TerrainSectionSnapshot.Builder();
		builder.set(4095, Long.MIN_VALUE);
		var first = builder.build();
		builder.set(4095, -1);
		assertEquals(Long.MIN_VALUE, first.mask(4095));
		var edit = first.edit();
		edit.set(4095, 0);
		edit.set(0, 7);
		var second = edit.build();
		assertEquals(Long.MIN_VALUE, first.mask(4095));
		assertEquals(0, second.mask(4095));
		assertEquals(7, second.mask(0));
		assertEquals(first.revision() + 1, second.revision());
		assertEquals(first.revision(), first.edit().build().revision());
		assertEquals(0, TerrainSectionSnapshot.EMPTY.size());
	}

	@Test
	void recordsAreVisitedInOrderAndCountedInWhatIsStored() {
		Random random = new Random(64);
		for (int size : new int[] { 1, 63, 64, 65, 700, 2047, 2048 }) {
			var builder = new TerrainSectionSnapshot.Builder();
			long[] expected = new long[4096];
			for (int placed = 0; placed < size;) {
				int index = placed < 3 ? new int[] { 0, 63, 4095 }[placed] : random.nextInt(4096);
				if (expected[index] == 0) {
					expected[index] = random.nextLong() | 1L;
					builder.set(index, expected[index]);
					placed++;
				}
			}
			var section = builder.build();
			int[] last = { -1 }, count = { 0 };
			section.forEach((index, mask) -> {
				assertTrue(index > last[0]);
				assertEquals(expected[index], mask);
				last[0] = index;
				count[0]++;
			});
			assertEquals(size, count[0]);
			assertEquals(size, section.size());
			assertTrue(section.storedBytes() >= size * Long.BYTES);
			for (int index = 0; index < 4096; index++) {
				assertEquals(expected[index], section.mask(index));
			}
		}
		assertThrows(IllegalArgumentException.class, () -> TerrainSectionSnapshot.EMPTY.mask(4096));
		assertThrows(IllegalArgumentException.class, () -> TerrainSectionSnapshot.EMPTY.mask(-1));
	}

	@Test
	void malformedAndUnboundedPayloadsAreRejectedBeforePublication() {
		var builder = new TerrainSectionSnapshot.Builder();
		builder.set(1, 7);
		builder.set(2, Long.MIN_VALUE);
		byte[] valid = TerrainSectionCodec.encode(builder.build());
		byte[] version = valid.clone();
		version[0] = 2;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(version));
		byte[] count = valid.clone();
		ByteBuffer.wrap(count).putShort(10, (short) 4097);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(count));
		byte[] duplicate = valid.clone();
		ByteBuffer.wrap(duplicate).putShort(22, (short) 1);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(duplicate));
		byte[] invalidIndex = valid.clone();
		ByteBuffer.wrap(invalidIndex).putShort(12, (short) 4096);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(invalidIndex));
		byte[] emptyRecord = valid.clone();
		ByteBuffer.wrap(emptyRecord).putLong(14, 0);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(emptyRecord));
		byte[] negativeRevision = valid.clone();
		ByteBuffer.wrap(negativeRevision).putLong(2, -1);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(negativeRevision));
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(valid, valid.length - 1)));
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(valid, valid.length + 1)));
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(new byte[TerrainSectionCodec.MAX_BYTES + 1]));
	}

	@Test
	void sparseStorageKeepsOnlyActualGeometryAndHandlesNegativeWorldCoordinates() {
		var builder = new TerrainSectionSnapshot.Builder();
		for (int i = 0; i < 256; i++) {
			builder.set(i, -1);
		}
		// The masks of the records, and the 64 words that say which blocks have one and where theirs begin.
		assertEquals(256 * 8 + 64 * (8 + 2), builder.build().storedBytes());
		assertEquals(4095, TerrainSectionSnapshot.index(-1, -1, -1));
		assertEquals(0, TerrainSectionSnapshot.index(-16, -16, -16));
		assertThrows(IllegalArgumentException.class, () -> builder.set(4096, 1));
		assertThrows(IllegalArgumentException.class, () -> builder.mask(-1));
	}

	@Test
	void legacyEncodedLengthMatchesActualEncodedBytesAcrossLayouts() {
		Random random = new Random(1337);
		for (int size : new int[] { 0, 1, 31, 32, 100, 3276, 3277, 4096 }) {
			var builder = new TerrainSectionSnapshot.Builder();
			for (int i = 0; i < size; i++) {
				builder.set(i, i == 0 ? -1L : (random.nextLong() | 1L));
			}
			var plain = builder.build();
			assertEquals(TerrainSectionCodec.encodeLegacy(plain).length, TerrainSectionCodec.legacyEncodedLength(plain),
					"Plain legacy length mismatch for size=" + size);

			if (size > 0) {
				var withHybrid = plain.withHybrid(0, new TerrainHybrid(0x0000_0000_0000_FFFFL, 2));
				assertEquals(TerrainSectionCodec.encodeLegacy(withHybrid).length, TerrainSectionCodec.legacyEncodedLength(withHybrid),
						"Hybrid legacy length mismatch for size=" + size);
				var body = new dev.microvoxel.terrain.rock.RockBody(4.5, 4.5, 4.5,
						new float[] { 1, 0, 0, 1, -1, 0, 0, 1, 0, 1, 0, 1, 0, -1, 0, 1, 0, 0, 1, 1, 0, 0, -1, 1 }, 1);
				var withBody = withHybrid.withBodies(new dev.microvoxel.terrain.rock.RockBody[] { body });
				assertEquals(TerrainSectionCodec.encodeLegacy(withBody).length, TerrainSectionCodec.legacyEncodedLength(withBody),
						"Hybrid+body legacy length mismatch for size=" + size);
			}
		}
	}
}
