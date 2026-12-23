package dev.microvoxel.debug;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import com.google.gson.GsonBuilder;
import com.sun.management.ThreadMXBean;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionCodec;
import dev.microvoxel.worldgen.BaseColumnGrid;
import dev.microvoxel.worldgen.water.WaterCaveConnections;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import jdk.jfr.Recording;

/** Fresh-chunk and base-column measurements, only in explicitly marked development worlds. */
public final class WorldgenSpeedProbe {
	private WorldgenSpeedProbe() { }

	public static void run(MinecraftServer server) {
		Path directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
		if (!Files.isRegularFile(directory.resolve("microvoxel-benchmark-only"))) {
			throw new IllegalStateException("Worldgen benchmark requires an isolated directory marker");
		}
		if (Boolean.getBoolean("microvoxel.waterDistribution.audit")) {
			try {
				Class.forName("dev.microvoxel.neoforge.WaterDistributionProbe")
						.getMethod("run", MinecraftServer.class).invoke(null, server);
			} catch (ReflectiveOperationException error) {
				throw new IllegalStateException("Water distribution audit failed", error);
			} finally { server.halt(false); }
			return;
		}
		try (Recording recording = new Recording()) {
			ServerLevel level = server.overworld();
			if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)) {
				throw new IllegalStateException("Benchmark requires a noise generator");
			}
			boolean water = Boolean.parseBoolean(System.getProperty("microvoxel.worldgen.water", "true"));
			System.setProperty("microvoxel.waterPassages", Boolean.toString(water));
			int radius = Integer.getInteger("microvoxel.worldgen.radius", 1);
			if (radius < 0 || radius > 4) throw new IllegalArgumentException("Benchmark radius must be 0..4");
			String[] coordinates = System.getProperty("microvoxel.probePosition", "4096,-4096").split(",");
			int centerX = Integer.parseInt(coordinates[0]) >> 4, centerZ = Integer.parseInt(coordinates[1]) >> 4;
			Map<String, Object> report = new LinkedHashMap<>();
			report.put("label", System.getProperty("microvoxel.worldgen.label", "unspecified"));
			report.put("seed", level.getSeed());
			report.put("settings", MicrovoxelConfig.terrain());
			report.put("waterPassages", water);
			report.put("availableProcessors", Runtime.getRuntime().availableProcessors());
			report.put("java", System.getProperty("java.runtime.version"));
			report.put("generator", generator.getClass().getName());
			report.put("height", level.getHeight());

			// Warm the same column workload before measuring. These queries generate no actual chunks.
			ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
			if (!bean.isThreadAllocatedMemorySupported()) throw new IllegalStateException("Allocation counters unavailable");
			bean.setThreadAllocatedMemoryEnabled(true);
			columns(level, generator, centerX, centerZ, 128, MessageDigest.getInstance("SHA-256"));
			List<Map<String, Object>> columnRounds = new ArrayList<>();
			for (int round = 0; round < 4; round++) {
				MessageDigest digest = MessageDigest.getInstance("SHA-256");
				long thread = Thread.currentThread().threadId(), before = bean.getThreadAllocatedBytes(thread), start = System.nanoTime();
				columns(level, generator, centerX, centerZ, 128, digest);
				long elapsed = System.nanoTime() - start, allocated = bean.getThreadAllocatedBytes(thread) - before;
				columnRounds.add(Map.of("milliseconds", elapsed / 1e6, "allocatedBytes", allocated,
						"columns", 128, "sha256", HexFormat.of().formatHex(digest.digest())));
			}
			report.put("baseColumns", columnRounds);
			Microvoxel.LOGGER.info("[worldgen-speed] columns={} waterPassages={}", columnRounds, water);

