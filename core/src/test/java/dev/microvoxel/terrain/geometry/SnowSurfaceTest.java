package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SnowSurfaceTest {
	private static final int W = SnowSurface.WINDOW, P = SnowSurface.PAD;

	private static float[] flat(float height) {
		float[] tops = new float[W * W];
		Arrays.fill(tops, height);
		return tops;
	}

	private static void set(float[] tops, int x, int z, float height) {
		tops[SnowSurface.window(x, z)] = height;
	}

	@Test
	void aLevelSheetStaysLevelAndFacesUp() {
		float[] tops = flat(0.75f);
		for (float corner : SnowSurface.corners(tops)) assertEquals(0.75f, corner, 1e-6);
		float[] normals = SnowSurface.normals(tops);
		for (int i = 0; i < normals.length; i += 3) {
			assertEquals(0, normals[i], 1e-6);
			assertEquals(1, normals[i + 1], 1e-6);
			assertEquals(0, normals[i + 2], 1e-6);
		}
		assertTrue(SnowSurface.skirts(tops).isEmpty());
	}

	@Test
	void aQuarterStepBecomesASlopeThroughTheMiddleOfEachColumn() {
		// Columns with x < 2 a quarter lower than the rest, all along z.
		float[] tops = flat(1);
		for (int z = -P; z < 4 + P; z++) for (int x = -P; x < 2; x++) set(tops, x, z, 0.75f);
		// Column 1 rises from its own height to the middle of the step; column 2 from there to its own.
		assertEquals(0.75f, SnowSurface.corner(tops, 1, 1, 0), 1e-6);
		assertEquals(0.875f, SnowSurface.corner(tops, 1, 1, 1), 1e-6);
		assertEquals(0.875f, SnowSurface.corner(tops, 2, 1, 0), 1e-6);
		assertEquals(1f, SnowSurface.corner(tops, 2, 1, 1), 1e-6);
		assertTrue(SnowSurface.skirts(tops).isEmpty(), "a step fitted over needs no skirt");
		// The light leans away from the rise, the same on both sides of the shared edge.
		float[] normals = SnowSurface.normals(tops);
		int left = 3 * (4 * (1 + 4 * 1) + 1), right = 3 * (4 * (2 + 4 * 1) + 0);
		assertTrue(normals[left] < 0);
		assertArrayEquals(Arrays.copyOfRange(normals, left, left + 3), Arrays.copyOfRange(normals, right, right + 3), 1e-6f);
	}

	@Test
	void aTrenchIsRoundedAndItsRimsRiseToIt() {
		// A trench two columns wide and half a block deep, along z.
		float[] tops = flat(1);
		for (int z = -P; z < 4 + P; z++) for (int x = 1; x <= 2; x++) set(tops, x, z, 0.5f);
		// Its floor meets the rims halfway up, and is level between its two columns.
		assertEquals(0.75f, SnowSurface.corner(tops, 1, 0, 0), 1e-6);
		assertEquals(0.5f, SnowSurface.corner(tops, 1, 0, 1), 1e-6);
		assertEquals(0.75f, SnowSurface.corner(tops, 0, 0, 1), 1e-6);
		assertTrue(SnowSurface.skirts(tops).isEmpty());
	}

	@Test
	void aStepShortOfABlockIsFittedOver() {
		// A step of three quarters between x < 2 and the rest is still the same snow.
		float[] tops = flat(1);
		for (int z = -P; z < 4 + P; z++) for (int x = -P; x < 2; x++) set(tops, x, z, 0.25f);
		assertEquals(0.625f, SnowSurface.corner(tops, 1, 1, 1), 1e-6);
		assertEquals(0.625f, SnowSurface.corner(tops, 2, 1, 0), 1e-6);
		assertTrue(SnowSurface.skirts(tops).isEmpty());
	}

	@Test
	void whereTwoColumnsDoNotAgreeOnACornerTheHigherHasASkirt() {
		// As the last, but with a column a whole block above the low side at the corner of (1, 1) and (2, 1): which
		// pins that corner of the low column, and not of the high one, to which it is no wall.
		float[] tops = flat(1);
		for (int z = -P; z < 4 + P; z++) for (int x = -P; x < 2; x++) set(tops, x, z, 0.25f);
		set(tops, 2, 2, 1.25f);
		assertEquals(0.25f, SnowSurface.corner(tops, 1, 1, 2), 1e-6);
		assertEquals((0.25f + 1 + 0.25f + 1.25f) / 4, SnowSurface.corner(tops, 2, 1, 3), 1e-6);
		SnowSurface.Skirt skirt = SnowSurface.skirts(tops).stream().filter(s -> s.x() == 2 && s.z() == 1 && s.side() == 3).findFirst().orElseThrow();
		assertEquals((0.25f + 1 + 0.25f + 1.25f) / 4, skirt.top0(), 1e-6);
		assertEquals(0.25f, skirt.bottom0(), 1e-6);
		assertEquals(0.625f, skirt.top1(), 1e-6);
		assertEquals(0.625f, skirt.bottom1(), 1e-6);
	}

	@Test
	void whatIsNotSnowPinsTheCornersItTouches() {
		float[] tops = flat(0.5f);
		set(tops, 1, 1, 0.75f);
		set(tops, 2, 1, Float.NaN);
		// Every corner of column 1 that touches the rock beside it stays at the column's height.
		assertEquals(0.75f, SnowSurface.corner(tops, 1, 1, 1), 1e-6);
		assertEquals(0.75f, SnowSurface.corner(tops, 1, 1, 2), 1e-6);
		// Its others are fitted.
		assertEquals((0.75f + 3 * 0.5f) / 4, SnowSurface.corner(tops, 1, 1, 0), 1e-6);
		float[] corners = SnowSurface.corners(tops);
		for (int corner = 0; corner < 4; corner++) assertTrue(Float.isNaN(corners[4 * (2 + 4) + corner]));
		for (SnowSurface.Skirt skirt : SnowSurface.skirts(tops)) assertFalse(skirt.x() == 2 && skirt.z() == 1);
	}

	@Test
	void aDropPinsTheCornersOverItAndHasNoSkirt() {
		float[] tops = flat(1);
		for (int z = -P; z < 4 + P; z++) for (int x = 2; x < 4 + P; x++) set(tops, x, z, Float.NEGATIVE_INFINITY);
		set(tops, 0, 0, 0.75f);
		assertEquals(1f, SnowSurface.corner(tops, 1, 0, 1), 1e-6);
		assertEquals(1f, SnowSurface.corner(tops, 1, 0, 2), 1e-6);
		assertFalse(SnowSurface.joins(tops, 1, 0, 2, 0));
		for (SnowSurface.Skirt skirt : SnowSurface.skirts(tops)) assertFalse(skirt.x() == 1 && skirt.side() == 1);
		// Whether that is looked down into or found a block and a half below makes no difference.
		float[] found = tops.clone();
		for (int z = -P; z < 4 + P; z++) for (int x = 2; x < 4 + P; x++) set(found, x, z, -0.5f);
		float[] seen = SnowSurface.corners(tops), near = SnowSurface.corners(found);
		for (int cell = 0; cell < 16; cell++) {
			if ((cell & 3) >= 2) continue;
			for (int corner = 0; corner < 4; corner++) assertEquals(near[4 * cell + corner], seen[4 * cell + corner], 1e-6);
		}
	}

	@Test
	void whatRisesOutOfSightPinsAsAWallDoes() {
		float[] tops = flat(0.5f), found = flat(0.5f);
		for (int z = -P; z < 4 + P; z++) {
			set(tops, -1, z, Float.POSITIVE_INFINITY);
			set(tops, -2, z, Float.POSITIVE_INFINITY);
			set(found, -1, z, 2.5f);
			set(found, -2, z, 2.5f);
		}
		assertArrayEquals(SnowSurface.corners(found), SnowSurface.corners(tops));
		assertEquals(0.5f, SnowSurface.corner(tops, 0, 0, 0), 1e-6);
		assertFalse(SnowSurface.joins(tops, 0, 0, -1, 0));
		// A whole block is a wall already: that is as far as a block below or above may see the same.
		set(found, -1, 0, 1.5f);
		assertFalse(SnowSurface.joins(found, 0, 0, -1, 0));
		set(found, -1, 0, 1.25f);
		assertTrue(SnowSurface.joins(found, 0, 0, -1, 0));
	}

	/** Two columns side by side must meet: on the corners they share, or a skirt from the higher closes the gap. */
	@Test
	void noRandomSnowfieldLeavesACrack() {
		Random random = new Random(20261115);
		for (int sample = 0; sample < 2000; sample++) {
			float[] tops = new float[W * W];
			for (int i = 0; i < tops.length; i++) {
				int kind = random.nextInt(24);
				tops[i] = kind == 0 ? Float.NaN : kind == 1 ? Float.NEGATIVE_INFINITY : kind == 2 ? Float.POSITIVE_INFINITY
						: random.nextInt(13) * 0.25f - 1f;
			}
			List<SnowSurface.Skirt> skirts = SnowSurface.skirts(tops);
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 3; x++) {
					float a = tops[SnowSurface.window(x, z)], b = tops[SnowSurface.window(x + 1, z)];
					if (!Float.isFinite(a) || !Float.isFinite(b) || Math.abs(a - b) >= SnowSurface.DROP) continue;
					// Column x's corners 1 and 2 are column x + 1's corners 0 and 3.
					float a1 = SnowSurface.corner(tops, x, z, 1), a2 = SnowSurface.corner(tops, x, z, 2);
					float b0 = SnowSurface.corner(tops, x + 1, z, 0), b3 = SnowSurface.corner(tops, x + 1, z, 3);
					if (Math.abs(a1 - b0) < 1e-4 && Math.abs(a2 - b3) < 1e-4) continue;
					int fx = x, fz = z;
					boolean closed = skirts.stream().anyMatch(s -> s.x() == fx && s.z() == fz && s.side() == 1)
							|| skirts.stream().anyMatch(s -> s.x() == fx + 1 && s.z() == fz && s.side() == 3);
					assertTrue(closed, "crack between columns " + x + " and " + (x + 1) + " in row " + z + " of sample " + sample);
				}
			}
			// The surface never leaves its column by more than half a crease: it is a fit, not a new shape.
			float[] corners = SnowSurface.corners(tops);
			for (int cell = 0; cell < 16; cell++) {
				float own = tops[SnowSurface.window(cell & 3, cell >> 2)];
				for (int corner = 0; corner < 4; corner++) {
					if (Float.isFinite(own)) assertTrue(Math.abs(corners[4 * cell + corner] - own) <= SnowSurface.CREASE * 0.75f + 1e-4);
				}
			}
			float[] normals = SnowSurface.normals(tops);
			for (int cell = 0; cell < 16; cell++) {
				if (!Float.isFinite(tops[SnowSurface.window(cell & 3, cell >> 2)])) continue;
				for (int i = 0; i < 12; i++) assertTrue(Float.isFinite(normals[12 * cell + i]));
			}
		}
	}
}
