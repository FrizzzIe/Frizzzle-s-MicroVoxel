//? if >=1.21.5 {
/*package dev.microvoxel.fabric;
import java.util.List;
import java.util.function.Predicate;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SnowSheets;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
final class SnowFabricModel implements BlockStateModel {
 private final BlockStateModel original;
 private final SidecarModelSet.Cache cache;
 SnowFabricModel(BlockStateModel original, SidecarModelSet.Cache cache) { this.original = original; this.cache = cache; }
 @Override public TextureAtlasSprite particleIcon() { return original.particleIcon(); }
 @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) { original.collectParts(random, parts); }
 @Override public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
  if (SnowSheets.hidesLayer(level, pos, state)) return;
  SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
  BlockStateModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
  if (sheet != null) { sheet.emitQuads(emitter, level, pos, state, random, cullTest); return; }
  original.emitQuads(emitter, level, pos, state, random, cullTest);
 }
}
*///?} else if >=1.21.4 {
/*package dev.microvoxel.fabric;
import java.util.function.Predicate;
import java.util.function.Supplier;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SnowSheets;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.DelegateBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
final class SnowFabricModel extends DelegateBakedModel {
 private final SidecarModelSet.Cache cache;
 SnowFabricModel(BakedModel original, SidecarModelSet.Cache cache) { super(original); this.cache = cache; }
 @Override public boolean isVanillaAdapter() { return false; }
 @Override public void emitBlockQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockState state, BlockPos pos, Supplier<RandomSource> random, Predicate<Direction> cullTest) {
  if (SnowSheets.hidesLayer(level, pos, state)) return;
  SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
  BakedModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
  if (sheet != null) { sheet.emitBlockQuads(emitter, level, state, pos, random, cullTest); return; }
  parent.emitBlockQuads(emitter, level, state, pos, random, cullTest);
 }
}
*///?} else {
package dev.microvoxel.fabric;

import java.util.function.Supplier;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SnowSheets;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Full snow blocks (including tagged wind slab and crust) and snow-covered full ground blocks drawn as part of the
 * fitted snow surface, plus thin vanilla snow layers hidden when the fitted surface below stands in for them. See
 * {@link SnowSheets}.
 */
//? if <1.21 {
/*final class SnowFabricModel extends ForwardingBakedModel implements dev.microvoxel.client.model.Sodium05BlockModel {
*///?} else {
final class SnowFabricModel extends ForwardingBakedModel {
//?}
	private final SidecarModelSet.Cache cache;

	SnowFabricModel(BakedModel original, SidecarModelSet.Cache cache) {
		this.wrapped = original;
		this.cache = cache;
	}

	@Override public boolean isVanillaAdapter() { return false; }

	//? if <1.21 {
	/*@Override
	public BakedModel microvoxel$resolve(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		if (SnowSheets.hidesLayer(level, pos, state)) {
			return null;
		}
		SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
		BakedModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
		return sheet != null ? sheet : this;
	}
	*///?}

	@Override
	public void emitBlockQuads(BlockAndTintGetter level, BlockState state, BlockPos pos, Supplier<RandomSource> random, RenderContext context) {
		if (SnowSheets.hidesLayer(level, pos, state)) {
			return;
		}
		SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
		BakedModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
		if (sheet != null) {
			sheet.emitBlockQuads(level, state, pos, random, context);
			return;
		}
		super.emitBlockQuads(level, state, pos, random, context);
	}
}

//?}
