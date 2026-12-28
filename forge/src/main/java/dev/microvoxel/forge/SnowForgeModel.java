package dev.microvoxel.forge;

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
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

final class SnowForgeModel extends BakedModelWrapper<BakedModel> {
	private static final ModelProperty<BakedModel> SHEET = new ModelProperty<>();
	private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
	private final SidecarModelSet.Cache cache;

	SnowForgeModel(BakedModel original, SidecarModelSet.Cache cache) {
		super(original);
		this.cache = cache;
	}

	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		data = super.getModelData(level, pos, state, data);
		if (SnowSheets.hidesLayer(level, pos, state)) return data.derive().with(HIDDEN, true).build();
		SidecarModelSet terrain = SnowSheets.fullSnowTerrain(cache, level, pos, state);
		BakedModel sheet = terrain == null ? null : terrain.fullSnow(level, pos);
		return sheet == null ? data : data.derive().with(SHEET, sheet).build();
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType renderType) {
		if (data.has(HIDDEN)) return List.of();
		BakedModel sheet = data.get(SHEET);
		return sheet != null ? sheet.getQuads(state, side, random) : super.getQuads(state, side, random, data, renderType);
	}
}
