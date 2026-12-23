package dev.microvoxel.terrain.block;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Snow settles on broad rock benches; narrow stairs on a steep face remain exposed. */
public final class CliffSnow {
	@FunctionalInterface
	interface Surface { double height(double dx, double dz); }

	private CliffSnow() { }

	static boolean retains(Surface surface) {
		double center = surface.height(0, 0), low = center, high = center;
		for (int axis = 0; axis < 2; axis++) for (int side = -1; side <= 1; side += 2) {
			double height = surface.height(axis == 0 ? side * 1.5 : 0, axis == 1 ? side * 1.5 : 0);
			low = Math.min(low, height); high = Math.max(high, height);
		}
		return high - low <= 2.25;
	}

	public static boolean rejectsLayer(BlockGetter level, BlockPos snowPos) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		if (!settings.enabled() || !settings.cliffs() || !settings.snow()) return false;
		BlockPos ground = snowPos.below();
		BlockState state = level.getBlockState(ground);
		BlockState base = state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base().defaultBlockState() : state;
		boolean rock = base.is(BlockTags.BASE_STONE_OVERWORLD) || base.is(BlockTags.TERRACOTTA)
				|| base.is(Blocks.SANDSTONE) || base.is(Blocks.CALCITE) || base.is(Blocks.BASALT);
		return rock && !retains(level, null, ground);
	}

	public static boolean retains(BlockGetter level, ChunkAccess local, BlockPos ground) {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		return retains((dx, dz) -> height(level, local, ground.getX() + 0.375 + dx,
				ground.getY(), ground.getZ() + 0.375 + dz, cursor));
	}

	private static double height(BlockGetter level, ChunkAccess local, double x, int referenceY, double z, BlockPos.MutableBlockPos cursor) {
		int wx = (int) Math.floor(x), wz = (int) Math.floor(z);
		int qx = Math.clamp((int) Math.floor((x - wx) * 4), 0, 3), qz = Math.clamp((int) Math.floor((z - wz) * 4), 0, 3);
		boolean own = local != null && wx >> 4 == local.getPos().x && wz >> 4 == local.getPos().z;
		BlockGetter source = own ? local : level;
		for (int y = Math.min(referenceY + 4, MinecraftAccess.maxYExclusive(source) - 1); y >= Math.max(referenceY - 4, MinecraftAccess.minY(source)); y--) {
			BlockState state = source.getBlockState(cursor.set(wx, y, wz));
			if (state.getBlock() instanceof TerrainCarrierBlock) {
				long mask = own ? TerrainStorage.mask(local, wx, y, wz) : TerrainStorage.mask(level, cursor);
				int height = QuarterMask.height(mask, qx, qz);
				if (height > 0) return y + height * 0.25;
			} else if (state.isSolid() && !state.is(BlockTags.LEAVES) && !state.is(Blocks.SNOW)) return y + 1;
		}
		return referenceY - 4;
	}
}
