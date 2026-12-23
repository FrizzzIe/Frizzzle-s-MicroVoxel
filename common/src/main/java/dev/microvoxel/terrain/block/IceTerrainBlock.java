package dev.microvoxel.terrain.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class IceTerrainBlock extends TerrainCarrierBlock {
	public IceTerrainBlock() { super(Blocks.ICE); }
	@Override protected boolean isRandomlyTicking(BlockState state) { return true; }
	@Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		super.randomTick(state, level, pos, random);
		Blocks.ICE.defaultBlockState().randomTick(level, pos, random);
	}
	@Override public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity entity, ItemStack tool) {
		Blocks.ICE.playerDestroy(level, player, pos, state, entity, tool);
	}
}
