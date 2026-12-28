package dev.microvoxel.mixin.compat.sodium05;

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

/** Captures immutable microvoxel terrain snapshots when Sodium 0.5 / Embeddium 0.3 clones a chunk section. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.world.cloned.ClonedChunkSection", remap = false)
public class Sodium05ClonedChunkSectionMixin implements SodiumTerrainSection {
	@Unique private TerrainSectionSnapshot microvoxel$terrain = TerrainSectionSnapshot.EMPTY;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void microvoxel$capture(Level level, LevelChunk chunk, LevelChunkSection section, SectionPos pos, CallbackInfo ci) {
		microvoxel$terrain = section == null ? TerrainSectionSnapshot.EMPTY : ((TerrainSection) section).microvoxel$snapshot();
	}

	@Override
	public TerrainSectionSnapshot microvoxel$terrainSnapshot() {
		return microvoxel$terrain;
	}
}
