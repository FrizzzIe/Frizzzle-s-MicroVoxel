package dev.microvoxel.entity;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** Body axes: +x is the vanilla positive strafe direction, +y is up, +z is forward. */
public final class BodyRotation {
	public record Angles(float yaw, float pitch, float roll) { }
	private BodyRotation() { }

	public static Quaternionf fromAngles(float yaw, float pitch, float roll) {
		return new Quaternionf().rotationY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(pitch))
				.rotateZ((float) Math.toRadians(roll));
	}

	/** Mouse look stops just short of straight up or down, where yaw and roll would become the same turn. */
	public static final float MAX_PITCH = 89.9F;

	/** Mouse yaw turns about the world's vertical, so the horizon tilts only when the roll keys turn it. */
	public static Quaternionf look(Quaternionfc body, float previousYaw, float mouseYaw, float mousePitch) {
		Angles a = angles(body, previousYaw);
		double roll = Math.toRadians(a.roll()), c = Math.cos(roll), s = Math.sin(roll);
		// A banked swimmer still sees the mouse move the view along the screen's own axes.
		float pitch = dev.microvoxel.MathCompat.clamp(a.pitch() + (float) (mousePitch * c + mouseYaw * s), -MAX_PITCH, MAX_PITCH);
		return fromAngles(a.yaw() + (float) (mouseYaw * c - mousePitch * s), pitch, a.roll());
	}

	/** Turns about the body's own axes, as the roll keys do. */
	public static Quaternionf turn(Quaternionfc body, float yaw, float pitch, float roll) {
		float angle = (float) Math.sqrt(yaw * yaw + pitch * pitch + roll * roll);
		return angle == 0 ? new Quaternionf(body) : new Quaternionf(body)
				.mul(new Quaternionf().rotationAxis((float) Math.toRadians(angle), pitch / angle, -yaw / angle, roll / angle)).normalize();
	}

	public static PostureMath.Frame frame(Quaternionfc body) {
		return new PostureMath.Frame(vector(body.transform(new Vector3f(1, 0, 0))), vector(body.transform(new Vector3f(0, 1, 0))),
				vector(body.transform(new Vector3f(0, 0, 1))));
	}
	private static PostureMath.Vector vector(Vector3f v) { return new PostureMath.Vector(v.x, v.y, v.z); }

	/** Euler angles are the vanilla view projection and the frame mouse look steers in; the body itself is the quaternion. */
	public static Angles angles(Quaternionfc body, float previousYaw) {
		var frame = frame(body);
		var f = frame.forward();
		double horizontal = Math.hypot(f.x(), f.z());
		float yaw = horizontal < 1.0E-6 ? previousYaw : (float) Math.toDegrees(Math.atan2(-f.x(), f.z()));
		float pitch = (float) Math.toDegrees(Math.atan2(-f.y(), horizontal));
		var level = PostureMath.frame(yaw, pitch, 0);
		float roll = (float) Math.toDegrees(Math.atan2(-dot(frame.up(), level.right()), dot(frame.up(), level.up())));
		return new Angles(PostureMath.wrap(yaw), pitch, PostureMath.wrap(roll));
	}
	private static double dot(PostureMath.Vector a, PostureMath.Vector b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }

	public static float difference(Quaternionfc a, Quaternionfc b) {
		double dot = (double) a.x() * b.x() + (double) a.y() * b.y() + (double) a.z() * b.z() + (double) a.w() * b.w();
		double lengths = Math.sqrt(((double) a.x() * a.x() + (double) a.y() * a.y() + (double) a.z() * a.z() + (double) a.w() * a.w())
				* ((double) b.x() * b.x() + (double) b.y() * b.y() + (double) b.z() * b.z() + (double) b.w() * b.w()));
		return (float) Math.toDegrees(2 * Math.acos(dev.microvoxel.MathCompat.clamp(Math.abs(dot) / lengths, 0, 1)));
	}

	public static Quaternionf camera(Quaternionfc body, boolean reverse) {
		return reverse ? new Quaternionf(body) : new Quaternionf(body).rotateY((float) Math.PI);
	}
	public static Quaternionf model(Quaternionfc body) {
		return new Quaternionf(body).rotateY((float) Math.PI).rotateX(-(float) Math.PI / 2);
	}
	/** Account for the renderer's (-1,-1,1) model-axis flip, keeping the head aimed during pose transitions. */
	public static Quaternionf head(Quaternionfc model, Quaternionfc body) {
		return new Quaternionf().rotationZ((float) Math.PI).mul(new Quaternionf(model).conjugate())
				.mul(camera(body, false)).rotateZ((float) Math.PI).normalize();
	}
	/** ModelPart uses Rz * Ry * Rx. Extract it directly, including the singular case at +/-90 degrees. */
	public static Vector3f headAngles(Quaternionfc model, Quaternionfc body) {
		Quaternionf q = head(model, body);
		double length = Math.sqrt((double) q.x * q.x + (double) q.y * q.y + (double) q.z * q.z + (double) q.w * q.w);
		double x = q.x / length, y = q.y / length, z = q.z / length, w = q.w / length;
		double m00 = 1 - 2 * (y * y + z * z), m10 = 2 * (x * y + w * z), m20 = 2 * (x * z - w * y);
		double horizontal = Math.hypot(m00, m10);
		double pitch = horizontal > 1.0E-6 ? Math.atan2(2 * (y * z + w * x), 1 - 2 * (x * x + y * y))
				: Math.atan2(2 * (w * x - y * z), 1 - 2 * (x * x + z * z));
		return new Vector3f((float) pitch, (float) Math.atan2(-m20, horizontal), horizontal > 1.0E-6 ? (float) Math.atan2(m10, m00) : 0);
	}

	public static Quaternionf checked(float x, float y, float z, float w) {
		double length = (double) x * x + (double) y * y + (double) z * z + (double) w * w;
		if (!Double.isFinite(length) || Math.abs(length - 1) > 0.01) throw new IllegalArgumentException("Invalid body rotation");
		float factor = (float) (1 / Math.sqrt(length));
		return new Quaternionf(x * factor, y * factor, z * factor, w * factor);
	}
}
