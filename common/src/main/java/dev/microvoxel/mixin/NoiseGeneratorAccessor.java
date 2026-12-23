package dev.microvoxel.mixin;

import java.util.function.Supplier;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseGeneratorAccessor {
	@Accessor("globalFluidPicker")
	Supplier<Aquifer.FluidPicker> microvoxel$fluidPicker();

	@Invoker("createNoiseChunk")
	NoiseChunk microvoxel$createNoiseChunk(ChunkAccess chunk, StructureManager structures, Blender blender, RandomState random);
}
