package dev.microvoxel.terrain.storage;

import java.io.IOException;
import java.util.Arrays;

/**
 * Dependency-free, bounds-checked LZ4 block codec for high-throughput section storage and network transport.
 * Uses a thread-local 4096-entry hash table for zero-GC compression and validates all offsets/lengths on decode.
 */
public final class FastLz4 {
	private static final int HASH_LOG = 12;
	private static final int HASH_SIZE = 1 << HASH_LOG;
	private static final int HASH_SHIFT = 32 - HASH_LOG;
	private static final int MIN_MATCH = 4;
	private static final int LAST_LITERALS = 5;
	private static final int MF_LIMIT = 12;
	private static final int MAX_DISTANCE = 65535;

	private static final ThreadLocal<int[]> HASH_TABLE = ThreadLocal.withInitial(() -> new int[HASH_SIZE]);

	private FastLz4() {
	}

	public static int maxCompressedLength(int srcLen) {
		return srcLen + (srcLen >>> 8) + 16;
	}

	/** Compresses {@code src[0..srcLen)} into {@code dst[0..)} and returns the compressed byte length. */
	public static int compress(byte[] src, int srcLen, byte[] dst) {
		if (srcLen == 0) {
			return 0;
		}
		int[] table = HASH_TABLE.get();
		Arrays.fill(table, -1);

		int sOff = 0;
		int dOff = 0;
		int anchor = 0;
		int limit = srcLen - LAST_LITERALS;
		int mfLimit = srcLen - MF_LIMIT;

		if (srcLen >= MF_LIMIT) {
			table[hash4(src, 0)] = 0;
			sOff = 1;
			mainLoop:
			while (true) {
				int forwardOff = sOff;
				int step = 1;
				int searchMatchNb = 1 << 6;
				int ref;
				do {
					sOff = forwardOff;
					forwardOff += step;
					step = searchMatchNb++ >>> 6;
					if (forwardOff > mfLimit) {
						break mainLoop;
					}
					int h = hash4(src, sOff);
					ref = table[h];
					table[h] = sOff;
				} while (ref < 0 || (sOff - ref) > MAX_DISTANCE || !equals4(src, ref, sOff));

				// Catch up backwards where possible
				while (sOff > anchor && ref > 0 && src[sOff - 1] == src[ref - 1]) {
					sOff--;
					ref--;
				}

				int litLen = sOff - anchor;
				int tokenOff = dOff++;
				if (litLen >= 15) {
					dst[tokenOff] = (byte) 0xF0;
					dOff = writeVarLen(dst, dOff, litLen - 15);
				} else {
					dst[tokenOff] = (byte) (litLen << 4);
				}
				System.arraycopy(src, anchor, dst, dOff, litLen);
				dOff += litLen;

				while (true) {
					int offset = sOff - ref;
					dst[dOff++] = (byte) offset;
					dst[dOff++] = (byte) (offset >>> 8);

					sOff += MIN_MATCH;
					ref += MIN_MATCH;
					int matchStart = sOff;
					while (sOff < limit && src[sOff] == src[ref]) {
						sOff++;
						ref++;
					}
					int matchLen = sOff - matchStart;
					if (matchLen >= 15) {
						dst[tokenOff] |= 0x0F;
						dOff = writeVarLen(dst, dOff, matchLen - 15);
					} else {
						dst[tokenOff] |= (byte) matchLen;
					}
					anchor = sOff;
					if (sOff > mfLimit) {
						break mainLoop;
					}
					table[hash4(src, sOff - 2)] = sOff - 2;
					int h = hash4(src, sOff);
					ref = table[h];
					table[h] = sOff;
					if (ref < 0 || (sOff - ref) > MAX_DISTANCE || !equals4(src, ref, sOff)) {
						break;
					}
					tokenOff = dOff++;
					dst[tokenOff] = 0;
				}
				sOff++;
			}
		}

		// Trailing literals
		int lastLit = srcLen - anchor;
		int tokenOff = dOff++;
		if (lastLit >= 15) {
			dst[tokenOff] = (byte) 0xF0;
			dOff = writeVarLen(dst, dOff, lastLit - 15);
		} else {
			dst[tokenOff] = (byte) (lastLit << 4);
		}
		System.arraycopy(src, anchor, dst, dOff, lastLit);
		return dOff + lastLit;
	}

	/** Decompresses {@code src[srcOff..srcOff+srcLen)} into {@code dst[0..dstLen)}, validating every bound. */
	public static void decompress(byte[] src, int srcOff, int srcLen, byte[] dst, int dstLen) throws IOException {
		if (dstLen == 0) {
			if (srcLen != 0) throw new IOException("Trailing bytes in empty LZ4 block");
			return;
		}
		int sEnd = srcOff + srcLen;
		int s = srcOff;
		int d = 0;
		while (s < sEnd) {
			int token = src[s++] & 0xFF;
			int litLen = token >>> 4;
			if (litLen == 15) {
				int add;
				do {
					if (s >= sEnd) throw new IOException("Truncated LZ4 literal length");
					add = src[s++] & 0xFF;
					litLen += add;
					if (litLen > dstLen - d) throw new IOException("LZ4 literal length exceeds output size");
				} while (add == 255);
			}
			if (s + litLen > sEnd || d + litLen > dstLen) {
				throw new IOException("LZ4 literal out of bounds");
			}
			System.arraycopy(src, s, dst, d, litLen);
			s += litLen;
			d += litLen;
			if (s >= sEnd) {
				break;
			}
			if (s + 2 > sEnd) {
				throw new IOException("Truncated LZ4 match offset");
			}
			int offset = (src[s++] & 0xFF) | ((src[s++] & 0xFF) << 8);
			if (offset == 0 || offset > d) {
				throw new IOException("Invalid LZ4 match offset: " + offset);
			}
			int matchLen = (token & 0x0F) + MIN_MATCH;
			if ((token & 0x0F) == 15) {
				int add;
				do {
					if (s >= sEnd) throw new IOException("Truncated LZ4 match length");
					add = src[s++] & 0xFF;
					matchLen += add;
					if (matchLen > dstLen - d) throw new IOException("LZ4 match length exceeds output size");
				} while (add == 255);
			}
			if (d + matchLen > dstLen) {
				throw new IOException("LZ4 match overflows output buffer");
			}
			int matchPos = d - offset;
			if (offset >= matchLen) {
				System.arraycopy(dst, matchPos, dst, d, matchLen);
				d += matchLen;
			} else {
				for (int i = 0; i < matchLen; i++) {
					dst[d++] = dst[matchPos++];
				}
			}
		}
		if (d != dstLen) {
			throw new IOException("LZ4 output size mismatch: expected " + dstLen + ", got " + d);
		}
	}

	private static int writeVarLen(byte[] dst, int dOff, int len) {
		while (len >= 255) {
			dst[dOff++] = (byte) 255;
			len -= 255;
		}
		dst[dOff++] = (byte) len;
		return dOff;
	}

	private static int hash4(byte[] b, int off) {
		int v = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
		return (v * 0x9E3779B1) >>> HASH_SHIFT;
	}

	private static boolean equals4(byte[] b, int a, int c) {
		return b[a] == b[c] && b[a + 1] == b[c + 1] && b[a + 2] == b[c + 2] && b[a + 3] == b[c + 3];
	}
}
