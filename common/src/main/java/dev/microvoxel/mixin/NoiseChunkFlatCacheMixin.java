package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Memoizes out-of-bounds {@code NoiseChunk$FlatCache} fallbacks by {@code (blockX, blockZ)} so repeated
 * vertical scans (such as {@code computePreliminarySurfaceLevel}) do not re-evaluate 2D climate splines.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$FlatCache")
public class NoiseChunkFlatCacheMixin {
	@Unique
	private static final int MISS_CAPACITY = 16;
	@Unique
	private static final int MISS_MASK = MISS_CAPACITY - 1;
	@Unique
	private long[] microvoxel$missKeys;
	@Unique
	private double[] microvoxel$missValues;
	@Unique
	private long microvoxel$lastMissKey;
	@Unique
	private double microvoxel$lastMissValue;
	@Unique
	private boolean microvoxel$hasLastMiss;

	@WrapOperation(
		method = "compute",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction;compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D")
	)
	private double microvoxel$cacheOutOfBounds(
			DensityFunction noiseFiller,
			DensityFunction.FunctionContext context,
			Operation<Double> original) {
		int x = context.blockX();
		int z = context.blockZ();
		long key = ((long) x << 32) | (z & 0xFFFFFFFFL);
		if (this.microvoxel$hasLastMiss && this.microvoxel$lastMissKey == key) {
			return this.microvoxel$lastMissValue;
		}
		long[] keys = this.microvoxel$missKeys;
		if (keys != null) {
			int slot = ((int) HashCommon.mix(key)) & MISS_MASK;
			if (keys[slot] == key) {
				double val = this.microvoxel$missValues[slot];
				this.microvoxel$lastMissKey = key;
				this.microvoxel$lastMissValue = val;
				return val;
			}
		} else {
			keys = new long[MISS_CAPACITY];
			java.util.Arrays.fill(keys, Long.MIN_VALUE);
			this.microvoxel$missKeys = keys;
			this.microvoxel$missValues = new double[MISS_CAPACITY];
		}
		double computed = original.call(noiseFiller, context);
		if (key != Long.MIN_VALUE) {
			int slot = ((int) HashCommon.mix(key)) & MISS_MASK;
			keys[slot] = key;
			this.microvoxel$missValues[slot] = computed;
		}
		this.microvoxel$lastMissKey = key;
		this.microvoxel$lastMissValue = computed;
		this.microvoxel$hasLastMiss = true;
		return computed;
	}
}
