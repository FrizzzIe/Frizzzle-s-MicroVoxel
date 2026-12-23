package dev.microvoxel.debug;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.mixin.NoiseGeneratorAccessor;
import dev.microvoxel.worldgen.OctantFill;
import dev.microvoxel.worldgen.OctantNoiseChunk;
import dev.microvoxel.worldgen.TerrainRecovery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.blending.Blender;

/** Exercises the transformed native constructor and a settings change before first use. */
public final class LazyFillProbe {
	private LazyFillProbe() { }

	@SuppressWarnings("unchecked")
	public static void check(ServerLevel level, NoiseBasedChunkGenerator generator, LevelChunk chunk) throws Exception {
		var before = MicrovoxelConfig.terrain();
		var disabled = new TerrainSettings(false, !before.superSmooth(), before.stepWidth() + 1,
				false, false, false, false, false, false, false, false, true, true, false, true, true, true, true);
		var accessor = (NoiseGeneratorAccessor) (Object) generator;
		var noise = accessor.microvoxel$createNoiseChunk(chunk, level.structureManager(), Blender.empty(), level.getChunkSource().randomState());
		var fillField = noise.getClass().getDeclaredField("microvoxel$fill");
		fillField.setAccessible(true);
		if (fillField.get(noise) != null) throw new AssertionError("Native constructor allocated refinement buffers");
		try {
			MicrovoxelConfig.set(disabled);
			OctantFill fill = ((OctantNoiseChunk) noise).microvoxel$fill();
			if (fill == null || fill != ((OctantNoiseChunk) noise).microvoxel$fill()) throw new AssertionError("Deferred fill must be created exactly once");
			var superSmooth = OctantFill.class.getDeclaredField("superSmooth");
			var stepWidth = OctantFill.class.getDeclaredField("stepWidth");
			superSmooth.setAccessible(true);
			stepWidth.setAccessible(true);
			if (superSmooth.getBoolean(fill) != before.superSmooth() || stepWidth.getDouble(fill) != before.stepWidth())
				throw new AssertionError("Deferred fill lost its construction-time settings");
			var disabledNoise = accessor.microvoxel$createNoiseChunk(chunk, level.structureManager(), Blender.empty(), level.getChunkSource().randomState());
			MicrovoxelConfig.set(before);
			if (((OctantNoiseChunk) disabledNoise).microvoxel$fill() != null) throw new AssertionError("Disabled constructor gained refinement after a settings change");
		} finally {
			MicrovoxelConfig.set(before);
		}
		var profileField = TerrainRecovery.class.getDeclaredField("PROFILE");
		profileField.setAccessible(true);
		var profile = (ThreadLocal<TerrainSettings>) profileField.get(null);
		var recoverySettings = new TerrainSettings(true, !before.superSmooth(), 1, false, false, false, false, true, true, true, false, true, true, false, true, true, true, true);
		OctantNoiseChunk recoveryNoise;
		profile.set(recoverySettings);
		try {
			recoveryNoise = (OctantNoiseChunk) accessor.microvoxel$createNoiseChunk(chunk, level.structureManager(), Blender.empty(), level.getChunkSource().randomState());
		} finally { profile.remove(); }
		var superSmooth = OctantFill.class.getDeclaredField("superSmooth");
		superSmooth.setAccessible(true);
		if (superSmooth.getBoolean(recoveryNoise.microvoxel$fill()) != recoverySettings.superSmooth()) throw new AssertionError("Deferred fill lost its scoped recovery profile");
		Microvoxel.LOGGER.info("[lazy-fill-probe] PASS constructorDeferred=true settingsSnapshot=true singleInitialization=true disabledSnapshot=true recoveryProfileSnapshot=true");
	}
}
