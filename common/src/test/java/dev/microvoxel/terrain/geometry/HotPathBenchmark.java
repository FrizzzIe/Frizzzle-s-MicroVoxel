package dev.microvoxel.terrain.geometry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.IntToLongFunction;

import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Optional microbenchmark of what a block of quarter terrain costs to look up, not a timing assertion or a
 * Minecraft FPS benchmark: gradlew :common:hotPathBenchmark
 */
public final class HotPathBenchmark {
	private static final Direction[] SIDES = { Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH };
	private static volatile long sink;

	private HotPathBenchmark() {
	}

	/** Distinct height fields, as the ground is made of. */
	private static long[] masks(int count, boolean gaps) {
		Random random = new Random(42);
		Set<Long> masks = new LinkedHashSet<>();
		byte[] heights = new byte[16];
		while (masks.size() < count) {
			int base = random.nextInt(4);
			for (int cell = 0; cell < 16; cell++) {
				heights[cell] = (byte) Math.clamp(base + random.nextInt(3) - 1, gaps && cell % 5 == 0 ? 0 : 1, 4);
				if (gaps && cell % 5 == 0) heights[cell] = 0;
			}
			long mask = QuarterMask.fromColumns(heights);
			if (mask != QuarterMask.FULL) masks.add(mask);
		}
		return masks.stream().mapToLong(Long::longValue).toArray();
	}

	private static TerrainSectionSnapshot section(int size, long[] masks) {
		Random random = new Random(7);
		TerrainSectionSnapshot.Builder builder = new TerrainSectionSnapshot.Builder();
		for (int placed = 0; placed < size;) {
			int index = random.nextInt(4096);
			if (builder.mask(index) == 0) {
				builder.set(index, masks[placed++ % masks.length]);
			}
		}
		return builder.build();
	}

	/** The best of five rounds, in nanoseconds for each of the operations. */
	private static double time(int operations, IntToLongFunction body) {
		long best = Long.MAX_VALUE;
		for (int round = 0; round < 8; round++) {
			long sum = 0, start = System.nanoTime();
			for (int i = 0; i < operations; i++) {
				sum += body.applyAsLong(i);
			}
			long elapsed = System.nanoTime() - start;
			sink += sum;
			if (round >= 3) best = Math.min(best, elapsed);
		}
		return (double) best / operations;
	}

	private static double timeThreads(int threads, int operations, IntToLongFunction body) throws Exception {
		try (var pool = Executors.newFixedThreadPool(threads)) {
			List<Callable<Double>> jobs = new ArrayList<>();
			for (int thread = 0; thread < threads; thread++) {
				final int salt = thread * 7919;
				jobs.add(() -> time(operations, i -> body.applyAsLong(i + salt)));
			}
			double worst = 0;
			for (var result : pool.invokeAll(jobs)) {
				worst = Math.max(worst, result.get());
			}
			return worst;
		}
	}

	/** What Minecraft does with the shapes of two blocks to tell whether the face between them is seen. */
	private static boolean shapesDraw(long mask, long neighbor, Direction side) {
		VoxelShape face = Shapes.getFaceShape(QuarterVoxelShapes.of(mask), side);
		return face.isEmpty() || Shapes.joinIsNotEmpty(face, Shapes.getFaceShape(QuarterVoxelShapes.of(neighbor), side.getOpposite()), BooleanOp.ONLY_FIRST);
	}

	private static boolean cellsDraw(long mask, long neighbor, Direction side) {
		int axis = side.getAxis().ordinal();
		boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		int face = QuarterMask.boundary(mask, axis, positive);
		return face == 0 || (face & ~QuarterMask.boundary(neighbor, axis, !positive)) != 0;
	}

	private static void report(String name, double nanoseconds) {
		System.out.println(String.format(Locale.ROOT, "[hot-path] %-46s %9.2f ns", name, nanoseconds));
	}

	public static void main(String[] arguments) throws Exception {
		long[] masks = masks(1500, false), gapped = masks(600, true);
		Random random = new Random(1);
		int[] order = new int[1 << 16];
		for (int i = 0; i < order.length; i++) order[i] = random.nextInt(1 << 20);

		for (int size : new int[] { 40, 250, 1500, 3000 }) {
			TerrainSectionSnapshot section = section(size, masks);
			report("section mask, " + size + " records", time(4_000_000, i -> section.mask(order[i & 0xFFFF] & 4095)));
		}
		TerrainSectionSnapshot edited = section(250, masks);
		report("section edit, 250 records", time(400_000, i -> edited.with(order[i & 0xFFFF] & 4095, masks[i % masks.length]).size()));

		for (long mask : masks) QuarterVoxelShapes.of(mask);
		report("shape, 1 thread", time(4_000_000, i -> QuarterVoxelShapes.of(masks[order[i & 0xFFFF] % masks.length]).hashCode() & 1));
		report("shape, 8 threads", timeThreads(8, 2_000_000, i -> QuarterVoxelShapes.of(masks[order[i & 0xFFFF] % masks.length]).hashCode() & 1));

		for (long mask : gapped) QuarterVoxelShapes.withSnow(mask, 0);
		report("snowy shape", time(2_000_000, i -> QuarterVoxelShapes.withSnow(gapped[order[i & 0xFFFF] % gapped.length], 0).hashCode() & 1));
		for (long mask : gapped) QuarterVoxelShapes.withSnow(mask, 0xFFFF);
		report("snowy shape over a floor", time(200_000, i -> QuarterVoxelShapes.withSnow(gapped[order[i & 0xFFFF] % gapped.length], 0xFFFF).hashCode() & 1));

		report("six sides of a block", time(2_000_000, i -> {
			long mask = masks[order[i & 0xFFFF] % masks.length];
			int cells = 0;
			for (int axis = 0; axis < 3; axis++) {
				cells += QuarterMask.boundary(mask, axis, false) + QuarterMask.boundary(mask, axis, true);
			}
			return cells;
		}));

		int different = 0;
		for (int i = 0; i < 200_000; i++) {
			long mask = masks[order[i & 0xFFFF] % masks.length], neighbor = masks[order[i + 1 & 0xFFFF] % masks.length];
			if (shapesDraw(mask, neighbor, SIDES[i % 6]) != cellsDraw(mask, neighbor, SIDES[i % 6])) different++;
		}
		System.out.println("[hot-path] faces the two ways disagree on: " + different);
		report("face between two blocks, by shapes", time(1_000_000, i -> shapesDraw(masks[order[i & 0xFFFF] % masks.length],
				masks[order[i + 1 & 0xFFFF] % masks.length], SIDES[i % 6]) ? 1 : 0));
		report("face between two blocks, by cells", time(1_000_000, i -> cellsDraw(masks[order[i & 0xFFFF] % masks.length],
				masks[order[i + 1 & 0xFFFF] % masks.length], SIDES[i % 6]) ? 1 : 0));
		System.out.println("[hot-path] " + sink);
		System.exit(0);
	}
}
