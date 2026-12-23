package dev.microvoxel.neoforge;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.GsonBuilder;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.worldgen.BaseColumnGrid;
import dev.microvoxel.worldgen.cave.SubmergedPassage;
import dev.microvoxel.worldgen.water.WaterCaveConnections;
import dev.microvoxel.worldgen.water.WaterCaveReference;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;

/** Compares actual submerged-route plans to the frozen sampler, including its original full-height columns. */
public final class WaterDistributionProbe {
	private static final int[][] CHUNKS = {{0,0},{1,1},{2,3},{7,6},{8,6},{6,7},
			{11,2},{11,3},{-1,-1},{-9,-11},{255,-255},{256,-256}};
	private WaterDistributionProbe() { }

	public static void run(MinecraftServer server) throws Exception {
		var level = server.overworld();
		var generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
		var directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
		var report = new LinkedHashMap<String, Object>();
		report.put("scope", "Base-column planning only; no chunks or player saves are modified by the audit.");
		report.put("settings", generator.generatorSettings().unwrapKey().map(Object::toString).orElse("inline"));
		report.put("seeds", List.of(8675309L, 104729L, 271828L));
		var scenarios = new ArrayList<Map<String, Object>>();
		report.put("scenarios", scenarios);
		int columns = 0, blockComparisons = 0, routeChecks = 0;
		int fullToBoundedDifferences = 0, boundedToOptimizedDifferences = 0, repeatDifferences = 0;
		int fullUniqueRoutes = 0, optimizedUniqueRoutes = 0;
		for (long seed : List.of(8675309L, 104729L, 271828L)) {
			var random = RandomState.create(generator.generatorSettings().value(),
					level.registryAccess().registryOrThrow(Registries.NOISE).asLookup(), seed);
			var original = new WaterCaveReference(generator, true);
			var bounded = new WaterCaveReference(generator, false);
			var optimized = new WaterCaveConnections(generator);
			var expected = new ArrayList<List<SubmergedPassage.Plan>>();
			var fullRoutes = new HashSet<SubmergedPassage.Plan>();
			var newRoutes = new HashSet<SubmergedPassage.Plan>();
			for (var coord : CHUNKS) {
				var full = original.plans(random, level, seed, level.getSeaLevel(), coord[0], coord[1]);
				var restricted = bounded.plans(random, level, seed, level.getSeaLevel(), coord[0], coord[1]);
				var changed = optimized.plans(random, level, seed, level.getSeaLevel(), coord[0], coord[1]);
				if (!full.equals(restricted)) fullToBoundedDifferences++;
				if (!restricted.equals(changed)) boundedToOptimizedDifferences++;
				expected.add(full);
				fullRoutes.addAll(full);
				newRoutes.addAll(changed);
				scenarios.add(Map.of("seed", seed, "chunkX", coord[0], "chunkZ", coord[1],
						"fullHeightRoutes", full.size(), "boundedRoutes", restricted.size(), "optimizedRoutes", changed.size(),
						"fullToBoundedEqual", full.equals(restricted), "boundedToOptimizedEqual", restricted.equals(changed)));
				routeChecks++;
				Microvoxel.LOGGER.info("[water-distribution] seed={} chunk={},{} original={} bounded={} optimized={} equal={}",
						seed, coord[0], coord[1], full.size(), restricted.size(), changed.size(), full.equals(changed));
				Files.writeString(directory.resolve("water-distribution-audit.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
			}
			// Revisiting in reverse also checks cache history across separated areas.
			for (int i = CHUNKS.length - 1; i >= 0; i--) {
				var coord = CHUNKS[i];
				if (!expected.get(i).equals(optimized.plans(random, level, seed, level.getSeaLevel(), coord[0], coord[1]))) repeatDifferences++;
			}
			fullUniqueRoutes += fullRoutes.size();
			optimizedUniqueRoutes += newRoutes.size();
			Microvoxel.LOGGER.info("[water-distribution] seed={} distinctOriginal={} distinctOptimized={} {}",
					seed, fullRoutes.size(), newRoutes.size(), optimized.diagnostics());
			var height = WaterCaveConnections.columnHeight(generator, level, level.getSeaLevel());
			int width = generator.generatorSettings().value().noiseSettings().getCellWidth();
			for (int i = 0; i < 32; i++) {
				int wx = i < 16 ? (i % 4 - 2) * width : (i % 4) * 137 - 211;
				int wz = i < 16 ? (i / 4 - 2) * width : (i / 4) * 89 - 601;
				int cx = Math.floorDiv(wx, width), cz = Math.floorDiv(wz, width);
				var grid = new BaseColumnGrid(generator, random, height, cx, cz);
				for (int dx = 0; dx < width; dx++) for (int dz = 0; dz < width; dz++) {
					int px = cx * width + dx, pz = cz * width + dz;
					var full = generator.getBaseColumn(px, pz, level, random);
					var changed = grid.column(px, pz);
					for (int y = height.getMinBuildHeight(); y < height.getMaxBuildHeight(); y++) {
						if (full.getBlock(y) != changed.getBlock(y)) throw new AssertionError("Column mismatch seed=" + seed + " at " + px + "," + y + "," + pz);
						blockComparisons++;
					}
					columns++;
				}
			}
		}
		report.put("routeQueries", routeChecks);
		report.put("distinctOriginalRoutes", fullUniqueRoutes);
		report.put("distinctOptimizedRoutes", optimizedUniqueRoutes);
		report.put("fullToBoundedDifferences", fullToBoundedDifferences);
		report.put("boundedToOptimizedDifferences", boundedToOptimizedDifferences);
		report.put("reverseRepeatDifferences", repeatDifferences);
		report.put("columnsCompared", columns);
		report.put("blockStatesCompared", blockComparisons);
		boolean passed = fullToBoundedDifferences == 0 && boundedToOptimizedDifferences == 0 && repeatDifferences == 0 && fullUniqueRoutes > 0;
		report.put("completed", true);
		report.put("passed", passed);
		Files.writeString(directory.resolve("water-distribution-audit.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
		if (!passed) throw new AssertionError("Submerged-route distribution differs or positive coverage is missing: " + report);
		Microvoxel.LOGGER.info("[water-distribution] PASS routeQueries={} distinctRoutes={} columns={} blocks={}", routeChecks, fullUniqueRoutes, columns, blockComparisons);
	}
}
