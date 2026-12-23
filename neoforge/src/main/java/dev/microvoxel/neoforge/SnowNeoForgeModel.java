//? if >=1.21.5 {
/*package dev.microvoxel.neoforge;
import java.util.List;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SnowSheets;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
final class SnowNeoForgeModel implements DynamicBlockStateModel {
 private final BlockStateModel original;
 private final SidecarModelSet.Cache cache;
 SnowNeoForgeModel(BlockStateModel original, SidecarModelSet.Cache cache) { this.original = original; this.cache = cache; }
 @Override public TextureAtlasSprite particleIcon() { return original.particleIcon(); }
 @Override public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockModelPart> parts) {
  if (SnowSheets.hidesLayer(level, pos, state)) return;
  SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
  BlockStateModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
  if (sheet != null) { sheet.collectParts(random, parts); return; }
  original.collectParts(level, pos, state, random, parts);
 }
}
*///?} else {
package dev.microvoxel.neoforge;

import java.util.List;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SnowSheets;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21.4 {
/*import net.minecraft.client.resources.model.DelegateBakedModel;
*///?} else {
import net.neoforged.neoforge.client.model.BakedModelWrapper;
//?}
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/**
 * Full snow blocks (including tagged wind slab and crust) and snow-covered full ground blocks drawn as part of the
 * fitted snow surface, plus thin vanilla snow layers hidden when the fitted surface below stands in for them. See
 * {@link SnowSheets}.
 */
//? if >=1.21.4 {
/*final class SnowNeoForgeModel extends DelegateBakedModel {
*///?} else {
final class SnowNeoForgeModel extends BakedModelWrapper<BakedModel> {
//?}
	private static final ModelProperty<BakedModel> SHEET = new ModelProperty<>();
	private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
	private final SidecarModelSet.Cache cache;

	SnowNeoForgeModel(BakedModel original, SidecarModelSet.Cache cache) {
		super(original);
		this.cache = cache;
	}

	@Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		data = super.getModelData(level, pos, state, data);
		if (SnowSheets.hidesLayer(level, pos, state)) return data.derive().with(HIDDEN, true).build();
		SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
		BakedModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
		return sheet == null ? data : data.derive().with(SHEET, sheet).build();
	}

	@Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType renderType) {
		if (data.has(HIDDEN)) return List.of();
		BakedModel sheet = data.get(SHEET);
		return sheet != null ? sheet.getQuads(state, side, random) : super.getQuads(state, side, random, data, renderType);
	}
}

//?}
