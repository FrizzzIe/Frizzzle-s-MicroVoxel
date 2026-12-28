//? if >=1.21.6 {
/*package dev.microvoxel.fabric;
import java.util.List;
import java.util.function.Predicate;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.fabricmc.fabric.api.renderer.v1.Renderer;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
final class SidecarFabricModel implements BlockStateModel, SidecarModelAccess {

 private final SidecarModelSet models;
 SidecarFabricModel(SidecarModelSet models) { this.models = models; }
 @Override public SidecarModelSet microvoxel$models() { return models; }
 @Override public TextureAtlasSprite particleIcon() { return models.base().particleIcon(); }
 @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) { models.base().collectParts(random, parts); }
 @Override public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
  models.at(level, pos).emitQuads(emitter, level, pos, state, random, cullTest);
		RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
			for (int corner = 0; corner < 4; corner++) {
				emitter.pos(corner, positions[corner * 3], positions[corner * 3 + 1], positions[corner * 3 + 2]).color(corner, colors[corner])
						.uv(corner, texture[corner * 2], texture[corner * 2 + 1]).lightmap(corner, lights[corner]).normal(corner, normals[corner * 3], normals[corner * 3 + 1], normals[corner * 3 + 2]);
			}
			emitter.cullFace(null).ambientOcclusion(TriState.FALSE).diffuseShade(false).tintIndex(-1).emit();
		});
 }
}

*///?} else {
//? if >=1.21.5 {
/*package dev.microvoxel.fabric;
import java.util.List;
import java.util.function.Predicate;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
final class SidecarFabricModel implements BlockStateModel, SidecarModelAccess {
 private static RenderMaterial lit;
 private final SidecarModelSet models;
 SidecarFabricModel(SidecarModelSet models) { this.models = models; }
 @Override public SidecarModelSet microvoxel$models() { return models; }
 @Override public TextureAtlasSprite particleIcon() { return models.base().particleIcon(); }
 @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) { models.base().collectParts(random, parts); }
 @Override public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
  models.at(level, pos).emitQuads(emitter, level, pos, state, random, cullTest);
		RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
			if (lit == null) {
				lit = Renderer.get().materialFinder().ambientOcclusion(TriState.FALSE).disableDiffuse(true).find();
			}

			for (int corner = 0; corner < 4; corner++) {
				emitter.pos(corner, positions[corner * 3], positions[corner * 3 + 1], positions[corner * 3 + 2]).color(corner, colors[corner])
						.uv(corner, texture[corner * 2], texture[corner * 2 + 1]).lightmap(corner, lights[corner]).normal(corner, normals[corner * 3], normals[corner * 3 + 1], normals[corner * 3 + 2]);
			}
			emitter.cullFace(null).material(lit).tintIndex(-1).emit();
		});
 }
}
*///?} else if >=1.21.4 {
/*package dev.microvoxel.fabric;
import java.util.function.Predicate;
import java.util.function.Supplier;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.resources.model.DelegateBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
final class SidecarFabricModel extends DelegateBakedModel implements SidecarModelAccess {
 private static RenderMaterial lit;
 private final SidecarModelSet models;
 SidecarFabricModel(SidecarModelSet models) { super(models.base()); this.models = models; }
 @Override public boolean isVanillaAdapter() { return false; }
 @Override public SidecarModelSet microvoxel$models() { return models; }
 @Override public void emitBlockQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockState state, BlockPos pos, Supplier<RandomSource> random, Predicate<Direction> cullTest) {
  models.at(level, pos).emitBlockQuads(emitter, level, state, pos, random, cullTest);
  RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
   if (lit == null) lit = Renderer.get().materialFinder().ambientOcclusion(TriState.FALSE).disableDiffuse(true).find();
   for (int corner = 0; corner < 4; corner++) {
    emitter.pos(corner, positions[corner * 3], positions[corner * 3 + 1], positions[corner * 3 + 2]).color(corner, colors[corner])
      .uv(corner, texture[corner * 2], texture[corner * 2 + 1]).lightmap(corner, lights[corner]).normal(corner, normals[corner * 3], normals[corner * 3 + 1], normals[corner * 3 + 2]);
   }
   emitter.cullFace(null).material(lit).tintIndex(-1).emit();
  });
 }
}
*///?} else {
package dev.microvoxel.fabric;

