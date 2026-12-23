package dev.microvoxel.mixin;

import java.util.function.Function;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.OctantFill;
import dev.microvoxel.worldgen.OctantNoiseChunk;
import dev.microvoxel.worldgen.cave.SqueezeCaves;
import dev.microvoxel.worldgen.cliff.CliffMaterials;
import dev.microvoxel.worldgen.nether.NetherTerrain;
import dev.microvoxel.worldgen.water.WaterCaveConnections;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.biome.BiomeManager;
//? if <1.21.2 {
import net.minecraft.world.level.levelgen.GenerationStep;
//?}

@Mixin(NoiseBasedChunkGenerator.class)
public class NoiseBasedChunkGeneratorMixin {
	@Unique private volatile WaterCaveConnections microvoxel$waterConnections;

	@Inject(method = "applyCarvers", at = @At("RETURN"))
	private void microvoxel$connectWaterCaves(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes,
		//? if >=1.21.2 {
		/*			StructureManager structures, ChunkAccess chunk, CallbackInfo ci) {
		*///?} else {
			StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step, CallbackInfo ci) {
		//?}
		//? if <1.21.2 {
		if (step != GenerationStep.Carving.AIR) return;
		//?}
		if (microvoxel$waterConnections == null) synchronized (this) {
			if (microvoxel$waterConnections == null) microvoxel$waterConnections = new WaterCaveConnections((NoiseBasedChunkGenerator) (Object) this);
		}
		microvoxel$waterConnections.apply(region, random, seed, chunk);
		SqueezeCaves.of((NoiseBasedChunkGenerator) (Object) this).apply(region, random, seed, chunk);
	}
	/** Carvers cut quarters out of many blocks, which are kept together until they are done. */
	@WrapMethod(method = "applyCarvers")
	private void microvoxel$batchCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes, StructureManager structures,
		//? if >=1.21.2 {
		/*			ChunkAccess chunk, Operation<Void> original) {
		*///?} else {
			ChunkAccess chunk, GenerationStep.Carving step, Operation<Void> original) {
		//?}
		TerrainStorage.beginBatch(chunk);
		try {
		//? if >=1.21.2 {
		/*			original.call(region, seed, random, biomes, structures, chunk);
		*///?} else {
			original.call(region, seed, random, biomes, structures, chunk, step);
		//?}
		} finally {
			TerrainStorage.endBatch(chunk);
		}
	}

	@Inject(method = "buildSurface(Lnet/minecraft/server/level/WorldGenRegion;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;)V", at = @At("RETURN"))
	private void microvoxel$surfaceRock(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk, CallbackInfo ci) {
		if (!NetherTerrain.foreign((NoiseBasedChunkGenerator) (Object) this)) CliffMaterials.apply(region, random, chunk);
	}

	@Inject(method = "doFill", at = @At("HEAD"))
	private void microvoxel$beginFillBatch(Blender blender, StructureManager structures, RandomState random, ChunkAccess chunk,
			int firstCell, int cells, CallbackInfoReturnable<ChunkAccess> cir) {
		if (MicrovoxelConfig.terrain().enabled()) {
			TerrainStorage.beginBatch(chunk);
		}
	}

	@Inject(method = "doFill", at = @At("RETURN"))
	private void microvoxel$endFillBatch(Blender blender, StructureManager structures, RandomState random, ChunkAccess chunk,
			int firstCell, int cells, CallbackInfoReturnable<ChunkAccess> cir) {
		if (MicrovoxelConfig.terrain().enabled()) {
			TerrainStorage.endBatch(chunk);
		}
	}

	@WrapOperation(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getOrCreateNoiseChunk(Ljava/util/function/Function;)Lnet/minecraft/world/level/levelgen/NoiseChunk;"))
	private NoiseChunk microvoxel$bindChunk(ChunkAccess chunk, Function<ChunkAccess, NoiseChunk> factory, Operation<NoiseChunk> original) {
		NoiseChunk noiseChunk = original.call(chunk, factory);
		((OctantNoiseChunk) noiseChunk).microvoxel$setChunk(chunk);
		return noiseChunk;
	}

	@WrapOperation(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;selectCellYZ(II)V"))
	private void microvoxel$selectCell(NoiseChunk noiseChunk, int cellY, int cellZ, Operation<Void> original) {
		original.call(noiseChunk, cellY, cellZ);
		OctantFill fill = ((OctantNoiseChunk) noiseChunk).microvoxel$fill();
		if (fill != null) {
			fill.selectCell(noiseChunk, cellY, cellZ);
		}
	}

	@WrapOperation(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;getInterpolatedState()Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$refineState(NoiseChunk noiseChunk, Operation<BlockState> original) {
		BlockState vanilla = original.call(noiseChunk);
		OctantFill fill = ((OctantNoiseChunk) noiseChunk).microvoxel$fill();
		if (fill == null) {
			return vanilla;
		}
		ChunkAccess chunk = ((OctantNoiseChunk) noiseChunk).microvoxel$chunk();
		return fill.refine(noiseChunk, vanilla, chunk);
	}
}
