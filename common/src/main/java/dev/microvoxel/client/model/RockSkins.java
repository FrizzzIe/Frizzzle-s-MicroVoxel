package dev.microvoxel.client.model;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.rock.RockMaterials;
import dev.microvoxel.terrain.rock.RockSkin;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The faces of the tilted stones that are drawn with a block, lit.
 *
 * <p>The game lights a face by the block it is in front of, which a face that lies at an angle across several
 * blocks is not. So these are lit here, each corner by the light of the open space in front of it and darker
 * the less of that there is, and are given to the game as lit already.
 *
 * <p>A stone that is drawn smooth is shaded corner by corner, by the way out of it at each, and so is round.
 *
 * <p>The rocks of the stone seas have textures of their own, baked by {@code tools/rock_textures}, that are
 * {@link RockSkin#SPAN} blocks wide, of weathered grey rock with some lichen on it. A rock that has none is drawn
 * with its block's texture, a block of it in each block of the stone's.
 */
public final class RockSkins {
	/** How far in front of a corner the light that falls on it is looked for. */
	private static final double AHEAD = 1.0;
	/** How far from the block they are drawn with the blocks are that a build of it can be sure to know. */
	private static final int KNOWN = 2, SPAN = KNOWN * 2 + 1;
	/** The textures of the rocks that have their own, by their numbers. */
	private static final ResourceLocation[] BAKED = { Microvoxel.id("rock/andesite"), Microvoxel.id("rock/stone"), Microvoxel.id("rock/tuff") };

	/** What is told of each piece: its four corners, anticlockwise as seen from outside the stone. */
	public interface Sink {
		/**
		 * @param positions from the corner of the block the piece is drawn with
		 * @param texture   on the atlas the sprite is of
		 * @param colors    as alpha, red, green and blue from the highest byte down
		 * @param lights    packed as the game packs the light of the sky and of blocks
		 * @param normals   the way out of the stone at each corner
		 */
		void piece(TextureAtlasSprite sprite, float[] positions, float[] texture, int[] colors, int[] lights, float[] normals);
	}

 private static float shrink(TextureAtlasSprite sprite) {
//? if >=1.21.11 {
/*// Sprites now have padded atlas borders; their UV range is already safe.
return 0;
*///?} else {
return sprite.uvShrinkRatio();
//?}
 }

	private RockSkins() {
	}

	/** Tells the pieces of stone that are drawn with a block, of a level that a chunk's mesh is built from. */
	public static void collect(BlockAndTintGetter level, BlockPos pos, Sink sink) {
		if (!(level instanceof TerrainView view)) {
			return;
		}
		collect(level, pos, view.microvoxel$bodies(pos), sink);
	}

	/** Uses the bodies already read from this build's terrain view. */
	public static void collect(BlockAndTintGetter level, BlockPos pos, RockBody[] bodies, Sink sink) {
		if (bodies.length == 0) {
			return;
		}
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		Light light = null;
		float[] positions = null, texture = null;
		int[] colors = null, lights = null;
		boolean cubes = MicrovoxelConfig.view().cubeStones();
		for (RockBody body : bodies) {
			if (body.cells(x, y, z) == 0) {
				continue;
			}
			RockSkin.Piece[] pieces = body.skin(cubes).at(body, x, y, z);
			if (pieces.length == 0) {
				continue;
			}
			if (light == null) {
				light = new Light(level, x, y, z);
				positions = new float[12];
				texture = new float[8];
				colors = new int[4];
				lights = new int[4];
			}
			TextureAtlasSprite sprite = null;
			int material = body.material();
			if (material >= 0 && material < BAKED.length) {
				//? if >=1.21.9 {
/*TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS);
*///?} else {
TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
//?}

				sprite = atlas.getSprite(BAKED[material]);
				if (missing(sprite)) {
					sprite = null;
				}
			}
			boolean own = sprite != null;
			if (!own) {
				//? if >=1.21.5 {
/*sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(RockMaterials.state(material)).particleIcon();
*///?} else {
sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(RockMaterials.state(material)).getParticleIcon();
//?}

			}
			float u0 = sprite.getU0(), u1 = sprite.getU1(), v0 = sprite.getV0(), v1 = sprite.getV1(), shrink = shrink(sprite);
			// No two stones are quite of one colour.
			int hash = body.hashCode() * 0x9E3779B9;
			float tone = 0.86F + (hash >>> 24) / 255F * 0.14F, warmth = ((hash >>> 16 & 255) / 255F - 0.5F) * 0.05F;
			for (RockSkin.Piece piece : pieces) {
				float[] mapped = piece.texture(), normals = piece.normals();
				// The block of the texture the piece is in, which a texture of a block wide is all of.
				float blockU = 0, blockV = 0, scale = 1;
				if (!own) {
					blockU = (float) Math.floor((mapped[0] + mapped[2] + mapped[4] + mapped[6]) / 4 * RockSkin.SPAN);
					blockV = (float) Math.floor((mapped[1] + mapped[3] + mapped[5] + mapped[7]) / 4 * RockSkin.SPAN);
					scale = RockSkin.SPAN;
				}
				for (int corner = 0; corner < 4; corner++) {
					float nx = normals[corner * 3], ny = normals[corner * 3 + 1], nz = normals[corner * 3 + 2];
					// As the game shades the sides of a block, for a side that faces between them.
					float facing = nx * nx * 0.6F + nz * nz * 0.8F + ny * ny * (ny > 0 ? 1.0F : 0.5F);
					double px = piece.positions()[corner * 3], py = piece.positions()[corner * 3 + 1], pz = piece.positions()[corner * 3 + 2];
					positions[corner * 3] = (float) (px - x);
					positions[corner * 3 + 1] = (float) (py - y);
					positions[corner * 3 + 2] = (float) (pz - z);
					float u = Mth.clamp(mapped[corner * 2] * scale - blockU, 0, 1), v = Mth.clamp(mapped[corner * 2 + 1] * scale - blockV, 0, 1);
					texture[corner * 2] = Mth.lerp(Mth.lerp(shrink, u, 0.5F), u0, u1);
					texture[corner * 2 + 1] = Mth.lerp(Mth.lerp(shrink, v, 0.5F), v0, v1);
					light.look(px + nx * AHEAD, py + ny * AHEAD, pz + nz * AHEAD);
					lights[corner] = light.packed;
					float shade = facing * (0.4F + 0.6F * light.open) * tone;
					int red = Math.min(255, Math.round(255 * shade * (1 + warmth))), green = Math.min(255, Math.round(255 * shade)),
							blue = Math.min(255, Math.round(255 * shade * (1 - warmth)));
					colors[corner] = 0xFF000000 | red << 16 | green << 8 | blue;
				}
				sink.piece(sprite, positions, texture, colors, lights, normals);
			}
		}
	}

	private static boolean missing(TextureAtlasSprite sprite) {
		return sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation());
	}

	/** The light and the open space about a block, looked up as they are asked for and once each. */
	private static final class Light {
		private final BlockAndTintGetter level;
		private final int x, y, z;
		private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		private final boolean[] known = new boolean[SPAN * SPAN * SPAN];
		private final int[] light = new int[SPAN * SPAN * SPAN];
		private final float[] room = new float[SPAN * SPAN * SPAN];
		/** Of the last place looked at: its light, and how much of what is about it is open. */
		int packed;
		float open;

		Light(BlockAndTintGetter level, int x, int y, int z) {
			this.level = level;
			this.x = x;
			this.y = y;
			this.z = z;
		}

		void look(double px, double py, double pz) {
			double fx = px - 0.5, fy = py - 0.5, fz = pz - 0.5;
			int bx = Mth.floor(fx), by = Mth.floor(fy), bz = Mth.floor(fz);
			float tx = (float) (fx - bx), ty = (float) (fy - by), tz = (float) (fz - bz);
			float all = 0, clear = 0, sky = 0, block = 0, anySky = 0, anyBlock = 0;
			for (int corner = 0; corner < 8; corner++) {
				int dx = corner & 1, dy = corner >> 1 & 1, dz = corner >> 2;
				float weight = (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty) * (dz == 0 ? 1 - tz : tz);
				if (weight <= 0) {
					continue;
				}
				int index = index(bx + dx, by + dy, bz + dz);
				float space = room[index];
				int here = light[index];
				all += weight;
				clear += weight * space;
				block += weight * space * (here >> 4 & 0xF);
				sky += weight * space * (here >> 20 & 0xF);
				anyBlock += weight * (here >> 4 & 0xF);
				anySky += weight * (here >> 20 & 0xF);
			}
			if (clear > 0.02F * all) {
				block /= clear;
				sky /= clear;
			} else {
				// Shut in on all sides: what light there is in the stone itself.
				block = anyBlock / all;
				sky = anySky / all;
			}
			open = clear / all;
			packed = Math.min(240, Math.round(block * 16)) | Math.min(240, Math.round(sky * 16)) << 16;
		}

		private int index(int blockX, int blockY, int blockZ) {
			// What is further than a build knows of is taken to be as the nearest that it does know.
			int dx = Mth.clamp(blockX - x, -KNOWN, KNOWN), dy = Mth.clamp(blockY - y, -KNOWN, KNOWN), dz = Mth.clamp(blockZ - z, -KNOWN, KNOWN);
			int index = dx + KNOWN + SPAN * (dz + KNOWN + SPAN * (dy + KNOWN));
			if (!known[index]) {
				known[index] = true;
				at.set(x + dx, y + dy, z + dz);
				BlockState state = level.getBlockState(at);
				light[index] = //? if >=1.21.5 {
/*LevelRenderer.getLightColor(LevelRenderer.BrightnessGetter.DEFAULT, level, state, at)
*///?} else {
LevelRenderer.getLightColor(level, state, at)
//?}
;
				if (state.getBlock() instanceof TerrainCarrierBlock) {
					long mask = TerrainStorage.mask(level, at);
					room[index] = mask == 0 ? 0 : 1 - Long.bitCount(mask) / 64F;
				} else {
					room[index] = TerrainFaceOcclusion.solidRender(state, level, at) ? 0 : 1;
				}
			}
			return index;
		}
	}
}
