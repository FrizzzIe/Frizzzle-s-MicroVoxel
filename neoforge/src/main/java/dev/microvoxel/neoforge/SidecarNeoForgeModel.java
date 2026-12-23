//? if >=1.21.11 {
/*package dev.microvoxel.neoforge;
import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
final class SidecarNeoForgeModel implements DynamicBlockStateModel, SidecarModelAccess {
 private static final int STRIDE = 8;
 private final SidecarModelSet models;
 SidecarNeoForgeModel(SidecarModelSet models) { this.models = models; }
 @Override public SidecarModelSet microvoxel$models() { return models; }
 @Override public TextureAtlasSprite particleIcon() { return models.base().particleIcon(); }
 @Override public boolean microvoxel$translucent(BlockState state) {
  return net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state) == net.minecraft.client.renderer.chunk.ChunkSectionLayer.TRANSLUCENT;
 }
 @Override public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockModelPart> parts) {
  models.at(level, pos).collectParts(random, parts);
  List<BakedQuad> stones = new ArrayList<>();
		RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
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
				// Red first in memory, where it is the third byte of what is told here.
				vertices[at + 3] = color & 0xFF00FF00 | (color & 0xFF) << 16 | color >> 16 & 0xFF;
				vertices[at + 4] = Float.floatToRawIntBits(texture[corner * 2]);
				vertices[at + 5] = Float.floatToRawIntBits(texture[corner * 2 + 1]);
				vertices[at + 6] = lights[corner];
				vertices[at + 7] = (byte) Math.round(cx * 127) & 0xFF | ((byte) Math.round(cy * 127) & 0xFF) << 8 | ((byte) Math.round(cz * 127) & 0xFF) << 16;
			}
			var quad = dev.microvoxel.client.model.QuadAccess.create(vertices, -1, Direction.getApproximateNearest(nx, ny, nz), sprite, false, 0);
   stones.add(new BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(), quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), -1, quad.direction(), sprite, false, 0,
     net.neoforged.neoforge.client.model.quad.BakedNormals.of(vertices[7], vertices[15], vertices[23], vertices[31]),
     net.neoforged.neoforge.client.model.quad.BakedColors.of(colors[0], colors[1], colors[2], colors[3]), false));
		});
  if (!stones.isEmpty()) parts.add(new BlockModelPart() {
   @Override public List<BakedQuad> getQuads(Direction side) { return side == null ? stones : List.of(); }
   @Override public boolean useAmbientOcclusion() { return false; }
   @Override public TextureAtlasSprite particleIcon() { return SidecarNeoForgeModel.this.particleIcon(); }
  });
 }
}

*///?} else {
//? if >=1.21.5 {
/*package dev.microvoxel.neoforge;
import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
final class SidecarNeoForgeModel implements DynamicBlockStateModel, SidecarModelAccess {
 private static final int STRIDE = 8;
 private final SidecarModelSet models;
 SidecarNeoForgeModel(SidecarModelSet models) { this.models = models; }
 @Override public SidecarModelSet microvoxel$models() { return models; }
 @Override public TextureAtlasSprite particleIcon() { return models.base().particleIcon(); }
 @Override public boolean microvoxel$translucent(BlockState state) {
  return SidecarModelAccess.super.microvoxel$translucent(state);
 }
 @Override public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockModelPart> parts) {
  models.at(level, pos).collectParts(random, parts);
  List<BakedQuad> stones = new ArrayList<>();
		RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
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
				// Red first in memory, where it is the third byte of what is told here.
				vertices[at + 3] = color & 0xFF00FF00 | (color & 0xFF) << 16 | color >> 16 & 0xFF;
				vertices[at + 4] = Float.floatToRawIntBits(texture[corner * 2]);
				vertices[at + 5] = Float.floatToRawIntBits(texture[corner * 2 + 1]);
				vertices[at + 6] = lights[corner];
				vertices[at + 7] = (byte) Math.round(cx * 127) & 0xFF | ((byte) Math.round(cy * 127) & 0xFF) << 8 | ((byte) Math.round(cz * 127) & 0xFF) << 16;
			}
			stones.add(new BakedQuad(vertices, -1, Direction.getApproximateNearest(nx, ny, nz), sprite, false, 0, false));
		});
  if (!stones.isEmpty()) parts.add(new BlockModelPart() {
   @Override public List<BakedQuad> getQuads(Direction side) { return side == null ? stones : List.of(); }
   @Override public boolean useAmbientOcclusion() { return false; }
   @Override public TextureAtlasSprite particleIcon() { return SidecarNeoForgeModel.this.particleIcon(); }
  });
 }
}
*///?} else {
package dev.microvoxel.neoforge;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainView;
import dev.microvoxel.terrain.rock.RockBody;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
//? if >=1.21.4 {
/*import net.minecraft.client.resources.model.DelegateBakedModel;
*///?} else {
import net.neoforged.neoforge.client.model.BakedModelWrapper;
//?}
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;

