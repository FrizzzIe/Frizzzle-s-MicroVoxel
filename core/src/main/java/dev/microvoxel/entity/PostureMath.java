package dev.microvoxel.entity;

/** Geometry shared by crawling, diving, movement and collision bounds. Angles are in degrees. */
public final class PostureMath {
	public record Vector(double x, double y, double z) {
		public Vector scale(double n) { return new Vector(x * n, y * n, z * n); }
		public Vector add(Vector v) { return new Vector(x + v.x, y + v.y, z + v.z); }
	}

	public record Frame(Vector right, Vector up, Vector forward) {
		public Vector transform(double strafe, double rise, double forwardInput) {
			return right.scale(strafe).add(up.scale(rise)).add(forward.scale(forwardInput));
		}
	}

	public record Size(double x, double y, double z) { }

	private PostureMath() { }

	public static Frame frame(float yaw, float pitch, float roll) {
		double y = Math.toRadians(yaw), p = Math.toRadians(pitch), r = Math.toRadians(roll);
		Vector right = new Vector(Math.cos(y), 0, Math.sin(y));
		Vector up = new Vector(-Math.sin(y) * Math.sin(p), Math.cos(p), Math.cos(y) * Math.sin(p));
		Vector forward = new Vector(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
		return new Frame(right.scale(Math.cos(r)).add(up.scale(Math.sin(r))),
				up.scale(Math.cos(r)).add(right.scale(-Math.sin(r))), forward);
	}

	/** Like vanilla swimming, collision covers the torso; limbs are animated outside this volume. */
	public static Size size(float yaw, float pitch, float roll) {
		return size(frame(yaw, pitch, roll));
	}
	public static Size size(Frame f) {
		return new Size(extent(f.right.x, f.up.x, f.forward.x), extent(f.right.y, f.up.y, f.forward.y),
				extent(f.right.z, f.up.z, f.forward.z));
	}

	private static double extent(double right, double up, double forward) {
		return Math.abs(right) * 0.6 + Math.abs(up) * 0.4 + Math.abs(forward) * 0.6;
	}

	public static float wrap(float angle) {
		float wrapped = angle % 360;
		return wrapped >= 180 ? wrapped - 360 : wrapped < -180 ? wrapped + 360 : wrapped;
	}

	public static float approach(float from, float to, float step) {
		return wrap(from + dev.microvoxel.MathCompat.clamp(wrap(to - from), -step, step));
	}

	public static float slope(double front, double back, double distance) {
		if (front == back) return 0;
		return (float) dev.microvoxel.MathCompat.clamp(-Math.toDegrees(Math.atan2(front - back, distance)), -40, 40);
	}
}
