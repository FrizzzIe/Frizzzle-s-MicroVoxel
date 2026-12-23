package dev.microvoxel.terrain.geometry;

import java.util.Objects;
import java.util.function.LongFunction;

/**
 * A fixed entry budget that is read without a lock, an allocation or a boxed key. When it is full, what has been
 * found since it was last full is kept, the very same values, and the rest is let go; so what is in use stays as
 * long as it is not more than the budget. Expensive builders run outside the lock.
 */
public final class BoundedLongCache<V> {
	/** Makes the value of a key of two parts. */
	@FunctionalInterface
	public interface Builder<V> {
		V build(long key, int part);
	}

	private static final class Entry<V> {
		final long key;
		final int part;
		final V value;
		/** Set without the lock by whoever finds it. All a race can lose is one finding, or set it once more. */
		boolean found;

		Entry(long key, int part, V value) {
			this.key = key;
			this.part = part;
			this.value = value;
		}
	}

	private final int capacity;
	/** Open addressing over at least twice as many slots as there may be entries, so that a search is short. */
	private volatile Entry<V>[] slots;
	private int size;

	@SuppressWarnings("unchecked")
	public BoundedLongCache(int capacity) {
		if (capacity < 16 || capacity % 16 != 0) {
			throw new IllegalArgumentException("Cache budget must be a positive multiple of sixteen");
		}
		this.capacity = capacity;
		slots = new Entry[Integer.highestOneBit(capacity * 2 - 1) << 1];
	}

	private static int hash(long key, int part) {
		// The top of a block is in the high bits of its mask, which have to reach the low bits of the hash.
		long hash = key ^ part * 0x9E3779B97F4A7C15L;
		hash ^= hash >>> 33;
		hash *= 0xff51afd7ed558ccdL;
		return (int) (hash ^ hash >>> 33);
	}

	/** Safe without the lock: what is in an entry does not change, and one not yet seen is looked for again. */
	private static <V> V find(Entry<V>[] slots, long key, int part, int hash) {
		for (int slot = hash & slots.length - 1;; slot = slot + 1 & slots.length - 1) {
			Entry<V> entry = slots[slot];
			if (entry == null) {
				return null;
			}
			if (entry.key == key && entry.part == part) {
				// Not written again once it is set, so that those who read do not take it from each other.
				if (!entry.found) {
					entry.found = true;
				}
				return entry.value;
			}
		}
	}

	private static <V> void add(Entry<V>[] slots, Entry<V> entry) {
		int slot = hash(entry.key, entry.part) & slots.length - 1;
		while (slots[slot] != null) {
			slot = slot + 1 & slots.length - 1;
		}
		slots[slot] = entry;
	}

	public V get(long key, LongFunction<V> builder) {
		int hash = hash(key, 0);
		V value = find(slots, key, 0, hash);
		return value != null ? value : keep(key, 0, hash, builder.apply(key));
	}

	public V get(long key, int part, Builder<V> builder) {
		int hash = hash(key, part);
		V value = find(slots, key, part, hash);
		return value != null ? value : keep(key, part, hash, builder.build(key, part));
	}

	/** Puts a value in, unless another thread has put one in for the key since. */
	private synchronized V keep(long key, int part, int hash, V value) {
		Objects.requireNonNull(value);
		Entry<V>[] slots = this.slots;
		V existing = find(slots, key, part, hash);
		if (existing != null) {
			return existing;
		}
		if (size == capacity) {
			this.slots = slots = retained(slots);
		}
		add(slots, new Entry<>(key, part, value));
		size++;
		return value;
	}

	/**
	 * The entries found since this was last done, to be found anew if they are to be kept again; and not so many
	 * of them that less than a sixteenth is free, so that this is seldom done however much is in use.
	 */
	@SuppressWarnings("unchecked")
	private Entry<V>[] retained(Entry<V>[] slots) {
		Entry<V>[] next = new Entry[slots.length];
		int kept = 0, most = capacity - capacity / 16;
		for (Entry<V> entry : slots) {
			if (entry != null && entry.found && kept < most) {
				entry.found = false;
				add(next, entry);
				kept++;
			}
		}
		size = kept;
		return next;
	}

	public synchronized int size() {
		return size;
	}
}
