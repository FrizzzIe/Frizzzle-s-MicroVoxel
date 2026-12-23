package dev.microvoxel.client.debug;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.shots=<x,z,height above ground,yaw,pitch;...>}: once in a
 * singleplayer world, flies to each viewpoint, saves a screenshot and then quits the game.
 *
 * <p>A height under the ground is a viewpoint in a cave: the place near x and z and at least that far down
 * from which the most ground that is finer than blocks is to be seen that way, standing on the floor.
 *
 * <p>{@code -Dmicrovoxel.shots.commands=<file>} names a file of commands that are run once the picture of a viewpoint
 * has been taken, so that the next shows what came of them. Each line is the number of a viewpoint, from
 * nought, and a command.
 */
public final class ScreenshotProbe {
	private static final String PROPERTY = "microvoxel.shots";
	private static final int LOAD_TICKS = 80;
	private static final boolean FRAME_SAMPLES = Boolean.getBoolean("microvoxel.model.test");
	private static final int SETTLE_TICKS = Math.max(240, Integer.getInteger("microvoxel.shots.settleTicks", 240));
	private static final ScreenshotProbe INSTANCE = System.getProperty(PROPERTY) == null ? null : new ScreenshotProbe(System.getProperty(PROPERTY));

	private record Shot(int x, int z, int height, float yaw, float pitch) {
	}

	private final List<Shot> shots = new ArrayList<>();
	/** What is done once the picture of a viewpoint has been taken, by the number of the viewpoint. */
	private final Map<Integer, List<String>> after = new HashMap<>();
	private int shot = -1;
	private int ticks;
	private boolean positioning;
	private volatile boolean cameraReady;
	private static int startupTicks;

