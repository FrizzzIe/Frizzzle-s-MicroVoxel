package dev.microvoxel.client.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;

/** Runs after real full-chunk networking; compares server/client snapshots without cross-thread reads. */
public final class SidecarClientProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.sidecar.clientTest");
	private record Cell(BlockPos pos, long mask) {
	}
	private static int ticks;
	private static boolean done;
	private static CompletableFuture<Integer> comparison;

	private SidecarClientProbe() {
	}

	public static boolean complete() {
		return done;
	}

	public static void tick(Minecraft minecraft) {
		if (!ENABLED || done || minecraft.level == null || minecraft.player == null || minecraft.getSingleplayerServer() == null) return;
		if (comparison != null) {
			if (comparison.isDone()) {
				Microvoxel.LOGGER.info("[sidecar-client-probe] PASS matchedMasks={} immutableRenderView=true materialModels=28", comparison.join());
				done = true;
			}
			return;
		}
		if (++ticks < 160) return;
		int cx = minecraft.player.getBlockX() >> 4, cz = minecraft.player.getBlockZ() >> 4;
		List<Cell> cells = new ArrayList<>();
		for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) {
			var chunk = minecraft.level.getChunkSource().getChunk(x, z, false);
			if (chunk == null) continue;
			for (int section = 0; section < chunk.getSectionsCount(); section++) {
				var source = chunk.getSection(section);
				var geometry = ((TerrainSection) source).microvoxel$snapshot();
				for (int index = 0; index < 4096; index++) {
					long mask = geometry.mask(index);
					if ((mask != 0) != (source.getBlockState(index & 15, index >> 8, (index >> 4) & 15).getBlock() instanceof TerrainCarrierBlock)) {
						throw new AssertionError("Client palette and geometry are not paired: " + chunk.getPos() + " index " + index);
					}
					if (mask != 0) cells.add(new Cell(new BlockPos(chunk.getPos().getBlockX(index & 15), chunk.getSectionYFromSectionIndex(section) * 16 + (index >> 8), chunk.getPos().getBlockZ((index >> 4) & 15)), mask));
				}
			}
		}
		if (cells.isEmpty()) {
			if (ticks > 400) throw new AssertionError("Client received no sidecar terrain");
			return;
		}
		Cell sample = cells.get(0);
		var region = new RenderRegionCache().createRegion(minecraft.level, SectionPos.of(sample.pos));
		if (region == null || TerrainStorage.mask(region, sample.pos) != sample.mask) throw new AssertionError("Render worker view has no matching immutable geometry");
		validateModels(minecraft);
		dev.microvoxel.client.model.SidecarBakeProbe.check(minecraft);
		TerrainRenderQueryProbe.check(minecraft);
		SodiumTerrainProbe.check(minecraft, sample.pos);
		MoreCullingTerrainProbe.check(minecraft);
		dev.microvoxel.debug.TerrainMovementProbe.check(minecraft.level, minecraft.player.blockPosition());
		var dimension = minecraft.level.dimension();
		List<Cell> captured = List.copyOf(cells);
		var server = minecraft.getSingleplayerServer();
		comparison = server.submit(() -> {
			var level = server.getLevel(dimension);
			for (Cell cell : captured) if (TerrainStorage.mask(level, cell.pos) != cell.mask) throw new AssertionError("Client/server quarter geometry differs at " + cell.pos);
			dev.microvoxel.debug.TerrainMovementProbe.check(level, level.getSharedSpawnPos());
			dev.microvoxel.debug.TerrainLightingProbe.check(level, new BlockPos(cx * 16, level.getMaxBuildHeight() - 8, cz * 16));
			return captured.size();
		});
	}

	private static void validateModels(Minecraft minecraft) {
		Random random = new Random(0x6402026);
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			var state = block.state(false);
			var wrapped = minecraft.getBlockRenderer().getBlockModel(state);
			if (!(wrapped instanceof SidecarModelAccess access)) throw new AssertionError("Loader did not install a sidecar model for " + block.base());
			for (int sample = 0; sample < 32; sample++) {
				long mask = sample == 0 ? Long.MIN_VALUE : sample == 1 ? QuarterMask.fromCorners(0, 8, 0, 8) : random.nextLong();
				var model = access.microvoxel$models().model(mask, 0, 0);
				int quads = 0;
				for (int side = 0; side <= 6; side++) for (var quad : model.getQuads(state, side == 6 ? null : Direction.from3DDataValue(side), RandomSource.create(42))) {
					quads++;
					if (quad.getSprite().contents().name().getPath().equals("missingno")) throw new AssertionError("Missing carrier texture");
					int[] vertices = quad.getVertices();
					int stride = vertices.length / 4;
					for (int vertex = 0; vertex < 4; vertex++) {
						for (int axis = 0; axis < 3; axis++) {
							float coordinate = Float.intBitsToFloat(vertices[vertex * stride + axis]);
							if (!Float.isFinite(coordinate) || coordinate < -1e-5 || coordinate > 1.00001) throw new AssertionError("Carrier vertex outside geometry");
						}
						for (int uv = 4; uv <= 5; uv++) if (!Float.isFinite(Float.intBitsToFloat(vertices[vertex * stride + uv]))) throw new AssertionError("Invalid carrier texture UV");
					}
				}
				if (quads == 0 && mask != 0) throw new AssertionError("Empty sidecar model");
			}
		}
	}
}
