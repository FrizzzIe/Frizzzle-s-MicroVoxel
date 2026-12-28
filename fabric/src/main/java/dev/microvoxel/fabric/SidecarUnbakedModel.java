//? if >=1.21.5 {
/*package dev.microvoxel.fabric;
import dev.microvoxel.client.model.SidecarModelSet;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.SingleVariant;
import net.minecraft.client.renderer.block.model.Variant;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
final class SidecarUnbakedModel implements BlockStateModel.UnbakedRoot {
 static final ResourceLocation SNOW = ResourceLocation.withDefaultNamespace("block/snow_height2");
 private final SidecarModelSet.Cache cache;
 private final ResourceLocation base;
 private final BlockState state;
 private final boolean snow;
 private BlockStateModel baked;
 SidecarUnbakedModel(SidecarModelSet.Cache cache, ResourceLocation base, BlockState state, boolean snow) {
  this.cache = cache; this.base = base; this.state = state; this.snow = snow;
 }
 @Override public void resolveDependencies(ResolvableModel.Resolver resolver) { resolver.markDependency(base); if (snow) resolver.markDependency(SNOW); }
 @Override public Object visualEqualityGroup(BlockState state) { return this; }
 @Override public synchronized BlockStateModel bake(BlockState state, ModelBaker baker) {
  if (baked == null) baked = new SidecarFabricModel(new SidecarModelSet(cache, new SingleVariant(new Variant(base).bake(baker)), this.state,
    snow ? new SingleVariant(new Variant(SNOW).bake(baker)) : null, Blocks.SNOW.defaultBlockState()));
  return baked;
 }
}
*///?} else if >=1.21.4 {
/*package dev.microvoxel.fabric;
import dev.microvoxel.client.model.SidecarModelSet;
import net.minecraft.client.renderer.block.model.UnbakedBlockStateModel;
import net.minecraft.client.resources.model.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
final class SidecarUnbakedModel implements UnbakedBlockStateModel {
 static final ResourceLocation SNOW = ResourceLocation.withDefaultNamespace("block/snow_height2");
 private final SidecarModelSet.Cache cache;
 private final ResourceLocation base;
 private final BlockState state;
 private final boolean snow;
 private BakedModel baked;
 SidecarUnbakedModel(SidecarModelSet.Cache cache, ResourceLocation base, BlockState state, boolean snow) {
  this.cache = cache; this.base = base; this.state = state; this.snow = snow;
 }
 @Override public void resolveDependencies(ResolvableModel.Resolver resolver) { resolver.resolve(base); if (snow) resolver.resolve(SNOW); }
 @Override public Object visualEqualityGroup(BlockState state) { return this; }
 @Override public synchronized BakedModel bake(ModelBaker baker) {
  if (baked == null) baked = new SidecarFabricModel(new SidecarModelSet(cache, baker.bake(base, BlockModelRotation.X0_Y0), state,
    snow ? baker.bake(SNOW, BlockModelRotation.X0_Y0) : null, Blocks.SNOW.defaultBlockState()));
  return baked;
 }
}
*///?} else {
package dev.microvoxel.fabric;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import dev.microvoxel.client.model.SidecarModelSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class SidecarUnbakedModel implements UnbakedModel {
	/** The model of a layer of snow, from which the snow on terrain takes its look. */
	static final ResourceLocation SNOW = ResourceLocation.withDefaultNamespace("block/snow_height2");

	private final SidecarModelSet.Cache cache;
	private final ResourceLocation base;
	private final BlockState state;
	private final boolean snow;
	private BakedModel baked;

	SidecarUnbakedModel(SidecarModelSet.Cache cache, ResourceLocation base, BlockState state, boolean snow) {
		this.cache = cache;
		this.base = base;
		this.state = state;
		this.snow = snow;
	}

	//? if >=1.21.4 {
	/*@Override public void resolveDependencies(ResolvableModel.Resolver resolver) {
		resolver.resolve(base);
		if (snow) resolver.resolve(SNOW);
	}
	*///?} else if >=1.21.2 {
	/*	@Override public void resolveDependencies(UnbakedModel.Resolver resolver) {
		resolver.resolve(base);
		if (snow) resolver.resolve(SNOW);
	}

	*///?} else {
	@Override public Collection<ResourceLocation> getDependencies() { return snow ? List.of(base, SNOW) : List.of(base); }

	@Override public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
		for (ResourceLocation dependency : getDependencies()) resolver.apply(dependency).resolveParents(resolver);
	}

	//?}
	//? if >=1.21.4 {
	/*@Override public synchronized BakedModel bake(net.minecraft.client.renderer.block.model.TextureSlots textures, ModelBaker baker,
			ModelState transform, boolean ambientOcclusion, boolean usesBlockLight, net.minecraft.client.renderer.block.model.ItemTransforms transforms) {
	*///?} else if >=1.21 {
	@Override public synchronized BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState transform) {
	//?} else {
	/*@Override public synchronized BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState transform, ResourceLocation location) {
	*///?}
		if (baked == null) {
			baked = new SidecarFabricModel(new SidecarModelSet(cache, baker.bake(base, BlockModelRotation.X0_Y0), state,
					snow ? baker.bake(SNOW, BlockModelRotation.X0_Y0) : null, Blocks.SNOW.defaultBlockState()));
		}
		return baked;
	}
}

//?}
