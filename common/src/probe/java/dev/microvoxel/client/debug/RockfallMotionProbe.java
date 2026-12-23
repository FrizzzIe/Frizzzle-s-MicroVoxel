package dev.microvoxel.client.debug;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.client.RockfallRenderer;
import dev.microvoxel.sim.rockfall.RockfallRuntime;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/** Full GPU/network/terrain regression in an isolated development save, excluded from release jars. */
final class RockfallMotionProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.rockfall.test");
	private static final int COUNT = 8192;
	private static int phase, ticks;
	private static BlockPos base;
	private static UUID player;
	private static long volume, obstructedVolume, topVolume, firstDraw, topDraw;
	private static CompletableFuture<?> pending;
	private RockfallMotionProbe() { }
	static void tick(Minecraft mc) {
		if (!ENABLED || phase == 9 || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
		mc.options.pauseOnLostFocus = false; mc.options.hideGui = true;
		if (mc.screen != null) mc.setScreen(null);
		if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
		try {
			if (pending != null) { if (!pending.isDone()) return; pending.join(); pending = null; }
			if (++ticks > 650) throw new AssertionError("Rockfall probe timed out at phase " + phase);
			switch (phase) {
				case 0 -> {
					if (ticks < 60) return;
					base = new BlockPos((mc.player.getBlockX() & ~63) + 32, mc.level.getMaxBuildHeight() - 50, (mc.player.getBlockZ() & ~63) + 32); player = mc.player.getUUID();
					move(1, task(mc, level -> {
						level.setDayTime(6000); level.setWeatherParameters(0, 6000, false, false); build(level);
						var p = level.getServer().getPlayerList().getPlayer(player); p.setGameMode(GameType.SPECTATOR);
						p.teleportTo(level, base.getX() + 17, base.getY() + 18, base.getZ() + 29, 150, 5);
						volume = volume(level); require(RockfallRuntime.inFlight(level) == 0, "saved debris at initial scene");
					}));
				}
				case 1 -> {
					if (ticks < 70) return;
					shot(mc, "before"); firstDraw = RockfallRenderer.drawCount();
					move(2, task(mc, level -> {
						BlockPos anchor = base.offset(0, 18, 1);
						level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),
								"microvoxel rockfall at " + anchor.getX() + " " + anchor.getY() + " " + anchor.getZ() + " south " + COUNT);
						require(RockfallRuntime.busy(level), "rockfall command did not start the preview");
					}));
				}
				case 2 -> {
					if (Boolean.getBoolean("microvoxel.rockfall.capture") && ticks <= 240) shot(mc, "frame-%04d".formatted(ticks - 1));
					if (ticks == 42 || ticks == 84) shot(mc, "motion-" + ticks);
					if (ticks < 320) return;
					move(3, task(mc, level -> {
						require(!RockfallRuntime.busy(level) && RockfallRuntime.inFlight(level) == 0, "stones did not settle");
						require(volume(level) == volume, "settling changed stone volume");
					}));
				}
				case 3 -> {
					if (ticks < 20) return;
					require(!RockfallRenderer.failed() && RockfallRenderer.drawCount() > firstDraw + 20, "GPU instanced draw missing");
					require(RockfallRenderer.lastBatchSize() == COUNT, "large event parts did not assemble on the client");
					shot(mc, "after");
					move(4, task(mc, level -> {
						build(level); RockfallRuntime.start(level, base.offset(0, 18, 1), Direction.SOUTH, COUNT, message -> {});
					}));
				}
				case 4 -> {
					if (ticks < 25) return;
					move(5, task(mc, level -> {
						require(RockfallRuntime.inFlight(level) > 0, "obstruction test has no in-flight stones");
						for (int z = 2; z <= 6; z++) for (int x = -6; x <= 6; x++) level.setBlockAndUpdate(base.offset(x, 1, z), Blocks.BASALT.defaultBlockState());
						obstructedVolume = volume(level) + RockfallRuntime.inFlight(level);
					}));
				}
				case 5 -> {
					if (ticks < 310) return;
					move(6, task(mc, level -> {
						require(!RockfallRuntime.busy(level) && RockfallRuntime.inFlight(level) == 0, "obstructed debris lost or stuck");
						require(volume(level) == obstructedVolume, "obstructed recovery changed volume");
						for (int z = 2; z <= 6; z++) for (int x = -6; x <= 6; x++) require(level.getBlockState(base.offset(x, 1, z)).is(Blocks.BASALT), "placed block overwritten");
						build(level); RockfallRuntime.start(level, base.offset(0, 18, 1), Direction.SOUTH, COUNT, message -> {});
					}));
				}
				case 6 -> {
					if (ticks < 25) return;
					move(7, task(mc, level -> {
						require(RockfallRuntime.inFlight(level) > 0, "stop test has no in-flight stones");
						RockfallRuntime.stop(level.getServer());
						require(RockfallRuntime.inFlight(level) == 0 && volume(level) == volume, "server stop lost debris");
					}));
				}
				case 7 -> {
					topDraw = RockfallRenderer.drawCount();
					move(8, task(mc, level -> {
						buildTop(level); topVolume = volume(level);
						var p = level.getServer().getPlayerList().getPlayer(player);
						p.teleportTo(level, base.getX() + 17, base.getY() + 30, base.getZ() + 29, 150, 20);
						BlockPos anchor = base.offset(0, 28, 0);
						level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),
								"microvoxel rockfall at " + anchor.getX() + " " + anchor.getY() + " " + anchor.getZ() + " up " + COUNT);
						require(RockfallRuntime.busy(level), "top rockfall command did not start");
					}));
				}
				case 8 -> {
					if (ticks == 84) shot(mc, "top-motion");
					if (ticks < 320) return;
					move(10, task(mc, level -> {
						require(!RockfallRuntime.busy(level) && RockfallRuntime.inFlight(level) == 0, "top stones did not settle");
						require(volume(level) == topVolume, "top settling changed stone volume");
					}));
				}
				case 10 -> {
					require(!RockfallRenderer.failed() && RockfallRenderer.lastBatchSize() == COUNT && RockfallRenderer.drawCount() > topDraw + 64, "top GPU event incomplete");
					Microvoxel.LOGGER.info("[rockfall-probe] PASS: GPU draws={}, {} side and top stones conserved, blocked landing recovered without overwriting, stop conserved volume={}", RockfallRenderer.drawCount() - firstDraw, COUNT, volume);
					phase = 9; mc.stop();
				}
			}
		} catch (RuntimeException | AssertionError error) { phase = 9; Microvoxel.LOGGER.error("[rockfall-probe] FAIL", error); mc.stop(); }
	}
	private static void build(ServerLevel level) {
		clear(level);
		for (int y = 1; y <= 32; y++) for (int z = -1; z <= 1; z++) for (int x = -12; x <= 12; x++) level.setBlockAndUpdate(base.offset(x, y, z), Blocks.STONE.defaultBlockState());
	}
	private static void buildTop(ServerLevel level) {
		clear(level);
		for (int z = -12; z <= 12; z++) for (int x = -12; x <= 12; x++) level.setBlockAndUpdate(base.offset(x, 28, z), Blocks.STONE.defaultBlockState());
	}
	private static void clear(ServerLevel level) {
		for (int y = 1; y <= 34; y++) for (int z = -20; z <= 20; z++) for (int x = -20; x <= 20; x++) level.setBlockAndUpdate(base.offset(x, y, z), Blocks.AIR.defaultBlockState());
		for (int z = -20; z <= 20; z++) for (int x = -20; x <= 20; x++) level.setBlockAndUpdate(base.offset(x, 0, z), Blocks.STONE.defaultBlockState());
	}
	private static long volume(ServerLevel level) {
		long count = 0;
		for (int y = 0; y <= 34; y++) for (int z = -20; z <= 20; z++) for (int x = -20; x <= 20; x++) {
			BlockPos pos = base.offset(x, y, z); var state = level.getBlockState(pos);
			count += state.isAir() ? 0 : state.getBlock() instanceof TerrainCarrierBlock ? Long.bitCount(TerrainStorage.mask(level, pos)) : 64;
		}
		return count;
	}
	private static CompletableFuture<?> task(Minecraft mc, Consumer<ServerLevel> action) {
		return mc.getSingleplayerServer().submit(() -> { action.accept(mc.getSingleplayerServer().overworld()); return null; });
	}
	private static void move(int next, CompletableFuture<?> future) { phase = next; ticks = 0; pending = future; }
	private static void shot(Minecraft mc, String name) { Screenshot.grab(mc.gameDirectory, "rockfall-" + name + ".png", mc.getMainRenderTarget(), message -> Microvoxel.LOGGER.info("[rockfall-probe] {}", message.getString())); }
	private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
