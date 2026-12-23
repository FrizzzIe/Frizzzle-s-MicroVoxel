package dev.microvoxel.client.debug;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantGround;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Natural vegetation in a fresh world, with real client/server and render-worker views. */
public final class SidecarPlantClientProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.sidecar.plantTest");
	private static boolean done;
	private static CompletableFuture<Integer> comparison;
	private record Plant(BlockPos pos, BlockState state, Vec3 offset) {}

	private SidecarPlantClientProbe() {}

	public static void tick(Minecraft minecraft) {
		if (!ENABLED || done || !SidecarClientProbe.complete() || minecraft.level == null || minecraft.player == null || minecraft.getSingleplayerServer() == null) return;
		if (comparison != null) {
			if (comparison.isDone()) {
				Microvoxel.LOGGER.info("[sidecar-plant-client-probe] PASS naturalPlants={} nativeSoilSurvival=true immutableWorkerOffsets=true immutableWorkerOutlines=true", comparison.join());
				done = true;
			}
			return;
		}
		List<Plant> plants = new ArrayList<>();
		var regions = new HashMap<SectionPos, RenderChunkRegion>();
		var regionCache = new RenderRegionCache();
		int cx = minecraft.player.getBlockX() >> 4, cz = minecraft.player.getBlockZ() >> 4;
		for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) {
			var chunk = minecraft.level.getChunkSource().getChunk(x, z, false);
			if (chunk == null) continue;
			for (int section = 0; section < chunk.getSectionsCount(); section++) {
				var palette = chunk.getSection(section);
				if (palette.hasOnlyAir()) continue;
				for (int index = 0; index < 4096; index++) {
					BlockState state = palette.getBlockState(index & 15, index >> 8, (index >> 4) & 15);
					if (!OctantGround.isPlant(state)) continue;
					BlockPos pos = new BlockPos(chunk.getPos().getBlockX(index & 15), chunk.getSectionYFromSectionIndex(section) * 16 + (index >> 8), chunk.getPos().getBlockZ((index >> 4) & 15));
					if (!OctantGround.hasCutSupport(state, minecraft.level, pos)) continue;
					Vec3 offset = state.getOffset(minecraft.level, pos);
					var region = regions.computeIfAbsent(SectionPos.of(pos), key -> regionCache.createRegion(minecraft.level, key));
					if (region == null || !offset.equals(state.getOffset(region, pos)) || !state.getShape(region, pos).toAabbs().equals(state.getShape(minecraft.level, pos).toAabbs())) throw new AssertionError("Worker vegetation geometry differs at " + pos);
					plants.add(new Plant(pos, state, offset));
				}
			}
		}
		if (plants.isEmpty()) throw new AssertionError("Fresh scene has no natural vegetation on sidecar terrain");
		var dimension = minecraft.level.dimension();
		var server = minecraft.getSingleplayerServer();
		List<Plant> captured = List.copyOf(plants);
		comparison = server.submit(() -> {
			var level = server.getLevel(dimension);
			for (Plant plant : captured) {
				if (level.getBlockState(plant.pos) != plant.state || !plant.offset.equals(plant.state.getOffset(level, plant.pos)) || !plant.state.canSurvive(level, plant.pos)) throw new AssertionError("Natural vegetation has no matching authority/support at " + plant.pos);
			}
			return captured.size();
		});
	}
}
