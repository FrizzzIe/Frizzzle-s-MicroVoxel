package dev.microvoxel.mixin.client;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainView;
//? if <1.21.6 {
import net.minecraft.client.renderer.chunk.RenderChunk;
//?}
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captured on the client thread with the copied palettes, then only read by render workers. */
//? if >=1.21.6 {
/*@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionCopy")
*///?} else {
@Mixin(RenderChunk.class)
//?}

public class RenderChunkMixin implements TerrainView {
	@Unique private TerrainSectionSnapshot[] microvoxel$geometry;
	@Unique private int microvoxel$minSection;

//? if >=1.21.6 {
/*@Inject(method = "<init>", at = @At("RETURN"))
 private void microvoxel$capture(LevelChunk chunk, int sectionIndex, CallbackInfo ci) {
  microvoxel$minSection = MinecraftAccess.minSectionY(chunk) + sectionIndex;
  microvoxel$geometry = new TerrainSectionSnapshot[] { sectionIndex >= 0 && sectionIndex < chunk.getSectionsCount()
    ? ((TerrainSection) chunk.getSection(sectionIndex)).microvoxel$snapshot() : TerrainSectionSnapshot.EMPTY };
 }

*///?} else {
	@Inject(method = "<init>", at = @At("RETURN"))
	private void microvoxel$capture(LevelChunk chunk, CallbackInfo ci) {
		microvoxel$minSection = MinecraftAccess.minSectionY(chunk);
		microvoxel$geometry = new TerrainSectionSnapshot[chunk.getSectionsCount()];
		for (int i = 0; i < microvoxel$geometry.length; i++) {
			microvoxel$geometry[i] = ((TerrainSection) chunk.getSection(i)).microvoxel$snapshot();
		}
	}

//?}

	@Override
	public long microvoxel$mask(BlockPos pos) {
		int index = (pos.getY() >> 4) - microvoxel$minSection;
		return index < 0 || index >= microvoxel$geometry.length ? 0 : microvoxel$geometry[index].mask(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
	}

	@Override
	public RockBody[] microvoxel$bodies(BlockPos pos) {
		int index = (pos.getY() >> 4) - microvoxel$minSection;
		return index < 0 || index >= microvoxel$geometry.length ? RockBody.NONE : microvoxel$geometry[index].bodies();
	}

	@Override
	public TerrainHybrid microvoxel$hybrid(BlockPos pos) {
		int index = (pos.getY() >> 4) - microvoxel$minSection;
		return index < 0 || index >= microvoxel$geometry.length ? null : microvoxel$geometry[index].hybrid(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
	}

	@Override
	public TerrainFine microvoxel$fine(BlockPos pos) {
		int index = (pos.getY() >> 4) - microvoxel$minSection;
		return index < 0 || index >= microvoxel$geometry.length ? null : microvoxel$geometry[index].fine(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
	}
}
