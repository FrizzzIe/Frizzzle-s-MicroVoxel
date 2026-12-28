package dev.microvoxel.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.client.model.CarrierVisGraph;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
//? if >=1.21 {
import net.minecraft.client.renderer.chunk.SectionCompiler;
//?}
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Feeds terrain carrier full/directed-sealed faces into vanilla chunk compiler's VisGraph across versions. */
//? if >=1.21 {
@Mixin(SectionCompiler.class)
//?} else {
/*@Mixin(targets = "net.minecraft.client.renderer.chunk.ChunkRenderDispatcher$RenderChunk$RebuildTask")
*///?}
public class SectionCompilerMixin {
	//? if >=1.21.6 {
	/*	@WrapOperation(method = "compile*", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender()Z"))
	private boolean microvoxel$carrierVisGraph(BlockState state, Operation<Boolean> original,
			@Local(argsOnly = true) net.minecraft.client.renderer.chunk.RenderSectionRegion region,
			@Local VisGraph visGraph, @Local(ordinal = 2) BlockPos pos) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			int faces = TerrainFaceOcclusion.sealedFaces(state, region, pos);
			if (faces != 0) {
				((CarrierVisGraph) visGraph).microvoxel$sealFaces(pos, faces);
			}
			return false;
		}
		return original.call(state);
	}
	*///?} else if >=1.21.2 {
	/*	@WrapOperation(method = "compile*", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender()Z"))
	private boolean microvoxel$carrierVisGraph(BlockState state, Operation<Boolean> original,
			@Local(argsOnly = true) net.minecraft.client.renderer.chunk.RenderChunkRegion region,
			@Local VisGraph visGraph, @Local(ordinal = 2) BlockPos pos) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			int faces = TerrainFaceOcclusion.sealedFaces(state, region, pos);
			if (faces != 0) {
				((CarrierVisGraph) visGraph).microvoxel$sealFaces(pos, faces);
			}
			return false;
		}
		return original.call(state);
	}
	*///?} else {
	@WrapOperation(method = "compile*", require = 0,
			at = @At(value = "INVOKE",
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
	//?}
}
