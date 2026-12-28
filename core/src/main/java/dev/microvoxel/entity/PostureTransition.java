package dev.microvoxel.entity;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/** A decaying local offset smooths automatic pose changes without delaying deliberate body turns. */
public final class PostureTransition {
	private static final int DURATION = 12;
	private final Quaternionf offset = new Quaternionf();
	private int age = DURATION, oldAge = DURATION;
	private double centerOffset;

	public void tick() { oldAge = age; age = Math.min(DURATION, age + 1); }
	public void finish() { oldAge = age = DURATION; }
	public boolean active() { return oldAge < DURATION; }

	public void begin(Quaternionfc previous, Quaternionfc target, double previousCenter, double targetCenter) {
		offset.set(target).conjugate().mul(previous).normalize();
		centerOffset = previousCenter - targetCenter;
		oldAge = age = 0;
	}

	private float blend(float partial) {
		float t = dev.microvoxel.MathCompat.clamp((oldAge + (age - oldAge) * partial) / DURATION, 0, 1);
		return t * t * (3 - 2 * t);
	}

	public Quaternionf rotation(Quaternionfc target, float partial) {
		return new Quaternionf(target).mul(new Quaternionf(offset).slerp(new Quaternionf(), blend(partial))).normalize();
	}
	public double center(double target, float partial) { return target + centerOffset * (1 - blend(partial)); }
}
