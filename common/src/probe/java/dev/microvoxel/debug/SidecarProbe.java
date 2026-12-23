package dev.microvoxel.debug;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionCodec;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Fails the isolated test run on missing geometry, inexact collision, cached occlusion or NBT loss. */
public final class SidecarProbe {
	private SidecarProbe() {
	}

	public static void run(MinecraftServer server) {
		try {
			ServerLevel level = server.overworld();
			BlockPos spawn = level.getSharedSpawnPos();
			TerrainLightingProbe.check(level, new BlockPos(spawn.getX(), level.getMaxBuildHeight() - 8, spawn.getZ()));
			TerrainLightingProbe.checkGeneration(level);
			TerrainCoralProbe.check(level, new BlockPos(spawn.getX() + 8, level.getMaxBuildHeight() - 8, spawn.getZ()));
			int radius = Integer.getInteger("microvoxel.sidecar.probeRadius", 1);
			HashSet<Long> distinct = new HashSet<>();
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			ByteBuffer location = ByteBuffer.allocate(20);
			int total = 0;
			long bytes = 0;
			boolean recoveryChecked = false;
			for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
				require(block.getStateDefinition().getPossibleStates().size() == 4, "Carrier has geometry-dependent states");
				require(block.defaultBlockState().getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK, "Pistons may not move geometry through a state-only moving block");
			}
			for (int cx = (spawn.getX() >> 4) - radius; cx <= (spawn.getX() >> 4) + radius; cx++) {
				for (int cz = (spawn.getZ() >> 4) - radius; cz <= (spawn.getZ() >> 4) + radius; cz++) {
					LevelChunk chunk = level.getChunk(cx, cz);
					dev.microvoxel.worldgen.TerrainRecovery.recover(level, chunk);
					if (!recoveryChecked) recoveryChecked = TerrainRecoveryProbe.check(level, chunk);
					for (int section = 0; section < chunk.getSectionsCount(); section++) {
						var mcSection = chunk.getSection(section);
						TerrainSectionSnapshot data = ((TerrainSection) mcSection).microvoxel$snapshot();
						TerrainSectionSnapshot decoded = TerrainSectionCodec.decode(TerrainSectionCodec.encode(data));
						bytes += data.storedBytes();
						for (int index = 0; index < 4096; index++) {
							int x = index & 15, z = (index >> 4) & 15, y = index >> 8;
							BlockState state = mcSection.getBlockState(x, y, z);
							long mask = data.mask(index);
							require(mask == decoded.mask(index), "Section codec changed geometry");
							require((mask != 0) == (state.getBlock() instanceof TerrainCarrierBlock), "Carrier/data mismatch at " + chunk.getPos() + " section " + section + " index " + index);
							if (mask != 0) {
								require(mask != QuarterMask.FULL, "Full blocks must use vanilla states");
								total++;
								distinct.add(mask);
								location.clear();
								location.putInt(chunk.getPos().getBlockX(x)).putInt(chunk.getSectionYFromSectionIndex(section) * 16 + y)
										.putInt(chunk.getPos().getBlockZ(z)).putLong(mask);
								digest.update(location.array());
								digest.update(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().getBytes(StandardCharsets.UTF_8));
								digest.update((byte) 0);
							}
						}
						}
					CompoundTag saved = ChunkSerializer.write(level, chunk);
					require(chunk.getSectionsCount() > 0 && (saved.contains("microvoxel:terrain") || chunk.getSections().length == 0
							|| java.util.Arrays.stream(chunk.getSections()).allMatch(s -> ((TerrainSection) s).microvoxel$snapshot().size() == 0)), "Chunk serializer omitted geometry");
				}
			}
			// These distant FULL chunks were already loaded by the lighting regression above.
			for (int i = 0; i < 4 && !recoveryChecked; i++) {
				recoveryChecked = TerrainRecoveryProbe.check(level, level.getChunk((spawn.getX() >> 4) + (i % 2 == 0 ? 128 : -128),
						(spawn.getZ() >> 4) + (i < 2 ? 128 : -128)));
			}
			require(total > 0, "Test world generated no sidecar terrain");
			require(recoveryChecked, "No natural chunk available for recovery regression");
			String fingerprint = java.util.HexFormat.of().formatHex(digest.digest());
			var hashFile = server.getWorldPath(LevelResource.ROOT).resolve("microvoxel-sidecar-probe.sha256");
			if (Files.exists(hashFile)) require(Files.readString(hashFile).trim().equals(fingerprint), "Saved geometry fingerprint changed across restart");
			checkCollisionAndRay(level, spawn);
			SidecarUpdateProbe.check(level, spawn);
			TerrainPlantProbe.check(level, new BlockPos(spawn.getX(), level.getMaxBuildHeight() - 8, spawn.getZ()));
			TerrainMovementProbe.check(level, spawn);
			TerrainMobProbe.check(level, spawn);
			level.save(null, true, false);
			Files.writeString(hashFile, fingerprint + "\n");
			Microvoxel.LOGGER.info("[sidecar-probe] PASS carriers={} distinctMasks={} sectionPayloadBytes={} collisionMasks=1024 fingerprint={}; saved world for restart verification", total, distinct.size(), bytes, fingerprint);
		} catch (Exception error) {
			throw new IllegalStateException("Microvoxel sidecar runtime probe failed", error);
		} finally {
			server.halt(false);
		}
	}

	private static void checkCollisionAndRay(ServerLevel level, BlockPos spawn) {
		BlockPos pos = new BlockPos(spawn.getX(), level.getMaxBuildHeight() - 2, spawn.getZ());
		BlockState original = level.getBlockState(pos), originalNeighbor = level.getBlockState(pos.east());
		LevelChunk chunk = level.getChunkAt(pos);
		long originalMask = TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ());
		LevelChunk neighborChunk = level.getChunkAt(pos.east());
		long originalNeighborMask = TerrainStorage.mask(neighborChunk, pos.getX() + 1, pos.getY(), pos.getZ());
		BlockState carrier = OctantBlocks.carrierOf(Blocks.STONE).state(false);
		Random random = new Random(0x640c7a);
		try {
			for (int sample = 0; sample < 1024; sample++) {
				long mask = sample == 0 ? Long.MIN_VALUE : random.nextLong();
				TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
				level.setBlock(pos, carrier, 2);
				VoxelShape shape = carrier.getCollisionShape(level, pos);
				List<AABB> boxes = shape.toAabbs();
				for (int z = 0; z < 4; z++) for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
					Vec3 center = new Vec3((x + 0.5) * 0.25, (y + 0.5) * 0.25, (z + 0.5) * 0.25);
					boolean solid = boxes.stream().anyMatch(box -> box.contains(center));
					require(solid == QuarterMask.occupied(mask, x, y, z), "Minecraft VoxelShape changed volume");
				}
				for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
					double px = pos.getX() + (x + 0.5) * 0.25, pz = pos.getZ() + (z + 0.5) * 0.25;
					var hit = shape.clip(new Vec3(px, pos.getY() + 2, pz), new Vec3(px, pos.getY() - 1, pz), pos);
					int height = QuarterMask.height(mask, x, z);
					require(height == 0 ? hit == null : hit != null && Math.abs(hit.getLocation().y - pos.getY() - height * 0.25) < 1e-6, "Ray and collision disagree");
				}
			}
			level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), 2);
			for (int pass = 0; pass < 32; pass++) {
				long mask = pass % 2 == 0 ? 1L : 1L << 3;
				TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
				require(Block.shouldRenderFace(carrier, level, pos, Direction.EAST, pos.east()) == (pass % 2 == 0), "State-pair cache leaked position geometry");
			}
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
			require(TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ()) == 0, "Breaking carrier left orphan geometry");
		} finally {
			TerrainStorage.set(neighborChunk, pos.getX() + 1, pos.getY(), pos.getZ(), originalNeighborMask);
			level.setBlock(pos.east(), originalNeighbor, 2);
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), originalMask);
			level.setBlock(pos, original, 2);
		}
	}

	private static void require(boolean valid, String message) {
		if (!valid) throw new IllegalStateException(message);
	}
}
