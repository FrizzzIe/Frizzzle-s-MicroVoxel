package dev.microvoxel.terrain.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import com.google.common.collect.Interner;
import com.google.common.collect.Interners;

import dev.microvoxel.terrain.rock.RockBody;

/**
 * Versioned and bounded section encoding, shared by disk and network adapters.
 *
 * <p>Versions 1–4 are legacy uncompressed formats (kept readable for seamless world migration, and used for tiny
 * pure-1/4 sections where compression would add overhead).
 *
 * <p>Version 5 ({@link #V5_VERSION}) is the high-density SOA + LZ4 format:
 * <ul>
 *   <li>Eliminates redundant 1/4 masks for fine blocks (reconstructed in O(1) via BMI2 {@code PEXT}).</li>
 *   <li>Stores fine heightfields as compact 32-byte {@code Heightfield-8} records and arbitrary 1/8 blocks with
 *       Y-layer XOR delta pre-filtering ({@code l[y] ^ l[y-1]}).</li>
 *   <li>Compresses the structured payload with {@link FastLz4} (typically 8x–15x on dense 1/8 sections).</li>
 * </ul>
 */
public final class TerrainSectionCodec {
	public static final int FORMAT_VERSION = 1, BODIES_VERSION = 2, HYBRID_VERSION = 3, FINE_VERSION = 4, V5_VERSION = 5;
	private static final int BODY_BYTES = 3 * Double.BYTES + 2 + RockBody.MAX_PLANES * 4 * Float.BYTES, HYBRID_BYTES = 2 + Long.BYTES + 1;
	private static final int FINE_BYTES = 2 + 1 + TerrainFine.SIZE * Long.BYTES;
	public static final int MAX_BYTES = 12 + 4096 * Long.BYTES + 1 + 2 + RockBody.MAX_PER_SECTION * BODY_BYTES + 2 + 4096 * HYBRID_BYTES + 2 + 4096 * FINE_BYTES;
	private static final int SPARSE = 1, DENSE = 2;
	private static final int HAS_BODIES = 1, HAS_HYBRIDS = 2, HAS_FINE = 4;
	private static final int V5_FLAG_LZ4 = 1;
	private static final int V5_PART_QONLY = 1, V5_PART_HF8 = 2, V5_PART_FULL8 = 4, V5_PART_BODIES = 8, V5_PART_HYBRIDS = 16;
	/** Minimum raw size above which non-fine sections also switch to v5 LZ4 compression. */
	private static final int V5_COMPRESS_MIN_BLOCKS = 32;
	/** A stone is kept with every section it has cells in, and is to be one stone in memory all the same. */
	private static final Interner<RockBody> BODIES = Interners.newWeakInterner();

	private TerrainSectionCodec() {
	}

	public static byte[] encode(TerrainSectionSnapshot section) {
		if (section.fineCount() > 0) {
			return encodeV5(section);
		}
		if (section.size() >= V5_COMPRESS_MIN_BLOCKS) {
			byte[] v5 = encodeV5(section);
			if (v5.length < legacyEncodedLength(section)) {
				return v5;
			}
		}
		return encodeLegacy(section);
	}

	/**
	 * Computes the exact byte length {@link #encodeLegacy(TerrainSectionSnapshot)} produces for any non-fine section
	 * without allocating or serializing the legacy payload.
	 */
	static int legacyEncodedLength(TerrainSectionSnapshot section) {
		int size = section.size();
		boolean dense = size * 10 >= 4096 * Long.BYTES;
		int length = 12 + (dense ? 4096 * Long.BYTES : size * 10);
		int hybrids = section.hybridCount();
		if (hybrids != 0) {
			length += 1 + 2 + hybrids * HYBRID_BYTES;
		}
		RockBody[] bodies = section.bodies();
		if (bodies.length != 0) {
			length += 2;
			for (RockBody body : bodies) {
				length += 3 * Double.BYTES + 2 + body.planeCount() * 4 * Float.BYTES;
			}
		}
		return length;
	}

