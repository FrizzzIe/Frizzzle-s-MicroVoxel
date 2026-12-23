package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.SodiumTerrainSection;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection", remap = false)
public class SodiumClonedChunkSectionMixin implements SodiumTerrainSection {
	@Unique private TerrainSectionSnapshot microvoxel$terrain = TerrainSectionSnapshot.EMPTY;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void microvoxel$capture(Level level, LevelChunk chunk, LevelChunkSection section, SectionPos pos, CallbackInfo ci) {
		microvoxel$terrain = section == null ? TerrainSectionSnapshot.EMPTY : ((TerrainSection) section).microvoxel$snapshot();
	}

	@Override public TerrainSectionSnapshot microvoxel$terrainSnapshot() { return microvoxel$terrain; }
}
