package dev.microvoxel.mixin.compat.sodium;

import java.util.Collection;
import dev.microvoxel.client.compat.BrickBuildOutput;
import dev.microvoxel.client.compat.BrickRegionStorage;
import dev.microvoxel.client.compat.BrickRenderRegion;
import dev.microvoxel.client.model.BrickSectionData;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.BuilderTaskOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Commits or clears per-section {@link BrickSectionData} in each {@code RenderRegion} when Sodium uploads build results. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager", remap = false)
public class SodiumRenderRegionManagerMixin {
	@Inject(method = "uploadResults(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;Ljava/util/Collection;)V",
			at = @At("HEAD"))
	private void microvoxel$uploadBrickData(CommandList commandList, RenderRegion region,
			Collection<BuilderTaskOutput> results, CallbackInfo ci) {
		BrickRenderRegion brickRegion = (BrickRenderRegion) region;
		BrickRegionStorage storage = brickRegion.microvoxel$brickStorage();
		for (BuilderTaskOutput output : results) {
			if (!(output instanceof ChunkBuildOutput buildOutput)) {
				continue;
			}
			int sectionIndex = buildOutput.render.getSectionIndex();
			BrickSectionData data = ((BrickBuildOutput) buildOutput).microvoxel$brickData();
			if (data != null) {
				if (storage == null) {
					storage = brickRegion.microvoxel$getOrCreateBrickStorage();
				}
				storage.setSection(sectionIndex, data);
			} else if (storage != null) {
				storage.setSection(sectionIndex, null);
			}
		}
	}
}
