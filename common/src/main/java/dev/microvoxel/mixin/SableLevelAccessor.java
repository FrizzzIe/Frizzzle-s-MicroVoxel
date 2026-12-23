package dev.microvoxel.mixin;

import dev.microvoxel.terrain.storage.TerrainLevelView;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Optional physics view: queries must use the level's non-loading chunk lookup. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.util.LevelAccelerator", remap = false)
public interface SableLevelAccessor extends TerrainLevelView {
	@Accessor("level")
	Level microvoxel$level();
}
