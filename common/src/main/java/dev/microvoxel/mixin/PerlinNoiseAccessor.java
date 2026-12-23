package dev.microvoxel.mixin;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PerlinNoise.class)
public interface PerlinNoiseAccessor {
	@Accessor("noiseLevels")
	ImprovedNoise[] microvoxel$noiseLevels();

	@Accessor("amplitudes")
	DoubleList microvoxel$amplitudes();

	@Accessor("lowestFreqInputFactor")
	double microvoxel$lowestFreqInputFactor();

	@Accessor("lowestFreqValueFactor")
	double microvoxel$lowestFreqValueFactor();
}
