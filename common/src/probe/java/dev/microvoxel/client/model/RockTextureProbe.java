package dev.microvoxel.client.model;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;

/** Check real baked rock UVs: quarter-step side faces must retain the texture at their original height. */
public final class RockTextureProbe {
	private static boolean checked;
	private RockTextureProbe() { }

	public static void validate(Minecraft minecraft) {
		if (checked) return;
		checked = true;
		byte[] levels = {1, 2, 3, 4, 1, 2, 3, 4, 1, 2, 3, 4, 1, 2, 3, 4};
		long mask = QuarterMask.fromColumns(levels);
		int tested = 0;
		for (var block : new net.minecraft.world.level.block.Block[] {Blocks.STONE, Blocks.SANDSTONE, Blocks.GRANITE, Blocks.CALCITE, Blocks.BASALT}) {
			var state = OctantBlocks.carrierOf(block).state(false);
			var wrapped = minecraft.getBlockRenderer().getBlockModel(state);
			if (!(wrapped instanceof SidecarModelAccess access)) throw new AssertionError("Missing rock carrier model");
			var models = access.microvoxel$models();
			var model = models.model(mask, 0, 0);
			for (int side = 0; side <= 6; side++) {
				for (var quad : model.getQuads(state, side == 6 ? null : Direction.from3DDataValue(side), RandomSource.create(42))) {
					if (quad.getDirection().getAxis() == Direction.Axis.Y) continue;
					QuadFace cut = QuadFace.of(quad);
					if (cut == null) throw new AssertionError("Non-flat rock face");
					boolean matched = false;
					for (var source : models.base().getQuads(block.defaultBlockState(), quad.getDirection(), RandomSource.create(42))) {
						QuadFace original = QuadFace.of(source);
						if (original == null || source.getSprite() != quad.getSprite()) continue;
						float[] from = {1, 1, 1}, to = {0, 0, 0}, shift = new float[3];
						for (int v = 0; v < 4; v++) for (int axis = 0; axis < 3; axis++) {
							float position = QuadFace.position(quad.getVertices(), v, axis);
							from[axis] = Math.min(from[axis], position); to[axis] = Math.max(to[axis], position);
						}
						shift[cut.normal()] = cut.plane() - original.plane();
						var expected = original.cut(shift, from, to);
						if (expected == null) continue;
						for (int v = 0; v < 4; v++) for (int uv = 4; uv < 6; uv++) {
							float actual = Float.intBitsToFloat(quad.getVertices()[v * QuadFace.STRIDE + uv]);
							float want = Float.intBitsToFloat(expected.getVertices()[v * QuadFace.STRIDE + uv]);
							if (Math.abs(actual - want) > 1.0E-6F) throw new AssertionError("Rock texture restarts at quarter-step: " + block);
						}
						matched = true;
					}
					if (!matched) throw new AssertionError("No original texture for rock face");
					tested++;
				}
			}
		}
		if (tested < 50) throw new AssertionError("Too few rock quarter-step faces: " + tested);
		Microvoxel.LOGGER.info("[rock-texture-probe] PASS materials=5 sideFaces={} quarterSteps=1..4 originalHeightUVs=true", tested);
	}
}
