package dev.microvoxel.fabric.mixin;

@org.spongepowered.asm.mixin.Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext", remap = false)
public class IndigoTerrainContextMixin {
 //? if >=1.21.2 {
 /*@com.llamalad7.mixinextras.injector.ModifyExpressionValue(
  //? if >=1.21.5 {
  method = "bufferModel",
  //?} else {
  /^method = "tessellateBlock",^/
  //?}
  at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getOffset(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;", remap = true))
 private net.minecraft.world.phys.Vec3 microvoxel$settle(net.minecraft.world.phys.Vec3 offset,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.world.level.block.state.BlockState state,
   @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
  return dev.microvoxel.terrain.block.OctantGround.settle(state, ((IndigoContextAccess)this).microvoxel$blockInfo().blockView, pos, offset);
 }
 *///?}
}
