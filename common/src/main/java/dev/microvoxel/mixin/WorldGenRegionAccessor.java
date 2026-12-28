package dev.microvoxel.mixin;

import net.minecraft.server.level.WorldGenRegion;
//? if >=1.21 {
import net.minecraft.world.level.chunk.status.ChunkStep;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WorldGenRegion.class)
public interface WorldGenRegionAccessor {
	//? if >=1.21 {
	@Accessor("generatingStep") ChunkStep microvoxel$generatingStep();
	//?} else {
	/*@Accessor("writeRadiusCutoff") int microvoxel$writeRadiusCutoff();
	*///?}
}
