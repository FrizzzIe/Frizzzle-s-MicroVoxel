package dev.microvoxel.client.debug;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.cliff.CliffGeology;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Explicit opt-in development fixture. Run only in a disposable save: it builds four walls above the terrain. */
final class CliffGalleryProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.cliffs.gallery");
	private static final int WIDTH = 64, HEIGHT = 40, Y = 200, SPACING = 112;
	private static final BlockState[] MATERIALS = { Blocks.SANDSTONE.defaultBlockState(), Blocks.GRANITE.defaultBlockState(),
			Blocks.CALCITE.defaultBlockState(), Blocks.BASALT.defaultBlockState() };
	private static CompletableFuture<?> pending;
	private static int ticks, shot = -1;
	private static boolean placed, done;

	private CliffGalleryProbe() { }

	static void tick(Minecraft minecraft) {
		if (!ENABLED || done || minecraft.player == null || minecraft.getSingleplayerServer() == null) return;
		minecraft.options.pauseOnLostFocus = false;
		minecraft.options.hideGui = true;
		if (minecraft.screen != null) minecraft.setScreen(null);
		minecraft.options.keyUp.setDown(false); minecraft.options.keyDown.setDown(false);
		minecraft.options.keyLeft.setDown(false); minecraft.options.keyRight.setDown(false);
		minecraft.options.keyJump.setDown(false); minecraft.options.keyShift.setDown(false);
		var server = minecraft.getSingleplayerServer();
		if (pending != null) {
			if (!pending.isDone()) return;
			pending.join(); pending = null;
		}
		if (!placed) {
			placed = true;
			dev.microvoxel.client.model.RockTextureProbe.validate(minecraft);
			pending = server.submit(() -> {
				command(minecraft, "gamemode spectator @a");
				command(minecraft, "time set 3500");
				command(minecraft, "weather clear");
				command(minecraft, "gamerule doDaylightCycle false");
				command(minecraft, "gamerule doWeatherCycle false");
				build(server.overworld());
				return null;
			});
			return;
		}
		if (shot < 0 || ticks == 300) {
			if (++shot == 8) {
				Microvoxel.LOGGER.info("[cliff-gallery] PASS four families, same 64 x 40 wall, far and near views");
				done = true; minecraft.stop(); return;
			}
			ticks = 0;
			boolean near = (shot & 1) != 0;
			int origin = (shot / 2) * SPACING;
			pending = server.submit(() -> {
				command(minecraft, String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f %.2f 0", near ? 12.0 : 64.0,
						Y + HEIGHT * 0.5 - 1.62, origin + (near ? 30.0 : 24.0), near ? 90.0 : 82.875));
				return null;
			});
			return;
		}
		if (++ticks == 280) {
			String name = "cliff-" + CliffGeology.Kind.values()[shot / 2].name().toLowerCase(Locale.ROOT)
					+ ((shot & 1) == 0 ? "-far.png" : "-near.png");
			Microvoxel.LOGGER.info("[cliff-gallery] capture {} player={} {} {} yaw={} pitch={}", name,
					minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(), minecraft.player.getYRot(), minecraft.player.getXRot());
			Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(),
					message -> Microvoxel.LOGGER.info("[cliff-gallery] {}", message.getString()));
		}
	}

	private static void build(ServerLevel level) {
		var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		for (CliffGeology.Kind kind : CliffGeology.Kind.values()) {
			int origin = kind.ordinal() * SPACING, partial = 0, solid = 0;
			CliffRelief relief = new CliffRelief(42, kind);
			// Preload every fixture chunk so TerrainEdits can publish the same masks gameplay uses.
			for (int cx = -1; cx <= 0; cx++) for (int cz = origin >> 4; cz <= (origin + WIDTH - 1) >> 4; cz++) {
				TerrainStorage.beginBatch(level.getChunk(cx, cz));
			}
			try {
				for (int x = -5; x <= 0; x++) for (int y = Y; y < Y + HEIGHT; y++) for (int z = 0; z < WIDTH; z++) {
					double[] samples = new double[8];
					for (int bit = 0; bit < 8; bit++) samples[bit] = -(x + ((bit & 1) == 0 ? 0.25 : 0.75));
					long mask = relief.mask(samples, 0, x, y, z, 4, 4, 4, 4);
					if (mask == 0) continue;
					if (!TerrainEdits.set(level, pos.set(x, y, origin + z), MATERIALS[kind.ordinal()], mask)) {
						throw new IllegalStateException("Gallery placement failed at " + pos);
					}
					if (mask == QuarterMask.FULL) solid++; else partial++;
				}
			} finally {
				for (int cx = -1; cx <= 0; cx++) for (int cz = origin >> 4; cz <= (origin + WIDTH - 1) >> 4; cz++) {
					TerrainStorage.endBatch(level.getChunk(cx, cz));
				}
			}
			if (partial < 100) throw new IllegalStateException("No readable quarter geometry for " + kind);
			Microvoxel.LOGGER.info("[cliff-gallery] built {} solid={} partial={}", kind, solid, partial);
		}
	}

	private static void command(Minecraft minecraft, String command) {
		var server = minecraft.getSingleplayerServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
	}
}
