package dev.microvoxel.debug;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.mojang.datafixers.util.Pair;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.fingerprint=true}: generates the chunks around a fixed set of
 * places, hashes their blocks and the geometry kept beside them, writes the hashes to {@code fingerprint.txt} in
 * the run's directory, and stops the server. Two builds that generate the same terrain from the same seed give the
 * same hashes; the mod's own name is left out of them, so renaming it does not change them.
 */
public final class WorldgenFingerprint {
	/** Chunks hashed around each place; one more ring is generated so that their neighbours' features are in. */
	private static final int RADIUS = 1;
	private static final Pattern MOD_NAME = Pattern.compile("(?i)octant|microvoxel");
	private static final String[] OVERWORLD_BIOMES = {
			"minecraft:warm_ocean", "minecraft:lush_caves", "minecraft:dripstone_caves", "minecraft:ice_spikes",
			"minecraft:frozen_ocean", "minecraft:mushroom_fields", "minecraft:jagged_peaks", "minecraft:stony_shore",
			"minecraft:river", "minecraft:dark_forest", "minecraft:mangrove_swamp", "minecraft:badlands",
			"minecraft:deep_dark"};
	private static final String[] NETHER_BIOMES = {
			"minecraft:crimson_forest", "minecraft:warped_forest", "minecraft:basalt_deltas", "minecraft:soul_sand_valley"};

	private WorldgenFingerprint() {
	}

	public static void run(MinecraftServer server) {
		List<String> lines = new ArrayList<>();
		try {
			MessageDigest all = sha256();
			// Away from spawn, whose chunks are ticked while the others are generated.
			ServerLevel overworld = server.overworld();
			BlockPos origin = new BlockPos(3000, 64, 3000);
			sample(overworld, "origin", origin, all, lines);
			sample(overworld, "far", new BlockPos(4000, 0, -2500), all, lines);
			for (String biome : OVERWORLD_BIOMES) sample(overworld, biome, origin, all, lines);
			ServerLevel nether = server.getLevel(Level.NETHER);
			if (nether != null) {
				sample(nether, "nether", new BlockPos(0, 64, 0), all, lines);
				for (String biome : NETHER_BIOMES) sample(nether, biome, new BlockPos(0, 64, 0), all, lines);
			}
			lines.add("total " + HexFormat.of().formatHex(all.digest()));
			Files.write(Path.of("fingerprint.txt"), lines, StandardCharsets.UTF_8);
			Files.write(Path.of("fingerprint-detail.txt"), details, StandardCharsets.UTF_8);
			if (dump != null) Files.write(Path.of("fingerprint-dump.txt"), dump, StandardCharsets.UTF_8);
			lines.forEach(line -> Microvoxel.LOGGER.info("[fingerprint] {}", line));
		} catch (IOException error) {
			Microvoxel.LOGGER.error("[fingerprint] could not write the hashes", error);
		} finally {
			server.halt(false);
		}
	}

	private static final List<String> details = new ArrayList<>();
	/**
	 * With {@code -Dmicrovoxel.fingerprint.dump=<dimension>/<x>,<y>,<z>;...}, every block of those sections, to compare
	 * two runs by.
	 */
	private static final String DUMP = System.getProperty("microvoxel.fingerprint.dump", "");
	private static final List<String> dump = DUMP.isEmpty() ? null : new ArrayList<>();

	private static void sample(ServerLevel level, String name, BlockPos near, MessageDigest all, List<String> lines) {
		BlockPos center = near;
		if (name.contains(":")) {
			ResourceLocation biome = ResourceLocation.parse(name);
			Pair<BlockPos, Holder<Biome>> found = level.findClosestBiome3d(holder -> holder.is(biome), near, 6400, 32, 64);
			if (found == null) {
				lines.add(name + " absent");
				return;
			}
			center = found.getFirst();
		}
		int centerX = center.getX() >> 4, centerZ = center.getZ() >> 4;
		// One chunk at a time, in a fixed order, through the features, which reach into their neighbours: left to
		// the server's threads, which chunk is decorated first varies, and so then does what the other overwrites.
		for (ChunkStatus status : new ChunkStatus[] {ChunkStatus.FEATURES, ChunkStatus.FULL}) {
			for (int x = centerX - RADIUS - 1; x <= centerX + RADIUS + 1; x++) {
				for (int z = centerZ - RADIUS - 1; z <= centerZ + RADIUS + 1; z++) level.getChunk(x, z, status, true);
			}
		}
		MessageDigest digest = sha256();
		Map<BlockState, byte[]> names = new IdentityHashMap<>();
		for (int x = centerX - RADIUS; x <= centerX + RADIUS; x++) {
			for (int z = centerZ - RADIUS; z <= centerZ + RADIUS; z++) {
				LevelChunk chunk = level.getChunk(x, z);
				for (int i = 0; i < chunk.getSectionsCount(); i++) {
					LevelChunkSection section = chunk.getSection(i);
					MessageDigest part = sha256();
					for (int y = 0; y < 16; y++) for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
						BlockState state = section.getBlockState(dx, y, dz);
						byte[] bytes = names.computeIfAbsent(state, WorldgenFingerprint::bytes);
						digest.update(bytes);
						part.update(bytes);
						if (dump != null && (";" + DUMP + ";").contains(";" + level.dimension().location() + "/" + x + ","
								+ chunk.getSectionYFromSectionIndex(i) + "," + z + ";")) dump.add(level.dimension().location() + " " + ((x << 4) + dx) + " "
								+ ((chunk.getSectionYFromSectionIndex(i) << 4) + y) + " " + ((z << 4) + dz) + " " + normalized(state.toString()));
					}
					details.add(level.dimension().location() + " " + x + "," + chunk.getSectionYFromSectionIndex(i) + "," + z + " blocks "
							+ HexFormat.of().formatHex(part.digest()));
				}
				CompoundTag geometry = new CompoundTag();
				TerrainStorage.write(chunk, geometry);
				String sidecar = normalized(geometry.toString());
				digest.update(sidecar.getBytes(StandardCharsets.UTF_8));
				details.add(level.dimension().location() + " " + x + ",*," + z + " sidecar "
						+ HexFormat.of().formatHex(sha256().digest(sidecar.getBytes(StandardCharsets.UTF_8))));
			}
		}
		byte[] hash = digest.digest();
		all.update(hash);
		lines.add(String.format(Locale.ROOT, "%s %s chunk %d,%d %s", level.dimension().location(), name, centerX, centerZ,
				HexFormat.of().formatHex(hash)));
	}

	private static byte[] bytes(BlockState state) {
		return (normalized(state.toString()) + "\n").getBytes(StandardCharsets.UTF_8);
	}

	private static String normalized(String text) {
		return MOD_NAME.matcher(text).replaceAll("mod");
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException absent) {
			throw new IllegalStateException(absent);
		}
	}
}
