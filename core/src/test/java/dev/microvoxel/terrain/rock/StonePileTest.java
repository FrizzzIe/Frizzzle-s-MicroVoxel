package dev.microvoxel.terrain.rock;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

class StonePileTest {
	private static final double[] LEVEL = { 1, 0, 0, 0, 1, 0, 0, 0, 1 };

	/** A slope that rises to the east, with a little unevenness as blocks have. */
	private static StoneGround slope(double rise) {
		return new StoneGround(-32, -32, 96, 96, (x, z) -> 64 + Math.round((x * rise + Math.sin(x * 0.7 + z * 0.4) * 0.3) * 4) / 4.0);
	}

	private static double[] tilt(SplittableRandom random) {
		double yaw = random.nextDouble() * Math.PI * 2, lean = (random.nextDouble() - 0.5) * 0.9, about = random.nextDouble() * Math.PI * 2;
		double half = Math.sin(lean / 2);
		double[] first = { Math.cos(yaw / 2), 0, Math.sin(yaw / 2), 0 }, second = { Math.cos(lean / 2), half * Math.cos(about), 0, half * Math.sin(about) };
		return new double[] { second[0] * first[0] - second[1] * first[1] - second[2] * first[2] - second[3] * first[3],
				second[0] * first[1] + second[1] * first[0] + second[2] * first[3] - second[3] * first[2],
				second[0] * first[2] - second[1] * first[3] + second[2] * first[0] + second[3] * first[1],
				second[0] * first[3] + second[1] * first[2] - second[2] * first[1] + second[3] * first[0] };
	}

	private static List<RockBody> heap(long seed, double rise, int count) {
		StonePile pile = new StonePile(slope(rise));
		SplittableRandom random = new SplittableRandom(seed);
		List<RockBody> lying = new ArrayList<>();
		for (int at = 0; at < count; at++) {
			StoneShape shape = StoneShape.cut(random.nextLong(), 3 + 3 * random.nextDouble());
			RockBody body = pile.drop(shape, random.nextDouble() * 24, random.nextDouble() * 24, tilt(random), at % 3, 4);
			if (body != null) {
				lying.add(body);
			}
		}
		assertEquals(lying, pile.lying());
		return lying;
	}

	@Test
	void stonesAreCutAsLongAsAsked() {
		SplittableRandom random = new SplittableRandom(7);
		for (int at = 0; at < 400; at++) {
			double length = 1.2 + random.nextDouble() * 4.8;
			StoneShape shape = StoneShape.cut(random.nextLong(), length);
			assertTrue(shape.planeCount() >= RockBody.MIN_PLANES && shape.planeCount() <= RockBody.MAX_PLANES);
			assertEquals(length, shape.length(), 1.0E-3);
			assertTrue(shape.half(1) <= shape.half(0) && shape.reach() < RockBody.MAX_REACH);
			RockBody body = shape.at(0.5, 70, 0.5, LEVEL, 1);
			assertEquals(shape.planeCount(), body.faces().length, "Every plane kept is a face");
			// About the middle of its weight, which is within it and not near a side.
			assertTrue(body.depth(0.5, 70, 0.5) > 0.1, "The middle is only " + body.depth(0.5, 70, 0.5) + " in");
			// What it is tried against what it lies on is on its worn surface.
			for (int i = 0; i < shape.samples().length; i += 3) {
				double depth = body.depth(0.5 + shape.samples()[i], 70 + shape.samples()[i + 1], 0.5 + shape.samples()[i + 2]);
				assertEquals(0, depth, 1.0E-4, "A place it is tried with is off its surface");
			}
		}
	}

	@Test
	void theSameStoneIsCutBySameSeed() {
		assertEquals(StoneShape.cut(11, 4.5).at(0, 0, 0, LEVEL, 0), StoneShape.cut(11, 4.5).at(0, 0, 0, LEVEL, 0));
		assertNotEquals(StoneShape.cut(11, 4.5).at(0, 0, 0, LEVEL, 0), StoneShape.cut(12, 4.5).at(0, 0, 0, LEVEL, 0));
	}

