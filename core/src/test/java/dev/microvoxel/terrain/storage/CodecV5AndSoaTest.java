package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import dev.microvoxel.terrain.geometry.FineMask;
import org.junit.jupiter.api.Test;

class CodecV5AndSoaTest {
	@Test
	void fastLz4RoundTripsAllPatternsAndRejectsCorruption() throws Exception {
		Random rng = new Random(0x12405678L);
		byte[][] cases = {
				new byte[0],
				new byte[] { 42 },
				new byte[64], // all zeros (overlapping RLE match)
				"microvoxel-microvoxel-microvoxel-microvoxel-terrain-terrain-1234567890".getBytes(),
				new byte[4096],
				new byte[16384]
		};
		// Fill case 4 with structured repetitive terrain-like pattern
		for (int i = 0; i < cases[4].length; i++) {
			cases[4][i] = (byte) ((i & 7) == 0 ? (i >>> 3) : 0);
		}
		// Fill case 5 with incompressible random noise
		rng.nextBytes(cases[5]);

		for (byte[] src : cases) {
			byte[] comp = new byte[FastLz4.maxCompressedLength(src.length)];
			int compLen = FastLz4.compress(src, src.length, comp);
			byte[] out = new byte[src.length];
			FastLz4.decompress(comp, 0, compLen, out, src.length);
			assertArrayEquals(src, out);
		}

		// Corrupt offset = 0 must throw IOException
		byte[] badOffset = new byte[] { 0x10, 0x77, 0x00, 0x00 };
		assertThrows(IOException.class, () -> FastLz4.decompress(badOffset, 0, badOffset.length, new byte[16], 16));
		// Truncated stream must throw IOException
		byte[] trunc = new byte[] { (byte) 0xF0 };
		assertThrows(IOException.class, () -> FastLz4.decompress(trunc, 0, trunc.length, new byte[32], 32));
	}

	@Test
	void heightfield8SwarPackUnpackMatchesBruteForce() {
		Random rng = new Random(0x8F8F8F8FL);
		for (int trial = 0; trial < 200; trial++) {
			long[] layers = new long[8];
			for (int z = 0; z < 8; z++) {
				for (int x = 0; x < 8; x++) {
					int h = rng.nextInt(9);
					for (int y = 0; y < h; y++) {
						layers[y] |= 1L << (x + 8 * z);
					}
				}
			}
			assertTrue(TerrainFine.isHeightField(layers, 0));
			long[] hf = new long[4];
			TerrainFine.packHeightField(layers, 0, hf, 0);
			long[] unpacked = new long[8];
			TerrainFine.unpackHeightField(hf, 0, unpacked, 0);
			assertArrayEquals(layers, unpacked);

			// Flip a floating bit in layer 7 without layer 6 -> must not be a heightfield
			layers[6] &= ~1L;
			layers[7] |= 1L;
			assertFalse(TerrainFine.isHeightField(layers, 0));
		}
	}

