package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BlockColumn;
import net.minecraft.world.level.levelgen.SurfaceSystem;

/** Lets surface rules treat octants of the default block as the default block, and keeps their shape. */
@Mixin(SurfaceSystem.class)
public class SurfaceSystemMixin {
	@Shadow
	@Final
	private BlockState defaultBlock;

	@WrapOperation(method = "buildSurface", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/BlockColumn;getBlock(I)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$readAsDefaultBlock(BlockColumn column, int y, Operation<BlockState> original) {
		BlockState state = original.call(column, y);
		return state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == defaultBlock.getBlock() ? defaultBlock : state;
	}

	@WrapOperation(method = "buildSurface", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/BlockColumn;setBlock(ILnet/minecraft/world/level/block/state/BlockState;)V"))
	private void microvoxel$keepShape(BlockColumn column, int y, BlockState state, Operation<Void> original) {
		original.call(column, y, OctantBlocks.withShapeOf(column.getBlock(y), state));
	}
}