	@Test
	void aStoneLiesOnLevelGroundOnItsBroadSide() {
		StoneGround ground = new StoneGround(-16, -16, 48, 48, (x, z) -> 64);
		StonePile pile = new StonePile(ground);
		StoneShape shape = StoneShape.cut(3, 5);
		RockBody body = pile.drop(shape, 8, 8, new double[] { 1, 0.05, 0, 0.08 }, 0, 4);
		assertNotNull(body);
		// A little into the earth, and its middle not higher than its thickness lets it be. The lowest of it is
		// under its broad side and not at a corner, which is worn away.
		double low = Double.MAX_VALUE;
		double[] way = new double[3];
		for (int i = 0; i < 4000; i++) {
			double down = 1 - (i + 0.5) / 4000 * 2, across = Math.sqrt(1 - down * down), about = i * 2.399963;
			double dx = across * Math.cos(about), dz = across * Math.sin(about);
			low = Math.min(low, body.y() + down * RockBody.along(body.planes(), body.wear(), dx, down, dz, way));
		}
		assertEquals(64 - StonePile.SINK, low, 0.12);
		assertTrue(body.y() < 64 + shape.half(1) * 1.3 + 0.2, "Lies flat: " + (body.y() - 64) + " over " + shape.half(1));
	}

	@Test
	void stonesHeapOnASlopeWithoutStandingInEachOther() {
		List<RockBody> lying = heap(5, 0.25, 90);
		assertTrue(lying.size() >= 60, lying.size() + " of 90 came to lie");
		int stacked = 0;
		double deepest = 0;
		for (RockBody body : lying) {
			double[] corners = body.worn();
			boolean on = false;
			for (RockBody other : lying) {
				if (other == body) {
					continue;
				}
				assertTrue(other.depth(body.x(), body.y(), body.z()) < 0.1, "The middle of a stone is in another");
				for (int i = 0; i < corners.length; i += 3) {
					double depth = other.depth(corners[i], corners[i + 1], corners[i + 2]);
					deepest = Math.max(deepest, depth);
					on |= depth > -0.08 && other.y() < body.y();
				}
			}
			stacked += on ? 1 : 0;
		}
		assertTrue(deepest < 0.3, "A corner is " + deepest + " into another stone");
		assertTrue(stacked >= lying.size() / 4, "Only " + stacked + " lie on others");
	}

	/** Places all over the worn surface of a stone, three numbers each. */
	private static double[] surface(RockBody body) {
		List<RockSkin.Piece> pieces = RockRound.pieces(body);
		double[] all = new double[pieces.size() * 12];
		for (int i = 0; i < pieces.size(); i++) {
			System.arraycopy(pieces.get(i).positions(), 0, all, i * 12, 12);
		}
		return all;
	}

	@Test
	void noStoneHangsInTheAir() {
		StoneGround ground = slope(0.2);
		for (RockBody body : heap(9, 0.2, 60)) {
			// Worn round, it may lie on anywhere of itself and not only at a corner.
			double[] corners = surface(body);
			double gap = Double.MAX_VALUE;
			for (int i = 0; i < corners.length; i += 3) {
				gap = Math.min(gap, corners[i + 1] - ground.height(corners[i], corners[i + 2]));
			}
			if (gap < 0.1) {
				continue;
			}
			// Not on the ground, so on another.
			boolean held = false;
			for (RockBody other : heap(9, 0.2, 60)) {
				if (other.equals(body)) {
					continue;
				}
				for (int i = 0; i < corners.length && !held; i += 3) {
					held = other.depth(corners[i], corners[i + 1], corners[i + 2]) > -0.15;
				}
				double[] others = surface(other);
				for (int i = 0; i < others.length && !held; i += 3) {
					held = body.depth(others[i], others[i + 1], others[i + 2]) > -0.15;
				}
			}
			assertTrue(held, "A stone " + gap + " over the ground touches nothing");
		}
	}

	@Test
	void theSameHeapComesOfTheSameStones() {
		assertEquals(heap(21, 0.3, 30), heap(21, 0.3, 30));
	}
}