	@Test
	void soaSnapshotAndCodecV5AchieveHighCompressionAndExactRoundTrip() throws Exception {
		Random rng = new Random(0x50A0C0DE1L);
		TerrainSectionSnapshot.Builder b = TerrainSectionSnapshot.Builder.acquire(TerrainSectionSnapshot.EMPTY);
		TerrainFine[] expectedFines = new TerrainFine[4096];
		long[] expectedMasks = new long[4096];
		int hfExpected = 0, fullExpected = 0;

		try {
			// Populate 2048 active blocks: 1600 Heightfield-8 slopes + 400 Full-8 overhangs + 48 pure 1/4
			for (int i = 0; i < 2048; i++) {
				int idx = i * 2;
				if (i < 1600) {
					// Smooth-ish 1/8 sloped heightfield
					long[] layers = new long[8];
					int baseH = 2 + ((idx & 15) / 4);
					for (int z = 0; z < 8; z++) {
						for (int x = 0; x < 8; x++) {
							int h = dev.microvoxel.MathCompat.clamp(baseH + ((x + z) / 5), 1, 7);
							for (int y = 0; y < h; y++) layers[y] |= 1L << (x + 8 * z);
						}
					}
					TerrainFine f = TerrainFine.of(layers);
					assertNotNull(f);
					b.setFineLayers(idx, layers, 0);
					expectedFines[idx] = f;
					expectedMasks[idx] = f.coarse();
					hfExpected++;
				} else if (i < 2000) {
					// Overhanging cave ceiling / wall (mostly vertically coherent layers -> Y-XOR crushes it)
					long[] layers = new long[8];
					long wall = 0xFFFF_FFFF_0000_0000L | (1L << (i & 31));
					for (int y = 2; y < 8; y++) layers[y] = wall ^ (y == 2 ? 0xFFL : 0L);
					TerrainFine f = TerrainFine.of(layers);
					assertNotNull(f);
					b.setFineLayers(idx, layers, 0);
					expectedFines[idx] = f;
					expectedMasks[idx] = f.coarse();
					fullExpected++;
				} else {
					long m = 0x0000_FFFF_FFFF_FFFFL;
					b.set(idx, m);
					expectedMasks[idx] = m;
				}
			}
			// Add a hybrid record on one of the blocks
			long hybCells = expectedMasks[0] & 0xFFFFL;
			if (TerrainHybrid.fits(expectedMasks[0], hybCells)) {
				b.hybrid(0, new TerrainHybrid(hybCells, 3));
			}

			TerrainSectionSnapshot snap = b.build().withRevision(77);
			assertEquals(2048, snap.size());
			assertEquals(hfExpected, snap.heightFieldFineCount());
			assertEquals(fullExpected, snap.fullFineCount());
			assertEquals(hfExpected + fullExpected, snap.fineCount());

			// Memory budget check: 1600*32 + 400*64 + overhead << 120 KB (vs ~241 KB legacy)
			assertTrue(snap.storedBytes() < 120_000, "SOA storedBytes too large: " + snap.storedBytes());

			// Verify zero-alloc SOA accessors match reference
			long[] tmp = new long[8];
			for (int i = 0; i < 4096; i++) {
				assertEquals(expectedMasks[i], snap.mask(i));
				if (expectedFines[i] != null) {
					assertTrue(snap.hasFine(i));
					assertTrue(snap.copyFineLayers(i, tmp, 0));
					for (int y = 0; y < 8; y++) assertEquals(expectedFines[i].layer(y), tmp[y]);
					assertEquals(expectedFines[i].inscribedCoarse(), snap.fineInscribedCoarse(i));
					assertEquals(FineMask.boundary(expectedFines[i], 0, true), snap.fineBoundary(i, 0, true));
					assertEquals(FineMask.boundary(expectedFines[i], 1, false), snap.fineBoundary(i, 1, false));
					assertEquals(FineMask.boundary(expectedFines[i], 2, true), snap.fineBoundary(i, 2, true));
				} else {
					assertFalse(snap.hasFine(i));
				}
			}

			// Codec v5 compression & exact round-trip check
			byte[] encoded = TerrainSectionCodec.encode(snap);
			assertEquals(TerrainSectionCodec.V5_VERSION, encoded[0] & 0xFF);
			// Raw 2000 fine blocks alone would be ~135 KB; v5 LZ4 should be tiny (< 25 KB)!
			assertTrue(encoded.length < 25_000, "Codec v5 should compress dense 1/8 section under 25 KB, got " + encoded.length);

			TerrainSectionSnapshot restored = TerrainSectionCodec.decode(encoded);
			assertEquals(snap.revision(), restored.revision());
			assertEquals(snap.size(), restored.size());
			assertEquals(snap.heightFieldFineCount(), restored.heightFieldFineCount());
			assertEquals(snap.fullFineCount(), restored.fullFineCount());
			assertEquals(snap.hybridCount(), restored.hybridCount());
			for (int i = 0; i < 4096; i++) {
				assertEquals(expectedMasks[i], restored.mask(i));
				assertEquals(expectedFines[i], restored.fine(i));
			}

			// Reject truncated v5 payload
			assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(encoded, encoded.length - 5)));
		} finally {
			b.release();
		}
	}
}
