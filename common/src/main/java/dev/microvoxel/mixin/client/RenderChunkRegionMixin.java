package dev.microvoxel.mixin.client;

import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainView;
//? if >=1.21.6 {
/*import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
*///?} else {
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
//?}

import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

//? if >=1.21.6 {
/*@Mixin(RenderSectionRegion.class)
*///?} else {
@Mixin(RenderChunkRegion.class)
//?}

public class RenderChunkRegionMixin implements TerrainView {
//? if >=1.21.6 {
/*@Shadow @Final private int minSectionX;
 @Shadow @Final private int minSectionY;
 @Shadow @Final private int minSectionZ;
 @Shadow @Final private SectionCopy[] sections;
*///?} else if >=1.21 {
	@Shadow @Final private int minChunkX;
	@Shadow @Final private int minChunkZ;
	@Shadow @Final protected RenderChunk[] chunks;
//?} else {
/*	@Shadow @Final private int centerX;
	@Shadow @Final private int centerZ;
	@Shadow @Final protected RenderChunk[][] chunks;
*///?}

 private TerrainView microvoxel$view(BlockPos pos) {
//? if >=1.21.6 {
/*int x = (pos.getX() >> 4) - minSectionX, y = (pos.getY() >> 4) - minSectionY, z = (pos.getZ() >> 4) - minSectionZ;
  return x < 0 || x >= 3 || y < 0 || y >= 3 || z < 0 || z >= 3 ? null : (TerrainView) sections[x + y * 3 + z * 9];
*///?} else if >=1.21 {
int x = (pos.getX() >> 4) - minChunkX, z = (pos.getZ() >> 4) - minChunkZ;
  return x < 0 || x >= 3 || z < 0 || z >= 3 ? null : (TerrainView) chunks[x + z * 3];
//?} else {
/*int x = (pos.getX() >> 4) - centerX, z = (pos.getZ() >> 4) - centerZ;
  return x < 0 || x >= chunks.length || z < 0 || z >= chunks[x].length ? null : (TerrainView) chunks[x][z];
*///?}

 }

	@Override
	public long microvoxel$mask(BlockPos pos) {
		TerrainView view = microvoxel$view(pos);
		return view == null ? 0 : view.microvoxel$mask(pos);
	}

	@Override
	public RockBody[] microvoxel$bodies(BlockPos pos) {
		TerrainView view = microvoxel$view(pos);
		return view == null ? RockBody.NONE : view.microvoxel$bodies(pos);
	}

	@Override
	public TerrainHybrid microvoxel$hybrid(BlockPos pos) {
		TerrainView view = microvoxel$view(pos);
		return view == null ? null : view.microvoxel$hybrid(pos);
	}

	@Override
	public TerrainFine microvoxel$fine(BlockPos pos) {
		TerrainView view = microvoxel$view(pos);
		return view == null ? null : view.microvoxel$fine(pos);
	}
}
