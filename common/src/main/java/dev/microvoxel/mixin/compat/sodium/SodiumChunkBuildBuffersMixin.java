package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.ShadowSplitBuffers;
import dev.microvoxel.client.compat.ShadowSplitBuilder;
import dev.microvoxel.client.compat.SodiumShadowSplit;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.config.DevFlags;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.BakedChunkModelBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gives the solid and cutout passes their split, and puts it in their meshes, see {@link SodiumShadowSplit}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers", remap = false)
public class SodiumChunkBuildBuffersMixin implements ShadowSplitBuffers {
	@Shadow @Final private Reference2ReferenceOpenHashMap<TerrainRenderPass, BakedChunkModelBuilder> builders;
	@Shadow @Final private ChunkVertexType vertexType;
	@Unique private final SodiumShadowSplit.Build microvoxel$build = new SodiumShadowSplit.Build();
	@Unique private final dev.microvoxel.client.compat.SodiumDirectMesher microvoxel$directMesher = new dev.microvoxel.client.compat.SodiumDirectMesher();

	@Override
	public SodiumShadowSplit.Build microvoxel$build() {
		return microvoxel$build;
	}

	@Override
	public dev.microvoxel.client.compat.SodiumDirectMesher microvoxel$directMesher() {
		return microvoxel$directMesher;
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$split(CallbackInfo ci) {
		DarkTerrain.zeroRebuildHalfLod(DevFlags.ZERO_REBUILD_LOD && DevFlags.DIRECT_MESHER);
		((ShadowSplitBuilder) builders.get(DefaultTerrainRenderPasses.SOLID)).microvoxel$split(vertexType, true);
		((ShadowSplitBuilder) builders.get(DefaultTerrainRenderPasses.CUTOUT)).microvoxel$split(vertexType, false);
	}

	@Inject(method = "createMesh", at = @At("HEAD"), cancellable = true)
	private void microvoxel$createMesh(TerrainRenderPass pass, int visibleSlices, boolean forceUnassigned, boolean sliceReordering,
			CallbackInfoReturnable<BuiltSectionMeshParts> cir) {
		if (!sliceReordering || pass.isTranslucent()) return;
		BakedChunkModelBuilder builder = builders.get(pass);
		if (builder != null && ((ShadowSplitBuilder) builder).microvoxel$split()) {
			cir.setReturnValue(SodiumShadowSplit.createMesh(builder, vertexType, visibleSlices));
		}
	}
}
