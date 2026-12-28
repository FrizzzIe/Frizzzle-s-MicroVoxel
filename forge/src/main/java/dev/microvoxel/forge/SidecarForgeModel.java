package dev.microvoxel.forge;

import java.util.ArrayList;
import java.util.List;

import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

final class SidecarForgeModel extends BakedModelWrapper<BakedModel> implements SidecarModelAccess {
	private static final ModelProperty<BakedModel> GEOMETRY = new ModelProperty<>();
	private static final ModelProperty<List<BakedQuad>> STONES = new ModelProperty<>();
	private static final int STRIDE = 8;
	private static final ChunkRenderTypeSet SOLID = ChunkRenderTypeSet.of(RenderType.solid());
	private final SidecarModelSet models;

	SidecarForgeModel(SidecarModelSet models) {
		super(models.base());
		this.models = models;
	}

	@Override
	public SidecarModelSet microvoxel$models() {
		return models;
	}

	@Override
	public boolean microvoxel$translucent(BlockState state) {
		return getRenderTypes(state, RandomSource.create(42), ModelData.EMPTY).contains(RenderType.translucent());
	}

	@Override
	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.leaves()) return SOLID;
		return originalModel.getRenderTypes(models.baseState(), random, data);
	}

	@Override
	public boolean useAmbientOcclusion(BlockState state) {
		return originalModel.useAmbientOcclusion(models.baseState());
	}

	@Override
	public boolean useAmbientOcclusion(BlockState state, RenderType renderType) {
		return originalModel.useAmbientOcclusion(models.baseState(), renderType);
	}

	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		ModelData.Builder builder = data.derive().with(GEOMETRY, models.at(level, pos));
		if (!(level instanceof TerrainView view)) {
			return builder.build();
		}
		RockBody[] bodies = view.microvoxel$bodies(pos);
		if (bodies.length == 0) return builder.build();
		List<BakedQuad> stones = new ArrayList<>(0);
		RockSkins.collect(level, pos, bodies, (sprite, positions, texture, colors, lights, normals) -> {
			int[] vertices = new int[4 * STRIDE];
			float nx = 0, ny = 0, nz = 0;
			for (int corner = 0; corner < 4; corner++) {
				int at = corner * STRIDE, color = colors[corner];
				float cx = normals[corner * 3], cy = normals[corner * 3 + 1], cz = normals[corner * 3 + 2];
				nx += cx;
				ny += cy;
				nz += cz;
				vertices[at] = Float.floatToRawIntBits(positions[corner * 3]);
				vertices[at + 1] = Float.floatToRawIntBits(positions[corner * 3 + 1]);
				vertices[at + 2] = Float.floatToRawIntBits(positions[corner * 3 + 2]);
				vertices[at + 3] = color & 0xFF00FF00 | (color & 0xFF) << 16 | color >> 16 & 0xFF;
				vertices[at + 4] = Float.floatToRawIntBits(texture[corner * 2]);
				vertices[at + 5] = Float.floatToRawIntBits(texture[corner * 2 + 1]);
				vertices[at + 6] = lights[corner];
				vertices[at + 7] = (byte) Math.round(cx * 127) & 0xFF | ((byte) Math.round(cy * 127) & 0xFF) << 8 | ((byte) Math.round(cz * 127) & 0xFF) << 16;
			}
			stones.add(new BakedQuad(vertices, -1, Direction.getNearest(nx, ny, nz), sprite, false, false));
		});
		return stones.isEmpty() ? builder.build() : builder.with(STONES, stones).build();
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random) {
		return originalModel.getQuads(baseState(state), side, random);
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType renderType) {
		BakedModel model = data.get(GEOMETRY);
		List<BakedQuad> quads = model == null || model == originalModel
				? originalModel.getQuads(baseState(state), side, random, data, renderType)
				: model.getQuads(state, side, random);
		List<BakedQuad> stones = side == null ? data.get(STONES) : null;
		if (stones == null || renderType != null && getRenderTypes(state, random, data).asList().get(0) != renderType) {
			return quads;
		}
		if (quads.isEmpty()) {
			return stones;
		}
		List<BakedQuad> all = new ArrayList<>(quads.size() + stones.size());
		all.addAll(quads);
		all.addAll(stones);
		return all;
	}

	@Nullable
	private BlockState baseState(@Nullable BlockState state) {
		return state == null ? null : models.baseState();
	}
}
