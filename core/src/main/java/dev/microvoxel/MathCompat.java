package dev.microvoxel;

/**
 * Java 17 compatible equivalents of Java 21's {@code Math.clamp} overloads so shared {@code core}
 * code compiles for both Minecraft 1.20.1 (Java 17) and Minecraft 1.21.x (Java 21).
 */
public final class MathCompat {
	public static final double TAU = 2.0 * Math.PI;

	private MathCompat() {}

	/**
	 * Java 17 compatible equivalent of Java 19's {@code Long.compress(long, long)} (Hacker's Delight).
	 */
	public static long compress(long i, long mask) {
		i = i & mask;
		long mk = ~mask << 1;
		for (int s = 0; s < 6; s++) {
			long mp = mk ^ (mk << 1);
			mp = mp ^ (mp << 2);
			mp = mp ^ (mp << 4);
			mp = mp ^ (mp << 8);
			mp = mp ^ (mp << 16);
			mp = mp ^ (mp << 32);
			long mv = mp & mask;
			mask = (mask ^ mv) | (mv >>> (1 << s));
			long t = i & mv;
			i = (i ^ t) | (t >>> (1 << s));
			mk = mk & ~mp;
		}
		return i;
	}

	/**
	 * Java 17 compatible equivalent of Java 19's {@code Long.expand(long, long)} (Hacker's Delight).
	 */
	public static long expand(long i, long mask) {
		long originalMask = mask;
		long maskCount = ~mask << 1;
		long maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove1 = maskPrefix & mask;
		mask = (mask ^ maskMove1) | (maskMove1 >>> 1);
		maskCount = maskCount & ~maskPrefix;

		maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove2 = maskPrefix & mask;
		mask = (mask ^ maskMove2) | (maskMove2 >>> 2);
		maskCount = maskCount & ~maskPrefix;

		maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove3 = maskPrefix & mask;
		mask = (mask ^ maskMove3) | (maskMove3 >>> 4);
		maskCount = maskCount & ~maskPrefix;

		maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove4 = maskPrefix & mask;
		mask = (mask ^ maskMove4) | (maskMove4 >>> 8);
		maskCount = maskCount & ~maskPrefix;

		maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove5 = maskPrefix & mask;
		mask = (mask ^ maskMove5) | (maskMove5 >>> 16);
		maskCount = maskCount & ~maskPrefix;

		maskPrefix = maskCount ^ (maskCount << 1);
		maskPrefix = maskPrefix ^ (maskPrefix << 2);
		maskPrefix = maskPrefix ^ (maskPrefix << 4);
		maskPrefix = maskPrefix ^ (maskPrefix << 8);
		maskPrefix = maskPrefix ^ (maskPrefix << 16);
		maskPrefix = maskPrefix ^ (maskPrefix << 32);
		long maskMove6 = maskPrefix & mask;

		long t = i << 32;
		i = (i & ~maskMove6) | (t & maskMove6);
		t = i << 16;
		i = (i & ~maskMove5) | (t & maskMove5);
		t = i << 8;
		i = (i & ~maskMove4) | (t & maskMove4);
		t = i << 4;
		i = (i & ~maskMove3) | (t & maskMove3);
		t = i << 2;
		i = (i & ~maskMove2) | (t & maskMove2);
		t = i << 1;
		i = (i & ~maskMove1) | (t & maskMove1);

		return i & originalMask;
	}

	public static int clamp(long value, int min, int max) {
		if (min > max) {
			throw new IllegalArgumentException(min + " > " + max);
		}
		return (int) Math.min(max, Math.max(value, min));
	}

	public static long clamp(long value, long min, long max) {
		if (min > max) {
			throw new IllegalArgumentException(min + " > " + max);
		}
		return Math.min(max, Math.max(value, min));
	}

	public static double clamp(double value, double min, double max) {
		if (!(min < max)) {
			if (Double.isNaN(min)) {
				throw new IllegalArgumentException("min is NaN");
			}
			if (Double.isNaN(max)) {
				throw new IllegalArgumentException("max is NaN");
			}
			if (Double.compare(min, max) > 0) {
				throw new IllegalArgumentException(min + " > " + max);
			}
		}
		return Math.min(max, Math.max(value, min));
	}

	public static float clamp(float value, float min, float max) {
		if (!(min < max)) {
			if (Float.isNaN(min)) {
				throw new IllegalArgumentException("min is NaN");
			}
			if (Float.isNaN(max)) {
				throw new IllegalArgumentException("max is NaN");
			}
			if (Float.compare(min, max) > 0) {
				throw new IllegalArgumentException(min + " > " + max);
			}
		}
		return Math.min(max, Math.max(value, min));
	}
}
