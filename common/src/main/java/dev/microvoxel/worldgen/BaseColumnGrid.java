package dev.microvoxel.worldgen;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.microvoxel.mixin.NoiseChunkAccessor;
import dev.microvoxel.mixin.NoiseGeneratorAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/** Samples one vanilla noise cell, sharing interpolation and aquifer caches across its columns. */
public final class BaseColumnGrid {
	// The unit codec exposes vanilla's exact marker through its public interface.
	private static final DensityFunctions.BeardifierOrMarker BEARDIFIER = (DensityFunctions.BeardifierOrMarker)
			//? if >=1.21 {
			DensityFunctions.BeardifierOrMarker.CODEC.codec().codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
			//?} else {
			/*DensityFunctions.BeardifierOrMarker.CODEC.codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow(false, msg -> {});
			*///?}
	private final int width;
	private final NoiseColumn[] columns;

	public BaseColumnGrid(NoiseBasedChunkGenerator generator, RandomState random, LevelHeightAccessor height, int cellX, int cellZ) {
		var settings = generator.generatorSettings().value();
		var noise = settings.noiseSettings().clampToHeightAccessor(height);
		width = noise.getCellWidth();
		int cellHeight = noise.getCellHeight(), minCellY = Math.floorDiv(noise.minY(), cellHeight);
		int countY = Math.floorDiv(noise.height(), cellHeight);
		int wx = cellX * width, wz = cellZ * width;
		columns = new NoiseColumn[width * width];
		// Custom generator subclasses can define their own base columns.
		if (generator.getClass() != NoiseBasedChunkGenerator.class) {
			for (int dx = 0; dx < width; dx++) for (int dz = 0; dz < width; dz++) {
				columns[dx * width + dz] = generator.getBaseColumn(wx + dx, wz + dz, height, random);
			}
			return;
		}
		BlockState[][] states = new BlockState[width * width][noise.height()];
		var chunk = new NoiseChunk(1, random, wx, wz, noise, BEARDIFIER,
				settings, ((NoiseGeneratorAccessor) (Object) generator).microvoxel$fluidPicker().get(), Blender.empty());
		chunk.initializeForFirstCellX();
		try {
			chunk.advanceCellX(0);
			for (int cy = countY - 1; cy >= 0; cy--) {
				chunk.selectCellYZ(cy, 0);
				for (int dy = cellHeight - 1; dy >= 0; dy--) {
					chunk.updateForY((minCellY + cy) * cellHeight + dy, (double) dy / cellHeight);
					for (int dx = 0; dx < width; dx++) {
						chunk.updateForX(wx + dx, (double) dx / width);
						for (int dz = 0; dz < width; dz++) {
							chunk.updateForZ(wz + dz, (double) dz / width);
							BlockState state = ((NoiseChunkAccessor) chunk).microvoxel$interpolatedState();
							states[dx * width + dz][cy * cellHeight + dy] = state == null ? settings.defaultBlock() : state;
						}
					}
				}
			}
		} finally { chunk.stopInterpolation(); }
		for (int i = 0; i < states.length; i++) columns[i] = new NoiseColumn(noise.minY(), states[i]);
	}

	public NoiseColumn column(int x, int z) {
		return columns[Math.floorMod(x, width) * width + Math.floorMod(z, width)];
	}
}
