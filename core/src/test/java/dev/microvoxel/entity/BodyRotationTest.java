package dev.microvoxel.entity;

import static org.junit.jupiter.api.Assertions.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BodyRotationTest {
	@Test void bankedMouseStaysScreenRelative() {
		var banked = BodyRotation.fromAngles(0, 0, 90);
		vector(BodyRotation.frame(banked).up(), -1, 0, 0);
		var turned = BodyRotation.look(banked, 0, 30, 0);
		vector(BodyRotation.frame(turned).forward(), 0, -0.5, Math.sqrt(3) / 2);
		vector(BodyRotation.frame(turned).up(), -1, 0, 0);
		vector(BodyRotation.frame(BodyRotation.look(banked, 0, 0, 30)).forward(), 0.5, 0, Math.sqrt(3) / 2);
	}

	@Test void mouseYawWhileLookingDownKeepsTheHorizonLevel() {
		var turned = BodyRotation.look(BodyRotation.fromAngles(0, 45, 0), 0, 90, 0);
		angles(BodyRotation.angles(turned, 0), 90, 45, 0);
		assertEquals(0, BodyRotation.frame(turned).right().y(), 1.0E-6);
		// The same turn about the body's own up axis is what used to bank the swimmer.
		assertEquals(45, Math.abs(BodyRotation.angles(BodyRotation.turn(BodyRotation.fromAngles(0, 45, 0), 90, 0, 0), 0).roll()), 0.01);
	}

	@Test void circlingTheMouseNeverAccumulatesRoll() {
		for (float bank : new float[] { 0, 75, -130 }) {
			var q = BodyRotation.fromAngles(57, 20, bank);
			float yaw = 57;
			for (int i = 0; i < 720; i++) {
				double a = Math.toRadians(i * 5);
				q = BodyRotation.look(q, yaw, (float) (3 * Math.cos(a)), (float) (3 * Math.sin(a)));
				var angles = BodyRotation.angles(q, yaw);
				yaw = angles.yaw();
				assertEquals(0, PostureMath.wrap(angles.roll() - bank), 0.05);
				assertEquals(1, q.lengthSquared(), 1.0E-5);
			}
		}
	}

	@Test void mousePitchStopsAtThePolesAndReturnsWithoutTurning() {
		for (int direction : new int[] { -1, 1 }) {
			var q = BodyRotation.fromAngles(33, 0, 0);
			for (int i = 0; i < 30; i++) q = BodyRotation.look(q, 33, 0, direction * 7);
			angles(BodyRotation.angles(q, 33), 33, direction * BodyRotation.MAX_PITCH, 0);
			for (int i = 0; i < 5; i++) q = BodyRotation.look(q, 33, 0, direction * -7);
			angles(BodyRotation.angles(q, 33), 33, direction * (BodyRotation.MAX_PITCH - 35), 0);
		}
	}

	@Test void rollKeysTurnAboutTheBodyForwardAxisOnly() {
		var q = BodyRotation.fromAngles(57, 20, 0);
		for (int i = 1; i <= 72; i++) {
			q = BodyRotation.turn(q, 0, 0, 5);
			angles(BodyRotation.angles(q, 57), 57, 20, PostureMath.wrap(i * 5));
		}
	}

	@Test void standingCameraLevelsFromTheSameBankTheSwimmerHad() {
		for (float pitch : new float[] { -60, 0, 35 }) for (float roll : new float[] { -130, 15, 90 }) {
			// Vanilla's first-person camera, rolled as it is while a swimmer who stood up levels the horizon.
			var standing = new Quaternionf().rotationYXZ((float) Math.toRadians(180 - 43), (float) Math.toRadians(-pitch), 0)
					.rotateZ((float) Math.toRadians(-roll));
			assertEquals(0, BodyRotation.difference(standing, BodyRotation.camera(BodyRotation.fromAngles(43, pitch, roll), false)), 0.05);
		}
	}

	@Test void cameraUpAndForwardFollowBodyInAllThreeViews() {
		for (float pitch : new float[] { -90, 20, 90, 160 }) for (float roll : new float[] { 0, 90, 180 }) {
			var body = BodyRotation.fromAngles(43, pitch, roll);
			var frame = BodyRotation.frame(body);
			for (boolean front : new boolean[] { false, true }) {
				var camera = BodyRotation.camera(body, front);
				vector(camera.transform(new Vector3f(0, 1, 0)), frame.up());
				vector(camera.transform(new Vector3f(0, 0, -1)), frame.forward().scale(front ? -1 : 1));
			}
			// Model's back points toward body up; head-to-feet axis points along body forward.
			var model = BodyRotation.model(body);
			vector(model.transform(new Vector3f(0, 0, 1)), frame.up());
			vector(model.transform(new Vector3f(0, 1, 0)), frame.forward());
		}
	}

	@Test void invertedRiseAndBankedStrafeUseTheBodyFrame() {
		vector(BodyRotation.frame(BodyRotation.fromAngles(0, 0, 180)).transform(0, 1, 0), 0, -1, 0);
		vector(BodyRotation.frame(BodyRotation.fromAngles(0, 0, 90)).transform(1, 0, 0), 0, 1, 0);
		vector(BodyRotation.frame(BodyRotation.fromAngles(0, 90, 0)).transform(0, 1, 0), 0, 0, 1);
	}

	@Test void vanillaProjectionPreservesForwardAcrossPoles() {
		for (int p = -180; p <= 180; p += 5) {
			var q = BodyRotation.fromAngles(57, p, 73);
			var angles = BodyRotation.angles(q, 57);
			vector(BodyRotation.frame(BodyRotation.fromAngles(angles.yaw(), angles.pitch(), 0)).forward(), BodyRotation.frame(q).forward());
			assertTrue(BodyRotation.difference(q, BodyRotation.fromAngles(angles.yaw(), angles.pitch(), angles.roll())) < 0.001);
		}
	}

	private static void angles(BodyRotation.Angles actual, float yaw, float pitch, float roll) {
		assertEquals(0, PostureMath.wrap(actual.yaw() - yaw), 0.05); assertEquals(pitch, actual.pitch(), 0.05);
		assertEquals(0, PostureMath.wrap(actual.roll() - roll), 0.05);
	}
	private static void vector(Vector3f actual, PostureMath.Vector expected) { vector(new PostureMath.Vector(actual.x, actual.y, actual.z), expected); }
	private static void vector(PostureMath.Vector actual, PostureMath.Vector expected) { vector(actual, expected.x(), expected.y(), expected.z()); }
	private static void vector(PostureMath.Vector actual, double x, double y, double z) {
		assertEquals(x, actual.x(), 1.0E-6); assertEquals(y, actual.y(), 1.0E-6); assertEquals(z, actual.z(), 1.0E-6);
	}
}
