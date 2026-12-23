package dev.microvoxel.client.model;

import java.util.List;
import java.util.function.Supplier;

import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.renderer.block.model.BakedQuad;
//? if >=1.21.2 <1.21.4 {
/*import net.minecraft.client.renderer.block.model.BakedOverrides;
*///?} else if <1.21.2 {
import net.minecraft.client.renderer.block.model.ItemOverrides;
//?}
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
//? if <1.21.5 {
import net.minecraft.client.resources.model.BakedModel;
//?}
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** The model of one shape of terrain, its quads made when they are first asked for. */
//? if >=1.21.5 {
/*public class TerrainModel extends BakedModel {
*///?} else {
public class TerrainModel implements BakedModel {
//?}
	private static final Direction[] DIRECTIONS = Direction.values();

	private final BakedModel base;
	/** Makes the quads when they are first asked for; null once it has. */
	private Supplier<Quads> source;
	private volatile Quads quads;

	/**
	 * @param culled   by direction, the quads in the plane of that side of the block, which a neighbour can hide
	 * @param unculled the other quads
	 */
	static final class Quads {
		final List<BakedQuad>[] culled;
		final List<BakedQuad> unculled;

		private Quads(List<BakedQuad>[] culled, List<BakedQuad> unculled) {
			this.culled = culled;
			this.unculled = unculled;
		}

		@SuppressWarnings("unchecked")
		static Quads of(List<BakedQuad>[] culled, List<BakedQuad> unculled) {
			List<BakedQuad>[] sides = new List[DIRECTIONS.length];
			for (Direction side : DIRECTIONS) {
				int index = side.get3DDataValue();
				sides[index] = List.copyOf(culled[index]);
			}
			return new Quads(sides, List.copyOf(unculled));
		}
	}

	/**
	 * @param base   the model of the block the shape is made of, for all but the quads
	 * @param source the quads, which are only made for a shape that is drawn: there are thousands of shapes to
	 *               every block, and few of them anywhere near the player
	 */
	TerrainModel(BakedModel base, Supplier<Quads> source) {
		this.base = base;
		this.source = source;
	}

	Quads quads() {
		Quads result = quads;
		if (result == null) {
			synchronized (this) {
				result = quads;
				if (result == null) {
					quads = result = source.get();
					source = null;
				}
			}
		}
		return result;
	}

	/** Conservative accounting for the bounded sidecar cache. */
	int estimatedBytes() {
		Quads data = quads();
		int bytes = 2048;
		for (BakedQuad quad : data.unculled) bytes += 160 + QuadAccess.vertices(quad).length * 4;
		for (List<BakedQuad> side : data.culled) {
			for (BakedQuad quad : side) bytes += 160 + QuadAccess.vertices(quad).length * 4;
		}
		return bytes;
	}

	/**
	 * Whether a chunk's mesh is being built from this level. Anything else that draws a block, a piston or an
	 * entity carrying one, is not where the level says the block is and must not look at the blocks around it.
	 */
	public static boolean isTerrainBuild(BlockAndTintGetter level) {
		// Minecraft's region and Sodium's slice are the block views that are given the geometry of what they
		// hold, which is what tells them without linking against Sodium or comparing the names of classes.
		return level instanceof TerrainView;
	}

	@Override
	public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
		Quads quads = quads();
		return side == null ? quads.unculled : quads.culled[side.get3DDataValue()];
	}

	@Override
	public boolean useAmbientOcclusion() {
		return base.useAmbientOcclusion();
	}

	//? if <1.21.5 {
	@Override
	public boolean isGui3d() {
		return base.isGui3d();
	}
	//?}

	//? if <1.21.5 {
	@Override
	public boolean usesBlockLight() {
		return base.usesBlockLight();
	}
	//?}

	//? if <1.21.4 {
	@Override
	public boolean isCustomRenderer() {
		return false;
	}
	//?}

	@Override
	public TextureAtlasSprite getParticleIcon() {
		return base.getParticleIcon();
	}

	//? if <1.21.5 {
	@Override
	public ItemTransforms getTransforms() {
		return base.getTransforms();
	}
	//?}

	//? if >=1.21.2 <1.21.4 {
	/*	@Override
	public BakedOverrides overrides() {
		return BakedOverrides.EMPTY;
	}
	*///?} else if <1.21.2 {
	@Override
	public ItemOverrides getOverrides() {
		return ItemOverrides.EMPTY;
	}
	//?}
}