import java.util.function.Supplier;
import dev.microvoxel.client.model.RockSkins;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.model.SidecarModelAccess;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Every terrain build selects geometry from the captured view, even when face culling is disabled. */
//? if <1.21 {
/*final class SidecarFabricModel extends ForwardingBakedModel implements SidecarModelAccess, dev.microvoxel.client.model.Sodium05BlockModel {
*///?} else {
final class SidecarFabricModel extends ForwardingBakedModel implements SidecarModelAccess {
//?}
	/** For the faces of tilted stones, which are lit as they are made: neither shaded nor shadowed again. */
	private static RenderMaterial lit;
	private final SidecarModelSet models;

	SidecarFabricModel(SidecarModelSet models) {
	//? if >=1.21.1 && <1.21.2 {
		super(models.base());
	//?} else {
	/*		this.wrapped = models.base();
	*///?}
		this.models = models;
	}

	@Override public boolean isVanillaAdapter() { return false; }
	@Override public SidecarModelSet microvoxel$models() { return models; }

	//? if <1.21 {
	/*@Override
	public net.minecraft.client.resources.model.BakedModel microvoxel$resolve(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		net.minecraft.client.resources.model.BakedModel geometry = models.at(level, pos);
		if (!(level instanceof dev.microvoxel.terrain.storage.TerrainView view)) {
			return geometry;
		}
		dev.microvoxel.terrain.rock.RockBody[] bodies = view.microvoxel$bodies(pos);
		if (bodies.length == 0) {
			return geometry;
		}
		java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> stones = new java.util.ArrayList<>();
		RockSkins.collect(level, pos, bodies, (sprite, positions, texture, colors, lights, normals) -> {
			int[] vertices = new int[4 * 8];
			float nx = 0, ny = 0, nz = 0;
			for (int corner = 0; corner < 4; corner++) {
				int at = corner * 8, color = colors[corner];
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
				vertices[at + 7] = (byte) Math.round(cx * 127) & 0xFF
						| ((byte) Math.round(cy * 127) & 0xFF) << 8
						| ((byte) Math.round(cz * 127) & 0xFF) << 16;
			}
			stones.add(new net.minecraft.client.renderer.block.model.BakedQuad(
					vertices, -1, net.minecraft.core.Direction.getNearest(nx, ny, nz), sprite, false));
		});
		if (stones.isEmpty()) {
			return geometry;
		}
		return new ForwardingBakedModel() {
			{ this.wrapped = geometry; }

			@Override
			public java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(
					BlockState blockState, net.minecraft.core.Direction side, RandomSource random) {
				java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> quads = geometry.getQuads(blockState, side, random);
				if (side != null) return quads;
				if (quads.isEmpty()) return stones;
				java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> all = new java.util.ArrayList<>(quads.size() + stones.size());
				all.addAll(quads);
				all.addAll(stones);
				return all;
			}
		};
	}
	*///?}

	@Override
	public void emitBlockQuads(BlockAndTintGetter level, BlockState state, BlockPos pos, Supplier<RandomSource> random, RenderContext context) {
		models.at(level, pos).emitBlockQuads(level, state, pos, random, context);
		RockSkins.collect(level, pos, (sprite, positions, texture, colors, lights, normals) -> {
			if (lit == null) {
				lit = RendererAccess.INSTANCE.getRenderer().materialFinder().ambientOcclusion(TriState.FALSE).disableDiffuse(true).find();
			}
			QuadEmitter emitter = context.getEmitter();
			for (int corner = 0; corner < 4; corner++) {
				emitter.pos(corner, positions[corner * 3], positions[corner * 3 + 1], positions[corner * 3 + 2]).color(corner, colors[corner])
						.uv(corner, texture[corner * 2], texture[corner * 2 + 1]).lightmap(corner, lights[corner]).normal(corner, normals[corner * 3], normals[corner * 3 + 1], normals[corner * 3 + 2]);
			}
			emitter.cullFace(null).material(lit).colorIndex(-1).emit();
		});
	}
}

//?}

//?}
