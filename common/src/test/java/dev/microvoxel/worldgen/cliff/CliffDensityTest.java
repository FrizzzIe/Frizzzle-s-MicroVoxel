package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;

class CliffDensityTest {
	@BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
	@Test void repeatedBranchesShareAFlatCacheButIndependentReferencesDoNot() {
		var calls = new AtomicInteger();
		DensityFunction input = new DensityFunction.SimpleFunction() {
			@Override public double compute(FunctionContext c) { calls.incrementAndGet(); return 0.25; }
			@Override public double minValue() { return -1; }
			@Override public double maxValue() { return 1; }
			@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
		};
		DensityFunction shared = DensityFunctions.flatCache(input);
		DensityFunction graph = DensityFunctions.add(shared.square(), shared.cube());
		var point = new DensityFunction.SinglePointContext(-17, 73, 16);
		DensityFunction reference = CliffDensity.reference(graph, 4, 8);
		assertEquals(0.078125, reference.compute(point), 1E-12);
		assertEquals(1, calls.get(), "A shared graph node allocated/evaluated one cache per branch");
		assertEquals(0.078125, reference.compute(new DensityFunction.SinglePointContext(-17, 97, 16)), 1E-12);
		assertEquals(1, calls.get());
		assertEquals(0.078125, CliffDensity.reference(graph, 4, 8).compute(point), 1E-12);
		assertEquals(2, calls.get(), "Independent noise chunks must not share mutable caches");
	}
	@Test void repeatedInterpolationMarkersReuseTheirEightCornerSamples() {
		var calls = new AtomicInteger();
		DensityFunction input = new DensityFunction.SimpleFunction() {
			@Override public double compute(FunctionContext c) { calls.incrementAndGet(); return 0.25; }
			@Override public double minValue() { return -1; }
			@Override public double maxValue() { return 1; }
			@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
		};
		DensityFunction shared = DensityFunctions.interpolated(input);
		DensityFunction reference = CliffDensity.reference(DensityFunctions.add(shared.square(), shared.cube()), 4, 8);
		assertEquals(0.078125, reference.compute(new DensityFunction.SinglePointContext(2, 4, 2)), 1E-12);
		assertEquals(8, calls.get(), "Each branch sampled a duplicate interpolation grid");
	}
	@Test void flatColumnsReuseNoiseAcrossHeightsAndKeepValuesAfterEviction() {
		var calls = new AtomicInteger();
		DensityFunction input = new DensityFunction.SimpleFunction() {
			@Override public double compute(FunctionContext c) { calls.incrementAndGet(); return new Quadratic().compute(c); }
			@Override public double minValue() { return -1000; }
			@Override public double maxValue() { return 1000; }
			@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
		};
		DensityFunction reference = CliffDensity.reference(DensityFunctions.flatCache(input), 4, 8);
		for (int y = -64; y < 320; y++) {
			assertEquals(.12, reference.compute(new DensityFunction.SinglePointContext(-1, y, -1)), 1E-12);
		}
		assertEquals(1, calls.get(), "flat column repeatedly evaluated its noise at different heights");
		for (int i = -2500; i < 2500; i++) {
			var point = new DensityFunction.SinglePointContext(i * 4, 81, i % 3 * 4);
			assertEquals(new Quadratic().compute(new DensityFunction.SinglePointContext(point.blockX(), 0, point.blockZ())), reference.compute(point));
		}
		assertEquals(.12, reference.compute(new DensityFunction.SinglePointContext(-1, 81, -1)), 1E-12);
	}
	private record Quadratic() implements DensityFunction.SimpleFunction {
		@Override public double compute(FunctionContext c) { return (c.blockX()*c.blockX()+c.blockY()+c.blockZ())/100.0; }
		@Override public double minValue() { return -1000; }
		@Override public double maxValue() { return 1000; }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
	}
	@Test void interpolationOccursBeforeNonlinearDensityOperations() {
		DensityFunction raw=DensityFunctions.interpolated(new Quadratic()).square();
		DensityFunction reference=CliffDensity.reference(raw,4,8);
		// x=2 is halfway between values 0 and .16: square the interpolated .08, not raw .04.
		assertEquals(.08*.08,reference.compute(new DensityFunction.SinglePointContext(2,0,0)),1E-12);
		assertEquals(.04*.04,raw.compute(new DensityFunction.SinglePointContext(2,0,0)),1E-12);
	}
	@Test void flatCacheKeepsQuartAlignmentAndZeroHeightOutsideTheOwningChunk() {
		DensityFunction reference=CliffDensity.reference(DensityFunctions.flatCache(new Quadratic()),4,8);
		assertEquals(.12,reference.compute(new DensityFunction.SinglePointContext(-1,57,-1)),1E-12);
		assertEquals(.20,reference.compute(new DensityFunction.SinglePointContext(7,111,5)),1E-12);
	}
	@Test void independentlyConstructedReferencesAgreeOnBothSidesOfChunkBoundaries() {
		DensityFunction raw=DensityFunctions.interpolated(new Quadratic()).square();
		DensityFunction a=CliffDensity.reference(raw,4,8),b=CliffDensity.reference(raw,4,8);
		for(int x=-17;x<=17;x++) for(int y=63;y<=81;y++) {
			var point=new DensityFunction.SinglePointContext(x,y,-16);
			assertEquals(a.compute(point),b.compute(point));
		}
	}
	@Test void continuousWallReferenceKeepsNonlinearOperationsAfterTheFractionalInterpolation() {
		DensityFunction reference=CliffDensity.reference(DensityFunctions.interpolated(new Quadratic()).square(),4,8);
		CliffEnvelope envelope=CliffEnvelope.continuous((x,y,z)->reference.compute(new CliffDensity.Position(x,y,z)));
		assertEquals(.07*.07,envelope.sample(1.25,0,2),1E-12);
		assertEquals(envelope.sample(16-1E-7,80,-16),envelope.sample(16+1E-7,80,-16),1E-6);
	}
}