			// A remote warmup chunk never overlaps the measured area's generation dependencies.
			level.getChunk(centerX - 32, centerZ - 32);
			report.put("samplingBefore", samplingStats(generator));
			recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(10)).withStackTrace();
			recording.enable("jdk.ObjectAllocationSample").withStackTrace();
			recording.enable("jdk.GarbageCollection");
			recording.start();
			List<LevelChunk> chunks = new ArrayList<>();
			List<Map<String, Object>> requests = new ArrayList<>();
			long threadCpuStart = threadCpu(bean), processCpuStart = processCpu();
			long generationStart = System.nanoTime();
			for (int x = centerX - radius; x <= centerX + radius; x++) {
				for (int z = centerZ - radius; z <= centerZ + radius; z++) {
					long start = System.nanoTime();
					LevelChunk chunk = level.getChunk(x, z);
					double milliseconds = (System.nanoTime() - start) / 1e6;
					chunks.add(chunk);
					requests.add(Map.of("x", x, "z", z, "milliseconds", milliseconds));
					Microvoxel.LOGGER.info("[worldgen-speed] chunk={},{} ms={}", x, z, milliseconds);
				}
			}
			double generationMs = (System.nanoTime() - generationStart) / 1e6;
			// What the generation cost, which other programs on the machine change far less than how long it took.
			double threadCpuMs = (threadCpu(bean) - threadCpuStart) / 1e6, processCpuMs = (processCpu() - processCpuStart) / 1e6;
			recording.stop();
			recording.dump(directory.resolve("worldgen-benchmark.jfr"));
			report.put("requests", requests);
			report.put("generationMs", generationMs);
			report.put("threadCpuMs", threadCpuMs);
			report.put("processCpuMs", processCpuMs);
			Microvoxel.LOGGER.info("[worldgen-speed] threadCpuMs={} processCpuMs={}", threadCpuMs, processCpuMs);
			report.put("samplingAfter", samplingStats(generator));
			report.put("requestedChunksPerSecond", chunks.size() * 1000 / generationMs);
			List<Map<String, Object>> fingerprints = new ArrayList<>();
			for (LevelChunk chunk : chunks) fingerprints.add(fingerprint(chunk));
			report.put("fingerprints", fingerprints);
			Files.writeString(directory.resolve("worldgen-benchmark.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
			if (Boolean.getBoolean("microvoxel.worldgen.recovery")) {
				LazyFillProbe.check(level, generator, chunks.getFirst());
				report.put("lazyFillPassed", true);
				boundedColumns(level, generator, centerX, centerZ);
				report.put("boundedColumnsPassed", true);
				gridColumns(level, generator, centerX, centerZ);
				report.put("gridColumnsPassed", true);
				// Recovery reconstructs noise-stage geometry; later carvers/features have separate ownership.
				var proto = new ProtoChunk(new ChunkPos(centerX, centerZ), UpgradeData.EMPTY, level,
						level.registryAccess().registryOrThrow(Registries.BIOME), null);
				var structures = new StructureManager(level, server.getWorldData().worldGenOptions(), null) {
					@Override public List<StructureStart> startsForStructure(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
				};
				var filled = generator.fillFromNoise(Blender.empty(), level.getChunkSource().randomState(), structures, proto)
						.orTimeout(10, TimeUnit.SECONDS);
				server.managedBlock(filled::isDone);
				filled.join();
				if (!TerrainRecoveryProbe.check(level, new LevelChunk(level, proto, null))) throw new AssertionError("No suitable noise-stage geometry for recovery regression");
				report.put("recoveryPassed", true);
			}
			report.put("completed", true);
			Files.writeString(directory.resolve("worldgen-benchmark.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
			Microvoxel.LOGGER.info("[worldgen-speed] PASS requestedChunks={} generationMs={} waterPassages={} report={}",
					chunks.size(), generationMs, water, directory.resolve("worldgen-benchmark.json"));
		} catch (Exception error) {
			throw new IllegalStateException("Worldgen benchmark failed", error);
		} finally {
			server.halt(false);
		}
	}

	/** CPU time of the server's thread and its workers, which do the generation. */
	private static long threadCpu(ThreadMXBean bean) {
		long total = 0;
		for (Thread thread : Thread.getAllStackTraces().keySet()) {
			String name = thread.getName();
			if (name.startsWith("Worker-") || name.equals("Server thread")) total += Math.max(0, bean.getThreadCpuTime(thread.threadId()));
		}
		return total;
	}

	/** Also has the collector's and the compiler's. */
	private static long processCpu() {
		return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
	}

	private static Object samplingStats(NoiseBasedChunkGenerator generator) throws Exception {
		for (var field : generator.getClass().getDeclaredFields()) if (field.getType() == WaterCaveConnections.class) {
			field.setAccessible(true);
			var connections = (WaterCaveConnections) field.get(generator);
			if (connections == null) return null;
			try { return connections.getClass().getMethod("samplingStats").invoke(connections); }
			catch (NoSuchMethodException baseline) { return null; }
		}
		return null;
	}

	private static void gridColumns(ServerLevel level, NoiseBasedChunkGenerator generator, int x, int z) {
		var height = WaterCaveConnections.columnHeight(generator, level, level.getSeaLevel());
		int width = generator.generatorSettings().value().noiseSettings().getCellWidth();
		int checked = 0;
		for (int i = 0; i < 64; i++) {
			// Include negative cells, zero seams, and distant aquifers around the benchmark area.
			int wx = i < 16 ? (i % 4 - 2) * width : x * 16 + i % 8 * 13 - 96;
			int wz = i < 16 ? (i / 4 - 2) * width : z * 16 + i / 8 * 17 - 64;
			int cx = Math.floorDiv(wx, width), cz = Math.floorDiv(wz, width);
			var grid = new BaseColumnGrid(generator, level.getChunkSource().randomState(), height, cx, cz);
			for (int dx = 0; dx < width; dx++) for (int dz = 0; dz < width; dz++) {
				int px = cx * width + dx, pz = cz * width + dz;
				var full = generator.getBaseColumn(px, pz, level, level.getChunkSource().randomState());
				var batched = grid.column(px, pz);
				for (int y = height.getMinBuildHeight(); y < height.getMaxBuildHeight(); y++) {
					if (full.getBlock(y) != batched.getBlock(y)) throw new AssertionError("Grid column differs at " + px + "," + y + "," + pz);
				}
				checked++;
			}
		}
		Microvoxel.LOGGER.info("[grid-column-probe] PASS columns={} minY={} maxY={}", checked, height.getMinBuildHeight(), height.getMaxBuildHeight());
		try {
			Class.forName("dev.microvoxel.neoforge.GridColumnOverrideProbe")
					.getMethod("check", ServerLevel.class, NoiseBasedChunkGenerator.class).invoke(null, level, generator);
		} catch (ClassNotFoundException fabric) { /* Vanilla keeps this generator final on Fabric. */ }
		catch (ReflectiveOperationException error) { throw new IllegalStateException("Custom generator regression failed", error); }
	}

	private static void boundedColumns(ServerLevel level, NoiseBasedChunkGenerator generator, int x, int z) {
		var height = WaterCaveConnections.columnHeight(generator, level, level.getSeaLevel());
		for (int i = 0; i < 128; i++) {
			int wx = x * 16 + i % 16 * 13 - 96, wz = z * 16 + i / 16 * 17 - 64;
			var full = generator.getBaseColumn(wx, wz, level, level.getChunkSource().randomState());
			var bounded = generator.getBaseColumn(wx, wz, height, level.getChunkSource().randomState());
			for (int y = height.getMinBuildHeight(); y < height.getMaxBuildHeight(); y++) {
				if (full.getBlock(y) != bounded.getBlock(y)) throw new AssertionError("Bounded water column differs at " + wx + "," + y + "," + wz);
			}
		}
		Microvoxel.LOGGER.info("[bounded-column-probe] PASS columns=128 minY={} maxY={}", height.getMinBuildHeight(), height.getMaxBuildHeight());
	}

	private static void columns(ServerLevel level, NoiseBasedChunkGenerator generator, int x, int z, int count, MessageDigest digest) {
		for (int i = 0; i < count; i++) {
			var column = generator.getBaseColumn(x * 16 + i % 16 * 3, z * 16 + i / 16 * 5, level, level.getChunkSource().randomState());
			for (int y = level.getMinBuildHeight(); y < level.getMaxBuildHeight(); y++) integer(digest, Block.getId(column.getBlock(y)));
		}
	}

	private static Map<String, Object> fingerprint(LevelChunk chunk) throws Exception {
		MessageDigest blocks = MessageDigest.getInstance("SHA-256"), geometry = MessageDigest.getInstance("SHA-256"), heights = MessageDigest.getInstance("SHA-256");
		long records = 0, bodies = 0;
		for (var section : chunk.getSections()) {
			for (int i = 0; i < 4096; i++) integer(blocks, Block.getId(section.getBlockState(i & 15, i >> 8, i >> 4 & 15)));
			var snapshot = ((TerrainSection) section).microvoxel$snapshot();
			records += snapshot.size(); bodies += snapshot.bodies().length;
			// Ignore revision counters; compare masks, section boundaries, and complete rock-body records.
			byte[] encoded = TerrainSectionCodec.encode(snapshot.withRevision(0));
			integer(geometry, encoded.length); geometry.update(encoded);
		}
		for (Heightmap.Types type : Heightmap.Types.values()) if (chunk.hasPrimedHeightmap(type)) {
			integer(heights, type.ordinal());
			for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) integer(heights, chunk.getHeight(type, x, z));
		}
		return Map.of("x", chunk.getPos().x, "z", chunk.getPos().z,
				"blocks", HexFormat.of().formatHex(blocks.digest()), "geometry", HexFormat.of().formatHex(geometry.digest()),
				"heightmaps", HexFormat.of().formatHex(heights.digest()), "records", records, "bodies", bodies);
	}

	private static void integer(MessageDigest digest, int value) {
		digest.update((byte) (value >>> 24)); digest.update((byte) (value >>> 16));
		digest.update((byte) (value >>> 8)); digest.update((byte) value);
	}
}
