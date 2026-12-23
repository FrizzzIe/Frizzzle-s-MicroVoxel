package dev.microvoxel.fabric.mixin;

//? if >=1.21.5 {
/*@org.spongepowered.asm.mixin.Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AbstractTerrainRenderContext", remap = false)
*///?} else {
@org.spongepowered.asm.mixin.Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AbstractBlockRenderContext", remap = false)
//?}
public interface IndigoContextAccess {
 //? if >=1.21.2 {
 /*@org.spongepowered.asm.mixin.gen.Accessor("blockInfo")
 net.fabricmc.fabric.impl.client.indigo.renderer.render.BlockRenderInfo microvoxel$blockInfo();
 *///?}
}
