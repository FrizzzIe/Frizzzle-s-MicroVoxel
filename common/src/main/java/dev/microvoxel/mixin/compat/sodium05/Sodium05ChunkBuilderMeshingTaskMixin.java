package dev.microvoxel.mixin.compat.sodium05;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.client.compat.DarkTerrainSlice;
import dev.microvoxel.client.model.CarrierVisGraph;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import me.jellysquid.mods.sodium.client.util.task.CancellationToken;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Feeds directed airtight carrier faces into Sodium 0.5 / Embeddium 0.3's VisGraph and commits DarkTerrain LOD
 * without conflicting with Indium's BlockRenderer.renderModel redirect.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask", remap = false)
public class Sodium05ChunkBuilderMeshingTaskMixin {
	@Unique
	private static final String EXECUTE = "execute(Lme/jellysquid/mods/sodium/client/render/chunk/compile/ChunkBuildContext;"
			+ "Lme/jellysquid/mods/sodium/client/util/task/CancellationToken;)Lme/jellysquid/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;";

	@WrapOperation(method = EXECUTE,
			at = @At(value = "INVOKE", remap = true,
					target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
	private boolean microvoxel$carrierVisGraph(BlockState state, BlockGetter level, BlockPos pos, Operation<Boolean> original,
			@Local VisGraph visGraph) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			int faces = TerrainFaceOcclusion.sealedFaces(state, level, pos);
			if (faces != 0) {
				((CarrierVisGraph) visGraph).microvoxel$sealFaces(pos, faces);
			}
			return false;
		}
		return original.call(state, level, pos);
	}

	@Inject(method = EXECUTE, at = @At("RETURN"))
	private void microvoxel$commitDark(ChunkBuildContext context, CancellationToken cancellation, CallbackInfoReturnable<ChunkBuildOutput> cir) {
		if (cir.getReturnValue() != null) {
			((DarkTerrainSlice) (Object) context.cache.getWorldSlice()).microvoxel$completeDark();
		}
	}
}
