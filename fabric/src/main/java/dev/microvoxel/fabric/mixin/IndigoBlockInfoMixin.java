package dev.microvoxel.fabric.mixin;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.BlockRenderInfo", remap = false)
public class IndigoBlockInfoMixin {
 //? if >=1.21.2 {
 /*@org.spongepowered.asm.mixin.Shadow public net.minecraft.world.level.BlockAndTintGetter blockView;
 @org.spongepowered.asm.mixin.Shadow public net.minecraft.core.BlockPos blockPos;
 @org.spongepowered.asm.mixin.Shadow public net.minecraft.world.level.block.state.BlockState blockState;

 @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"shouldDrawSide", "shouldDrawFace"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z", remap = true))
 private boolean microvoxel$face(net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.block.state.BlockState neighbor,
   net.minecraft.core.Direction side, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
  return dev.microvoxel.terrain.block.TerrainFaceOcclusion.involvesCarrier(state, neighbor)
   ? dev.microvoxel.terrain.block.TerrainFaceOcclusion.shouldDraw(state, neighbor, blockView, blockPos, side, blockPos.relative(side))
   : original.call(state, neighbor, side);
 }
 *///?}
}
