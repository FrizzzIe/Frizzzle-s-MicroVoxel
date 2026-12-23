package dev.microvoxel.entity;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PostureMathTest {
	@Test void torsoTurnsSidewaysToFitAHalfBlockVerticalSlot() {
		PostureMath.Size flat = PostureMath.size(0, 0, 0), sideways = PostureMath.size(0, 0, 90);
		assertEquals(0.6, flat.x(), 1e-9); assertEquals(0.4, flat.y(), 1e-9);
		assertEquals(0.4, sideways.x(), 1e-9); assertEquals(0.6, sideways.y(), 1e-9);
		assertTrue(flat.x() > 0.5 && sideways.x() < 0.5);
		assertEquals(0.4, PostureMath.size(90, 0, 90).z(), 1e-9);
	}

	@Test void diveDirectionIsOrthonormalEvenWhenLookingStraightDownAndRolling() {
		for (float yaw : new float[] { -180, -90, 0, 63, 179 }) {
			for (float pitch : new float[] { -90, -40, 0, 40, 90 }) {
				for (float roll : new float[] { -180, -90, -25, 0, 90, 179 }) {
					PostureMath.Frame f = PostureMath.frame(yaw, pitch, roll);
					assertEquals(1, dot(f.forward(), f.forward()), 1e-9);
					assertEquals(1, dot(f.right(), f.right()), 1e-9);
					assertEquals(1, dot(f.up(), f.up()), 1e-9);
					assertEquals(0, dot(f.forward(), f.right()), 1e-9);
					assertEquals(0, dot(f.forward(), f.up()), 1e-9);
					assertEquals(0, dot(f.right(), f.up()), 1e-9);
				}
			}
		}
		assertEquals(-1, PostureMath.frame(0, 90, 45).transform(0, 0, 1).y(), 1e-9);
		assertEquals(1, PostureMath.frame(0, 0, 90).transform(1, 0, 0).y(), 1e-9);
	}

	@Test void downhillFacesDownAndRollingWrapsAcrossTheSeam() {
		assertTrue(PostureMath.slope(0.25, 0.75, 0.9) > 0);
		assertTrue(PostureMath.slope(0.75, 0.25, 0.9) < 0);
		assertEquals(0, PostureMath.slope(1, 1, 0.9));
		assertEquals(-40, PostureMath.slope(4, 0, 0.9));
		assertEquals(-176, PostureMath.approach(179, -170, 5));
		assertEquals(176, PostureMath.approach(-179, 170, 5));
	}

	private static double dot(PostureMath.Vector a, PostureMath.Vector b) {
		return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
	}
}
