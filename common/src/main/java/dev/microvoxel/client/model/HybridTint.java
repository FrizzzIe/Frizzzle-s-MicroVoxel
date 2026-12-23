package dev.microvoxel.client.model;

import dev.microvoxel.terrain.block.HybridMaterials;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The tint of a face of a block's second material, which is that material's own tint with the material above its
 * lowest byte, so that the block's colour can be told for it as for a block of that material.
 */
public final class HybridTint {
	private HybridTint() {
	}

	/** The face as tinted in a block of another material. Untinted faces are left as they are. */
	public static BakedQuad of(BakedQuad quad, int material) {
		if (QuadAccess.tintIndex(quad) < 0) {
			return quad;
		}
		return QuadAccess.create(QuadAccess.vertices(quad), QuadAccess.tintIndex(quad) | (material + 1) << 8, QuadAccess.direction(quad), QuadAccess.sprite(quad), QuadAccess.shade(quad), QuadAccess.lightEmission(quad));
	}

	/** The colour of a terrain carrier of that base for a tint, which may be of its second material. */
	public static int color(BlockColors colors, BlockState base, BlockAndTintGetter level, BlockPos pos, int tint) {
		if (tint >= 256) {
			Block material = HybridMaterials.block((tint >>> 8) - 1);
			if (material != null) {
				return colors.getColor(material.defaultBlockState(), level, pos, tint & 0xFF);
			}
			tint &= 0xFF;
		}
		return colors.getColor(base, level, pos, tint);
	}
}
