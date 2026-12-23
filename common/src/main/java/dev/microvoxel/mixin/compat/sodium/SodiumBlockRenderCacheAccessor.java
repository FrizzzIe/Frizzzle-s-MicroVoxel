package dev.microvoxel.mixin.compat.sodium;

import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes Sodium's pre-populated 20 x 20 x 20 ArrayLightDataCache to SodiumDirectMesher. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderCache", remap = false)
public interface SodiumBlockRenderCacheAccessor {
	@Accessor("lightDataCache")
	ArrayLightDataCache microvoxel$lightDataCache();
}
