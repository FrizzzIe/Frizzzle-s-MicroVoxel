package dev.microvoxel.client.debug;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Check actual baked models and render layers, with the client mixins applied. */
public final class FrozenTerrainModelProbe {
	private static boolean pending = Boolean.getBoolean("microvoxel.ice.modelTest");
	private FrozenTerrainModelProbe() { }

	public static void tick(Minecraft minecraft) {
		if (!pending || minecraft.level == null || minecraft.player == null) return;
		pending = false;
		long mask = QuarterMask.fromCorners(1, 2, 3, 4);
		int checked = 0;
		for (Block base : new Block[] { Blocks.POWDER_SNOW, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE }) {
			for (boolean snow : new boolean[] { false, true }) {
				var state = OctantBlocks.carrierOf(base).state(false).setValue(TerrainCarrierBlock.SNOW, snow);
				var wrapped = minecraft.getBlockRenderer().getBlockModel(state);
				if (!(wrapped instanceof SidecarModelAccess access)) throw new AssertionError("Missing frozen terrain model " + base);
				var model = access.microvoxel$models().model(mask, 0, 0);
				int faces = 0;
				for (int side = 0; side <= 6; side++) {
					for (var quad : model.getQuads(state, side == 6 ? null : Direction.from3DDataValue(side), RandomSource.create(42))) {
						if (quad.getSprite().contents().name().getPath().equals("missingno")) throw new AssertionError("Missing frozen texture " + base);
						faces++;
					}
				}
				if (faces == 0) throw new AssertionError("Empty frozen terrain model " + base);
				if (access.microvoxel$translucent(state) != (base == Blocks.ICE)) throw new AssertionError("Wrong frozen render layer " + base);
				checked++;
			}
		}
		Microvoxel.LOGGER.info("[ice-model-probe] PASS models={} textures=true iceTranslucent=true", checked);
	}
}
