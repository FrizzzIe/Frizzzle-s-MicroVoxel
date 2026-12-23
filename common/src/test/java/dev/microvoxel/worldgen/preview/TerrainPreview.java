package dev.microvoxel.worldgen.preview;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;

import dev.microvoxel.worldgen.surface.MacroErosion;
import dev.microvoxel.worldgen.surface.SurfaceNodes;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Offline look at the shape of vanilla mountains before and after {@link MacroErosion}, without starting the game.
 *
 * <pre>
 * gradlew :common:terrainPreview --args="find &lt;seed&gt; [radius]"
 * gradlew :common:terrainPreview --args="render &lt;seed&gt; &lt;x&gt; &lt;z&gt; [size] [out dir]"
 * </pre>
 *
 * The heights come from the final density sampled at every block, not vanilla's interpolation between cells,
 * so they differ from the game by a block or so. The erosion is applied as a vertical shift of that height, which
 * is what moving a sloping surface along its normal amounts to; vertical cliffs are only approximated.
 */
public final class TerrainPreview {
	private static final int MIN_Y = -64, HEIGHT = 384, SEA = 63;

	private final DensityFunction density;
	private final SurfaceNodes nodes;
	private final long seed;

	private TerrainPreview(long seed) {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		var lookup = VanillaRegistries.createLookup();
		NoiseGeneratorSettings settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
		RandomState random = RandomState.create(settings, lookup.lookupOrThrow(Registries.NOISE), seed);
		density = random.router().finalDensity();
		nodes = SurfaceNodes.of(random, MIN_Y, HEIGHT);
		this.seed = seed;
	}

	public static void main(String[] args) throws IOException {
		Locale.setDefault(Locale.ROOT);
		long seed = Long.parseLong(args[1]);
		if (args[0].equals("synthetic")) {
			synthetic(seed, Path.of(args.length > 2 ? args[2] : "build/terrain-preview/synthetic"));
			return;
		}
		TerrainPreview preview = new TerrainPreview(seed);
		switch (args[0]) {
			case "bench" -> preview.bench();
			case "find" -> preview.find(args.length > 2 ? Integer.parseInt(args[2]) : 4096);
			case "render" -> preview.render(Integer.parseInt(args[2]), Integer.parseInt(args[3]),
					args.length > 4 ? Integer.parseInt(args[4]) : 384, Path.of(args.length > 5 ? args[5] : "build/terrain-preview"));
			default -> throw new IllegalArgumentException(args[0]);
		}
	}

	/** A smooth pair of peaks and a ridge between them, to see the erosion alone. */
	private static void synthetic(long seed, Path out) throws IOException {
		Files.createDirectories(out);
		int size = 384;
		MacroErosion.Heights hills = (x, z) -> {
			double a = 150 * Math.exp(-((x - 130) * (x - 130) + (z - 170) * (z - 170)) / (2 * 70.0 * 70));
			double b = 110 * Math.exp(-((x - 270) * (x - 270) + (z - 220) * (z - 220)) / (2 * 55.0 * 55));
			return 64 + a + b;
		};
		double[][] base = new double[size][size], eroded = new double[size][size], offsets = new double[size][size];
		MacroErosion erosion = new MacroErosion(seed, hills);
		MacroErosion.Sample sample = new MacroErosion.Sample();
		for (int i = 0; i < size; i++) {
			for (int j = 0; j < size; j++) {
				erosion.sample(i + 0.5, j + 0.5, sample);
				base[i][j] = sample.height;
				offsets[i][j] = sample.offset;
				eroded[i][j] = sample.height + sample.offset * Math.sqrt(1 + sample.slope * sample.slope);
			}
		}
		write(shade(base), out.resolve("top-before.png"));
		write(shade(eroded), out.resolve("top-after.png"));
		write(offsetMap(offsets), out.resolve("offset.png"));
		write(perspective(eroded, 0.6), out.resolve("view-after.png"));
		System.out.println("Wrote " + out.toAbsolutePath());
	}

