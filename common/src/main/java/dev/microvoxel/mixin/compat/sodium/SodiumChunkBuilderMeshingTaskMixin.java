package dev.microvoxel.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.client.compat.BrickBuildOutput;
import dev.microvoxel.client.compat.DarkTerrainSlice;
import dev.microvoxel.client.compat.ShadowSplitBuffers;
import dev.microvoxel.client.compat.SodiumDirectMesher;
import dev.microvoxel.client.compat.SodiumShadowSplit;
import dev.microvoxel.client.model.BrickSectionData;
import dev.microvoxel.client.model.CarrierVisGraph;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.BakedChunkModelBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderCache;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionInfo;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.util.task.CancellationToken;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Integrates Sodium Section-Native Direct Meshing ({@link SodiumDirectMesher}), contiguous tier-grouped
 * {@link SodiumShadowSplit}, and directed airtight {@link CarrierVisGraph} culling inside Sodium's meshing task.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask", remap = false)
public class SodiumChunkBuilderMeshingTaskMixin {
	@Shadow @Final private ChunkRenderContext renderContext;

	@Unique private static final String EXECUTE = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;"
			+ "Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;";
	@Unique private static final String RENDER_MODEL = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/BlockRenderer;renderModel";
	@Unique private static final String PREPARE = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/BlockRenderer;prepare("
			+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildBuffers;"
			+ "Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;"
			+ "Lnet/caffeinemc/mods/sodium/client/render/chunk/translucent_sorting/TranslucentGeometryCollector;)V";

	@Inject(method = EXECUTE, at = @At(value = "INVOKE", target = PREPARE, shift = At.Shift.AFTER))
	private void microvoxel$begin(ChunkBuildContext context, CancellationToken cancellation, CallbackInfoReturnable<ChunkBuildOutput> cir) {
		ChunkBuildBuffers buffers = context.buffers;
		BlockRenderCache cache = context.cache;
		SectionPos origin = renderContext.getOrigin();
		ShadowSplitBuffers splitBuffers = (ShadowSplitBuffers) buffers;
		splitBuffers.microvoxel$build().begin(microvoxel$solid(buffers), microvoxel$cutout(buffers));
		splitBuffers.microvoxel$directMesher().begin(cache.getWorldSlice(),
				((SodiumBlockRenderCacheAccessor) (Object) cache).microvoxel$lightDataCache(),
				buffers, origin.minBlockX(), origin.minBlockY(), origin.minBlockZ(),
				LocalSectionIndex.pack(origin.x(), origin.y(), origin.z()));
	}

	@WrapOperation(method = EXECUTE, at = @At(value = "INVOKE", target = RENDER_MODEL))
	private void microvoxel$renderOrDirectEmit(BlockRenderer renderer,
			//? if >=1.21.5 {
			/*net.minecraft.client.renderer.block.model.BlockStateModel model,
			*///?} else {
			net.minecraft.client.resources.model.BakedModel model,
			//?}
			BlockState state, BlockPos pos, BlockPos modelOffset, Operation<Void> original,
			@Local ChunkBuildBuffers buffers, @Local LevelSlice slice, @Local VisGraph visGraph) {
		// The split routes are restored to OWN after each carrier. Ordinary blocks need no bookkeeping.
		if (!(state.getBlock() instanceof TerrainCarrierBlock)) {
			original.call(renderer, model, state, pos, modelOffset);
			return;
		}
		BakedChunkModelBuilder solid = microvoxel$solid(buffers);
		BakedChunkModelBuilder cutout = microvoxel$cutout(buffers);
		ShadowSplitBuffers splitBuffers = (ShadowSplitBuffers) buffers;
		SodiumShadowSplit.Build shadowBuild = splitBuffers.microvoxel$build();

		shadowBuild.beforeBlock(state, solid, cutout);
		boolean handled = false;
		boolean emittedAny = false;
		if (DevFlags.DIRECT_MESHER && model instanceof SidecarModelAccess access) {
			SodiumDirectMesher directMesher = splitBuffers.microvoxel$directMesher();
			handled = directMesher.tryEmit(state, pos, modelOffset, access);
			if (handled) {
				emittedAny = directMesher.lastBlockHadFaces();
			}
		}
		if (!handled) {
			shadowBuild.fallbackToOwn(solid, cutout);
			original.call(renderer, model, state, pos, modelOffset);
		}
		shadowBuild.afterBlock(state, pos, slice, solid, cutout, emittedAny);

		int faces = TerrainFaceOcclusion.sealedFaces(state, slice, pos);
		if (faces != 0) {
			((CarrierVisGraph) visGraph).microvoxel$sealFaces(pos, faces);
		}
	}

	@Inject(method = EXECUTE, at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/BlockRenderer;release()V"))
	private void microvoxel$finish(ChunkBuildContext context, CancellationToken cancellation, CallbackInfoReturnable<ChunkBuildOutput> cir,
			@Local ChunkBuildBuffers buffers, @Local LevelSlice slice, @Local BuiltSectionInfo.Builder renderData) {
		ShadowSplitBuffers splitBuffers = (ShadowSplitBuffers) buffers;
		SodiumDirectMesher directMesher = splitBuffers.microvoxel$directMesher();
		directMesher.flush();
		if (directMesher.hasBrickData()) {
			renderData.addRenderPass(DefaultTerrainRenderPasses.SOLID);
		}
		splitBuffers.microvoxel$build().finish(slice, microvoxel$solid(buffers));
	}

	@Inject(method = EXECUTE, at = @At("RETURN"))
	private void microvoxel$commitDark(ChunkBuildContext context, CancellationToken cancellation, CallbackInfoReturnable<ChunkBuildOutput> cir) {
		ChunkBuildOutput output = cir.getReturnValue();
		BrickSectionData brickData = ((ShadowSplitBuffers) context.buffers).microvoxel$directMesher().takeBrickData();
		if (output != null) {
			((BrickBuildOutput) output).microvoxel$setBrickData(brickData);
			((DarkTerrainSlice) (Object) context.cache.getWorldSlice()).microvoxel$completeDark();
		}
	}

	@Unique
	private static BakedChunkModelBuilder microvoxel$solid(ChunkBuildBuffers buffers) {
		return (BakedChunkModelBuilder) buffers.get(DefaultTerrainRenderPasses.SOLID);
	}

	@Unique
	private static BakedChunkModelBuilder microvoxel$cutout(ChunkBuildBuffers buffers) {
		return (BakedChunkModelBuilder) buffers.get(DefaultTerrainRenderPasses.CUTOUT);
	}
}