	private ScreenshotProbe(String spec) {
		for (String part : spec.split(";")) {
			String[] fields = part.trim().split(",");
			shots.add(new Shot(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
					Float.parseFloat(fields[3]), Float.parseFloat(fields[4])));
		}
		String commands = System.getProperty(PROPERTY + ".commands");
		if (commands != null) {
			try {
				for (String line : Files.readAllLines(Path.of(commands))) {
					String[] fields = line.trim().split("\s+", 2);
					if (fields.length == 2 && !line.startsWith("#")) {
						after.computeIfAbsent(Integer.parseInt(fields[0]), number -> new ArrayList<>()).add(fields[1]);
					}
				}
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
	}

	/** To be called by the loader at the end of every client tick. */
	public static void onClientTick(Minecraft minecraft) {
		if (INSTANCE != null && minecraft.player == null && ++startupTicks == 240 && minecraft.screen != null) {
			Microvoxel.LOGGER.info("[shots] waiting at {}", minecraft.screen.getClass().getName());
			Screenshot.grab(minecraft.gameDirectory, "microvoxel-shot-startup.png", minecraft.getMainRenderTarget(), message -> Microvoxel.LOGGER.info("[shots] {}", message.getString()));
		}
		if (Boolean.getBoolean("microvoxel.startup.test") && minecraft.getOverlay() == null && minecraft.screen instanceof TitleScreen) {
			// What the block states cost by the time the game can be played.
			System.gc();
			Runtime runtime = Runtime.getRuntime();
			Microvoxel.LOGGER.info("[startup] {} block states, {} MB of heap in use at the title screen, {} s after the JVM started",
					Block.BLOCK_STATE_REGISTRY.size(), (runtime.totalMemory() - runtime.freeMemory()) >> 20,
					ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
			minecraft.stop();
			return;
		}
		VoxyBoundaryProbe.tick(minecraft);
		VoxySeamMotionProbe.tick(minecraft);
		TerrainSnowModelProbe.tick(minecraft);
		FrozenTerrainModelProbe.tick(minecraft);
		SidecarClientProbe.tick(minecraft);
		SidecarPlantClientProbe.tick(minecraft);
		SidecarInteractionProbe.tick(minecraft);
		SettingsProbe.tick(minecraft);
		CliffGalleryProbe.tick(minecraft);
		CliffNaturalProbe.tick(minecraft);
		PostureProbe.tick(minecraft);
		RockfallMotionProbe.tick(minecraft);
		WaterPassageProbe.tick(minecraft);
		SectionArrivalProbe.tick(minecraft);
		if (INSTANCE != null) {
			INSTANCE.tick(minecraft);
		}
	}

	private void tick(Minecraft minecraft) {
		IntegratedServer server = minecraft.getSingleplayerServer();
		if (minecraft.player == null || server == null || shot >= shots.size()) {
			return;
		}
		if (minecraft.screen != null) {
			// A pause menu (the window lost focus while loading) would freeze the integrated server.
			minecraft.setScreen(null);
		}
		if (shot < 0) {
			minecraft.options.hideGui = true;
			minecraft.options.pauseOnLostFocus = false;
			run(server, "gamemode spectator @a");
			run(server, "time set noon");
			run(server, "weather clear");
			run(server, "gamerule doDaylightCycle false");
			run(server, "effect give @a minecraft:night_vision infinite 0 true");
			next(server);
			return;
		}
		ticks++;
		if (FRAME_SAMPLES && ticks >= LOAD_TICKS + Math.max(80, SETTLE_TICKS - 600)
				&& ticks < LOAD_TICKS + SETTLE_TICKS && ticks % 20 == 0) {
			Microvoxel.LOGGER.info("[frame-sample] shot={} culling={} fps={} frameNs={} sections={}",
					shot, DevFlags.FACE_CULLING, minecraft.getFps(), minecraft.getFrameTimeNs(), minecraft.levelRenderer.getSectionStatistics());
		}
		Shot current = shots.get(shot);
		if (positioning && !cameraReady && ticks >= LOAD_TICKS) { ticks = LOAD_TICKS; return; }
		if (ticks == LOAD_TICKS && !positioning) {
			positioning = true;
			server.execute(() -> {
				// A distant fresh chunk may take longer than LOAD_TICKS. Do not let
				// a failed heightmap command leave the camera at the initial y=250,
				// and begin the render settling interval only after positioning.
				ServerLevel level = server.overworld();
				level.getChunkAt(new BlockPos(current.x, level.getSeaLevel(), current.z));
				if (!Boolean.getBoolean("microvoxel.shots.absolute") && current.height < 0) underground(server, current, shot);
				else {
					int y = Boolean.getBoolean("microvoxel.shots.absolute") ? current.height
							: level.getHeight(Heightmap.Types.MOTION_BLOCKING, current.x, current.z) + current.height;
					result(server, String.format(Locale.ROOT, "tp @a %d %d %d %.1f %.1f", current.x, y, current.z, current.yaw, current.pitch));
					Microvoxel.LOGGER.info("[shots] camera {} at {},{},{}", shot, current.x, y, current.z);
				}
				cameraReady = true;
			});
		} else if (ticks == LOAD_TICKS + SETTLE_TICKS) {
			String name = "microvoxel-" + (MicrovoxelConfig.terrain().superSmooth() ? "smooth" : "steps") + "-" + shot + ".png";
			Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> Microvoxel.LOGGER.info("[shots] {}", message.getString()));
		} else if (ticks == LOAD_TICKS + SETTLE_TICKS + 10) {
			for (String command : after.getOrDefault(shot, List.of())) {
				// Not as the others are, so that what it says of how it went is in the log.
				server.execute(() -> Microvoxel.LOGGER.info("[shots] {} came to {}", command, result(server, command)));
			}
		} else if (ticks == LOAD_TICKS + SETTLE_TICKS + 20) {
			next(server);
		}
	}

	private void next(IntegratedServer server) {
		shot++;
		ticks = 0;
		positioning = false;
		cameraReady = false;
		if (shot < shots.size()) {
			Shot upcoming = shots.get(shot);
			run(server, String.format(Locale.ROOT, "tp @a %d 250 %d", upcoming.x, upcoming.z));
		} else {
			Minecraft.getInstance().stop();
		}
	}

	/** Stands the players in a cave near a viewpoint, to look the way it says. */
	private static void underground(IntegratedServer server, Shot shot, int number) {
		ServerLevel level = server.overworld();
		double yaw = Math.toRadians(shot.yaw), pitch = Math.toRadians(shot.pitch);
		// Half a block along the line of sight.
		double stepX = -Math.sin(yaw) * Math.cos(pitch) / 2, stepY = -Math.sin(pitch) / 2, stepZ = Math.cos(yaw) * Math.cos(pitch) / 2;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos best = null;
		int most = -1, clear = 0;
		for (int x = shot.x - 16; x <= shot.x + 16; x += 2) {
			for (int z = shot.z - 16; z <= shot.z + 16; z += 2) {
				for (int y = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) + shot.height; y > level.getMinBuildHeight() + 8; y--) {
					if (!level.getBlockState(pos.set(x, y, z)).isAir() || !level.getBlockState(pos.set(x, y + 1, z)).isAir()
							|| level.getBlockState(pos.set(x, y - 1, z)).isAir()) {
						continue;
					}
					int run = 0;
					while (run < 32 && level.getBlockState(pos.set(x + 0.5 + stepX * run, y + 1.62 + stepY * run, z + 0.5 + stepZ * run)).isAir()) {
						run++;
					}
					if (run < 14) {
						continue;
					}
					// What there is of such ground some way ahead.
					int fine = 0;
					for (BlockPos near : BlockPos.betweenClosed(BlockPos.containing(x + stepX * 12 - 5, y + stepY * 12 - 2, z + stepZ * 12 - 5),
							BlockPos.containing(x + stepX * 12 + 5, y + stepY * 12 + 4, z + stepZ * 12 + 5))) {
						if (level.getBlockState(near).getBlock() instanceof TerrainCarrierBlock && TerrainStorage.mask(level, near) != QuarterMask.FULL) {
							fine++;
						}
					}
					if (fine > most) {
						most = fine;
						clear = run;
						best = new BlockPos(x, y, z);
					}
				}
			}
		}
		if (best == null) {
			Microvoxel.LOGGER.warn("[shots] no cave near {} {} for shot {}", shot.x, shot.z, number);
			return;
		}
		Microvoxel.LOGGER.info("[shots] shot {} is from {} {} {}, with {} blocks clear ahead and {} blocks of fine ground there", number, best.getX(),
				best.getY(), best.getZ(), clear / 2, most);
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), String.format(Locale.ROOT,
				"tp @a %.2f %d %.2f %.1f %.1f", best.getX() + 0.5, best.getY(), best.getZ() + 0.5, shot.yaw, shot.pitch));
	}

	private static int result(IntegratedServer server, String command) {
		int[] result = { 0 };
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withCallback((success, value) -> result[0] += value), command);
		return result[0];
	}

	private static void run(IntegratedServer server, String command) {
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
	}
}
