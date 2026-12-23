package dev.microvoxel.terrain.storage;

import java.util.Arrays;
import java.util.Objects;

import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.rock.RockBody;

/**
 * Immutable, material-independent section geometry. Zero denotes no sidecar record.
 *
 * <p>Uses flat Structure-of-Arrays (SOA) primitive buffers with O(1) hardware-popcount indexing:
 * <ul>
 *   <li>1/4 quarter occupancy in sparse (present/before/masks) or direct 4096-slot dense layout.</li>
 *   <li>1/8 fine occupancy split into zero-object {@code Heightfield-8} (4 longs = 32 B/block) and
 *       arbitrary {@code Full-8} (8 longs = 64 B/block) pools with O(1) popcount rank — zero {@link TerrainFine}
 *       heap objects and zero binary searches.</li>
 *   <li>Flattened second-material arrays ({@code hybridPlaces/hybridCells/hybridMaterials}) with zero per-entry
 *       {@link TerrainHybrid} record objects stored in the snapshot.</li>
 * </ul>
 */
public final class TerrainSectionSnapshot {
	private static final int WORDS = 64;
	private static final short[] NO_PLACES = new short[0];
	private static final long[] NO_LONGS = new long[0];
	private static final byte[] NO_BYTES = new byte[0];
	public static final TerrainSectionSnapshot EMPTY = new TerrainSectionSnapshot(
			0, new long[WORDS], new short[WORDS], NO_LONGS, 0, RockBody.NONE,
			NO_PLACES, NO_LONGS, NO_BYTES,
			null, null, null, null, NO_LONGS, NO_LONGS, 0, 0);
	private static final int DENSE_THRESHOLD = 2048;

	private final long revision;
	/** A bit for each block with a record, in words of 64 blocks. Null for direct 4096-slot storage. */
	private final long[] present;
	/** The number of records before each word, which is where its own are among the masks. */
	private final short[] before;
	private final long[] masks;
	private final int size;
	/** Not to be changed: the snapshots made of this one share it. */
	private final RockBody[] bodies;
	/** Flattened hybrid records: sorted block indices, secondary masks, and material IDs. */
	private final short[] hybridPlaces;
	private final long[] hybridCells;
	private final byte[] hybridMaterials;
	/** SOA fine (1/8) metadata: null when fineCount == 0 for zero overhead on pure 1/4 sections. */
	private final long[] finePresent;
	/** Bit set iff block is stored in 32-byte Heightfield-8 pool; null when hfCount == 0. */
	private final long[] fineIsHf;
	/** Prefix counts per 64-block word for hf8Data (null if hfCount == 0) and full8Data (null if full8Count == 0). */
	private final short[] hfBefore;
	private final short[] full8Before;
	/** Packed 4-long (32 B) Heightfield-8 entries. */
	private final long[] hf8Data;
	/** Packed 8-long (64 B) arbitrary 8 x 8 x 8 entries. */
	private final long[] full8Data;
	private final int hfCount;
	private final int full8Count;

	/** Scratch 8-long unpack buffer for zero-alloc boundary / inscribed queries on Heightfield-8 blocks. */
	private static final ThreadLocal<long[]> UNPACK_SCRATCH = ThreadLocal.withInitial(() -> new long[TerrainFine.SIZE]);

	private TerrainSectionSnapshot(long revision, long[] present, short[] before, long[] masks, int size, RockBody[] bodies,
			short[] hybridPlaces, long[] hybridCells, byte[] hybridMaterials,
			long[] finePresent, long[] fineIsHf, short[] hfBefore, short[] full8Before,
			long[] hf8Data, long[] full8Data, int hfCount, int full8Count) {
		this.revision = revision;
		this.present = present;
		this.before = before;
		this.masks = masks;
		this.size = size;
		this.bodies = size == 0 ? RockBody.NONE : bodies;
		this.hybridPlaces = size == 0 ? NO_PLACES : hybridPlaces;
		this.hybridCells = size == 0 ? NO_LONGS : hybridCells;
		this.hybridMaterials = size == 0 ? NO_BYTES : hybridMaterials;
		if (size == 0 || (hfCount == 0 && full8Count == 0)) {
			this.finePresent = null;
			this.fineIsHf = null;
			this.hfBefore = null;
			this.full8Before = null;
			this.hf8Data = NO_LONGS;
			this.full8Data = NO_LONGS;
			this.hfCount = 0;
			this.full8Count = 0;
		} else {
			this.finePresent = finePresent;
			this.fineIsHf = hfCount == 0 ? null : fineIsHf;
			this.hfBefore = hfCount == 0 ? null : hfBefore;
			this.full8Before = full8Count == 0 ? null : full8Before;
			this.hf8Data = hfCount == 0 ? NO_LONGS : hf8Data;
			this.full8Data = full8Count == 0 ? NO_LONGS : full8Data;
			this.hfCount = hfCount;
			this.full8Count = full8Count;
		}
	}