	/** Explicitly encodes a section using Codec v5 (SOA Heightfield-8 + Full-8 Y-XOR + LZ4). */
	public static byte[] encodeV5(TerrainSectionSnapshot section) {
		try {
			int total = section.size();
			int hfCount = section.heightFieldFineCount();
			int full8Count = section.fullFineCount();
			int qOnlyCount = total - hfCount - full8Count;
			RockBody[] bodies = section.bodies();
			int hybrids = section.hybridCount();

			int est = 16
					+ (qOnlyCount == 0 ? 0 : 2 + qOnlyCount * 10)
					+ (hfCount == 0 ? 0 : 2 + hfCount * 34)
					+ (full8Count == 0 ? 0 : 2 + full8Count * 66)
					+ (bodies.length == 0 ? 0 : 2 + bodies.length * 160)
					+ (hybrids == 0 ? 0 : 2 + hybrids * HYBRID_BYTES);
			ByteArrayOutputStream rawBuf = new ByteArrayOutputStream(est);
			DataOutputStream out = new DataOutputStream(rawBuf);

			out.writeLong(section.revision());
			out.writeShort(total);
			int parts = (qOnlyCount != 0 ? V5_PART_QONLY : 0)
					| (hfCount != 0 ? V5_PART_HF8 : 0)
					| (full8Count != 0 ? V5_PART_FULL8 : 0)
					| (bodies.length != 0 ? V5_PART_BODIES : 0)
					| (hybrids != 0 ? V5_PART_HYBRIDS : 0);
			out.writeByte(parts);

			// 1. Pure 1/4 entries (excluding any block already encoded in hf8 / full8 -> zero redundant 1/4 masks!)
			if (qOnlyCount != 0) {
				out.writeShort(qOnlyCount);
				long[] finePresent = section.finePresentRaw();
				if (finePresent == null) {
					section.forEach((index, mask) -> {
						try {
							out.writeShort(index);
							out.writeLong(mask);
						} catch (IOException e) {
							throw new IllegalStateException(e);
						}
					});
				} else {
					section.forEach((index, mask) -> {
						if ((finePresent[index >>> 6] & (1L << index)) != 0L) return;
						try {
							out.writeShort(index);
							out.writeLong(mask);
						} catch (IOException e) {
							throw new IllegalStateException(e);
						}
					});
				}
			}

			// 2. Compact 32-byte Heightfield-8 entries
			if (hfCount != 0) {
				out.writeShort(hfCount);
				long[] fineIsHf = section.fineIsHfRaw();
				long[] hf8Data = section.hf8DataRaw();
				int cursor = 0;
				for (int word = 0; word < 64; word++) {
					for (long bits = fineIsHf[word]; bits != 0L; bits &= bits - 1L) {
						int idx = (word << 6) | Long.numberOfTrailingZeros(bits);
						out.writeShort(idx);
						int base = cursor << 2;
						out.writeLong(hf8Data[base]);
						out.writeLong(hf8Data[base + 1]);
						out.writeLong(hf8Data[base + 2]);
						out.writeLong(hf8Data[base + 3]);
						cursor++;
					}
				}
			}

			// 3. General 64-byte Full-8 entries with Y-layer XOR delta pre-filtering
			if (full8Count != 0) {
				out.writeShort(full8Count);
				long[] finePresent = section.finePresentRaw();
				long[] fineIsHf = section.fineIsHfRaw();
				long[] full8Data = section.full8DataRaw();
				int cursor = 0;
				for (int word = 0; word < 64; word++) {
					long bits = finePresent[word] & (fineIsHf == null ? -1L : ~fineIsHf[word]);
					for (; bits != 0L; bits &= bits - 1L) {
						int idx = (word << 6) | Long.numberOfTrailingZeros(bits);
						out.writeShort(idx);
						int base = cursor << 3;
						long prev = 0L;
						for (int y = 0; y < TerrainFine.SIZE; y++) {
							long layer = full8Data[base + y];
							out.writeLong(layer ^ prev);
							prev = layer;
						}
						cursor++;
					}
				}
			}

			// 4. Bodies
			if (bodies.length != 0) {
				writeBodies(out, bodies);
			}

			// 5. Hybrids
			if (hybrids != 0) {
				short[] hp = section.hybridPlacesRaw();
				long[] hc = section.hybridCellsRaw();
				byte[] hm = section.hybridMaterialsRaw();
				out.writeShort(hybrids);
				for (int i = 0; i < hybrids; i++) {
					out.writeShort(hp[i]);
					out.writeLong(hc[i]);
					out.writeByte(hm[i]);
				}
			}

			byte[] raw = rawBuf.toByteArray();
			byte[] compBuf = new byte[FastLz4.maxCompressedLength(raw.length)];
			int compLen = FastLz4.compress(raw, raw.length, compBuf);
			boolean compressed = compLen < raw.length;
			int payloadLen = compressed ? compLen : raw.length;
			byte[] packet = new byte[6 + payloadLen];
			packet[0] = (byte) V5_VERSION;
			packet[1] = (byte) (compressed ? V5_FLAG_LZ4 : 0);
			packet[2] = (byte) (raw.length >>> 24);
			packet[3] = (byte) (raw.length >>> 16);
			packet[4] = (byte) (raw.length >>> 8);
			packet[5] = (byte) raw.length;
			System.arraycopy(compressed ? compBuf : raw, 0, packet, 6, payloadLen);
			return packet;
		} catch (IOException error) {
			throw new IllegalStateException("In-memory v5 geometry encoding failed", error);
		}
	}

