package dev.microvoxel.client.debug;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/** Finds a broad, exposed geological face in freshly generated terrain and records far/near views. */
final class CliffNaturalProbe {
	private static final String LOCATION = System.getProperty("microvoxel.cliffs.natural");
	private static final boolean LANDSCAPE = LOCATION != null && LOCATION.startsWith("biome:");
	private static CompletableFuture<?> pending;
	private static Face face;
	private static int shot = -1, ticks, renderWait;
	private static float viewYaw, viewPitch;
	private static boolean started, done;

	private static final class Face {
		int count;
		int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		double x, y, z, nx, nz;
		double nearDistance = 16;
		BlockPos scarSection, debrisSection;
	}

	private CliffNaturalProbe() { }

	static void tick(Minecraft minecraft) {
		if (LOCATION == null || done || minecraft.player == null || minecraft.getSingleplayerServer() == null) return;
		minecraft.options.pauseOnLostFocus = false;
		minecraft.options.hideGui = true;
		if (minecraft.screen != null) minecraft.setScreen(null);
		var server = minecraft.getSingleplayerServer();
		if (pending != null) {
			if (!pending.isDone()) return;
			pending.join(); pending = null;
		}
		if (!started) {
			started = true;
			dev.microvoxel.client.model.RockTextureProbe.validate(minecraft);
			pending = server.submit(() -> {
				command(minecraft, "gamemode spectator @a");
				command(minecraft, "time set 3500");
				command(minecraft, "weather clear");
				command(minecraft, "gamerule doDaylightCycle false");
				var level = server.overworld();
				int centerX, centerZ;
				if (LANDSCAPE) {
					var biome = ResourceKey.create(Registries.BIOME, ResourceLocation.parse(LOCATION.substring(6)));
					var found = level.findClosestBiome3d(holder -> holder.is(biome), new BlockPos(0, 120, 0), 6400, 32, 64);
					if (found == null) throw new IllegalStateException("No requested biome: " + biome);
					centerX = found.getFirst().getX(); centerZ = found.getFirst().getZ();
					Microvoxel.LOGGER.info("[cliff-natural] world seed={} biome={} center={} {}", level.getSeed(), biome.location(), centerX, centerZ);
				} else {
					String[] coordinates = LOCATION.split(",");
					centerX = Integer.parseInt(coordinates[0]); centerZ = Integer.parseInt(coordinates[1]);
				}
				String target = System.getProperty("microvoxel.cliffs.natural.target");
				face = target == null ? find(level, centerX, centerZ) : new Face();
				if (target != null) {
					String[] values = target.split(",");
					face.x = Double.parseDouble(values[0]); face.y = Double.parseDouble(values[1]); face.z = Double.parseDouble(values[2]);
					face.nx = Double.parseDouble(values[3]); face.nz = Double.parseDouble(values[4]);
				}
				if (Boolean.getBoolean("microvoxel.cliffs.natural.fixed")) {
					// Baseline target, normal and cameras are fixed for an honest before/after comparison.
					face.x = 4012.4523809523807; face.y = 68.05952380952381; face.z = 4155.75;
					face.nx = -0.5063376685393842; face.nz = 0.8623352975601201;
				}
				if (Boolean.getBoolean("microvoxel.cliffs.surfaceAudit")) CliffSurfaceAudit.write(minecraft, centerX, centerZ);
				return null;
			});
			return;
		}
		if (shot < 0 || ticks == 340) {
			if (++shot == (LANDSCAPE ? 3 : 2)) {
				done = true;
				Microvoxel.LOGGER.info("[cliff-natural] PASS new terrain, far and near views");
				minecraft.stop(); return;
			}
			ticks = 0;
			renderWait = 0;
			boolean near = shot == (LANDSCAPE ? 2 : 1);
			pending = server.submit(() -> {
				double distance = LANDSCAPE ? (near ? face.nearDistance : shot == 0 ? 144 : 64) : near ? 12 : 56;
				double x = face.x + face.nx * distance, z = face.z + face.nz * distance;
				double eyeY = Math.max(face.y + (near ? 3 : LANDSCAPE && shot == 0 ? 64 : 10),
						server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)) + 3);
				if (Boolean.getBoolean("microvoxel.cliffs.natural.fixed")) eyeY = near ? 71.05952380952381 : 82;
				double yaw = Math.toDegrees(Math.atan2(face.nx, -face.nz));
				double pitch = Math.toDegrees(Math.atan2(eyeY - face.y, distance));
				String cameras = System.getProperty("microvoxel.cliffs.natural.cameras");
				if (cameras != null) {
					String[] values = cameras.split(";")[shot].split(",");
					x = Double.parseDouble(values[0]); eyeY = Double.parseDouble(values[1]); z = Double.parseDouble(values[2]);
					yaw = Double.parseDouble(values[3]); pitch = Double.parseDouble(values[4]);
				}
				viewYaw = (float) yaw; viewPitch = (float) pitch;
				command(minecraft, String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.3f %.3f", x, eyeY - 1.62, z, yaw, pitch));
				Microvoxel.LOGGER.info("[cliff-natural] {} camera={} {} {} yaw={} pitch={} target={} {} {}",
						view(), x, eyeY, z, yaw, pitch, face.x, face.y, face.z);
				return null;
			});
			return;
		}
		// Keep the view stationary even when another application changes keyboard focus.
		minecraft.options.keyUp.setDown(false); minecraft.options.keyDown.setDown(false);
		minecraft.options.keyLeft.setDown(false); minecraft.options.keyRight.setDown(false);
		minecraft.options.keyJump.setDown(false); minecraft.options.keyShift.setDown(false);
		minecraft.player.setYRot(viewYaw); minecraft.player.setXRot(viewPitch);
		minecraft.player.yRotO = viewYaw; minecraft.player.xRotO = viewPitch;
		if (++ticks == 320) {
			if (LANDSCAPE && !viewReady(minecraft)) {
				if ((renderWait += 20) > 1200) throw new IllegalStateException("Cliff target is still not rendered after 60 extra seconds");
				ticks = 300;
				return;
			}
			String name = "cliff-natural-" + view() + ".png";
			Microvoxel.LOGGER.info("[cliff-natural] capture player={} {} {} yaw={} pitch={}", minecraft.player.getX(),
					minecraft.player.getY(), minecraft.player.getZ(), minecraft.player.getYRot(), minecraft.player.getXRot());
			Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(),
					message -> Microvoxel.LOGGER.info("[cliff-natural] {}", message.getString()));
		}
	}

	private static String view() { return LANDSCAPE ? new String[] {"panorama", "far", "near"}[shot] : shot == 0 ? "far" : "near"; }

	private static boolean viewReady(Minecraft minecraft) {
		if (face.scarSection != null) {
			return minecraft.level.hasChunk(face.scarSection.getX() >> 4, face.scarSection.getZ() >> 4)
					&& minecraft.levelRenderer.isSectionCompiled(face.scarSection)
					&& minecraft.levelRenderer.isSectionCompiled(face.debrisSection);
		}
		for (int dx = -16; dx <= 16; dx += 16) for (int dz = -16; dz <= 16; dz += 16) {
			BlockPos target = BlockPos.containing(face.x + dx, face.y, face.z + dz);
			if (!minecraft.level.hasChunk(target.getX() >> 4, target.getZ() >> 4)) return false;
			var section = minecraft.level.getChunk(target.getX() >> 4, target.getZ() >> 4)
					.getSection(minecraft.level.getSectionIndex(target.getY()));
			if (!section.hasOnlyAir() && !minecraft.levelRenderer.isSectionCompiled(target)) return false;
		}
		return true;
	}

	private static Face find(ServerLevel level, int centerX, int centerZ) {
		if (dev.microvoxel.debug.CliffRockfallAudit.ENABLED) {
			Face paired = findRockfall(level, centerX, centerZ);
			if (paired != null) return paired;
		}
		Map<BlockPos, Face> groups = new HashMap<>();
		Map<String, Integer> materials = new java.util.TreeMap<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int cx = (centerX >> 4) - 3; cx <= (centerX >> 4) + 3; cx++) {
			for (int cz = (centerZ >> 4) - 3; cz <= (centerZ >> 4) + 3; cz++) {
				var chunk = level.getChunk(cx, cz);
				for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
					int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
					for (int y = Math.max(64, top - 100); y <= top; y++) {
						int wx = cx * 16 + x, wz = cz * 16 + z;
						var state = chunk.getBlockState(pos.set(wx, y, wz));
						var base = state.getBlock() instanceof TerrainCarrierBlock terrain ? terrain.base() : state.getBlock();
						if (base == Blocks.GRASS_BLOCK || base == Blocks.SNOW_BLOCK || base.defaultBlockState().is(BlockTags.TERRACOTTA)) {
							materials.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(base).toString(), 1, Integer::sum);
						}
						if (!(state.getBlock() instanceof TerrainCarrierBlock carrier)) continue;
						if (carrier.base() != Blocks.STONE && carrier.base() != Blocks.GRANITE && carrier.base() != Blocks.SANDSTONE
								&& carrier.base() != Blocks.CALCITE && carrier.base() != Blocks.BASALT
								&& !(LANDSCAPE && carrier.base().defaultBlockState().is(BlockTags.TERRACOTTA))) continue;
						long mask = TerrainStorage.mask(chunk, wx, y, wz);
						if (mask == 0 || mask == QuarterMask.FULL) continue;
						double nx = 0, nz = 0;
						for (int bit = 0; bit < 64; bit++) if ((mask & 1L << bit) != 0) {
							nx += 1.5 - (bit & 3); nz += 1.5 - (bit >> 2 & 3);
						}
						double norm = Math.hypot(nx, nz);
						if (norm < 4) continue;
						int size = LANDSCAPE ? 5 : 3;
						Face group = groups.computeIfAbsent(new BlockPos(wx >> size, y >> size, wz >> size), unused -> new Face());
						group.count++; group.x += wx + 0.5; group.y += y + 0.5; group.z += wz + 0.5;
						group.nx += nx / norm; group.nz += nz / norm;
						group.minY = Math.min(group.minY, y); group.maxY = Math.max(group.maxY, y);
					}
				}
			}
		}
		Face best = groups.values().stream().filter(group -> Math.hypot(group.nx, group.nz) > group.count * (LANDSCAPE ? 0.5 : 0.65))
				.max(java.util.Comparator.comparingDouble(group -> group.count * (LANDSCAPE ? Math.max(1, group.maxY - group.minY) : 1)))
				.orElseThrow(() -> new IllegalStateException("No broad geological face found"));
		best.x /= best.count; best.y /= best.count; best.z /= best.count;
		double norm = Math.hypot(best.nx, best.nz); best.nx /= norm; best.nz /= norm;
		Microvoxel.LOGGER.info("[cliff-natural] found {} partial rock blocks around {} {} {}, normal={} {}",
				best.count, best.x, best.y, best.z, best.nx, best.nz);
		Microvoxel.LOGGER.info("[cliff-natural] face height span={}..{} seed={}", best.minY, best.maxY, level.getSeed());
		Microvoxel.LOGGER.info("[cliff-natural] biome surface materials={}", materials);
		return best;
	}

	private static void command(Minecraft minecraft, String command) {
		var server = minecraft.getSingleplayerServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
	}

	private static Face findRockfall(ServerLevel level, int centerX, int centerZ) {
		String target = System.getProperty("microvoxel.cliffs.natural.target");
		if (target != null) {
			String[] v = target.split(",");
			centerX = (int) Double.parseDouble(v[0]); centerZ = (int) Double.parseDouble(v[2]);
		}
		int ox = centerX >> 4, oz = centerZ >> 4;
		for (int radius : new int[] {3, 6, 10}) {
			for (int cx = ox - radius; cx <= ox + radius; cx++) for (int cz = oz - radius; cz <= oz + radius; cz++)
				level.getChunk(cx, cz);
			final int x = centerX, z = centerZ;
			var event = dev.microvoxel.debug.CliffRockfallAudit.events().stream()
					.filter(e -> Math.abs(e.chunk().getPos().x - ox) <= radius && Math.abs(e.chunk().getPos().z - oz) <= radius)
					.min(java.util.Comparator.comparingDouble(e -> {
						double dx = e.chunk().getPos().getMinBlockX() + e.plan().x() - x,
								dz = e.chunk().getPos().getMinBlockZ() + e.plan().z() - z;
						return dx * dx + dz * dz;
					}));
			if (event.isEmpty() && radius == 10) {
				event = dev.microvoxel.debug.CliffRockfallAudit.events().stream().min(java.util.Comparator.comparingDouble(e -> {
					double dx = e.chunk().getPos().getMinBlockX() + e.plan().x() - x,
							dz = e.chunk().getPos().getMinBlockZ() + e.plan().z() - z;
					return dx * dx + dz * dz;
				}));
				if (event.isPresent()) Microvoxel.LOGGER.info("[cliff-rockfall] using another naturally generated mountain in this save");
			}
			Microvoxel.LOGGER.info("[cliff-rockfall] searched radius={} events={} stages={}", radius,
					dev.microvoxel.debug.CliffRockfallAudit.events().size(), dev.microvoxel.debug.CliffRockfallAudit.stages());
			if (event.isEmpty()) continue;
			var e = event.get(); var p = e.plan();
			Face result = new Face();
			result.scarSection = BlockPos.containing(e.chunk().getPos().getMinBlockX() + p.x() - p.nx() * 3,
					p.bottom() + p.height() * 0.5, e.chunk().getPos().getMinBlockZ() + p.z() - p.nz() * 3);
			result.debrisSection = BlockPos.containing(e.chunk().getPos().getMinBlockX() + p.x() + p.nx() * 3.7,
					p.floor() + 1, e.chunk().getPos().getMinBlockZ() + p.z() + p.nz() * 3.7);
			result.x = e.chunk().getPos().getMinBlockX() + p.x() + p.nx() * 1.8;
			result.y = p.floor() + 6;
			double height = p.bottom() + p.height() - p.floor();
			if (height > 14) result.y = p.floor() + height * 0.5;
			result.nearDistance = Math.max(16, height * 1.25 - 2.5);
			result.z = e.chunk().getPos().getMinBlockZ() + p.z() + p.nz() * 1.8;
			// An oblique view reads the recess depth and keeps its runout visible alongside it.
			result.nx = p.nx() * 0.94 - p.nz() * 0.342; result.nz = p.nz() * 0.94 + p.nx() * 0.342;
			double best = Double.POSITIVE_INFINITY;
			for (int degrees : new int[] {20, -20, 45, -45, 65, -65}) {
				double angle = Math.toRadians(degrees), nx = p.nx() * Math.cos(angle) - p.nz() * Math.sin(angle),
						nz = p.nz() * Math.cos(angle) + p.nx() * Math.sin(angle);
				double score = 0;
				for (double distance : new double[] {result.nearDistance, 64}) {
					int tx = (int) Math.floor(result.x + nx * distance), tz = (int) Math.floor(result.z + nz * distance);
					double rise = Math.max(0, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz) + 3 - result.y);
					score += rise * (distance == 64 ? 0.3 : 2);
				}
				if (score < best) { best = score; result.nx = nx; result.nz = nz; }
			}
			Microvoxel.LOGGER.info("[cliff-rockfall] selected chunk={} removed={} deposited={} target={} {} {} normal={} {} baseline={}",
					e.chunk().getPos(), e.removed() / 64.0, e.deposited() / 64.0, result.x, result.y, result.z,
					result.nx, result.nz, Boolean.getBoolean("microvoxel.cliffs.rockfalls.baseline"));
			return result;
		}
		Microvoxel.LOGGER.info("[cliff-rockfall] NONE no suitable paired event around {} {}; recording unchanged terrain", centerX, centerZ);
		return null;
	}
}
