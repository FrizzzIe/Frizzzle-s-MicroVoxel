package dev.microvoxel.mixin;

import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.worldgen.CornerSliceCache;
import dev.microvoxel.worldgen.PreliminarySurfaceAccess;
import dev.microvoxel.worldgen.PreliminarySurfaceCache;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Attaches bounded preliminary-surface and interpolator-corner caches to each {@link RandomState}. */
@Mixin(RandomState.class)
public class RandomStateMixin implements PreliminarySurfaceAccess {
	@Unique
	private volatile PreliminarySurfaceCache microvoxel$preliminaryCache;
	@Unique
	private volatile CornerSliceCache microvoxel$cornerSliceCache;

	@Override
	public PreliminarySurfaceCache microvoxel$preliminaryCache(
			int minY, int height, int cellHeight, boolean eroded, TerrainSettings settings) {
		PreliminarySurfaceCache current = this.microvoxel$preliminaryCache;
		if (current != null && current.matches(minY, height, cellHeight, eroded, settings)) {
			return current;
		}
		synchronized (this) {
			current = this.microvoxel$preliminaryCache;
			if (current == null || !current.matches(minY, height, cellHeight, eroded, settings)) {
				current = new PreliminarySurfaceCache(minY, height, cellHeight, eroded, settings);
				this.microvoxel$preliminaryCache = current;
			}
			return current;
		}
	}

	@Override
	public CornerSliceCache microvoxel$cornerSliceCache(
			int fullMinY, int fullHeight, int cellWidth, int cellHeight,
			boolean eroded, int seaLevel, TerrainSettings settings) {
		CornerSliceCache current = this.microvoxel$cornerSliceCache;
		if (current != null && current.matches(fullMinY, fullHeight, cellWidth, cellHeight, eroded, seaLevel, settings)) {
			return current;
		}
		synchronized (this) {
			current = this.microvoxel$cornerSliceCache;
			if (current == null || !current.matches(fullMinY, fullHeight, cellWidth, cellHeight, eroded, seaLevel, settings)) {
				current = new CornerSliceCache(fullMinY, fullHeight, cellWidth, cellHeight, eroded, seaLevel, settings);
				this.microvoxel$cornerSliceCache = current;
			}
			return current;
		}
	}
}
