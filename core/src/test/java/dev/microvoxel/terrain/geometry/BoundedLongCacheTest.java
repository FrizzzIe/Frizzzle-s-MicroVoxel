package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class BoundedLongCacheTest {
	@Test
	void concurrentReadersKeepExactValuesAndStayWithinBudget() throws Exception {
		BoundedLongCache<Long> cache = new BoundedLongCache<>(256);
		var pool = Executors.newFixedThreadPool(8);
		try {
			List<java.util.concurrent.Callable<Void>> jobs = new ArrayList<>();
			for (int thread = 0; thread < 8; thread++) {
				final int salt = thread;
				jobs.add(() -> {
					for (int i = 0; i < 20_000; i++) {
						long key = (i * 397L + salt * 8191L) % 1024;
						assertEquals(key * 31, cache.get(key, value -> value * 31));
					}
					return null;
				});
			}
			for (var result : pool.invokeAll(jobs)) {
				result.get();
			}
		} finally {
			pool.shutdown();
		}
		assertTrue(cache.size() <= 256);
	}

	@Test
	void whatIsInUseIsKeptAndTheSameWhileTheRestGoes() {
		BoundedLongCache<Object> cache = new BoundedLongCache<>(64);
		int[] built = new int[1];
		Object[] kept = new Object[16];
		for (int key = 0; key < 16; key++) {
			kept[key] = cache.get(key | (long) key << 60, value -> new Object());
		}
		for (int other = 0; other < 10_000; other++) {
			cache.get(1000 + other, value -> new Object());
			// Keys of two parts are apart from those of one, and from each other.
			assertEquals(other * 7L + 3, cache.get(1000 + other, 3, (key, part) -> key * 7 - 6997 + part * 0L));
			if (other % 8 == 0) {
				for (int key = 0; key < 16; key++) {
					assertSame(kept[key], cache.get(key | (long) key << 60, value -> {
						built[0]++;
						return new Object();
					}));
				}
			}
			assertTrue(cache.size() <= 64);
		}
		assertEquals(0, built[0]);
		assertThrows(NullPointerException.class, () -> cache.get(-1, value -> null));
	}
}
