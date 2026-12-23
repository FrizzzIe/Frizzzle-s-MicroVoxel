package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.worldgen.FloatingTerrain;
import dev.microvoxel.worldgen.feature.LogMoss;
import dev.microvoxel.worldgen.ice.FrozenOceans;
import dev.microvoxel.worldgen.nether.BasaltColumns;
import dev.microvoxel.worldgen.nether.NetherTerrain;
import dev.microvoxel.worldgen.surface.BiomeSurfaces;
import dev.microvoxel.worldgen.surface.HybridBoundaries;
import dev.microvoxel.worldgen.surface.StoneSeas;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Has no rock left in the air where carvers and features have cut through terrain that is finer than blocks, and
 * has the stones of a sea of stone lie there before anything grows.
 */
@Mixin(ChunkGenerator.class)
public class ChunkGeneratorMixin {
	/** Before anything is put into the chunk, so that it is put on ground that stays, and on the stones. */
	@Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
	private void microvoxel$beforeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		if (!settings.enabled()) {
			return;
		}
		if (NetherTerrain.foreign((ChunkGenerator) (Object) this)) {
			// None of the overworld's surfaces are there to refine, but the carvers have still cut through it.
			if (NetherTerrain.refines((ChunkGenerator) (Object) this)) FloatingTerrain.settle(level, chunk);
			return;
		}
		// Capture before even the local floating-cell cleanup: a neighbor may
		// already have captured this same original terrain from CARVERS.
		BiomeSurfaces.prepare(level, chunk, ((ChunkGenerator) (Object) this).getSeaLevel());
		if (settings.caves() && chunk.getHeight() < 1024) {
			FloatingTerrain.settle(level, chunk);
		}
		BiomeSurfaces.refine(level, chunk, ((ChunkGenerator) (Object) this).getSeaLevel());
		if (settings.stoneSeas()) {
			StoneSeas.generate(level, chunk);
		}
	}

	/** And after, for what the features have taken away themselves, of the terrain and of the stones. */
	@Inject(method = "applyBiomeDecoration", at = @At("RETURN"))
	private void microvoxel$afterDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		if (!settings.enabled()) {
			return;
		}
		if (NetherTerrain.foreign((ChunkGenerator) (Object) this)) {
			if (NetherTerrain.refines((ChunkGenerator) (Object) this)) {
				BasaltColumns.apply(level, chunk);
				FloatingTerrain.settle(level, chunk);
			}
			return;
		}
		if (settings.stoneSeas()) {
			StoneSeas.validate(level, chunk);
		}
		FrozenOceans.refine(level, chunk, ((ChunkGenerator) (Object) this).getSeaLevel());
		if (settings.caves() && chunk.getHeight() < 1024) {
			FloatingTerrain.settle(level, chunk);
		}
		LogMoss.apply(chunk, settings.hybrids());
		// Last, on the ground as the features have left it.
		if (settings.hybrids()) {
			HybridBoundaries.apply(level, chunk);
		}
	}
}