//? if >=1.21.4 {
/*final class SidecarNeoForgeModel extends DelegateBakedModel implements SidecarModelAccess {
*///?} else {
final class SidecarNeoForgeModel extends BakedModelWrapper<BakedModel> implements SidecarModelAccess {
//?}
	private static final ModelProperty<BakedModel> GEOMETRY = new ModelProperty<>();
	/** The faces of the tilted stones that are drawn with the block, lit as they are made. */
	private static final ModelProperty<List<BakedQuad>> STONES = new ModelProperty<>();
	/** Ints per vertex of a baked quad: position, colour, texture, light, normal. */
	private static final int STRIDE = 8;
	private static final ChunkRenderTypeSet SOLID = ChunkRenderTypeSet.of(RenderType.solid());
	private final SidecarModelSet models;
 //? if >=1.21.4 {
 /*private final BakedModel originalModel;
 *///?}

	SidecarNeoForgeModel(SidecarModelSet models) {
		super(models.base());
  //? if >=1.21.4 {
  /*this.originalModel = models.base();
  *///?}
		this.models = models;
	}

	@Override public SidecarModelSet microvoxel$models() { return models; }
	@Override public boolean microvoxel$translucent(BlockState state) {
		return getRenderTypes(state, RandomSource.create(42), ModelData.EMPTY).contains(RenderType.translucent());
	}

	@Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		// Leaves in quarter cells are drawn solid, or a clump of them would be hollow to whoever looked into it.
		if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.leaves()) return SOLID;
		return originalModel.getRenderTypes(models.baseState(), random, data);
	}

	@Override public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType renderType) {
		return originalModel.useAmbientOcclusion(models.baseState(), data, renderType);
	}

	@Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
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
				// Red first in memory, where it is the third byte of what is told here.
				vertices[at + 3] = color & 0xFF00FF00 | (color & 0xFF) << 16 | color >> 16 & 0xFF;
				vertices[at + 4] = Float.floatToRawIntBits(texture[corner * 2]);
				vertices[at + 5] = Float.floatToRawIntBits(texture[corner * 2 + 1]);
				vertices[at + 6] = lights[corner];
				vertices[at + 7] = (byte) Math.round(cx * 127) & 0xFF | ((byte) Math.round(cy * 127) & 0xFF) << 8 | ((byte) Math.round(cz * 127) & 0xFF) << 16;
			}
	//? if >=1.21.2 {
	/*			stones.add(new BakedQuad(vertices, -1, Direction.getApproximateNearest(nx, ny, nz), sprite, false, 0, false));
	*///?} else {
			stones.add(new BakedQuad(vertices, -1, Direction.getNearest(nx, ny, nz), sprite, false, false));
	//?}
		});
		return stones.isEmpty() ? builder.build() : builder.with(STONES, stones).build();
	}

	@Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random) {
		return originalModel.getQuads(baseState(state), side, random);
	}

	@Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType renderType) {
		BakedModel model = data.get(GEOMETRY);
		// Non-terrain views also put the base model in GEOMETRY; it still needs its original state.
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
		// A null state denotes an item query, which must stay null for the base model.
		return state == null ? null : models.baseState();
	}
}

//?}

//?}
