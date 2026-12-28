package dev.microvoxel.client.model;

import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import java.util.Arrays;
import java.util.Random;

/**
 * Synthetic section CPU benchmark (Java 21). Run with gradlew :core:sectionMeshBenchmark.
 * Times face extraction, enqueue, dual greedy merge and an ordered checksum, excluding game lighting and uploads.
 */
public final class SectionMeshBenchmark {
	private final int cells;
	private final long[] data = new long[4096 * 8];
	private final int[] blocks = new int[4096];
	private final int[][] covers = new int[4096][6];
	private final SectionPlaneMerger merger;
	private final QuarterGeometry.FaceConsumer face = this::queue;
	private final SectionPlaneMerger.RectConsumer output = this::record;
	private int size, x, y, z, in, out;
	private long checksum;

	private SectionMeshBenchmark(int cells, String scene) {
		this.cells = cells;
		merger = new SectionPlaneMerger(cells);
		Random random = new Random(719);
		for (int i = 0; i < 4096; i++) {
			int bx = i & 15, bz = i >> 4 & 15, by = i >> 8;
			if (cells == 8) {
				if (random.nextInt(64) != 0) continue;
				for (int j = 0; j < 8; j++) {
					long bits = random.nextLong() & random.nextLong();
					data[8 * i + j] = scene.equals("dense") ? bits : bits & random.nextLong() & random.nextLong();
				}
			} else {
				if (by != 7) continue;
				long mask = switch (scene) {
					case "flat" -> 0xFFFFFFFFL;
					case "rough" -> random.nextLong();
					default -> QuarterMask.fromCorners(height(bx, bz), height(bx + 1, bz),
							height(bx, bz + 1), height(bx + 1, bz + 1));
				};
				if (mask == 0) continue;
				data[i] = cells == 2 ? QuarterMask.halved(mask) : mask;
			}
			blocks[size++] = i;
		}
		// Periodic surface over solid ground. Isolated fine blocks intentionally have open edges.
		if (cells != 8) {
			for (int k = 0; k < size; k++) {
				int i = blocks[k];
				covers[i][0] = QuarterMask.boundary(data[(i & ~15) | ((i - 1) & 15)], 0, true);
				covers[i][1] = QuarterMask.boundary(data[(i & ~15) | ((i + 1) & 15)], 0, false);
				covers[i][2] = 0xFFFF;
				covers[i][4] = QuarterMask.boundary(data[(i & ~255) | ((i - 16) & 255)], 2, true);
				covers[i][5] = QuarterMask.boundary(data[(i & ~255) | ((i + 16) & 255)], 2, false);
			}
		}
	}

	private static int height(int x, int z) {
		return (int) Math.round(2 + Math.sin(x * 1.3) + Math.cos(z * 0.8));
	}

	private void queue(int axis, boolean positive, int plane, int u, int v, int w, int h) {
		int shift = cells == 2 ? 1 : 0;
		merger.add(2 * axis + (positive ? 1 : 0), axis == 0 ? x : axis == 1 ? y : z, plane >> shift,
				axis == 0 ? y : x, axis == 2 ? y : z, u >> shift, v >> shift, w >> shift, h >> shift,
				1 + (x >> 3), 15 - (z & 1), 3);
		in++;
	}

	private void record(int side, int plane, int u, int v, int w, int h, int payload) {
		checksum = checksum * 31 + (((long) side << 36) | ((long) plane << 28) | (u << 21)
				| (v << 14) | (w << 10) | (h << 6) | payload);
		out++;
	}

	private long run() {
		checksum = in = out = 0;
		for (int k = 0; k < size; k++) {
			int i = blocks[k];
			x = i & 15;
			y = i >> 8;
			z = i >> 4 & 15;
			if (cells == 8) FineMask.forEachFace(data, i * 8, -1L, null, face);
			else QuarterGeometry.forEachFace(data[i], covers[i], face);
		}
		merger.flush(output);
		return checksum;
	}

	private static void measure(int cells, String scene) {
		var bench = new SectionMeshBenchmark(cells, scene);
		long check = bench.run();
		int loops = Math.max(4, 100_000 / bench.in);
		long[] times = new long[11];
		for (int round = -12; round < times.length; round++) {
			long start = System.nanoTime();
			for (int i = 0; i < loops; i++) {
				if (bench.run() != check) throw new AssertionError("Unstable output");
			}
			if (round >= 0) times[round] = (System.nanoTime() - start) / loops;
		}
		Arrays.sort(times);
		System.out.printf("1/%d %-6s %6d -> %6d %016x %9.2f us/section%n",
				cells, scene, bench.in, bench.out, check, times[times.length / 2] / 1000.0);
	}

	public static void main(String[] args) {
		measure(4, "slope");
		measure(2, "slope");
		measure(4, "flat");
		measure(4, "rough");
		measure(8, "sparse");
		measure(8, "dense");
	}
}
