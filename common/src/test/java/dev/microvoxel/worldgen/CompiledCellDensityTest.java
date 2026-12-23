package dev.microvoxel.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.microvoxel.mixin.MappedAccessor;
import dev.microvoxel.mixin.NoiseInterpolatorAccessor;
import dev.microvoxel.mixin.RangeChoiceAccessor;
import dev.microvoxel.terrain.geometry.OctantMask;
import java.util.Arrays;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class CompiledCellDensityTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}
	private static final class FakeInterp implements DensityFunction.SimpleFunction, NoiseInterpolatorAccessor {
		final double[][] slice0 = new double[3][4];
		final double[][] slice1 = new double[3][4];
		double c000, c100, c010, c110, c001, c101, c011, c111;

		void fillRandom(Random rng, double lo, double hi) {
			for (int z = 0; z < 3; z++) {
				for (int y = 0; y < 4; y++) {
					slice0[z][y] = lo + rng.nextDouble() * (hi - lo);
					slice1[z][y] = lo + rng.nextDouble() * (hi - lo);
				}
			}
		}

		void select(int cellY, int cellZ) {
			c000 = slice0[cellZ][cellY];
			c001 = slice0[cellZ + 1][cellY];
			c100 = slice1[cellZ][cellY];
			c101 = slice1[cellZ + 1][cellY];
			c010 = slice0[cellZ][cellY + 1];
			c011 = slice0[cellZ + 1][cellY + 1];
			c110 = slice1[cellZ][cellY + 1];
			c111 = slice1[cellZ + 1][cellY + 1];
		}

		double evalAt(double qx, double qy, double qz) {
			return Mth.lerp3(qx, qy, qz, c000, c100, c010, c110, c001, c101, c011, c111);
		}

		@Override public double[][] microvoxel$slice0() { return slice0; }
		@Override public double[][] microvoxel$slice1() { return slice1; }
		@Override public void microvoxel$updateForX(double qx) { }
		@Override public void microvoxel$updateForY(double qy) { }
		@Override public void microvoxel$updateForZ(double qz) { }
		@Override public void microvoxel$swapSlices() { }
		@Override public double compute(FunctionContext ctx) { return 0; }
		@Override public double minValue() { return -64; }
		@Override public double maxValue() { return 64; }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
	}

	private record FakeRangeChoice(DensityFunction input, double minInc, double maxExc,
			DensityFunction whenInRange, DensityFunction whenOutOfRange) implements DensityFunction, RangeChoiceAccessor {
		@Override public DensityFunction microvoxel$input() { return input; }
		@Override public double microvoxel$minInclusive() { return minInc; }
		@Override public double microvoxel$maxExclusive() { return maxExc; }
		@Override public DensityFunction microvoxel$whenInRange() { return whenInRange; }
		@Override public DensityFunction microvoxel$whenOutOfRange() { return whenOutOfRange; }
		@Override public double compute(FunctionContext ctx) { return 0; }
		@Override public void fillArray(double[] arr, ContextProvider provider) { }
		@Override public DensityFunction mapAll(Visitor visitor) { return this; }
		@Override public double minValue() { return Math.min(whenInRange.minValue(), whenOutOfRange.minValue()); }
		@Override public double maxValue() { return Math.max(whenInRange.maxValue(), whenOutOfRange.maxValue()); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
	}

	private record FakeMapped(DensityFunction input, DoubleUnaryOperator fn, double min, double max)
			implements DensityFunction, MappedAccessor {
		@Override public DensityFunction microvoxel$input() { return input; }
		@Override public double microvoxel$transform(double value) { return fn.applyAsDouble(value); }
		@Override public double compute(FunctionContext ctx) { return 0; }
		@Override public void fillArray(double[] arr, ContextProvider provider) { }
		@Override public DensityFunction mapAll(Visitor visitor) { return this; }
		@Override public double minValue() { return min; }
		@Override public double maxValue() { return max; }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
	}

	private static double refSqueeze(double v) {
		double c = Math.clamp(v, -1.0, 1.0);
		return c / 2.0 - c * c * c / 24.0;
	}

	private static DensityFunction fakeSqueeze(DensityFunction in) {
		return new FakeMapped(in, CompiledCellDensityTest::refSqueeze, -0.5, 0.5);
	}

	private static DensityFunction fakeAbs(DensityFunction in) {
		return new FakeMapped(in, Math::abs, 0.0, 64.0);
	}

	@Test
	void vanillaOverworldPatternCollapsesToPureTrilinearAndMatchesActiveNoodleBytecode() {
		Random rng = new Random(0xC0FFEE123L);
		FakeInterp terrain = new FakeInterp();
		FakeInterp noodleToggle = new FakeInterp();
		FakeInterp noodleThick = new FakeInterp();
		FakeInterp ridgeA = new FakeInterp();
		FakeInterp ridgeB = new FakeInterp();

		terrain.fillRandom(rng, -1.5, 1.5);
		noodleThick.fillRandom(rng, -0.1, -0.05);
		ridgeA.fillRandom(rng, -0.5, 0.5);
		ridgeB.fillRandom(rng, -0.5, 0.5);

		// Build exact Vanilla Overworld finalDensity AST:
		// min(squeeze(mul(0.64, terrain)), RangeChoice(noodleToggle, -1e6, 0.0, 64.0, add(noodleThick, mul(1.5, max(abs(ridgeA), abs(ridgeB))))))
		DensityFunction postProcess = fakeSqueeze(DensityFunctions.mul(terrain, DensityFunctions.constant(0.64)));
		DensityFunction ridges = DensityFunctions.mul(DensityFunctions.constant(1.5),
				DensityFunctions.max(fakeAbs(ridgeA), fakeAbs(ridgeB)));
		DensityFunction noodle = new FakeRangeChoice(noodleToggle, -1000000.0, 0.0,
				DensityFunctions.constant(64.0), DensityFunctions.add(noodleThick, ridges));
		DensityFunction root = DensityFunctions.min(postProcess, noodle);

		CompiledCellDensity compiled = CompiledCellDensity.compile(root);
		assertNotNull(compiled);

		// Case 1: Inactive noodle (toggle strictly negative across cell -> pure trilinear collapse!)
		noodleToggle.fillRandom(rng, -0.8, -0.05);
		compiled.loadSlice(1, 0);
		assertTrue(compiled.isPureOnBox(0.0, 1.0, 0.0, 1.0, 0.0, 1.0));
		verifyCellMatchesReference(compiled, terrain, noodleToggle, noodleThick, ridgeA, ridgeB, 1, 0);

		// Case 2: Toggle >= 0 but ridge values far from 0 -> noodle > max(squeeze), still collapses to pure!
		noodleToggle.fillRandom(rng, 0.1, 0.5);
		ridgeA.fillRandom(rng, 0.45, 0.8);
		compiled.loadSlice(1, 0);
		assertTrue(compiled.isPureOnBox(0.0, 1.0, 0.0, 1.0, 0.0, 1.0));
		verifyCellMatchesReference(compiled, terrain, noodleToggle, noodleThick, ridgeA, ridgeB, 1, 0);

		// Case 3: Active noodle (toggle crosses 0 and ridges near 0 -> specialized hoisted noodle path!)
		noodleToggle.fillRandom(rng, -0.3, 0.4);
		ridgeA.fillRandom(rng, -0.2, 0.2);
		ridgeB.fillRandom(rng, -0.2, 0.2);
		compiled.loadSlice(1, 0);
		assertFalse(compiled.isPureOnBox(0.0, 1.0, 0.0, 1.0, 0.0, 1.0));
		verifyCellMatchesReference(compiled, terrain, noodleToggle, noodleThick, ridgeA, ridgeB, 1, 0);

		// Case 4: Strictly positive unit cell check
		terrain.fillRandom(rng, 0.2, 1.5);
		noodleToggle.fillRandom(rng, 0.1, 0.5);
		ridgeA.fillRandom(rng, 0.2, 0.5); // minNoodle >= -0.1 + 1.5*0.2 = +0.2 > 0
		compiled.loadSlice(1, 0);
		assertTrue(compiled.isStrictlyPositiveUnitCell());
	}

	private static void verifyCellMatchesReference(CompiledCellDensity compiled,
			FakeInterp terrain, FakeInterp toggle, FakeInterp thick, FakeInterp ridgeA, FakeInterp ridgeB,
			int cellY, int cellZ) {
		terrain.select(cellY, cellZ);
		toggle.select(cellY, cellZ);
		thick.select(cellY, cellZ);
		ridgeA.select(cellY, cellZ);
		ridgeB.select(cellY, cellZ);

		int cellWidth = 4, cellHeight = 8;
		double first = 0.25;
		int len = cellWidth * cellWidth * (cellHeight + 1);
		short[] shapes = new short[len];
		double[] samples = new double[len * 8];
		double[] lowest = new double[len];
		Arrays.fill(lowest, Double.POSITIVE_INFINITY);

		compiled.sampleOctantLayers(64, cellWidth, cellHeight, first, 1, cellHeight * 2 - 1, 0, shapes, samples, lowest);

		for (int y = 1; y < cellHeight * 2; y++) {
			double qy = (y * 0.5 - 0.25) / cellHeight;
			for (int x = 0; x < cellWidth * 2; x++) {
				double qx = (x * 0.5 + first) / cellWidth;
				for (int z = 0; z < cellWidth * 2; z++) {
					double qz = (z * 0.5 + first) / cellWidth;
					double t = refSqueeze(terrain.evalAt(qx, qy, qz) * 0.64);
					double tog = toggle.evalAt(qx, qy, qz);
					double n = (tog >= -1000000.0 && tog < 0.0) ? 64.0
							: thick.evalAt(qx, qy, qz) + 1.5 * Math.max(Math.abs(ridgeA.evalAt(qx, qy, qz)), Math.abs(ridgeB.evalAt(qx, qy, qz)));
					double expected = Math.min(t, n);

					int index = (((y >> 1) + 1) * cellWidth + (x >> 1)) * cellWidth + (z >> 1);
					int bit = OctantMask.bit(x & 1, y & 1, z & 1);
					assertEquals(expected, samples[index * 8 + bit], 1e-13);
					assertEquals(expected > 0.0, ((shapes[index] >>> bit) & 1) != 0);
				}
			}
		}

		// Also verify sampleLineRange
		int lineBelow = 7, lineLength = cellHeight * 2 + lineBelow + 5;
		double[] lines = new double[(cellWidth + 1) * (cellWidth + 1) * lineLength];
		compiled.sampleLineRange(64, cellWidth, cellHeight, lineLength, lineBelow, 1, cellHeight * 2, 0, lines);
		for (int y = 1; y <= cellHeight * 2; y++) {
			double qy = (y * 0.5 - 0.25) / cellHeight;
			for (int x = 0; x <= cellWidth; x++) {
				double qx = (double) x / cellWidth;
				for (int z = 0; z <= cellWidth; z++) {
					double qz = (double) z / cellWidth;
					double t = refSqueeze(terrain.evalAt(qx, qy, qz) * 0.64);
					double tog = toggle.evalAt(qx, qy, qz);
					double n = (tog >= -1000000.0 && tog < 0.0) ? 64.0
							: thick.evalAt(qx, qy, qz) + 1.5 * Math.max(Math.abs(ridgeA.evalAt(qx, qy, qz)), Math.abs(ridgeB.evalAt(qx, qy, qz)));
					double expected = Math.min(t, n);
					int off = (x * (cellWidth + 1) + z) * lineLength + lineBelow + y;
					assertEquals(expected, lines[off], 1e-13);
				}
			}
		}
	}

	@Test
	void provablyNonSteepDistinguishesFlatTerrainFromSteepCliffs() {
		FakeInterp terrain = new FakeInterp();
		DensityFunction root = fakeSqueeze(DensityFunctions.mul(terrain, DensityFunctions.constant(0.64)));
		CompiledCellDensity compiled = CompiledCellDensity.compile(root);
		assertNotNull(compiled);

		// Flat horizontal layers (dY = -1.0/block, dX = 0.05/block -> slope = 0.05 << 2.5)
		terrain.slice0[0][0] = 8.0; terrain.slice1[0][0] = 8.2;
		terrain.slice0[1][0] = 8.1; terrain.slice1[1][0] = 8.3;
		terrain.slice0[0][1] = 0.0; terrain.slice1[0][1] = 0.2;
		terrain.slice0[1][1] = 0.1; terrain.slice1[1][1] = 0.3;
		compiled.loadSlice(0, 0);
		assertTrue(compiled.isProvablyNonSteep(4, 8, 0.25));

		// Vertical cliff wall (dY = -0.1/block, dX = 2.0/block -> slope = 20 >> 2.5)
		terrain.slice0[0][0] = 0.0; terrain.slice1[0][0] = 8.0;
		terrain.slice0[1][0] = 0.0; terrain.slice1[1][0] = 8.0;
		terrain.slice0[0][1] = -0.8; terrain.slice1[0][1] = 7.2;
		terrain.slice0[1][1] = -0.8; terrain.slice1[1][1] = 7.2;
		compiled.loadSlice(0, 0);
		assertFalse(compiled.isProvablyNonSteep(4, 8, 0.25));
	}
}
