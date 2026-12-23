package dev.microvoxel.client.debug;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;

/** Development-only reflection keeps the optional Sodium dependency out of both normal mod artifacts. */
public final class SodiumTerrainProbe {
	private SodiumTerrainProbe() {}

	public static void check(Minecraft minecraft, BlockPos pos) {
		Class<?> sliceClass;
		try { sliceClass = Class.forName("net.caffeinemc.mods.sodium.client.world.LevelSlice"); }
		catch (ClassNotFoundException absent) { return; }
		try {
			ClientLevel level = minecraft.level;
			Class<?> cacheClass = Class.forName("net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache");
			Class<?> contextClass = Class.forName("net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext");
			Object cache = cacheClass.getConstructor(Level.class).newInstance(level);
			Method prepare = sliceClass.getMethod("prepare", Level.class, SectionPos.class, cacheClass);
			Method copy = sliceClass.getMethod("copyData", contextClass);
			Object oldSlice = sliceClass.getConstructor(ClientLevel.class).newInstance(level);
			SectionPos section = SectionPos.of(pos);
			copy.invoke(oldSlice, prepare.invoke(null, level, section, cache));
			if (!(oldSlice instanceof TerrainView)) throw new AssertionError("Sodium slice has no Microvoxel geometry adapter");
			BlockAndTintGetter view = (BlockAndTintGetter) oldSlice;
			var chunk = level.getChunkAt(pos);
			var captured = ((TerrainSection) chunk.getSection(chunk.getSectionIndex(pos.getY()))).microvoxel$snapshot();
			for (int index = 0; index < 4096; index++) {
				BlockPos cell = new BlockPos(section.minBlockX() + (index & 15), section.minBlockY() + (index >> 8), section.minBlockZ() + ((index >> 4) & 15));
				if (TerrainStorage.mask(view, cell) != captured.mask(index)) throw new AssertionError("Sodium geometry mismatch at " + cell);
			}
			var models = ((SidecarModelAccess) minecraft.getBlockRenderer().getBlockModel(level.getBlockState(pos))).microvoxel$models();
			var vanillaView = new RenderRegionCache().createRegion(level, section);
			var oldModel = models.at(view, pos);
			if (oldModel != models.at(vanillaView, pos)) throw new AssertionError("Sodium and native render models disagree");
			long original = TerrainStorage.mask(level, pos), changed = original == 1 ? 2 : 1;
			Object newSlice = sliceClass.getConstructor(ClientLevel.class).newInstance(level);
			try {
				TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), changed);
				cacheClass.getMethod("invalidate", int.class, int.class, int.class).invoke(cache, section.x(), section.y(), section.z());
				copy.invoke(newSlice, prepare.invoke(null, level, section, cache));
				CompletableFuture.runAsync(() -> {
					if (TerrainStorage.mask(view, pos) != original || models.at(view, pos) != oldModel) throw new AssertionError("Sodium worker read live edited geometry");
					if (TerrainStorage.mask((BlockAndTintGetter) newSlice, pos) != changed) throw new AssertionError("New Sodium build did not capture edited geometry");
				}).join();
			} finally { TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), original); }
			sliceClass.getMethod("reset").invoke(oldSlice);
			if (TerrainStorage.mask(view, pos) != 0) throw new AssertionError("Recycled Sodium slice retained old geometry");
			Microvoxel.LOGGER.info("[sidecar-sodium-probe] PASS sectionCells=4096 renderModelMatches=true immutableWorkerView=true freshBuild=true reset=true");
		} catch (ReflectiveOperationException error) { throw new AssertionError("Unsupported Sodium snapshot API", error); }
	}
}