	static byte[] encodeLegacy(TerrainSectionSnapshot section) {
		boolean dense = section.size() * 10 >= 4096 * Long.BYTES;
		RockBody[] bodies = section.bodies();
		int hybrids = section.hybridCount(), fines = section.fineCount();
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(12 + (dense ? 32768 : section.size() * 10) + (bodies.length == 0 ? 0 : 2 + bodies.length * 200)
					+ (hybrids == 0 ? 0 : 3 + hybrids * HYBRID_BYTES) + (fines == 0 ? 0 : 3 + fines * 35));
			DataOutputStream out = new DataOutputStream(bytes);
			out.writeByte(fines != 0 ? FINE_VERSION : hybrids != 0 ? HYBRID_VERSION : bodies.length == 0 ? FORMAT_VERSION : BODIES_VERSION);
			out.writeByte(dense ? DENSE : SPARSE);
			out.writeLong(section.revision());
			out.writeShort(section.size());
			if (dense) {
				for (int i = 0; i < 4096; i++) {
					out.writeLong(section.mask(i));
				}
			} else {
				section.forEach((index, mask) -> {
					try {
						out.writeShort(index);
						out.writeLong(mask);
					} catch (IOException error) {
						throw new IllegalStateException(error);
					}
				});
			}
			if (hybrids != 0 || fines != 0) {
				out.writeByte((bodies.length == 0 ? 0 : HAS_BODIES) | (hybrids == 0 ? 0 : HAS_HYBRIDS) | (fines == 0 ? 0 : HAS_FINE));
			}
			if (bodies.length != 0) {
				writeBodies(out, bodies);
			}
			if (hybrids != 0) {
				short[] hp = section.hybridPlacesRaw();
				long[] hc = section.hybridCellsRaw();
				byte[] hm = section.hybridMaterialsRaw();
				out.writeShort(hybrids);
				for (int i = 0; i < hybrids; i++) {
					out.writeShort(hp[i]);
					out.writeLong(hc[i]);
					out.writeByte(hm[i]);
				}
			}
			if (fines != 0) {
				out.writeShort(fines);
				section.forEachFine((index, fine) -> {
					try {
						out.writeShort(index);
						int layers = 0;
						for (int y = 0; y < TerrainFine.SIZE; y++) {
							layers |= fine.layer(y) != 0 ? 1 << y : 0;
						}
						out.writeByte(layers);
						for (int y = 0; y < TerrainFine.SIZE; y++) {
							if (fine.layer(y) != 0) {
								out.writeLong(fine.layer(y));
							}
						}
					} catch (IOException error) {
						throw new IllegalStateException(error);
					}
				});
			}
			return bytes.toByteArray();
		} catch (IOException error) {
			throw new IllegalStateException("In-memory geometry encoding failed", error);
		}
	}

	private static void writeBodies(DataOutputStream out, RockBody[] bodies) throws IOException {
		out.writeShort(bodies.length);
		for (RockBody body : bodies) {
			out.writeDouble(body.x());
			out.writeDouble(body.y());
			out.writeDouble(body.z());
			out.writeByte(body.material());
			out.writeByte(body.planeCount());
			for (int plane = 0; plane < body.planeCount(); plane++) {
				for (int part = 0; part < 4; part++) {
					out.writeFloat(body.plane(plane, part));
				}
			}
		}
	}

	public static TerrainSectionSnapshot decode(byte[] bytes) throws IOException {
		if (bytes.length < 6 || bytes.length > MAX_BYTES) {
			throw new IOException("Invalid terrain section byte length: " + bytes.length);
		}
		int version = bytes[0] & 0xFF;
		if (version == V5_VERSION) {
			return decodeV5(bytes);
		}
		if (bytes.length < 12) {
			throw new IOException("Invalid terrain section byte length: " + bytes.length);
		}
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
		version = in.readUnsignedByte();
		int mode = in.readUnsignedByte();
		if (version < FORMAT_VERSION || version > FINE_VERSION) {
			throw new IOException("Unsupported terrain format: " + version);
		}
		long revision = in.readLong();
		int count = in.readUnsignedShort();
		if (revision < 0 || count > 4096 || (mode != SPARSE && mode != DENSE)) {
			throw new IOException("Invalid terrain section header");
		}
		int expected = 12 + (mode == DENSE ? 4096 * Long.BYTES : count * 10);
		if (version == FORMAT_VERSION ? bytes.length != expected : bytes.length < expected + 2) {
			throw new IOException("Terrain section length does not match its header");
		}
		TerrainSectionSnapshot.Builder builder = TerrainSectionSnapshot.Builder.acquire(TerrainSectionSnapshot.EMPTY);
		try {
			if (mode == DENSE) {
				int actual = 0;
				for (int i = 0; i < 4096; i++) {
					long mask = in.readLong();
					builder.set(i, mask);
					actual += mask != 0 ? 1 : 0;
				}
				if (actual != count) {
					throw new IOException("Terrain section count mismatch");
				}
			} else {
				int previous = -1;
				for (int i = 0; i < count; i++) {
					int index = in.readUnsignedShort();
					long mask = in.readLong();
					if (index <= previous || index >= 4096 || mask == 0) {
						throw new IOException("Invalid or duplicate terrain entry");
					}
					builder.set(index, mask);
					previous = index;
				}
			}
			int parts = version == BODIES_VERSION ? HAS_BODIES : 0;
			if (version >= HYBRID_VERSION) {
				parts = in.readUnsignedByte();
				int needed = version == HYBRID_VERSION ? HAS_HYBRIDS : HAS_FINE, known = version == HYBRID_VERSION ? HAS_BODIES | HAS_HYBRIDS : HAS_BODIES | HAS_HYBRIDS | HAS_FINE;
				if ((parts & needed) == 0 || (parts & ~known) != 0) {
					throw new IOException("Invalid terrain section parts: " + parts);
				}
			}
			if (parts != 0 && count == 0) {
				throw new IOException("Stones or second materials in a terrain section that has no cells");
			}
			if ((parts & HAS_BODIES) != 0) {
				builder.bodies(bodies(in, in.available()));
			}
			if ((parts & HAS_HYBRIDS) != 0) {
				hybrids(in, builder);
			}
			if ((parts & HAS_FINE) != 0) {
				fines(in, builder);
			}
			if (in.available() != 0) {
				throw new IOException("Terrain section length does not match its contents");
			}
			return builder.build().withRevision(revision);
		} finally {
			builder.release();
		}
	}

	private static TerrainSectionSnapshot decodeV5(byte[] bytes) throws IOException {
		int flags = bytes[1] & 0xFF;
		if ((flags & ~V5_FLAG_LZ4) != 0) {
			throw new IOException("Invalid v5 flags: " + flags);
		}
		int rawLen = ((bytes[2] & 0xFF) << 24) | ((bytes[3] & 0xFF) << 16) | ((bytes[4] & 0xFF) << 8) | (bytes[5] & 0xFF);
		if (rawLen < 11 || rawLen > MAX_BYTES) {
			throw new IOException("Invalid v5 uncompressed length: " + rawLen);
		}
		byte[] raw;
		if ((flags & V5_FLAG_LZ4) != 0) {
			raw = new byte[rawLen];
			FastLz4.decompress(bytes, 6, bytes.length - 6, raw, rawLen);
		} else {
			if (bytes.length - 6 != rawLen) {
				throw new IOException("Invalid v5 raw payload length");
			}
			raw = Arrays.copyOfRange(bytes, 6, bytes.length);
		}
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
		long revision = in.readLong();
		int total = in.readUnsignedShort();
		int parts = in.readUnsignedByte();
		if (revision < 0 || total > 4096 || (parts & ~(V5_PART_QONLY | V5_PART_HF8 | V5_PART_FULL8 | V5_PART_BODIES | V5_PART_HYBRIDS)) != 0) {
			throw new IOException("Invalid v5 terrain header");
		}
		if (total == 0 && parts != 0) {
			throw new IOException("Non-empty parts in empty v5 section");
		}
		TerrainSectionSnapshot.Builder builder = TerrainSectionSnapshot.Builder.acquire(TerrainSectionSnapshot.EMPTY);
		try {
			int placed = 0;
			if ((parts & V5_PART_QONLY) != 0) {
				int qCount = in.readUnsignedShort();
				if (qCount == 0 || qCount > 4096 || in.available() < qCount * 10) {
					throw new IOException("Invalid v5 quarter count: " + qCount);
				}
				int prev = -1;
				for (int i = 0; i < qCount; i++) {
					int index = in.readUnsignedShort();
					long mask = in.readLong();
					if (index <= prev || index >= 4096 || mask == 0L) {
						throw new IOException("Invalid v5 quarter entry");
					}
					builder.set(index, mask);
					prev = index;
				}
				placed += qCount;
			}
			if ((parts & V5_PART_HF8) != 0) {
				int hfCount = in.readUnsignedShort();
				if (hfCount == 0 || hfCount > 4096 || in.available() < hfCount * 34) {
					throw new IOException("Invalid v5 hf8 count: " + hfCount);
				}
				int prev = -1;
				long[] hf = new long[4];
				long[] layers = new long[TerrainFine.SIZE];
				for (int i = 0; i < hfCount; i++) {
					int index = in.readUnsignedShort();
					hf[0] = in.readLong();
					hf[1] = in.readLong();
					hf[2] = in.readLong();
					hf[3] = in.readLong();
					if (index <= prev || index >= 4096 || builder.mask(index) != 0L) {
						throw new IOException("Invalid or overlapping v5 hf8 entry");
					}
					for (int w = 0; w < 4; w++) {
						long hi = hf[w] & 0x8888_8888_8888_8888L;
						if ((hf[w] & ((hi >>> 1) | (hi >>> 2) | (hi >>> 3))) != 0L) {
							throw new IOException("Invalid v5 hf8 height > 8");
						}
					}
					TerrainFine.unpackHeightField(hf, 0, layers, 0);
					long coarse = TerrainFine.coarse(layers, 0);
					if (coarse == 0L || TerrainFine.isCoarse(layers, 0)) {
						throw new IOException("Degenerate v5 hf8 entry");
					}
					builder.setFineLayers(index, layers, 0);
					prev = index;
				}
				placed += hfCount;
			}
			if ((parts & V5_PART_FULL8) != 0) {
				int fullCount = in.readUnsignedShort();
				if (fullCount == 0 || fullCount > 4096 || in.available() < fullCount * 66) {
					throw new IOException("Invalid v5 full8 count: " + fullCount);
				}
				int prev = -1;
				long[] layers = new long[TerrainFine.SIZE];
				for (int i = 0; i < fullCount; i++) {
					int index = in.readUnsignedShort();
					long acc = 0L;
					for (int y = 0; y < TerrainFine.SIZE; y++) {
						acc ^= in.readLong();
						layers[y] = acc;
					}
					if (index <= prev || index >= 4096 || builder.mask(index) != 0L) {
						throw new IOException("Invalid or overlapping v5 full8 entry");
					}
					long coarse = TerrainFine.coarse(layers, 0);
					if (coarse == 0L || TerrainFine.isCoarse(layers, 0)) {
						throw new IOException("Degenerate v5 full8 entry");
					}
					builder.setFineLayers(index, layers, 0);
					prev = index;
				}
				placed += fullCount;
			}
			if (placed != total) {
				throw new IOException("v5 section count mismatch: expected " + total + ", got " + placed);
			}
			if ((parts & V5_PART_BODIES) != 0) {
				builder.bodies(bodies(in, in.available()));
			}
			if ((parts & V5_PART_HYBRIDS) != 0) {
				hybrids(in, builder);
			}
			if (in.available() != 0) {
				throw new IOException("Trailing bytes in v5 terrain section");
			}
			return builder.build().withRevision(revision);
		} finally {
			builder.release();
		}
	}

	private static void hybrids(DataInputStream in, TerrainSectionSnapshot.Builder builder) throws IOException {
		int count = in.readUnsignedShort();
		if (count == 0 || count > 4096 || in.available() < count * HYBRID_BYTES) {
			throw new IOException("Invalid number of second materials in a terrain section: " + count);
		}
		int previous = -1;
		for (int i = 0; i < count; i++) {
			int index = in.readUnsignedShort();
			long cells = in.readLong();
			int material = in.readUnsignedByte();
			if (index <= previous || index >= 4096 || !TerrainHybrid.fits(builder.mask(index), cells)) {
				throw new IOException("Invalid or duplicate second material in a terrain section");
			}
			builder.hybrid(index, new TerrainHybrid(cells, material));
			previous = index;
		}
	}

	private static void fines(DataInputStream in, TerrainSectionSnapshot.Builder builder) throws IOException {
		int count = in.readUnsignedShort();
		if (count == 0 || count > 4096 || in.available() < count * 3) {
			throw new IOException("Invalid number of fine blocks in a terrain section: " + count);
		}
		int previous = -1;
		long[] layers = new long[TerrainFine.SIZE];
		for (int i = 0; i < count; i++) {
			int index = in.readUnsignedShort(), present = in.readUnsignedByte();
			if (in.available() < Integer.bitCount(present) * Long.BYTES) {
				throw new IOException("Terrain section length does not match its fine blocks");
			}
			for (int y = 0; y < TerrainFine.SIZE; y++) {
				layers[y] = (present >> y & 1) != 0 ? in.readLong() : 0;
			}
			TerrainFine fine = TerrainFine.of(layers);
			if (index <= previous || index >= 4096 || fine == null || !fine.fits(builder.mask(index)) || Integer.bitCount(present) != layers(fine)) {
				throw new IOException("Invalid or duplicate fine block in a terrain section");
			}
			builder.fine(index, fine);
			previous = index;
		}
	}

	private static int layers(TerrainFine fine) {
		int count = 0;
		for (int y = 0; y < TerrainFine.SIZE; y++) {
			count += fine.layer(y) != 0 ? 1 : 0;
		}
		return count;
	}

	private static RockBody[] bodies(DataInputStream in, int left) throws IOException {
		int count = in.readUnsignedShort();
		if (count == 0 || count > RockBody.MAX_PER_SECTION) {
			throw new IOException("Invalid number of stones in a terrain section: " + count);
		}
		RockBody[] bodies = new RockBody[count];
		for (int i = 0; i < count; i++) {
			if (left < 3 * Double.BYTES + 2) {
				throw new IOException("Terrain section length does not match its stones");
			}
			double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
			int material = in.readUnsignedByte(), planes = in.readUnsignedByte();
			left -= 3 * Double.BYTES + 2 + planes * 4 * Float.BYTES;
			if (planes < RockBody.MIN_PLANES || planes > RockBody.MAX_PLANES || left < 0) {
				throw new IOException("Terrain section length does not match its stones");
			}
			float[] values = new float[planes * 4];
			for (int at = 0; at < values.length; at++) {
				values[at] = in.readFloat();
			}
			try {
				bodies[i] = shared(new RockBody(x, y, z, values, material));
			} catch (IllegalArgumentException invalid) {
				throw new IOException("Invalid stone in a terrain section", invalid);
			}
			for (int earlier = 0; earlier < i; earlier++) {
				if (bodies[earlier].equals(bodies[i])) {
					throw new IOException("Duplicate stone in a terrain section");
				}
			}
		}
		return bodies;
	}

	/** The one stone in memory that is the same as this one, which may be itself. */
	public static RockBody shared(RockBody body) {
		return BODIES.intern(body);
	}
}
