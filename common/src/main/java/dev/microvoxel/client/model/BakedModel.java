package dev.microvoxel.client.model;

//? if >=1.21.5 {
/*import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

// Terrain geometry is a single part; vanilla source models can contain several parts.
public abstract class BakedModel implements BlockStateModel {
 public abstract List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random);
 public abstract TextureAtlasSprite getParticleIcon();
 public abstract boolean useAmbientOcclusion();
 private final BlockModelPart part = new BlockModelPart() {
  @Override public List<BakedQuad> getQuads(Direction side) { return BakedModel.this.getQuads(null, side, RandomSource.create(42)); }
  @Override public boolean useAmbientOcclusion() { return BakedModel.this.useAmbientOcclusion(); }
  @Override public TextureAtlasSprite particleIcon() { return BakedModel.this.getParticleIcon(); }
 };
 @Override public TextureAtlasSprite particleIcon() { return getParticleIcon(); }
 @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) { parts.add(part); }
 public static BakedModel wrap(BlockStateModel model) {
  if (model instanceof BakedModel baked) return baked;
  return new BakedModel() {
   @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
    List<BakedQuad> quads = new ArrayList<>();
    for (BlockModelPart part : model.collectParts(random)) quads.addAll(part.getQuads(side));
    return quads;
   }
   @Override public TextureAtlasSprite getParticleIcon() { return model.particleIcon(); }
   @Override public boolean useAmbientOcclusion() {
    var parts = model.collectParts(RandomSource.create(42));
    return parts.isEmpty() || parts.getFirst().useAmbientOcclusion();
   }
  };
 }
}
*///?}
