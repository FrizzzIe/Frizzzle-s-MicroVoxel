package dev.microvoxel.client.debug;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;

/** Real resource-baked snow tops must cover all sixteen columns at their individual heights. */
public final class TerrainSnowModelProbe {
	private static boolean pending = Boolean.getBoolean("microvoxel.snow.modelTest");
	private TerrainSnowModelProbe() {}

	public static void tick(Minecraft minecraft) {
		if (!pending || minecraft.level == null || minecraft.player == null) return;
		pending = false;
		byte[] heights = {0, 1, 2, 3, 4, 3, 2, 1, 1, 2, 3, 4, 4, 3, 2, 1};
		long mask = QuarterMask.fromColumns(heights);
		int models = 0;
		for (var block : OctantBlocks.carriers()) {
			if (!block.ground()) continue;
			var state = block.state(false).setValue(TerrainCarrierBlock.SNOW, true);
			var wrapped = minecraft.getBlockRenderer().getBlockModel(state);
			if (!(wrapped instanceof SidecarModelAccess access)) throw new AssertionError("No snowy carrier model");
			var model = access.microvoxel$models().model(mask, 0, 0);
			int covered = 0;
			for (int side = 0; side <= 6; side++) {
				for (var quad : model.getQuads(state, side == 6 ? null : Direction.from3DDataValue(side), RandomSource.create(42))) {
					if (quad.getSprite().contents().name().getPath().equals("missingno")) throw new AssertionError("Missing snow texture");
					int[] vertices = quad.getVertices();
					int stride = vertices.length / 4;
					float[] min = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
					float[] max = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
					for (int v = 0; v < 4; v++) for (int axis = 0; axis < 3; axis++) {
						float value = Float.intBitsToFloat(vertices[v * stride + axis]);
						if (!Float.isFinite(value) || value < -0.0001F || value > (axis == 1 ? 1.1251F : 1.0001F)) throw new AssertionError("Invalid snow vertex");
						min[axis] = Math.min(min[axis], value);
						max[axis] = Math.max(max[axis], value);
					}
					if (quad.getDirection() != Direction.UP || !quad.getSprite().contents().name().getPath().equals("block/snow")) continue;
					for (int cell = 0; cell < 16; cell++) {
						float x = (cell & 3) * 0.25F + 0.125F, z = (cell >> 2) * 0.25F + 0.125F;
						if (x > min[0] && x < max[0] && z > min[2] && z < max[2]
								&& Math.abs(min[1] - (heights[cell] * 0.25F + 0.125F)) < 0.0001F) covered |= 1 << cell;
					}
				}
			}
			if (covered != 0xFFFF) throw new AssertionError("Uncovered snow columns for " + block.base() + ": " + Integer.toHexString(covered));
			models++;
		}
		Microvoxel.LOGGER.info("[snow-model-probe] PASS snowyMaterials={} all16Columns=true quarterHeights=0..4 topHeight=1.125 textures=true", models);
	}
}
