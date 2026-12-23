package dev.microvoxel.mixin.compat.sodium;

import java.util.List;
import dev.microvoxel.client.compat.SodiumTerrainContext;
import dev.microvoxel.client.compat.SodiumTerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext", remap = false)
public class SodiumChunkRenderContextMixin implements SodiumTerrainContext {
	@Unique private TerrainSectionSnapshot[] microvoxel$terrain;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void microvoxel$capture(SectionPos origin, ClonedChunkSection[] clones, BoundingBox volume, List<?> renderers, CallbackInfo ci) {
		microvoxel$terrain = new TerrainSectionSnapshot[clones.length];
		for (int index = 0; index < clones.length; index++) {
			microvoxel$terrain[index] = clones[index] == null ? TerrainSectionSnapshot.EMPTY : ((SodiumTerrainSection) clones[index]).microvoxel$terrainSnapshot();
		}
	}

	@Override public TerrainSectionSnapshot microvoxel$terrainSection(int index) { return microvoxel$terrain[index]; }
}
