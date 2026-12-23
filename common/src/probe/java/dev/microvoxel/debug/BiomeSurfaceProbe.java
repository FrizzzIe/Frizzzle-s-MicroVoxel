package dev.microvoxel.debug;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.SurfaceSources;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.surface.BiomeSurfaces;
import dev.microvoxel.worldgen.water.BankInlets;
import dev.microvoxel.worldgen.water.ShoreDriftwood;
import dev.microvoxel.worldgen.water.ShorePools;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.biome.Biomes;

/** Actual generated geometry, source persistence and repeat-pass checks; excluded from production jars. */
public final class BiomeSurfaceProbe {
	private BiomeSurfaceProbe() { }
	public static void run(MinecraftServer server) {
		try {
			ServerLevel level = server.overworld();
			if (Boolean.getBoolean("microvoxel.biome.inletSearch")) { prepareSearch(level); naturalInlet(level); return; }
			if (Boolean.getBoolean("microvoxel.biome.poolSearch")) { prepareSearch(level); naturalPool(level); return; }
			if (!BiomeSurfaces.enabled()) {
				var chunk = level.getChunkAt(level.getSharedSpawnPos());
				require(SurfaceSources.get(chunk) == null, "Disabled surface pass captured a source");
				BiomeSurfaces.refine(level, chunk, level.getSeaLevel());
				require(SurfaceSources.get(chunk) == null, "Disabled/half pass changed chunk metadata");
				Microvoxel.LOGGER.info("[biome-probe] PASS disabled/half-resolution bypass");
				return;
			}
			if (Boolean.getBoolean("microvoxel.biome.notchFixture")) { notchFixture(level); return; }
			Path checkpoint = Path.of("biome-surface-checkpoint.nbt");
			if (Files.exists(checkpoint)) {
				CompoundTag root = NbtIo.readCompressed(checkpoint, NbtAccounter.unlimitedHeap());
				ListTag chunks = root.getList("chunks", 10);
				for (int i = 0; i < chunks.size(); i++) {
					CompoundTag entry = chunks.getCompound(i);
					var chunk = level.getChunk(entry.getInt("x"), entry.getInt("z"));
					var source = SurfaceSources.get(chunk);
					require(source != null && source.applied(), "Source/applied flag lost on disk reload");
					require(SurfaceSources.encode(source).equals(entry.getCompound("source")), "Source changed on disk reload");
					require(fingerprint(chunk) == entry.getLong("fingerprint"), "Geometry changed on disk reload at " + chunk.getPos());
				}
				Microvoxel.LOGGER.info("[biome-probe] PASS disk reload of {} natural chunks", chunks.size());
				controlledFixtures(level);
				return;
			}
			List<ChunkAccess> samples = new ArrayList<>();
			ListTag saved = new ListTag();
			int order = Boolean.getBoolean("microvoxel.biome.reverse") ? -1 : 1;
			for (String biome : new String[] { "desert", "beach", "river", "stony_shore" }) {
				var found = level.findClosestBiome3d(b -> b.is(ResourceLocation.parse("minecraft:" + biome)), level.getSharedSpawnPos(), 10000, 32, 64);
				require(found != null, "No natural " + biome + " near spawn");
				BlockPos target = biome.equals("desert") ? dryDesert(level, found.getFirst()) : found.getFirst();
				int cx = target.getX() >> 4, cz = target.getZ() >> 4;
				int radius = biome.equals("desert") ? 2 : 1;
				int columns = 0, changed = 0, partial = 0, wet = 0;
				int dryDunes = 0, changedDunes = 0;
				int[] profiles = new int[5];
				int wanted = switch (biome) { case "desert" -> 1; case "beach" -> 2; case "river" -> 3; default -> 4; };
				BlockPos camera = target;
				double maximum = 0;
				for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
					var chunk = level.getChunk(cx + dx * order, cz + dz * order);
					var source = SurfaceSources.get(chunk);
					require(source != null && source.applied(), "Natural FEATURES hook did not run");
					var decoded = SurfaceSources.decode(SurfaceSources.encode(source));
					require(SurfaceSources.encode(decoded).equals(SurfaceSources.encode(source)), "Source codec changed a column");
					for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
						double old = source.height(x, z);
						if (!Double.isFinite(old) || source.profile(x, z) == 0) continue;
						columns++;
						profiles[source.profile(x, z)]++;
						int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z;
						double now = height(chunk, wx, wz, old);
						if (Double.isFinite(now)) {
							double delta = Math.abs(now - old);
							if (delta >= 0.125) changed++;
							maximum = Math.max(maximum, delta);
							if (source.profile(x, z) == wanted && source.water(x, z) == SurfaceSources.MISSING && old >= level.getSeaLevel()) camera = BlockPos.containing(wx, now, wz);
							if (source.profile(x, z) == 1 && source.water(x, z) == SurfaceSources.MISSING && old >= level.getSeaLevel() + 5) {
								dryDunes++;
								if (delta >= 0.25) { changedDunes++; camera = BlockPos.containing(wx, now, wz); }
							}
						}
						for (int y = (int) old - 4; y <= old + 5; y++) {
							BlockPos pos = new BlockPos(wx, y, wz);
							var state = chunk.getBlockState(pos);
							if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground()) {
								long mask = TerrainStorage.mask(chunk, wx, y, wz);
								require(mask != 0 && mask != QuarterMask.FULL, "Invalid natural carrier geometry");
								partial++;
								if (!state.getFluidState().isEmpty()) wet++;
							}
						}
					}
					long before = fingerprint(chunk);
					BiomeSurfaces.refine(level, chunk, level.getSeaLevel());
					require(before == fingerprint(chunk), "Repeat pass changed applied terrain");
					samples.add(chunk);
				}
				require(columns > 0 && partial > 0, "No fine surface generated in " + biome);
				require(profiles[wanted] > 10, "Sample does not contain actual surface profile for " + biome + ": " + java.util.Arrays.toString(profiles));
				if (biome.equals("desert")) require(dryDunes > 100 && changedDunes > 100, "Dry desert dunes have no visible displacement: " + dryDunes + "/" + changedDunes);
				Microvoxel.LOGGER.info("[biome-probe] PASS {} at {} columns={} changed={} partial={} wet={} maxDelta={} dryDunes={} changedDunes={} camera={} profiles={}", biome, target, columns, changed, partial, wet, maximum, dryDunes, changedDunes, camera, java.util.Arrays.toString(profiles));
			}
			// Generate the complete sample set before hashing: later neighboring features may write into it.
			for (ChunkAccess chunk : samples) {
				CompoundTag entry = new CompoundTag();
				entry.putInt("x", chunk.getPos().x); entry.putInt("z", chunk.getPos().z);
				entry.put("source", SurfaceSources.encode(SurfaceSources.get(chunk)));
				entry.putLong("fingerprint", fingerprint(chunk));
				saved.add(entry);
			}
			CompoundTag root = new CompoundTag(); root.put("chunks", saved);
			String referencePath = System.getProperty("microvoxel.biome.reference");
			if (referencePath != null) {
				ListTag reference = NbtIo.readCompressed(Path.of(referencePath), NbtAccounter.unlimitedHeap()).getList("chunks", 10);
				require(reference.size() == saved.size(), "Reference sample set differs");
				for (int i = 0; i < reference.size(); i++) {
					CompoundTag expected = reference.getCompound(i);
					var current = level.getChunk(expected.getInt("x"), expected.getInt("z"));
					require(SurfaceSources.encode(SurfaceSources.get(current)).equals(expected.getCompound("source")), "Generation order changed original source at " + current.getPos());
				}
				Microvoxel.LOGGER.info("[biome-probe] PASS original sources match {} chunks with reversed request order", reference.size());
			}
			NbtIo.writeCompressed(root, checkpoint);
			controlledFixtures(level);
			Microvoxel.LOGGER.info("[biome-probe] PASS source codec, natural hook, nonempty masks, water, repeat pass; restart to verify disk reload");
		} catch (IOException error) {
			throw new IllegalStateException(error);
		} catch (Throwable error) {
			Microvoxel.LOGGER.error("[biome-probe] FAILED", error);
			throw error;
		} finally { server.halt(false); }
	}

	/** Separate synthetic patches check ordering and buried wood without depending on sparse natural placement. */
	private static void controlledFixtures(ServerLevel level) {
		ShoreDriftwood.Log log = null;
		for (int i = 400; i < 450 && log == null; i++) log = ShoreDriftwood.candidate(level.getSeed(), i, -400);
		require(log != null, "No deterministic driftwood candidate");
		int cx = (int) Math.floor(log.x()) >> 4, cz = (int) Math.floor(log.z()) >> 4;
		ChunkAccess left = level.getChunk(cx, cz), right = level.getChunk(cx + 1, cz);
		for (var chunk : new ChunkAccess[] { left, right }) require(chunk.getAllReferences().entrySet().stream().noneMatch(entry -> !entry.getValue().isEmpty()
				&& entry.getKey().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES), "Fixture intersects a surface structure; relocate it");
		long first = 0;
		for (int pass = 0; pass < 2; pass++) {
			resetFixture(level, cx, cz, false);
			BiomeSurfaces.refine(level, pass == 0 ? left : right, level.getSeaLevel());
			BiomeSurfaces.refine(level, pass == 0 ? right : left, level.getSeaLevel());
			long hash = fixtureHash(left, 80) * 31 + fixtureHash(right, 80);
			if (pass == 0) first = hash;
			else require(first == hash, "A/B versus B/A changed synthetic sand geometry");
		}
		Microvoxel.LOGGER.info("[biome-probe] PASS neighboring chunk A/B versus B/A geometry, hash={}", first);
		resetFixture(level, cx, cz, true);
		BiomeSurfaces.refine(level, left, level.getSeaLevel());
		int wooden = 0;
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 61; y <= 67; y++) {
			var state = left.getBlockState(new BlockPos(cx * 16 + x, y, cz * 16 + z));
			if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.wood()) wooden++;
		}
		require(wooden >= 3, "Half-buried shoreline trunk was not actually placed");
		Microvoxel.LOGGER.info("[biome-probe] PASS half-buried driftwood fixture at {},{} woodBlocks={}", log.x(), log.z(), wooden);
		tidePoolFixture(level);
		bankInletFixture(level);
	}

	/** A tall original stone shoreline exposes a horizontal cut that a surface height field cannot make. */
	private static void notchFixture(ServerLevel level) throws IOException {
		Path checkpoint = Path.of("biome-notch-fixture.nbt");
		int ax = 8, cz = -14, sea = level.getSeaLevel();
		if (Files.exists(checkpoint)) {
			ListTag entries = NbtIo.readCompressed(checkpoint, NbtAccounter.unlimitedHeap()).getList("chunks", 10);
			require(entries.size() == 12, "Incomplete wave notch fixture checkpoint");
			for (int i = 0; i < entries.size(); i++) {
				CompoundTag entry = entries.getCompound(i);
				var chunk = level.getChunk(entry.getInt("x"), entry.getInt("z"));
				require(SurfaceSources.encode(SurfaceSources.get(chunk)).equals(entry.getCompound("source")), "Wave notch source changed on reload");
				require(fingerprint(chunk) == entry.getLong("fingerprint"), "Wave notch geometry/water changed on reload");
			}
			checkGroundCollision(level, ax * 16 + 0.5, (cz + 1) * 16 + 0.5, sea);
			Microvoxel.LOGGER.info("[biome-probe] PASS wave notch fixture disk reload of {} chunks", entries.size());
			return;
		}
		long expected = 0;
		for (int pass = 0; pass < 2; pass++) {
			resetNotchFixture(level, ax, cz, true);
			var first = level.getChunk(ax, cz);
			var second = level.getChunk(ax, cz + 1);
			BiomeSurfaces.refine(level, pass == 0 ? first : second, sea);
			BiomeSurfaces.refine(level, pass == 0 ? second : first, sea);
			long hash = fingerprint(first) * 31 + fingerprint(second);
			if (pass == 0) expected = hash;
			else require(expected == hash, "Wave notch changes with cross-chunk generation order");
		}
		int overhangs = 0;
		for (int z = cz * 16; z < (cz + 2) * 16; z++) {
			int x = ax * 16;
			var chunk = level.getChunk(x >> 4, z >> 4);
			long cap = actualRockMask(chunk, x, sea + 1, z);
			require(!QuarterMask.occupied(cap, 0, 0, 2) && QuarterMask.occupied(cap, 0, 3, 2), "No rock lip above the notch");
			require(!QuarterMask.isHeightField(cap), "Notch was reduced to a surface height field");
			require(actualRockMask(chunk, x, sea + 2, z) == QuarterMask.FULL, "Notch cut through its roof");
			require(actualRockMask(chunk, x, sea - 2, z) == QuarterMask.FULL, "Notch cut through its footing");
			require(level.getFluidState(new BlockPos(x, sea - 1, z)).is(net.minecraft.tags.FluidTags.WATER), "Submerged notch did not contain sea water");
			require(level.getFluidState(new BlockPos(x, sea, z)).isEmpty(), "Notch raised the sea water level");
			overhangs++;
		}
		checkGroundCollision(level, ax * 16 + 0.5, (cz + 1) * 16 + 0.5, sea);
		// The same nearby water must not excavate an unsupported gravel bank.
		resetNotchFixture(level, ax, cz, false);
		BiomeSurfaces.refine(level, level.getChunk(ax, cz), sea);
		require(actualRockMask(level.getChunk(ax, cz), ax * 16, sea + 1, cz * 16 + 8) == QuarterMask.FULL, "Wave notch excavated a gravel bank");
		resetNotchFixture(level, ax, cz, true);
		BiomeSurfaces.refine(level, level.getChunk(ax, cz), sea);
		BiomeSurfaces.refine(level, level.getChunk(ax, cz + 1), sea);
		ListTag entries = new ListTag();
		for (int dz = -1; dz <= 2; dz++) for (int dx = -1; dx <= 1; dx++) {
			var chunk = level.getChunk(ax + dx, cz + dz);
			CompoundTag entry = new CompoundTag();
			entry.putInt("x", ax + dx); entry.putInt("z", cz + dz);
			entry.put("source", SurfaceSources.encode(SurfaceSources.get(chunk))); entry.putLong("fingerprint", fingerprint(chunk));
			entries.add(entry);
		}
		CompoundTag root = new CompoundTag(); root.put("chunks", entries); NbtIo.writeCompressed(root, checkpoint);
		Microvoxel.LOGGER.info("[biome-probe] PASS wave notch fixture A/B=B/A overhangs={} hash={} gravelRejected=true at {},{},{}",
				overhangs, expected, ax * 16, sea, (cz + 1) * 16);
	}

	private static long actualRockMask(ChunkAccess chunk, int x, int y, int z) {
		var state = chunk.getBlockState(new BlockPos(x, y, z));
		return !OctantBlocks.isGround(state) ? 0 : state.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, x, y, z) : QuarterMask.FULL;
	}

	private static void resetNotchFixture(ServerLevel level, int ax, int cz, boolean rock) {
		int sea = level.getSeaLevel();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dz = -1; dz <= 2; dz++) for (int dx = -1; dx <= 1; dx++) {
			var chunk = level.getChunk(ax + dx, cz + dz);
			require(chunk.getAllReferences().entrySet().stream().noneMatch(e -> !e.getValue().isEmpty()
					&& e.getKey().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES), "Notch fixture intersects a surface structure");
			int[] heights = new int[256], water = new int[256];
			Block[] materials = new Block[256]; byte[] profiles = new byte[256];
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int wx = (ax + dx) * 16 + x, wz = (cz + dz) * 16 + z, index = x + z * 16;
				boolean wet = wx < ax * 16;
				int height = wet ? sea - 3 : sea + 4;
				heights[index] = height * 64; water[index] = wet ? sea : SurfaceSources.MISSING;
				materials[index] = rock ? Blocks.STONE : Blocks.GRAVEL; profiles[index] = 4;
				int top = Math.max(sea + 8, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
				for (int y = sea - 5; y <= top; y++) {
					pos.set(wx, y, wz); TerrainStorage.set(chunk, wx, y, wz, 0);
					Block block = y < sea - 3 ? Blocks.STONE : y < height ? materials[index] : wet && y < sea ? Blocks.WATER : Blocks.AIR;
					chunk.setBlockState(pos, block.defaultBlockState(), false);
				}
			}
			SurfaceSources.set(chunk, new SurfaceSources.Snapshot(heights, water, materials, profiles, false));
		}
	}

	private static void bankInletFixture(ServerLevel level) {
		BankInlets.Anchor anchor = null;
		int ax = 0, cz = 0;
		for (int i = 1000; i < 1100 && anchor == null; i++) {
			var candidate = BankInlets.candidate(level.getSeed(), i, -800);
			if (candidate == null) continue;
			double localX = candidate.x() - Math.floor(candidate.x() / 16) * 16;
			double localZ = candidate.z() - Math.floor(candidate.z() / 16) * 16;
			if (!(localX < 2 || localX > 14) || localZ < 4 || localZ > 12) continue;
			int leftX = ((int) Math.floor(candidate.x()) >> 4) - (localX < 2 ? 1 : 0);
			int rowZ = (int) Math.floor(candidate.z()) >> 4;
			boolean clear = true;
			for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 2; dx++) {
				var chunk = level.getChunk(leftX + dx, rowZ + dz);
				if (chunk.getAllReferences().entrySet().stream().anyMatch(entry -> !entry.getValue().isEmpty()
						&& entry.getKey().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES)) clear = false;
			}
			if (clear) { anchor = candidate; ax = leftX; cz = rowZ; }
		}
		require(anchor != null, "No cross-chunk bank inlet fixture");
		var left = level.getChunk(ax, cz); var right = level.getChunk(ax + 1, cz);
		int sea = level.getSeaLevel(), waterEnd = (int) Math.floor(anchor.x()) - 1;
		double mouthX = waterEnd - 0.5, mouthZ = Math.floor(anchor.z()) + 0.5;
		double distance = Math.hypot(anchor.x() - mouthX, anchor.z() - mouthZ);
		var channel = new BankInlets.Inlet(mouthX, mouthZ, (anchor.x() - mouthX) / distance,
				(anchor.z() - mouthZ) / distance, distance + 1.5, anchor.width(), anchor.bend());
		long before = 0;
		for (int pass = 0; pass < 2; pass++) {
			resetInletFixture(level, ax, cz, waterEnd);
			BiomeSurfaces.refine(level, pass == 0 ? left : right, sea);
			BiomeSurfaces.refine(level, pass == 0 ? right : left, sea);
			long hash = fixtureHash(left, sea + 2) * 31 + fixtureHash(right, sea + 2);
			if (pass == 0) before = hash;
			else require(before == hash, "Bank inlet depends on A/B request order");
		}
		int[] counts = inletCounts(level, channel, sea);
		require(counts[0] > 0 && counts[1] > 0, "Bank inlet has no exposed water or shallow dry tail: " + java.util.Arrays.toString(counts));
		checkGroundCollision(level, anchor.x(), anchor.z(), sea);
		Microvoxel.LOGGER.info("[biome-probe] PASS cross-chunk bank inlet A/B=B/A anchor={},{} mouth={},{} wet={} dryTail={} hash={}",
				anchor.x(), anchor.z(), mouthX, mouthZ, counts[0], counts[1], before);
		resetInletFixture(level, ax, cz, waterEnd);
		int barrierX = (int) Math.floor(anchor.x()), barrierZ = (int) Math.floor(anchor.z());
		var barrier = level.getChunk(barrierX >> 4, barrierZ >> 4);
		CompoundTag blocked = SurfaceSources.encode(SurfaceSources.get(barrier));
		byte[] profiles = blocked.getByteArray("profiles");
		profiles[(barrierX & 15) + (barrierZ & 15) * 16] = 0;
		blocked.putByteArray("profiles", profiles);
		SurfaceSources.set(barrier, SurfaceSources.decode(blocked));
		BiomeSurfaces.refine(level, left, sea); BiomeSurfaces.refine(level, right, sea);
		require(inletCounts(level, channel, sea)[0] == 0, "Bank inlet ignored an ineligible column in its path");
		Microvoxel.LOGGER.info("[biome-probe] PASS bank inlet with blocked path is rejected");
		resetInletFixture(level, ax, cz, waterEnd);
		BiomeSurfaces.refine(level, left, sea); BiomeSurfaces.refine(level, right, sea);
	}

	private static int[] inletCounts(ServerLevel level, BankInlets.Inlet inlet, int waterLevel) {
		int wet = 0, dry = 0;
		for (int z = (int) Math.floor(inlet.z()) - 7; z <= inlet.z() + 7; z++) for (int x = (int) Math.floor(inlet.x()) - 7; x <= inlet.x() + 7; x++) {
			if (inlet.weight(x + 0.5, z + 0.5) < 0.05) continue;
			var chunk = level.getChunk(x >> 4, z >> 4);
			var source = SurfaceSources.get(chunk);
			if (source == null || source.water(x, z) != SurfaceSources.MISSING) continue;
			double top = height(chunk, x, z, waterLevel + 2);
			if (!Double.isFinite(top) || source.height(x, z) - top < 0.25) continue;
			if (top <= waterLevel + 0.3 && source.height(x, z) - top >= 0.75
					&& level.getFluidState(new BlockPos(x, waterLevel - 1, z)).is(net.minecraft.tags.FluidTags.WATER)) wet++;
			if (top >= waterLevel + 0.25 && inlet.along(x + 0.5, z + 0.5) > inlet.length() * 0.6) dry++;
		}
		return new int[] { wet, dry };
	}

	private static void resetInletFixture(ServerLevel level, int ax, int cz, int waterEnd) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int sea = level.getSeaLevel();
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 2; dx++) {
			var chunk = level.getChunk(ax + dx, cz + dz);
			int[] heights = new int[256], water = new int[256];
			Block[] materials = new Block[256]; byte[] profiles = new byte[256];
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int wx = (ax + dx) * 16 + x, wz = (cz + dz) * 16 + z, index = x + z * 16;
				boolean wet = wx < waterEnd;
				int top = wet ? sea - 1 : sea + 1;
				heights[index] = top * 64; water[index] = wet ? sea : SurfaceSources.MISSING;
				materials[index] = wet ? Blocks.SAND : Blocks.GRASS_BLOCK; profiles[index] = 3;
				int clearTop = Math.max(sea + 7, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
				for (int y = sea - 5; y <= clearTop; y++) {
					pos.set(wx, y, wz);
					TerrainStorage.set(chunk, wx, y, wz, 0);
					Block block = y < sea - 3 ? Blocks.STONE : y < top - 1 ? (wet ? Blocks.SAND : Blocks.DIRT)
							: y < top ? materials[index] : wet && y < sea ? Blocks.WATER : Blocks.AIR;
					chunk.setBlockState(pos, block.defaultBlockState(), false);
				}
			}
			SurfaceSources.set(chunk, new SurfaceSources.Snapshot(heights, water, materials, profiles, false));
		}
	}

	private static void tidePoolFixture(ServerLevel level) {
		ShorePools.Pool pool = null;
		int ax = 0, cz = 0;
		for (int i = 600; i < 1000 && pool == null; i++) {
			ShorePools.Pool candidate = ShorePools.candidate(level.getSeed(), i, -600);
			if (candidate == null) continue;
			double localX = candidate.x() - Math.floor(candidate.x() / 16) * 16;
			double localZ = candidate.z() - Math.floor(candidate.z() / 16) * 16;
			if (!(localX < 1.25 || localX > 14.75) || localZ < 4 || localZ > 12) continue;
			int leftX = ((int) Math.floor(candidate.x()) >> 4) - (localX < 1.25 ? 1 : 0);
			int rowZ = (int) Math.floor(candidate.z()) >> 4;
			boolean clear = true;
			for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 2; dx++) {
				var chunk = level.getChunk(leftX + dx, rowZ + dz);
				if (chunk.getAllReferences().entrySet().stream().anyMatch(entry -> !entry.getValue().isEmpty()
						&& entry.getKey().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES)) clear = false;
			}
			if (clear) { pool = candidate; ax = leftX; cz = rowZ; }
		}
		require(pool != null, "No cross-chunk tide pool fixture");
		var left = level.getChunk(ax, cz); var right = level.getChunk(ax + 1, cz);
		int sea = level.getSeaLevel();
		long before = 0;
		for (int pass = 0; pass < 2; pass++) {
			resetPoolFixture(level, ax, cz, pool);
			BiomeSurfaces.refine(level, pass == 0 ? left : right, sea);
			BiomeSurfaces.refine(level, pass == 0 ? right : left, sea);
			long hash = fixtureHash(left, sea + 2) * 31 + fixtureHash(right, sea + 2);
			if (pass == 0) before = hash;
			else require(before == hash, "Cross-chunk tide pool depends on A/B request order");
		}
		int wet = 0, rim = 0;
		for (int z = (int) Math.floor(pool.z()) - 4; z <= pool.z() + 4; z++) for (int x = (int) Math.floor(pool.x()) - 4; x <= pool.x() + 4; x++) {
			double distance = Math.hypot(x + 0.5 - pool.x(), z + 0.5 - pool.z());
			var state = level.getBlockState(new BlockPos(x, sea, z));
			if (pool.weight(x + 0.5, z + 0.5) > 0.5) for (int waterLevel = sea; waterLevel <= sea + 1; waterLevel++)
				if (level.getFluidState(new BlockPos(x, waterLevel - 1, z)).is(net.minecraft.tags.FluidTags.WATER)) wet++;
			if (distance > ShorePools.REACH && distance < ShorePools.REACH + 0.5) {
				require(state.getFluidState().isEmpty() && OctantBlocks.isGround(state), "Pool rim is not sealed by rock");
				rim++;
			}
			if (distance < ShorePools.REACH) require(level.getFluidState(new BlockPos(x, sea + 1, z)).isEmpty(), "Pool water is above its intended level");
		}
		require(wet >= 2 && rim >= 4, "Tide pool has no actual water or intact rim: " + wet + "/" + rim);
		checkGroundCollision(level, pool.x(), pool.z(), sea);
		Microvoxel.LOGGER.info("[biome-probe] PASS cross-chunk tide pool A/B=B/A at {},{} wet={} dryRim={} hash={}", pool.x(), pool.z(), wet, rim, before);
		resetPoolFixture(level, ax, cz, pool);
		int breachX = (int) Math.floor(pool.x()) + 2, breachZ = (int) Math.floor(pool.z());
		var breached = level.getChunk(breachX >> 4, breachZ >> 4);
		CompoundTag broken = SurfaceSources.encode(SurfaceSources.get(breached));
		int[] brokenHeights = broken.getIntArray("heights"), brokenWater = broken.getIntArray("water");
		int index = (breachX & 15) + (breachZ & 15) * 16;
		brokenHeights[index] = (sea - 1) * 64; brokenWater[index] = sea;
		broken.putIntArray("heights", brokenHeights); broken.putIntArray("water", brokenWater);
		SurfaceSources.set(breached, SurfaceSources.decode(broken));
		for (int y = sea - 1; y <= sea + 3; y++) {
			BlockPos pos = new BlockPos(breachX, y, breachZ);
			TerrainStorage.set(breached, breachX, y, breachZ, 0);
			breached.setBlockState(pos, (y < sea ? Blocks.WATER : Blocks.AIR).defaultBlockState(), false);
		}
		BiomeSurfaces.refine(level, left, sea); BiomeSurfaces.refine(level, right, sea);
		require(level.getFluidState(BlockPos.containing(pool.x(), sea - 1, pool.z())).isEmpty()
				&& level.getFluidState(BlockPos.containing(pool.x(), sea, pool.z())).isEmpty(), "A pool was filled despite a broken rim");
		Microvoxel.LOGGER.info("[biome-probe] PASS tide pool with breached rim is rejected");
		// Leave the valid scene in the save for client rendering and fluid-tick checks.
		resetPoolFixture(level, ax, cz, pool);
		BiomeSurfaces.refine(level, left, sea); BiomeSurfaces.refine(level, right, sea);
	}

	/** Query the actual world-owned collision shapes, including empty cells inside waterlogged terrain. */
	private static void checkGroundCollision(ServerLevel level, double centerX, double centerZ, int waterLevel) {
		int checked = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int z = (int) Math.floor(centerZ) - 4; z <= centerZ + 4; z++) for (int x = (int) Math.floor(centerX) - 4; x <= centerX + 4; x++)
			for (int y = waterLevel - 2; y <= waterLevel + 3; y++) {
				var state = level.getBlockState(pos.set(x,y,z));
				if (!(state.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.ground()) continue;
				long mask = TerrainStorage.mask(level.getChunk(x >> 4, z >> 4), x,y,z);
				require(mask != 0 && mask != QuarterMask.FULL, "Missing quarter geometry in collision scene");
				var boxes = state.getCollisionShape(level, pos).toAabbs();
				for (int qz = 0; qz < 4; qz++) for (int qy = 0; qy < 4; qy++) for (int qx = 0; qx < 4; qx++) {
					boolean solid = false;
					for (var box : boxes) if (box.contains((qx + 0.5) * 0.25, (qy + 0.5) * 0.25, (qz + 0.5) * 0.25)) { solid = true; break; }
					require(solid == ((mask & 1L << QuarterMask.index(qx,qy,qz)) != 0), "Collision differs from solid quarter cells at " + pos);
				}
				checked++;
			}
		require(checked > 0, "No partial ground queried for collision");
		Microvoxel.LOGGER.info("[biome-probe] PASS quarter collision of {} partial ground blocks at {},{}", checked, centerX, centerZ);
	}

	private static void resetPoolFixture(ServerLevel level, int ax, int cz, ShorePools.Pool pool) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int sea = level.getSeaLevel(), waterStart = (int) Math.floor(pool.x()) + 5;
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 2; dx++) {
			var chunk = level.getChunk(ax + dx, cz + dz);
			int[] heights = new int[256], water = new int[256];
			Block[] materials = new Block[256]; byte[] profiles = new byte[256];
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int wx = (ax + dx) * 16 + x, wz = (cz + dz) * 16 + z, index = x + z * 16;
				boolean ocean = wx >= waterStart;
				int height = ocean ? sea - 1 : sea + 2;
				heights[index] = height * 64; water[index] = ocean ? sea : SurfaceSources.MISSING;
				materials[index] = Blocks.STONE; profiles[index] = 4;
				int top = Math.max(sea + 7, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
				for (int y = sea - 5; y <= top; y++) {
					pos.set(wx, y, wz);
					TerrainStorage.set(chunk, wx, y, wz, 0);
					chunk.setBlockState(pos, (y < height ? Blocks.STONE : ocean && y < sea ? Blocks.WATER : Blocks.AIR).defaultBlockState(), false);
				}
			}
			SurfaceSources.set(chunk, new SurfaceSources.Snapshot(heights, water, materials, profiles, false));
		}
	}

	private static void naturalInlet(ServerLevel level) throws IOException {
		Path checkpoint = Path.of("biome-inlet-checkpoint.nbt");
		if (Files.exists(checkpoint)) {
			ListTag saved = NbtIo.readCompressed(checkpoint, NbtAccounter.unlimitedHeap()).getList("chunks", 10);
			require(saved.size() == 9, "Incomplete natural inlet checkpoint");
			for (int i = 0; i < saved.size(); i++) {
				CompoundTag entry = saved.getCompound(i);
				var chunk = level.getChunk(entry.getInt("x"), entry.getInt("z"));
				require(SurfaceSources.encode(SurfaceSources.get(chunk)).equals(entry.getCompound("source")), "Natural inlet source changed on reload");
				require(fingerprint(chunk) == entry.getLong("fingerprint"), "Natural inlet geometry/water changed on reload");
			}
			Microvoxel.LOGGER.info("[biome-probe] PASS natural bank inlet disk reload of {} chunks", saved.size());
			return;
		}
		String fixedPosition = System.getProperty("microvoxel.probePosition");
		BlockPos target;
		if (fixedPosition != null) {
			String[] coordinates = fixedPosition.split(",");
			require(coordinates.length == 2, "Inlet probe position must be x,z");
			target = new BlockPos(Integer.parseInt(coordinates[0]), level.getSeaLevel(), Integer.parseInt(coordinates[1]));
		} else {
			var found = level.findClosestBiome3d(b -> b.is(Biomes.RIVER), level.getSharedSpawnPos(), 10000, 32, 64);
			require(found != null, "No river neighborhood to search for bank inlets");
			target = found.getFirst();
		}
		var generator = level.getChunkSource().getGenerator();
		var random = level.getChunkSource().randomState();
		int originX = Math.floorDiv(target.getX(), BankInlets.CELL);
		int originZ = Math.floorDiv(target.getZ(), BankInlets.CELL), sea = level.getSeaLevel(), generated = 0;
		for (int radius = 0; radius <= (fixedPosition == null ? 96 : 0); radius++) for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
			if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
			var anchor = BankInlets.candidate(level.getSeed(), originX + dx, originZ + dz);
			if (anchor == null) continue;
			int x = (int) Math.floor(anchor.x()), z = (int) Math.floor(anchor.z());
			int base = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
			if (fixedPosition == null && (base < sea + 1 || base > sea + 3)) continue;
			boolean nearWater = false;
			for (int[] sample : new int[][] { {4,0}, {-4,0}, {0,4}, {0,-4}, {3,3}, {-3,3}, {3,-3}, {-3,-3} }) {
				if (generator.getBaseHeight(x + sample[0], z + sample[1], Heightmap.Types.OCEAN_FLOOR_WG, level, random) < sea) { nearWater = true; break; }
			}
			if (fixedPosition == null && !nearWater) continue;
			try {
				var chunk = level.getChunk(x >> 4, z >> 4);
				var source = SurfaceSources.get(chunk);
				generated++;
				if (generated <= 3 || generated % 8 == 0) Microvoxel.LOGGER.info("[biome-probe] natural inlet search anchor={},{} generated={} original={} actual={}",
						x, z, generated, source == null ? Double.NaN : source.height(x,z), height(chunk,x,z,sea+2));
				if (source == null || source.profile(x,z) != 3 || source.water(x,z) != SurfaceSources.MISSING) continue;
				double distance = 4.01, mouthX = 0, mouthZ = 0;
				int waterLevel = SurfaceSources.MISSING;
				for (int wz = z - 4; wz <= z + 4; wz++) for (int wx = x - 4; wx <= x + 4; wx++) {
					var original = SurfaceSources.get(level.getChunk(wx >> 4, wz >> 4));
					if (original == null || original.water(wx,wz) == SurfaceSources.MISSING) continue;
					double candidate = Math.hypot(anchor.x() - wx - 0.5, anchor.z() - wz - 0.5);
					if (candidate < distance) { distance = candidate; mouthX = wx + 0.5; mouthZ = wz + 0.5; waterLevel = original.water(wx,wz); }
				}
				if (waterLevel == SurfaceSources.MISSING || distance < 0.75) continue;
				var channel = new BankInlets.Inlet(mouthX, mouthZ, (anchor.x() - mouthX) / distance,
						(anchor.z() - mouthZ) / distance, distance + 1.5, anchor.width(), anchor.bend());
				int[] counts = inletCounts(level, channel, waterLevel);
				Microvoxel.LOGGER.info("[biome-probe] inlet candidate anchor={},{} level={} wet={} dryTail={}",
						anchor.x(), anchor.z(), waterLevel, counts[0], counts[1]);
				if (counts[0] == 0 || counts[1] == 0) continue;
				List<ChunkAccess> chunks = new ArrayList<>();
				for (int nz = -1; nz <= 1; nz++) for (int nx = -1; nx <= 1; nx++) chunks.add(level.getChunk((x >> 4) + nx, (z >> 4) + nz));
				ListTag saved = new ListTag();
				for (var owner : chunks) {
					CompoundTag entry = new CompoundTag();
					entry.putInt("x", owner.getPos().x); entry.putInt("z", owner.getPos().z);
					entry.put("source", SurfaceSources.encode(SurfaceSources.get(owner))); entry.putLong("fingerprint", fingerprint(owner));
					saved.add(entry);
				}
				CompoundTag root = new CompoundTag(); root.put("chunks", saved); NbtIo.writeCompressed(root, checkpoint);
				String record = "seed=" + level.getSeed() + " anchor=" + anchor.x() + "," + waterLevel + "," + anchor.z()
						+ " mouth=" + mouthX + "," + mouthZ + " wet=" + counts[0] + " dryTail=" + counts[1];
				Files.writeString(Path.of("biome-natural-inlet.txt"), record);
				Microvoxel.LOGGER.info("[biome-probe] PASS natural bank inlet {} generated={}", record, generated);
				return;
			} finally { releaseSearchChunks(level); }
		}
		throw new IllegalStateException("No natural bank inlet after generating " + generated + " candidates");
	}

	/** A dedicated, playerless search needs no permanent spawn neighborhood while visiting distant candidates. */
	private static void prepareSearch(ServerLevel level) {
		int radius = level.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS) + 1;
		level.getChunkSource().removeRegionTicket(TicketType.START, new ChunkPos(level.getSharedSpawnPos()), radius, Unit.INSTANCE);
		releaseSearchChunks(level);
	}

	/** Synchronous startup searches otherwise retain every UNKNOWN ticket in one unending server tick. */
	private static void releaseSearchChunks(ServerLevel level) {
		var chunks = level.getChunkSource();
		int before = chunks.getLoadedChunksCount();
		// Advance only ticket expiry / unloading, never entities, random ticks or fluids.
		for (int i = 0; i < 8; i++) {
			chunks.tick(() -> true, false);
			for (int task = 0; task < 10000 && chunks.pollTask(); task++) { }
		}
		// Unloading queues asynchronous region writes. A startup callback never returns to
		// the normal save loop, so drain those writes before building the next neighborhood.
		chunks.save(true);
		Runtime runtime = Runtime.getRuntime();
		Microvoxel.LOGGER.info("[biome-probe] search release chunks {} -> {} heapUsedMiB={}", before,
				chunks.getLoadedChunksCount(), (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
	}

	/** Locate a naturally admitted pool, rather than relying on the artificial flat-rock fixture. */
	private static void naturalPool(ServerLevel level) throws IOException {
		Path checkpoint = Path.of("biome-pool-checkpoint-v2.nbt");
		if (Files.exists(checkpoint)) {
			ListTag saved = NbtIo.readCompressed(checkpoint, NbtAccounter.unlimitedHeap()).getList("chunks", 10);
			require(saved.size() == 9, "Incomplete natural tide pool checkpoint");
			for (int i = 0; i < saved.size(); i++) {
				CompoundTag entry = saved.getCompound(i);
				var chunk = level.getChunk(entry.getInt("x"), entry.getInt("z"));
				require(SurfaceSources.encode(SurfaceSources.get(chunk)).equals(entry.getCompound("source")), "Natural pool source changed on reload");
				require(fingerprint(chunk) == entry.getLong("fingerprint"), "Natural pool geometry/water changed on reload");
			}
			Microvoxel.LOGGER.info("[biome-probe] PASS natural tide pool disk reload of {} chunks", saved.size());
			return;
		}
		var found = level.findClosestBiome3d(b -> b.is(Biomes.STONY_SHORE), level.getSharedSpawnPos(), 10000, 32, 64);
		require(found != null, "No natural stony coast to search");
		var generator = level.getChunkSource().getGenerator();
		var random = level.getChunkSource().randomState();
		int originX = Math.floorDiv(found.getFirst().getX(), ShorePools.CELL);
		int originZ = Math.floorDiv(found.getFirst().getZ(), ShorePools.CELL), sea = level.getSeaLevel();
		int shores = 0, flat = 0, generated = 0;
		for (int radius = 0; radius <= 128; radius++) for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
			if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
			var pool = ShorePools.candidate(level.getSeed(), originX + dx, originZ + dz);
			if (pool == null) continue;
			int x = (int) Math.floor(pool.x()), z = (int) Math.floor(pool.z());
			if (!generator.getBiomeSource().getNoiseBiome(x >> 2, sea >> 2, z >> 2, random.sampler()).is(Biomes.STONY_SHORE)) continue;
			shores++;
			boolean platform = true, wet = false;
			for (int[] sample : new int[][] { {0,0}, {2,0}, {-2,0}, {0,2}, {0,-2} }) {
				int h = generator.getBaseHeight(x + sample[0], z + sample[1], Heightmap.Types.OCEAN_FLOOR_WG, level, random);
				if (h < sea + 1 || h > sea + 5) { platform = false; break; }
			}
			if (!platform) continue;
			flat++;
			for (int[] sample : new int[][] { {6,0}, {-6,0}, {0,6}, {0,-6}, {4,4}, {-4,4}, {4,-4}, {-4,-4} }) {
				if (generator.getBaseHeight(x + sample[0], z + sample[1], Heightmap.Types.OCEAN_FLOOR_WG, level, random) < sea) { wet = true; break; }
			}
			if (!wet) continue;
			try {
				var chunk = level.getChunk(x >> 4, z >> 4);
				generated++;
				if (generated <= 3 || generated % 8 == 0) Microvoxel.LOGGER.info("[biome-probe] natural pool search x={} z={} shores={} flat={} generated={}", x, z, shores, flat, generated);
				var source = SurfaceSources.get(chunk);
				if (generated <= 3) Microvoxel.LOGGER.info("[biome-probe] candidate original={} actual={} profile={}", source == null ? Double.NaN : source.height(x,z), height(chunk,x,z,sea+2), source == null ? -1 : source.profile(x,z));
				if (source == null || source.profile(x, z) != 4 || source.water(x, z) != SurfaceSources.MISSING
						|| source.height(x, z) < sea + 0.5) continue;
				int water = 0, actualLevel = sea;
				for (int wz = z - 2; wz <= z + 2; wz++) for (int wx = x - 2; wx <= x + 2; wx++) {
					if (pool.weight(wx + 0.5, wz + 0.5) < 0.5) continue;
					var owner = level.getChunk(wx >> 4, wz >> 4);
					var original = SurfaceSources.get(owner);
					double top = height(owner, wx, wz, sea + 2);
					// Water below an untouched rock roof is not an exposed tide pool.
					for (int waterLevel = sea; waterLevel <= sea + 1; waterLevel++) if (original != null
							&& original.water(wx,wz) == SurfaceSources.MISSING && Double.isFinite(top)
							&& top <= waterLevel + 0.3 && original.height(wx,wz) - top >= 0.75
							&& level.getFluidState(new BlockPos(wx, waterLevel - 1, wz)).is(net.minecraft.tags.FluidTags.WATER)) {
						water++; actualLevel = Math.max(actualLevel, waterLevel);
					}
				}
				if (water < 2) continue;
				List<ChunkAccess> poolChunks = new ArrayList<>();
				for (int nz = -1; nz <= 1; nz++) for (int nx = -1; nx <= 1; nx++) poolChunks.add(level.getChunk((x >> 4) + nx, (z >> 4) + nz));
				ListTag saved = new ListTag();
				for (var owner : poolChunks) {
					CompoundTag entry = new CompoundTag();
					entry.putInt("x", owner.getPos().x); entry.putInt("z", owner.getPos().z);
					entry.put("source", SurfaceSources.encode(SurfaceSources.get(owner))); entry.putLong("fingerprint", fingerprint(owner));
					saved.add(entry);
				}
				CompoundTag root = new CompoundTag(); root.put("chunks", saved); NbtIo.writeCompressed(root, checkpoint);
				String record = "seed=" + level.getSeed() + " pool=" + pool.x() + "," + actualLevel + "," + pool.z() + " water=" + water;
				java.nio.file.Files.writeString(Path.of("biome-natural-pool.txt"), record);
				Microvoxel.LOGGER.info("[biome-probe] PASS natural tide pool {} shores={} flat={} generated={}", record, shores, flat, generated);
				return;
			} finally { releaseSearchChunks(level); }
		}
		throw new IllegalStateException("No natural tide pool: shores=" + shores + " flat=" + flat + " generated=" + generated);
	}

	private static void resetFixture(ServerLevel level, int cx, int cz, boolean beach) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 2; dx++) {
			var chunk = level.getChunk(cx + dx, cz + dz);
			int[] heights = new int[256], water = new int[256];
			Block[] materials = new Block[256]; byte[] profiles = new byte[256];
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int index = x + z * 16;
				int height = beach ? (x < 4 ? 62 : 64) : 80;
				heights[index] = height * 64; water[index] = beach && x < 4 ? 63 : SurfaceSources.MISSING;
				materials[index] = Blocks.SAND; profiles[index] = (byte) (beach ? 2 : 1);
				int bottom = beach ? 58 : 74;
				int top = Math.max(beach ? 70 : 86, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
				for (int y = bottom; y <= top; y++) {
					pos.set((cx + dx) * 16 + x, y, (cz + dz) * 16 + z);
					TerrainStorage.set(chunk, pos.getX(), y, pos.getZ(), 0);
					// The artificial platform must remain stable when a client resumes ticks.
					// Real terrain may contain a cave below this fixture's fixed elevation.
					Block block = y == bottom ? Blocks.SANDSTONE : y < height ? Blocks.SAND
							: beach && x < 4 && y < 63 ? Blocks.WATER : Blocks.AIR;
					chunk.setBlockState(pos, block.defaultBlockState(), false);
				}
			}
			SurfaceSources.set(chunk, new SurfaceSources.Snapshot(heights, water, materials, profiles, false));
		}
	}

	private static long fixtureHash(ChunkAccess chunk, int height) {
		long hash = 1;
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = height - 3; y <= height + 4; y++) {
			BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
			hash = hash * 31 + Block.getId(chunk.getBlockState(pos));
			hash = hash * 31 + TerrainStorage.mask(chunk, pos);
		}
		return hash;
	}
	private static BlockPos dryDesert(ServerLevel level, BlockPos near) {
		var generator = level.getChunkSource().getGenerator();
		var random = level.getChunkSource().randomState();
		// A noise-biome match can lie under the sea. Select real dry land before
		// counting dunes, rather than accidentally counting smoothed ocean floor.
		for (int radius = 0; radius <= 24; radius++) for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
			if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
			int x = near.getX() + dx * 128, z = near.getZ() + dz * 128;
			if (!generator.getBiomeSource().getNoiseBiome(x >> 2, 20, z >> 2, random.sampler()).is(Biomes.DESERT)) continue;
			int height = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
			if (height >= level.getSeaLevel() + 8) return new BlockPos(x, height, z);
		}
		throw new IllegalStateException("No dry desert near " + near);
	}

	private static double height(ChunkAccess chunk, int x, int z, double reference) {
		for (int y = Math.min(chunk.getMaxBuildHeight() - 1, (int) Math.ceil(reference) + 6); y >= reference - 6; y--) {
			BlockPos pos = new BlockPos(x, y, z);
			var state = chunk.getBlockState(pos);
			if (!OctantBlocks.isGround(state)) continue;
			long mask = state.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, pos) : QuarterMask.FULL;
			if (!QuarterMask.isHeightField(mask) || mask == 0) return Double.NaN;
			double sum = 0;
			for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) sum += y + QuarterMask.height(mask, qx, qz) / 4.0;
			return sum / 16;
		}
		return Double.NaN;
	}
	private static long fingerprint(ChunkAccess chunk) {
		long hash = 1;
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
			for (int y = Math.max(chunk.getMinBuildHeight(), top - 12); y <= top + 1 && y < chunk.getMaxBuildHeight(); y++) {
				BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
				hash = hash * 31 + net.minecraft.world.level.block.Block.getId(chunk.getBlockState(pos));
				hash = hash * 31 + TerrainStorage.mask(chunk, pos);
			}
		}
		return hash;
	}
	private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
