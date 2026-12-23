package dev.microvoxel.fabric.mixin;

//? if >=1.21.5 {
/*@org.spongepowered.asm.mixin.Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainLikeRenderContext", remap = false)
*///?} else {
@org.spongepowered.asm.mixin.Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.BlockRenderContext", remap = false)
//?}
public class IndigoBlockContextMixin {
 //? if >=1.21.2 {
 /*@com.llamalad7.mixinextras.injector.ModifyExpressionValue(
  //? if >=1.21.5 {
  method = "bufferModel",
  //?} else {
  /^method = "render",^/
  //?}
  at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getOffset(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;", remap = true))
 private net.minecraft.world.phys.Vec3 microvoxel$settle(net.minecraft.world.phys.Vec3 offset,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.BlockAndTintGetter level,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.block.state.BlockState state,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
  return dev.microvoxel.terrain.block.OctantGround.settle(state, level, pos, offset);
 }
 *///?}
}