	public static int index(int x, int y, int z) {
		return (x & 15) | (z & 15) << 4 | (y & 15) << 8;
	}

	public long revision() {
		return revision;
	}

	public int size() {
		return size;
	}

	/** The tilted stones that have cells in this section. Not to be changed. */
	public RockBody[] bodies() {
		return bodies;
	}

	public TerrainSectionSnapshot withBodies(RockBody[] bodies) {
		if (bodies.length > RockBody.MAX_PER_SECTION) {
			throw new IllegalArgumentException("Too many stones in a section: " + bodies.length);
		}
		return new TerrainSectionSnapshot(Math.incrementExact(revision), present, before, masks, size,
				bodies.length == 0 ? RockBody.NONE : bodies.clone(),
				hybridPlaces, hybridCells, hybridMaterials,
				finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
	}

	/** How many blocks have a second material. */
	public int hybridCount() {
		return hybridPlaces.length;
	}

	/** The second material of a block, or null if it has none. */
	public TerrainHybrid hybrid(int index) {
		checkIndex(index);
		if (hybridPlaces.length == 0) {
			return null;
		}
		int at = Arrays.binarySearch(hybridPlaces, (short) index);
		return at < 0 ? null : new TerrainHybrid(hybridCells[at], Byte.toUnsignedInt(hybridMaterials[at]));
	}

	/** Zero-alloc lookup of secondary cells for {@code index}, or 0 if the block has no hybrid. */
	public long hybridCells(int index) {
		if (hybridPlaces.length == 0) return 0L;
		int at = Arrays.binarySearch(hybridPlaces, (short) index);
		return at < 0 ? 0L : hybridCells[at];
	}

	/** Zero-alloc lookup of secondary material ID for {@code index}, or -1 if the block has no hybrid. */
	public int hybridMaterial(int index) {
		if (hybridPlaces.length == 0) return -1;
		int at = Arrays.binarySearch(hybridPlaces, (short) index);
		return at < 0 ? -1 : Byte.toUnsignedInt(hybridMaterials[at]);
	}

	@FunctionalInterface
	public interface HybridConsumer {
		void accept(int index, TerrainHybrid hybrid);
	}

	public void forEachHybrid(HybridConsumer consumer) {
		for (int i = 0; i < hybridPlaces.length; i++) {
			consumer.accept(hybridPlaces[i], new TerrainHybrid(hybridCells[i], Byte.toUnsignedInt(hybridMaterials[i])));
		}
	}

	public TerrainSectionSnapshot withHybrid(int index, TerrainHybrid hybrid) {
		if (Objects.equals(hybrid(index), hybrid)) {
			return this;
		}
		Builder builder = Builder.acquire(this);
		try {
			builder.hybrid(index, hybrid);
			return builder.build();
		} finally {
			builder.release();
		}
	}

	/** How many blocks look finer than their cells (both Heightfield-8 and Full-8). */
	public int fineCount() {
		return hfCount + full8Count;
	}

	/** How many fine blocks are stored in compact 32-byte Heightfield-8 form. */
	public int heightFieldFineCount() {
		return hfCount;
	}

	/** How many fine blocks are stored in general 64-byte Full-8 form. */
	public int fullFineCount() {
		return full8Count;
	}

	/** O(1) check whether block {@code index} has 1/8 fine geometry. */
	public boolean hasFine(int index) {
		if (finePresent == null) return false;
		return (finePresent[index >>> 6] & (1L << index)) != 0L;
	}

	/** O(1) check whether block {@code index} is stored in compact Heightfield-8 form. */
	public boolean isFineHeightField(int index) {
		if (fineIsHf == null) return false;
		return (fineIsHf[index >>> 6] & (1L << index)) != 0L;
	}

	/**
	 * Zero-allocation O(1) extraction of the 8 fine layers of block {@code index} into {@code out[offset..offset+7]}.
	 * Returns {@code false} if the block has no fine data.
	 */
	public boolean copyFineLayers(int index, long[] out, int offset) {
		if (finePresent == null) return false;
		int word = index >>> 6;
		long bit = 1L << index;
		long fp = finePresent[word];
		if ((fp & bit) == 0L) return false;
		long maskBelow = bit - 1L;
		if (fineIsHf != null) {
			long hfWord = fineIsHf[word];
			if ((hfWord & bit) != 0L) {
				int slot = hfBefore[word] + Long.bitCount(hfWord & maskBelow);
				TerrainFine.unpackHeightField(hf8Data, slot << 2, out, offset);
				return true;
			}
			int slot = full8Before[word] + Long.bitCount((fp & ~hfWord) & maskBelow);
			System.arraycopy(full8Data, slot << 3, out, offset, TerrainFine.SIZE);
			return true;
		}
		int slot = full8Before[word] + Long.bitCount(fp & maskBelow);
		System.arraycopy(full8Data, slot << 3, out, offset, TerrainFine.SIZE);
		return true;
	}

	/** Zero-alloc O(1) 8 x 8 face boundary of a fine block, or 0 if absent. */
	public long fineBoundary(int index, int axis, boolean positive) {
		if (finePresent == null) return 0L;
		int word = index >>> 6;
		long bit = 1L << index;
		long fp = finePresent[word];
		if ((fp & bit) == 0L) return 0L;
		long maskBelow = bit - 1L;
		if (fineIsHf != null) {
			long hfWord = fineIsHf[word];
			if ((hfWord & bit) != 0L) {
				long[] scratch = UNPACK_SCRATCH.get();
				int slot = hfBefore[word] + Long.bitCount(hfWord & maskBelow);
				TerrainFine.unpackHeightField(hf8Data, slot << 2, scratch, 0);
				return FineMask.boundary(scratch, 0, axis, positive);
			}
			int slot = full8Before[word] + Long.bitCount((fp & ~hfWord) & maskBelow);
			return FineMask.boundary(full8Data, slot << 3, axis, positive);
		}
		int slot = full8Before[word] + Long.bitCount(fp & maskBelow);
		return FineMask.boundary(full8Data, slot << 3, axis, positive);
	}

	/** Zero-alloc O(1) strictly-inscribed 1/4 mask of a fine block (for ShadowProxy), or {@link #mask(int)} if not fine. */
	public long fineInscribedCoarse(int index) {
		if (finePresent == null) return mask(index);
		int word = index >>> 6;
		long bit = 1L << index;
		long fp = finePresent[word];
		if ((fp & bit) == 0L) return mask(index);
		long maskBelow = bit - 1L;
		if (fineIsHf != null) {
			long hfWord = fineIsHf[word];
			if ((hfWord & bit) != 0L) {
				long[] scratch = UNPACK_SCRATCH.get();
				int slot = hfBefore[word] + Long.bitCount(hfWord & maskBelow);
				TerrainFine.unpackHeightField(hf8Data, slot << 2, scratch, 0);
				return TerrainFine.inscribedCoarse(scratch, 0);
			}
			int slot = full8Before[word] + Long.bitCount((fp & ~hfWord) & maskBelow);
			return TerrainFine.inscribedCoarse(full8Data, slot << 3);
		}
		int slot = full8Before[word] + Long.bitCount(fp & maskBelow);
		return TerrainFine.inscribedCoarse(full8Data, slot << 3);
	}

	/** How a block looks finer than its cells, or null if it does not. O(1) popcount lookup. */
	public TerrainFine fine(int index) {
		checkIndex(index);
		if (finePresent == null) {
			return null;
		}
		int word = index >>> 6;
		long bit = 1L << index;
		long fp = finePresent[word];
		if ((fp & bit) == 0L) {
			return null;
		}
		long[] layers = new long[TerrainFine.SIZE];
		copyFineLayers(index, layers, 0);
		return TerrainFine.wrapVerified(layers);
	}

	@FunctionalInterface
	public interface FineConsumer {
		void accept(int index, TerrainFine fine);
	}

	public void forEachFine(FineConsumer consumer) {
		if (finePresent == null) return;
		int hfCursor = 0, fullCursor = 0;
		for (int word = 0; word < WORDS; word++) {
			long fp = finePresent[word];
			if (fp == 0L) continue;
			long hfWord = fineIsHf == null ? 0L : fineIsHf[word];
			for (long bits = fp; bits != 0L; bits &= bits - 1L) {
				int bitPos = Long.numberOfTrailingZeros(bits);
				int idx = (word << 6) | bitPos;
				long[] layers = new long[TerrainFine.SIZE];
				if ((hfWord & (1L << bitPos)) != 0L) {
					TerrainFine.unpackHeightField(hf8Data, hfCursor << 2, layers, 0);
					hfCursor++;
				} else {
					System.arraycopy(full8Data, fullCursor << 3, layers, 0, TerrainFine.SIZE);
					fullCursor++;
				}
				consumer.accept(idx, TerrainFine.wrapVerified(layers));
			}
		}
	}

	/** Package-private direct accessors for Codec v5 zero-copy encoding. */
	long[] finePresentRaw() { return finePresent; }
	long[] fineIsHfRaw() { return fineIsHf; }
	long[] hf8DataRaw() { return hf8Data; }
	long[] full8DataRaw() { return full8Data; }
	short[] hybridPlacesRaw() { return hybridPlaces; }
	long[] hybridCellsRaw() { return hybridCells; }
	byte[] hybridMaterialsRaw() { return hybridMaterials; }

	public TerrainSectionSnapshot withFine(int index, TerrainFine fine) {
		if (Objects.equals(fine(index), fine)) {
			return this;
		}
		Builder builder = Builder.acquire(this);
		try {
			builder.fine(index, fine);
			return builder.build();
		} finally {
			builder.release();
		}
	}

	public long mask(int index) {
		checkIndex(index);
		if (present == null) {
			return masks[index];
		}
		long word = present[index >>> 6], bit = 1L << index;
		return (word & bit) == 0 ? 0 : masks[before[index >>> 6] + Long.bitCount(word & bit - 1)];
	}

	public int storedBytes() {
		int bytes = masks.length * Long.BYTES + (present == null || size == 0 ? 0 : WORDS * (Long.BYTES + Short.BYTES));
		if (finePresent != null) {
			bytes += WORDS * Long.BYTES;
			if (hfCount != 0) bytes += WORDS * (Long.BYTES + Short.BYTES) + hf8Data.length * Long.BYTES;
			if (full8Count != 0) bytes += WORDS * Short.BYTES + full8Data.length * Long.BYTES;
		}
		if (hybridPlaces.length != 0) {
			bytes += hybridPlaces.length * (Short.BYTES + Long.BYTES + Byte.BYTES);
		}
		return bytes;
	}

	public TerrainSectionSnapshot withRevision(long revision) {
		if (revision < 0) {
			throw new IllegalArgumentException("Negative geometry revision");
		}
		return new TerrainSectionSnapshot(revision, present, before, masks, size, bodies,
				hybridPlaces, hybridCells, hybridMaterials,
				finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
	}

	@FunctionalInterface
	public interface EntryConsumer {
		void accept(int index, long mask);
	}

	public void forEach(EntryConsumer consumer) {
		if (present == null) {
			for (int i = 0; i < masks.length; i++) {
				if (masks[i] != 0) {
					consumer.accept(i, masks[i]);
				}
			}
		} else {
			int cursor = 0;
			for (int word = 0; word < WORDS; word++) {
				for (long bits = present[word]; bits != 0; bits &= bits - 1) {
					consumer.accept(word << 6 | Long.numberOfTrailingZeros(bits), masks[cursor++]);
				}
			}
		}
	}

	public Builder edit() {
		return new Builder(this);
	}

	/** Copy only the compact payload for an isolated game edit; generation should use a Builder. */
	public TerrainSectionSnapshot with(int index, long mask) {
		checkIndex(index);
		long old = mask(index);
		if (old == mask) {
			return this;
		}
		if ((hybridPlaces.length != 0 && hybridCells(index) != 0L) || hasFine(index)) {
			Builder builder = Builder.acquire(this);
			try {
				builder.set(index, mask);
				return builder.build();
			} finally {
				builder.release();
			}
		}
		long nextRevision = Math.incrementExact(revision);
		int nextSize = size + (mask != 0 ? 1 : 0) - (old != 0 ? 1 : 0);
		if (present == null || nextSize >= DENSE_THRESHOLD) {
			if (present != null || nextSize < DENSE_THRESHOLD / 2) {
				Builder builder = Builder.acquire(this);
				try {
					builder.set(index, mask);
					return builder.build();
				} finally {
					builder.release();
				}
			}
			long[] next = masks.clone();
			next[index] = mask;
			return new TerrainSectionSnapshot(nextRevision, null, null, next, nextSize, bodies,
					hybridPlaces, hybridCells, hybridMaterials,
					finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
		}
		int word = index >>> 6;
		long bit = 1L << index;
		int at = before[word] + Long.bitCount(present[word] & bit - 1);
		if (nextSize == size) {
			long[] nextMasks = masks.clone();
			nextMasks[at] = mask;
			return new TerrainSectionSnapshot(nextRevision, present, before, nextMasks, size, bodies,
					hybridPlaces, hybridCells, hybridMaterials,
					finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
		}
		long[] nextPresent = present.clone();
		short[] nextBefore = before.clone();
		long[] nextMasks = new long[nextSize];
		nextPresent[word] ^= bit;
		for (int later = word + 1; later < WORDS; later++) {
			nextBefore[later] += nextSize - size;
		}
		System.arraycopy(masks, 0, nextMasks, 0, at);
		if (mask != 0) {
			nextMasks[at] = mask;
			System.arraycopy(masks, at, nextMasks, at + 1, size - at);
		} else {
			System.arraycopy(masks, at + 1, nextMasks, at, size - at - 1);
		}
		return new TerrainSectionSnapshot(nextRevision, nextPresent, nextBefore, nextMasks, nextSize, bodies,
				hybridPlaces, hybridCells, hybridMaterials,
				finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
	}

	private static void checkIndex(int index) {
		if (index < 0 || index >= 4096) {
			throw new IllegalArgumentException("Invalid section index: " + index);
		}
	}

	/** A private write buffer; publish once for a generation batch or a game update. Supports ThreadLocal pooling. */
	public static final class Builder {
		private static final int POOL_MAX = 24;
		private static final ThreadLocal<Builder[]> POOL = ThreadLocal.withInitial(() -> new Builder[POOL_MAX]);
		private static final ThreadLocal<int[]> POOL_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

		private long previousRevision;
		private final long[] values;
		private int size;
		private RockBody[] bodies;
		/** Flattened hybrid scratch buffers, allocated lazily on first hybrid edit. */
		private long[] hybridCellValues;
		private byte[] hybridMatValues;
		private int hybridCount;
		/** Flat 8-long-per-block fine buffer + 64-long presence bitset, allocated lazily on first fine edit. */
		private long[] finePresentBits;
		private long[] fineLayerValues;
		private int fineCount;
		private boolean changed;
		private boolean pooled;

		public Builder() {
			this(EMPTY);
		}

		public Builder(TerrainSectionSnapshot snapshot) {
			this.values = new long[4096];
			reset(snapshot);
		}

		/** Acquires a pooled Builder on the current thread (avoiding 32 KB array allocation per section batch). */
		public static Builder acquire(TerrainSectionSnapshot snapshot) {
			int[] depth = POOL_DEPTH.get();
			int d = depth[0];
			Builder builder;
			if (d > 0) {
				Builder[] stack = POOL.get();
				builder = stack[--d];
				stack[d] = null;
				depth[0] = d;
				builder.reset(snapshot);
			} else {
				builder = new Builder(snapshot);
			}
			builder.pooled = true;
			return builder;
		}

		/** Returns a pooled Builder to the thread-local stack for reuse. */
		public void release() {
			if (!pooled) return;
			pooled = false;
			int[] depth = POOL_DEPTH.get();
			int d = depth[0];
			if (d < POOL_MAX) {
				POOL.get()[d] = this;
				depth[0] = d + 1;
			}
		}

		private void reset(TerrainSectionSnapshot snapshot) {
			previousRevision = snapshot.revision;
			size = snapshot.size;
			bodies = snapshot.bodies;
			changed = false;
			if (snapshot.size == 0) {
				Arrays.fill(values, 0L);
			} else if (snapshot.present == null) {
				System.arraycopy(snapshot.masks, 0, values, 0, 4096);
			} else {
				Arrays.fill(values, 0L);
				int cursor = 0;
				for (int word = 0; word < WORDS; word++) {
					for (long bits = snapshot.present[word]; bits != 0L; bits &= bits - 1L) {
						values[(word << 6) | Long.numberOfTrailingZeros(bits)] = snapshot.masks[cursor++];
					}
				}
			}
			if (hybridCellValues != null) {
				if (hybridCount != 0) Arrays.fill(hybridCellValues, 0L);
			}
			hybridCount = snapshot.hybridPlaces.length;
			if (hybridCount != 0) {
				if (hybridCellValues == null) {
					hybridCellValues = new long[4096];
					hybridMatValues = new byte[4096];
				}
				for (int i = 0; i < hybridCount; i++) {
					int idx = snapshot.hybridPlaces[i];
					hybridCellValues[idx] = snapshot.hybridCells[i];
					hybridMatValues[idx] = snapshot.hybridMaterials[i];
				}
			}
			if (finePresentBits != null && fineCount != 0) {
				Arrays.fill(finePresentBits, 0L);
			}
			fineCount = snapshot.fineCount();
			if (fineCount != 0) {
				ensureFineBuffers();
				int hfCursor = 0, fullCursor = 0;
				for (int word = 0; word < WORDS; word++) {
					long fp = snapshot.finePresent[word];
					finePresentBits[word] = fp;
					if (fp == 0L) continue;
					long hfWord = snapshot.fineIsHf == null ? 0L : snapshot.fineIsHf[word];
					for (long bits = fp; bits != 0L; bits &= bits - 1L) {
						int bitPos = Long.numberOfTrailingZeros(bits);
						int idx = (word << 6) | bitPos;
						if ((hfWord & (1L << bitPos)) != 0L) {
							TerrainFine.unpackHeightField(snapshot.hf8Data, hfCursor << 2, fineLayerValues, idx << 3);
							hfCursor++;
						} else {
							System.arraycopy(snapshot.full8Data, fullCursor << 3, fineLayerValues, idx << 3, TerrainFine.SIZE);
							fullCursor++;
						}
					}
				}
			}
		}

		private void ensureFineBuffers() {
			if (finePresentBits == null) {
				finePresentBits = new long[WORDS];
				fineLayerValues = new long[4096 * TerrainFine.SIZE];
			}
		}

		public long mask(int index) {
			checkIndex(index);
			return values[index];
		}

		public void set(int index, long mask) {
			checkIndex(index);
			long old = values[index];
			if (old == mask) {
				return;
			}
			values[index] = mask;
			size += (mask != 0 ? 1 : 0) - (old != 0 ? 1 : 0);
			changed = true;
			if (hybridCellValues != null && hybridCellValues[index] != 0L) {
				long kept = hybridCellValues[index] & mask;
				if (!TerrainHybrid.fits(mask, kept)) {
					hybridCellValues[index] = 0L;
					hybridCount--;
				} else {
					hybridCellValues[index] = kept;
				}
			}
			if (finePresentBits != null && (finePresentBits[index >>> 6] & (1L << index)) != 0L) {
				int off = index << 3;
				if (mask == 0L) {
					finePresentBits[index >>> 6] &= ~(1L << index);
					fineCount--;
				} else {
					long had = TerrainFine.coarse(fineLayerValues, off);
					if (mask != had) {
						long[] tmpKept = UNPACK_SCRATCH.get();
						TerrainFine.whole(mask, tmpKept, 0);
						long[] hadFull = new long[TerrainFine.SIZE];
						TerrainFine.whole(had, hadFull, 0);
						for (int y = 0; y < TerrainFine.SIZE; y++) {
							fineLayerValues[off + y] = tmpKept[y] & (fineLayerValues[off + y] | ~hadFull[y]);
						}
						if (TerrainFine.isCoarse(fineLayerValues, off)) {
							finePresentBits[index >>> 6] &= ~(1L << index);
							fineCount--;
						}
					}
				}
			}
		}

		public TerrainHybrid hybrid(int index) {
			checkIndex(index);
			if (hybridCellValues == null || hybridCellValues[index] == 0L) {
				return null;
			}
			return new TerrainHybrid(hybridCellValues[index], Byte.toUnsignedInt(hybridMatValues[index]));
		}

		/** Gives a block a second material, or takes it away with null. */
		public void hybrid(int index, TerrainHybrid hybrid) {
			checkIndex(index);
			if (hybrid != null && !TerrainHybrid.fits(values[index], hybrid.cells())) {
				throw new IllegalArgumentException("Hybrid cells do not fit the block's mask");
			}
			boolean had = hybridCellValues != null && hybridCellValues[index] != 0L;
			if (hybrid == null) {
				if (!had) return;
				hybridCellValues[index] = 0L;
				hybridCount--;
				changed = true;
				return;
			}
			if (had && hybridCellValues[index] == hybrid.cells() && Byte.toUnsignedInt(hybridMatValues[index]) == hybrid.material()) {
				return;
			}
			if (hybridCellValues == null) {
				hybridCellValues = new long[4096];
				hybridMatValues = new byte[4096];
			}
			hybridCellValues[index] = hybrid.cells();
			hybridMatValues[index] = (byte) hybrid.material();
			if (!had) hybridCount++;
			changed = true;
		}

		public TerrainFine fine(int index) {
			checkIndex(index);
			if (finePresentBits == null || (finePresentBits[index >>> 6] & (1L << index)) == 0L) {
				return null;
			}
			long[] copy = new long[TerrainFine.SIZE];
			System.arraycopy(fineLayerValues, index << 3, copy, 0, TerrainFine.SIZE);
			return TerrainFine.wrapVerified(copy);
		}

		/** Has a block look finer than its cells, which are to be those that it is in, or as they are with null. */
		public void fine(int index, TerrainFine fine) {
			checkIndex(index);
			if (fine != null && !fine.fits(values[index])) {
				throw new IllegalArgumentException("Fine cells do not fit the block's mask");
			}
			int word = index >>> 6;
			long bit = 1L << index;
			boolean had = finePresentBits != null && (finePresentBits[word] & bit) != 0L;
			if (fine == null) {
				if (!had) return;
				finePresentBits[word] &= ~bit;
				fineCount--;
				changed = true;
				return;
			}
			if (had) {
				int off = index << 3;
				boolean same = true;
				for (int y = 0; y < TerrainFine.SIZE; y++) {
					if (fineLayerValues[off + y] != fine.layer(y)) {
						same = false;
						break;
					}
				}
				if (same) return;
			}
			ensureFineBuffers();
			fine.copyTo(fineLayerValues, index << 3);
			if (!had) {
				finePresentBits[word] |= bit;
				fineCount++;
			}
			changed = true;
		}

		/** Zero-alloc fine setter directly from 8 layers at {@code layers[offset..offset+7]} (also updates 1/4 mask). */
		public void setFineLayers(int index, long[] layers, int offset) {
			checkIndex(index);
			long coarse = TerrainFine.coarse(layers, offset);
			set(index, coarse);
			if (coarse == 0L || TerrainFine.isCoarse(layers, offset)) {
				fine(index, null);
				return;
			}
			ensureFineBuffers();
			int word = index >>> 6;
			long bit = 1L << index;
			boolean had = (finePresentBits[word] & bit) != 0L;
			System.arraycopy(layers, offset, fineLayerValues, index << 3, TerrainFine.SIZE);
			if (!had) {
				finePresentBits[word] |= bit;
				fineCount++;
			}
			changed = true;
		}

		public RockBody[] bodies() {
			return bodies;
		}

		public void bodies(RockBody[] bodies) {
			if (bodies.length > RockBody.MAX_PER_SECTION) {
				throw new IllegalArgumentException("Too many stones in a section: " + bodies.length);
			}
			this.bodies = bodies.length == 0 ? RockBody.NONE : bodies.clone();
			changed = true;
		}

		public TerrainSectionSnapshot build() {
			long revision = changed ? Math.incrementExact(previousRevision) : previousRevision;
			if (size == 0) {
				return revision == 0 ? EMPTY : EMPTY.withRevision(revision);
			}
			short[] hybridPlaces = NO_PLACES;
			long[] hybridCells = NO_LONGS;
			byte[] hybridMaterials = NO_BYTES;
			if (hybridCount != 0) {
				hybridPlaces = new short[hybridCount];
				hybridCells = new long[hybridCount];
				hybridMaterials = new byte[hybridCount];
				for (int i = 0, at = 0; i < 4096; i++) {
					if (hybridCellValues[i] != 0L) {
						hybridPlaces[at] = (short) i;
						hybridCells[at] = hybridCellValues[i];
						hybridMaterials[at++] = hybridMatValues[i];
					}
				}
			}

			long[] finePresent = null, fineIsHf = null;
			short[] hfBefore = null, full8Before = null;
			long[] hf8Data = NO_LONGS, full8Data = NO_LONGS;
			int hfCount = 0, full8Count = 0;
			if (fineCount != 0) {
				finePresent = finePresentBits.clone();
				long[] isHfTmp = new long[WORDS];
				for (int word = 0; word < WORDS; word++) {
					for (long bits = finePresent[word]; bits != 0L; bits &= bits - 1L) {
						int bitPos = Long.numberOfTrailingZeros(bits);
						int idx = (word << 6) | bitPos;
						if (TerrainFine.isHeightField(fineLayerValues, idx << 3)) {
							isHfTmp[word] |= 1L << bitPos;
							hfCount++;
						} else {
							full8Count++;
						}
					}
				}
				if (hfCount != 0) {
					fineIsHf = isHfTmp;
					hfBefore = new short[WORDS];
					hf8Data = new long[hfCount * 4];
				}
				if (full8Count != 0) {
					full8Before = new short[WORDS];
					full8Data = new long[full8Count * TerrainFine.SIZE];
				}
				int hfCursor = 0, fullCursor = 0;
				for (int word = 0; word < WORDS; word++) {
					if (hfBefore != null) hfBefore[word] = (short) hfCursor;
					if (full8Before != null) full8Before[word] = (short) fullCursor;
					long fp = finePresent[word];
					if (fp == 0L) continue;
					long hfWord = fineIsHf == null ? 0L : fineIsHf[word];
					for (long bits = fp; bits != 0L; bits &= bits - 1L) {
						int bitPos = Long.numberOfTrailingZeros(bits);
						int idx = (word << 6) | bitPos;
						if ((hfWord & (1L << bitPos)) != 0L) {
							TerrainFine.packHeightField(fineLayerValues, idx << 3, hf8Data, hfCursor << 2);
							hfCursor++;
						} else {
							System.arraycopy(fineLayerValues, idx << 3, full8Data, fullCursor << 3, TerrainFine.SIZE);
							fullCursor++;
						}
					}
				}
			}

			if (size >= DENSE_THRESHOLD) {
				return new TerrainSectionSnapshot(revision, null, null, values.clone(), size, bodies,
						hybridPlaces, hybridCells, hybridMaterials,
						finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
			}
			long[] present = new long[WORDS];
			short[] before = new short[WORDS];
			long[] masks = new long[size];
			int cursor = 0;
			for (int i = 0; i < values.length; i++) {
				if ((i & 63) == 0) {
					before[i >>> 6] = (short) cursor;
				}
				if (values[i] != 0) {
					present[i >>> 6] |= 1L << i;
					masks[cursor++] = values[i];
				}
			}
			return new TerrainSectionSnapshot(revision, present, before, masks, size, bodies,
					hybridPlaces, hybridCells, hybridMaterials,
					finePresent, fineIsHf, hfBefore, full8Before, hf8Data, full8Data, hfCount, full8Count);
		}
	}
}
