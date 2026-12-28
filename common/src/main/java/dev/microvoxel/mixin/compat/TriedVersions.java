package dev.microvoxel.mixin.compat;

import java.util.Map;

/**
 * The versions of a mod that Microvoxel's mixins for it were tried with: from {@code from}, and below {@code below}.
 * Versions are compared as numbers of dotted parts, and what follows the numbers is not read.
 */
record TriedVersions(String from, String below) {
	/** Per mod ID. A mod that is not here is tried in any version. */
	static final Map<String, TriedVersions> OF = Map.of(
			"sodium", new TriedVersions("0.8", "0.9"),
			"sodium05", new TriedVersions("0.5", "0.6"),
			"embeddium", new TriedVersions("0.3", "0.4"),
			"tellus", new TriedVersions("0.8", "0.9"));

	boolean holds(String version) {
		return compare(version, from) >= 0 && compare(version, below) < 0;
	}

	/** Compares two versions by their leading dotted numbers, as {@code 0.8.13+mc1.21.1} is {@code 0.8.13}. */
	static int compare(String a, String b) {
		int[] x = numbers(a), y = numbers(b);
		for (int part = 0; part < Math.max(x.length, y.length); part++) {
			int difference = Integer.compare(part < x.length ? x[part] : 0, part < y.length ? y[part] : 0);
			if (difference != 0) {
				return difference;
			}
		}
		return 0;
	}

	private static int[] numbers(String version) {
		int end = 0;
		while (end < version.length() && (Character.isDigit(version.charAt(end))
				|| version.charAt(end) == '.' && end + 1 < version.length() && Character.isDigit(version.charAt(end + 1)))) {
			end++;
		}
		if (end == 0) {
			return new int[0];
		}
		String[] parts = version.substring(0, end).split("[.]");
		int[] numbers = new int[parts.length];
		for (int part = 0; part < parts.length; part++) {
			try {
				numbers[part] = Integer.parseInt(parts[part]);
			} catch (NumberFormatException tooLong) {
				numbers[part] = Integer.MAX_VALUE;
			}
		}
		return numbers;
	}
}
