package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainReads;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Material eligibility and geometric support are independent questions. */
public final class TerrainMobRules {
	private TerrainMobRules() { }

	public static boolean canSpawn(BlockState state, BlockState material, BlockGetter level, BlockPos pos, EntityType<?> type) {
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED) || state.hasProperty(TerrainCarrierBlock.LAVALOGGED) && state.getValue(TerrainCarrierBlock.LAVALOGGED) || !material.isValidSpawn(level, pos, type)) return false;
		long mask = TerrainStorage.mask(level, pos);
		// Require all four central microcolumns, rather than accepting a lone edge voxel or missing data.
		return mask != 0 && (QuarterMask.occupiedColumns(mask) & 0x0660) == 0x0660;
	}

	public static BlockPos ground(BlockGetter level, BlockPos feet) {
		return TerrainReads.blockState(level, feet).getBlock() instanceof TerrainCarrierBlock ? feet : feet.below();
	}
}