	/** Times finding nodes and sampling the erosion, on one thread. */
	private void bench() {
		for (int round = 0; round < 3; round++) {
			long start = System.nanoTime();
			double sink = 0;
			int count = 400;
			for (int i = 0; i < count; i++) sink += nodes.find(100_000 + round * 100_000 + i * 16, 2752);
			long nodesDone = System.nanoTime();
			MacroErosion erosion = new MacroErosion(seed, (x, z) -> 64 + x * 0.7 + z * 0.3);
			MacroErosion.Sample sample = new MacroErosion.Sample();
			for (int i = 0; i < 100_000; i++) sink += erosion.sample(i * 1.37, i * 0.71, sample).offset;
			long erosionDone = System.nanoTime();
			int evaluations = 2000;
			for (int i = 0; i < evaluations; i++) sink += density.compute(new DensityFunction.SinglePointContext(i * 3, 70 + i % 50, 2752));
			long densityDone = System.nanoTime();
			System.out.printf("node %.0f us, erosion sample %.2f us, final density %.1f us (%s)%n", (nodesDone - start) / 1e3 / count,
					(erosionDone - nodesDone) / 1e3 / 100_000, (densityDone - erosionDone) / 1e3 / evaluations, sink);
		}
	}

	/** Prints the places with the most relief, from nodes 64 blocks apart. */
	private void find(int radius) {
		int step = 64, n = radius * 2 / step + 1;
		double[][] h = new double[n][n];
		IntStream.range(0, n).parallel().forEach(i -> {
			for (int j = 0; j < n; j++) h[i][j] = nodes.at(-radius + i * step, -radius + j * step);
		});
		record Spot(int x, int z, double relief, double top) { }
		java.util.List<Spot> spots = new java.util.ArrayList<>();
		for (int i = 2; i < n - 2; i++) {
			for (int j = 2; j < n - 2; j++) {
				double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
				for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) { lo = Math.min(lo, h[i + a][j + b]); hi = Math.max(hi, h[i + a][j + b]); }
				spots.add(new Spot(-radius + i * step, -radius + j * step, hi - lo, hi));
			}
		}
		spots.sort((a, b) -> Double.compare(b.relief, a.relief));
		for (int k = 0; k < Math.min(15, spots.size()); k++) {
			Spot s = spots.get(k);
			System.out.printf("x=%d z=%d relief=%.0f top=%.0f%n", s.x, s.z, s.relief, s.top);
		}
	}

	private void render(int cx, int cz, int size, Path out) throws IOException {
		Files.createDirectories(out);
		int x0 = cx - size / 2, z0 = cz - size / 2;
		long start = System.nanoTime();
		double[][] base = heights(x0, z0, size);
		long heightsDone = System.nanoTime();
		double[][] eroded = new double[size][size];
		double[][] offsets = new double[size][size];
		IntStream.range(0, size).parallel().forEach(i -> {
			MacroErosion erosion = new MacroErosion(seed, nodes);
			MacroErosion.Sample sample = new MacroErosion.Sample();
			for (int j = 0; j < size; j++) {
				int x = x0 + i, z = z0 + j;
				erosion.sample(x + 0.5, z + 0.5, sample);
				double fade = smooth((base[i][j] - (sample.height - MacroErosion.FADE_BELOW)) / (MacroErosion.FADE_BELOW / 2));
				offsets[i][j] = sample.offset * fade;
				eroded[i][j] = base[i][j] + MacroErosion.shift(sample, 63) * fade;
			}
		});
		long erosionDone = System.nanoTime();
		System.out.printf("heights %.1f s, erosion %.1f s (%.2f us/column)%n", (heightsDone - start) / 1e9,
				(erosionDone - heightsDone) / 1e9, (erosionDone - heightsDone) / 1e3 / size / size);
		// How far the moved columns are moved: what decides whether it can be seen at all.
		double[] moved = IntStream.range(0, size * size).mapToDouble(k -> Math.abs(eroded[k / size][k % size] - base[k / size][k % size]))
				.filter(d -> d > 0.01).sorted().toArray();
		if (moved.length > 0) {
			System.out.printf("moved %.0f%% of columns, by p50 %.1f p90 %.1f p99 %.1f max %.1f blocks%n", 100.0 * moved.length / size / size,
					moved[moved.length / 2], moved[moved.length * 9 / 10], moved[moved.length * 99 / 100], moved[moved.length - 1]);
		}
		write(shade(base), out.resolve("top-before.png"));
		write(shade(eroded), out.resolve("top-after.png"));
		write(offsetMap(offsets), out.resolve("offset.png"));
		// Both height fields, row by row in x, for tools to mark up.
		try (var data = new java.io.DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(out.resolve("heights.bin"))))) {
			data.writeInt(x0); data.writeInt(z0); data.writeInt(size);
			for (double[][] field : new double[][][] { base, eroded }) for (double[] row : field) for (double h : row) data.writeFloat((float) h);
		}
		for (int view = 0; view < 2; view++) {
			double angle = view * Math.PI * 0.75 + 0.6;
			write(perspective(base, angle), out.resolve("view" + view + "-before.png"));
			write(perspective(eroded, angle), out.resolve("view" + view + "-after.png"));
		}
		System.out.println("Wrote " + out.toAbsolutePath());
	}

	/** The topmost ground of each column, found down from a little over its neighbour's. */
	private double[][] heights(int x0, int z0, int size) {
		double[][] h = new double[size][size];
		IntStream.range(0, size).parallel().forEach(i -> {
			int x = x0 + i;
			double guess = nodes.at(x, z0);
			for (int j = 0; j < size; j++) {
				h[i][j] = guess = top(x, z0 + j, (int) Math.round(guess));
			}
		});
		return h;
	}

	private double top(int x, int z, int guess) {
		int y = Math.min(MIN_Y + HEIGHT - 1, guess + 24);
		if (solid(x, y, z)) {
			while (y < MIN_Y + HEIGHT - 1 && solid(x, y + 1, z)) y++;
			return y + 1;
		}
		while (y > MIN_Y && !solid(x, y, z)) y -= 4;
		while (solid(x, y + 1, z)) y++;
		return y + 1;
	}

	private boolean solid(int x, int y, int z) {
		return density.compute(new DensityFunction.SinglePointContext(x, y, z)) > 0;
	}

	// Rendering.

	private static double[] color(double height, double slope) {
		if (height <= SEA) return new double[] {0.22, 0.36, 0.62};
		double rock = smooth((slope - 0.85) / 0.4);
		double snow = smooth((height - 190) / 20) * (1 - smooth((slope - 1.4) / 0.4));
		double[] grass = {0.36, 0.54, 0.24}, stone = {0.52, 0.51, 0.50}, white = {0.93, 0.95, 0.97};
		double[] c = new double[3];
		for (int k = 0; k < 3; k++) {
			c[k] = grass[k] + (stone[k] - grass[k]) * rock;
			c[k] += (white[k] - c[k]) * snow;
		}
		return c;
	}

	private static BufferedImage shade(double[][] h) {
		int n = h.length;
		BufferedImage image = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
		double lx = -0.5, ly = 0.75, lz = -0.45, ll = Math.sqrt(lx * lx + ly * ly + lz * lz);
		for (int i = 0; i < n; i++) {
			for (int j = 0; j < n; j++) {
				double sx = (h[Math.min(n - 1, i + 1)][j] - h[Math.max(0, i - 1)][j]) / 2;
				double sz = (h[i][Math.min(n - 1, j + 1)] - h[i][Math.max(0, j - 1)]) / 2;
				double nl = Math.sqrt(sx * sx + 1 + sz * sz);
				double light = Math.max(0, (-sx * lx + ly - sz * lz) / (nl * ll));
				double[] c = color(Math.max(h[i][j], SEA + 0.5) == h[i][j] ? h[i][j] : SEA, Math.sqrt(sx * sx + sz * sz));
				double shadeValue = 0.25 + 0.85 * light;
				image.setRGB(i, j, rgb(c[0] * shadeValue, c[1] * shadeValue, c[2] * shadeValue));
			}
		}
		return image;
	}

	private static BufferedImage offsetMap(double[][] offsets) {
		int n = offsets.length;
		BufferedImage image = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
		for (int i = 0; i < n; i++) {
			for (int j = 0; j < n; j++) {
				double v = Math.clamp(offsets[i][j] / 10, -1, 1);
				image.setRGB(i, j, v >= 0 ? rgb(0.5 + 0.5 * v, 0.5 + 0.2 * v, 0.5 - 0.3 * v) : rgb(0.5 + 0.3 * v, 0.5 + 0.1 * v, 0.5 - 0.5 * v));
			}
		}
		return image;
	}

	/** A view over the heights from beyond one side, drawn column by column from near to far. */
	private static BufferedImage perspective(double[][] h, double angle) {
		int width = 1280, height = 720, n = h.length;
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		double max = -Double.MAX_VALUE;
		for (double[] row : h) for (double v : row) max = Math.max(max, v);
		double dirX = Math.cos(angle), dirZ = Math.sin(angle);
		double camX = n / 2.0 - dirX * n * 0.62, camZ = n / 2.0 - dirZ * n * 0.62, camY = max + 30;
		double focal = width * 0.75, horizon = height * 0.32, pitch = 0.18;
		double lx = -0.5, ly = 0.75, lz = -0.45, ll = Math.sqrt(lx * lx + ly * ly + lz * lz);
		for (int px = 0; px < width; px++) {
			double sideways = (px - width / 2.0) / focal;
			double rx = dirX - dirZ * sideways, rz = dirZ + dirX * sideways;
			int lowest = height;
			for (double d = 4; d < n * 1.5; d += Math.max(0.25, d * 0.004)) {
				double x = camX + rx * d, z = camZ + rz * d;
				if (x < 1 || z < 1 || x >= n - 2 || z >= n - 2) continue;
				int i = (int) x, j = (int) z;
				double fx = x - i, fz = z - j;
				double hv = lerp(lerp(h[i][j], h[i + 1][j], fx), lerp(h[i][j + 1], h[i + 1][j + 1], fx), fz);
				double y = Math.max(hv, SEA);
				int screen = (int) (horizon + ((camY - y) / d - pitch) * focal);
				if (screen >= lowest) continue;
				double sx = (h[i + 1][j] - h[i - 1][j]) / 2, sz = (h[i][j + 1] - h[i][j - 1]) / 2;
				double nl = Math.sqrt(sx * sx + 1 + sz * sz);
				double light = Math.max(0, (-sx * lx + ly - sz * lz) / (nl * ll));
				double[] c = color(hv <= SEA ? SEA : hv, Math.sqrt(sx * sx + sz * sz));
				double shadeValue = hv <= SEA ? 0.9 : 0.28 + 0.82 * light;
				double fog = Math.min(1, d / (n * 1.6));
				fog *= fog;
				int color = rgb(lerp(c[0] * shadeValue, 0.66, fog), lerp(c[1] * shadeValue, 0.78, fog), lerp(c[2] * shadeValue, 0.95, fog));
				for (int py = Math.max(0, screen); py < lowest; py++) image.setRGB(px, py, color);
				lowest = Math.max(0, screen);
				if (lowest == 0) break;
			}
			for (int py = 0; py < lowest; py++) {
				double t = (double) py / height;
				image.setRGB(px, py, rgb(lerp(0.45, 0.70, t), lerp(0.62, 0.80, t), lerp(0.95, 0.97, t)));
			}
		}
		return image;
	}

	private static void write(BufferedImage image, Path path) throws IOException {
		ImageIO.write(image, "png", new File(path.toString()));
	}

	private static int rgb(double r, double g, double b) {
		return (int) (Math.clamp(r, 0, 1) * 255) << 16 | (int) (Math.clamp(g, 0, 1) * 255) << 8 | (int) (Math.clamp(b, 0, 1) * 255);
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	private static double smooth(double t) {
		t = Math.clamp(t, 0, 1);
		return t * t * (3 - 2 * t);
	}
}
