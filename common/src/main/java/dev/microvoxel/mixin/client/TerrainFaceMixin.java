package dev.microvoxel.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.renderer.block.ModelBlockRenderer;

@Mixin(ModelBlockRenderer.class)
public class TerrainFaceMixin {
	//? if >=1.21.2 && <1.21.5 {
	/*@org.spongepowered.asm.mixin.injection.Group(name = "microvoxel$face", min = 1)
 @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = { "tesselateWithAO*", "tesselateWithoutAO*" }, require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z"))
	private boolean microvoxel$face(net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.block.state.BlockState neighbor,
			net.minecraft.core.Direction side, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.BlockAndTintGetter level,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
		return dev.microvoxel.terrain.block.TerrainFaceOcclusion.involvesCarrier(state, neighbor)
				? dev.microvoxel.terrain.block.TerrainFaceOcclusion.shouldDraw(state, neighbor, level, pos, side, pos.relative(side))
				: original.call(state, neighbor, side);
	}
 @org.spongepowered.asm.mixin.injection.Group(name = "microvoxel$face", min = 1)
 @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"tesselateWithAO*", "tesselateWithoutAO*"}, require = 0,
  at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;shouldRenderFace(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z"))
 private boolean microvoxel$neoforgeFace(net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos,
   net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.block.state.BlockState neighbor,
   net.minecraft.core.Direction side, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
  return dev.microvoxel.terrain.block.TerrainFaceOcclusion.involvesCarrier(state, neighbor)
   ? dev.microvoxel.terrain.block.TerrainFaceOcclusion.shouldDraw(state, neighbor, level, pos, side, pos.relative(side))
   : original.call(level, pos, state, neighbor, side);
 }
	*///?}
 //? if >=1.21.5 {
 /*@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "shouldRenderFace(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;ZLnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
 private static boolean microvoxel$face(boolean original, net.minecraft.world.level.BlockAndTintGetter level,
   net.minecraft.world.level.block.state.BlockState state, boolean cull, net.minecraft.core.Direction side, net.minecraft.core.BlockPos neighborPos) {
  var neighbor = level.getBlockState(neighborPos);
  return cull && dev.microvoxel.terrain.block.TerrainFaceOcclusion.involvesCarrier(state, neighbor)
   ? dev.microvoxel.terrain.block.TerrainFaceOcclusion.shouldDraw(state, neighbor, level, neighborPos.relative(side.getOpposite()), side, neighborPos)
   : original;
 }
 @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "shouldRenderFace(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;ZLnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
 private static boolean microvoxel$neoforgeFace(boolean original, net.minecraft.world.level.BlockAndTintGetter level, net.minecraft.core.BlockPos pos,
   net.minecraft.world.level.block.state.BlockState state, boolean cull, net.minecraft.core.Direction side, net.minecraft.core.BlockPos neighborPos) {
  return microvoxel$face(original, level, state, cull, side, neighborPos);
 }
 *///?}
 //? if >=1.21.2 {
 /*@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "tesselateBlock*", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getOffset(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;"))
 private net.minecraft.world.phys.Vec3 microvoxel$settlePlant(net.minecraft.world.phys.Vec3 offset,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.BlockAndTintGetter level,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.block.state.BlockState state,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
  return dev.microvoxel.terrain.block.OctantGround.settle(state, level, pos, offset);
 }
 *///?}

}
