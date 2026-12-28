package dev.microvoxel.worldgen.water;

/** Short, sparse drainage mouths connecting an existing water cell to its original dry bank. */
public final class BankInlets {
	public static final int CELL = 24;
	private BankInlets() { }

	/** A dry-land anchor; the caller finds nearby original water and checks the complete channel. */
	public record Anchor(double x, double z, double width, double bend) { }

	/** Direction points from the water into the bank; distances are in blocks. */
	public record Inlet(double x, double z, double dx, double dz, double length, double width, double bend) {
		public double along(double worldX, double worldZ) { return (worldX - x) * dx + (worldZ - z) * dz; }

		public double weight(double worldX, double worldZ) {
			double along = along(worldX, worldZ);
			if (along <= -0.75 || along >= length) return 0;
			double t = dev.microvoxel.MathCompat.clamp(along / length, 0, 1);
			double across = -(worldX - x) * dz + (worldZ - z) * dx - bend * Math.sin(Math.PI * t);
			double radius = width * (1 - 0.55 * t);
			double r = Math.abs(across) / radius;
			if (r >= 1) return 0;
			double side = 1 - r * r;
			return side * side * smooth((along + 0.75) / 0.75) * (1 - smooth((t - 0.6) / 0.4));
		}

		/** A wet, wider mouth rises inland and fades into a shallow, narrower dry end. */
		public double height(double original, double worldX, double worldZ, int waterLevel) {
			double floor = waterLevel - 0.3 + Math.max(0, along(worldX, worldZ)) * 0.15;
			double cut = Math.min(0, floor - original) * weight(worldX, worldZ);
			return original + Math.max(-1.25, cut);
		}
	}

	public static Anchor candidate(long seed, int cellX, int cellZ) {
		long key = seed ^ (long) cellX * 0x9E3779B97F4A7C15L ^ (long) cellZ * 0xC2B2AE3D27D4EB4FL ^ 0x494E4C455442414EL;
		if (unit(key) >= 0.27) return null;
		return new Anchor(cellX * (double) CELL + 7 + unit(key + 1) * 10,
				cellZ * (double) CELL + 7 + unit(key + 2) * 10, 1.1 + unit(key + 3) * 0.3, (unit(key + 4) - 0.5) * 0.65);
	}

	private static double smooth(double value) {
		double t = dev.microvoxel.MathCompat.clamp(value, 0, 1);
		return t * t * (3 - 2 * t);
	}
	private static double unit(long value) {
		value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
		value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
		return ((value ^ value >>> 31) >>> 11) * 0x1.0p-53;
	}
}
