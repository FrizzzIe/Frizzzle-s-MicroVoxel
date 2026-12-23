package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.worldgen.nether.NetherTerrain;
import dev.microvoxel.worldgen.water.StreamsRefinement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

@Mixin(WorldGenRegion.class)
public class WorldGenRegionMixin {
//? if >=1.21.5 {
/*	@WrapOperation(method = "setBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$fillUnderSolidBlocks(ChunkAccess chunk, BlockPos pos, BlockState state, int moved, Operation<BlockState> original) {
*///?} else {
	@WrapOperation(method = "setBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$fillUnderSolidBlocks(ChunkAccess chunk, BlockPos pos, BlockState state, boolean moved, Operation<BlockState> original) {
//?}

		long beforeMask = StreamsRefinement.active() ? StreamsRefinement.volume(chunk, pos, chunk.getBlockState(pos)) : 0;
		state = StreamsRefinement.replacement(chunk, pos, state);
		if (OctantBlocks.carrierOf(state.getBlock()) != null) state = NetherTerrain.replacing(chunk.getBlockState(pos), state);
		BlockState replaced = original.call(chunk, pos, state, moved);
		if (replaced != null) {
			StreamsRefinement.changed(chunk, pos, replaced, state, beforeMask);
			if (!StreamsRefinement.terrainWrite(state)) {
				OctantGround.fillUnder(chunk, pos, replaced, state);
				NetherTerrain.fill(chunk, pos, replaced, state);
			}
		}
		return replaced;
	}
}
