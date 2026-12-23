package dev.microvoxel.entity;

import static org.junit.jupiter.api.Assertions.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class PostureTransitionTest {
	@Test void standingToDivingIsContinuousAndFinishesExactly() {
		var standing = new Quaternionf().rotationY((float) Math.toRadians(240));
		var target = BodyRotation.model(BodyRotation.fromAngles(-90, 27, 0));
		var transition = new PostureTransition();
		transition.begin(standing, target, 1, 0.3);
		assertTrue(BodyRotation.difference(standing, transition.rotation(target, 1)) < 0.001);
		assertEquals(1, transition.center(0.3, 1), 1.0E-8);
		Quaternionf previous = standing;
		for (int tick = 0; tick < 12; tick++) {
			transition.tick();
			Quaternionf current = transition.rotation(target, 1);
			assertTrue(BodyRotation.difference(previous, current) < 20);
			assertTrue(BodyRotation.difference(previous, transition.rotation(target, 0)) < 0.001);
			assertTrue(transition.center(0.3, 0.5F) >= 0.3 && transition.center(0.3, 0.5F) <= 1);
			previous = current;
		}
		assertTrue(BodyRotation.difference(target, previous) < 0.001);
		assertEquals(0.3, transition.center(0.3, 1), 1.0E-8);
	}

	@Test void mouseInputRotatesTheWholeTransitionalModelImmediately() {
		var body = BodyRotation.fromAngles(52, 34, 0);
		var target = BodyRotation.model(body);
		var transition = new PostureTransition();
		transition.begin(new Quaternionf().rotationY((float) Math.toRadians(180 - 52)), target, 1, 0.3);
		for (int i = 0; i < 4; i++) transition.tick();
		var before = transition.rotation(target, 0.5F);
		var turned = BodyRotation.turn(body, 23, 17, 5);
		var delta = new Quaternionf(turned).mul(new Quaternionf(body).conjugate());
		assertTrue(BodyRotation.difference(new Quaternionf(delta).mul(before), transition.rotation(BodyRotation.model(turned), 0.5F)) < 0.001);
	}

	@Test void interruptedTransitionStartsAtTheCurrentlyDisplayedPose() {
		var standing = new Quaternionf().rotationY((float) Math.PI);
		var diving = BodyRotation.model(BodyRotation.fromAngles(0, 20, 60));
		var transition = new PostureTransition();
		transition.begin(standing, diving, 1, 0.35);
		for (int i = 0; i < 5; i++) transition.tick();
		var displayed = transition.rotation(diving, 1);
		double center = transition.center(0.35, 1);
		transition.begin(displayed, standing, center, 1);
		assertTrue(BodyRotation.difference(displayed, transition.rotation(standing, 0)) < 0.001);
		assertEquals(center, transition.center(1, 0), 1.0E-8);
		for (int i = 0; i < 12; i++) transition.tick();
		assertTrue(BodyRotation.difference(standing, transition.rotation(standing, 1)) < 0.001);
	}

	@Test void headStaysAimedThroughoutThePoseTransitionIncludingBankedAndVerticalViews() {
		for (int pitch : new int[] { -90, 27, 90, 132 }) for (int roll : new int[] { 0, 75, 180 }) {
			var body = BodyRotation.fromAngles(43, pitch, roll);
			var standing = new Quaternionf().rotationY((float) Math.toRadians(180 - 12));
			var target = BodyRotation.model(body);
			for (int step = 0; step <= 12; step++) {
				var model = new Quaternionf(standing).slerp(target, step / 12F);
				Vector3f angles = BodyRotation.headAngles(model, body);
				var actual = new Quaternionf(model).rotateZ((float) Math.PI).mul(new Quaternionf().rotationZYX(angles.z, angles.y, angles.x));
				var expected = BodyRotation.camera(body, false).rotateZ((float) Math.PI);
				assertTrue(BodyRotation.difference(expected, actual) < 0.001, "pitch=" + pitch + " roll=" + roll + " step=" + step + " difference=" + BodyRotation.difference(expected, actual) + " angles=" + angles);
			}
		}
	}
}
