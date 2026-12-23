package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Whether a colony of coral lives and dies as vanilla's coral does, and keeps its shape as it dies. */
public final class TerrainCoralProbe {
	private record Saved(BlockPos pos, BlockState state, long mask) {}

	/** The lower three quarters of a block, less a corner. */
	private static final long MASK = (1L << 48) - 1 & ~(1L << QuarterMask.index(0, 2, 0));

	private TerrainCoralProbe() {}

	public static void check(ServerLevel level, BlockPos pos) {
		List<Saved> saved = new ArrayList<>();
		for (BlockPos each : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
			BlockPos immutable = each.immutable();
			saved.add(new Saved(immutable, level.getBlockState(immutable), TerrainStorage.mask(level, immutable)));
			require(level.getBlockState(immutable).isAir(), "Coral fixture must be empty: " + immutable);
		}
		try {
			List<TerrainCarrierBlock> corals = OctantBlocks.corals();
			require(corals.size() == 5, "There are five corals");
			for (TerrainCarrierBlock live : corals) {
				require(live.coral() && !live.ground() && !live.wood(), "A colony is not ground: " + live);
				require(live.defaultBlockState().is(BlockTags.CORAL_BLOCKS), "A colony is of coral: " + live);

				// In the water it lives.
				TerrainEdits.set(level, pos, live.state(true), MASK);
				require(level.getBlockState(pos).is(live) && TerrainStorage.mask(level, pos) == MASK, "A colony was not put: " + live);
				level.getBlockState(pos).tick(level, pos, level.random);
				require(level.getBlockState(pos).is(live), "A colony in the water died: " + live);
				require(!Blocks.SEAGRASS.defaultBlockState().canSurvive(level, pos.above()), "The grass of the sea grows on a colony: " + live);
				require(Blocks.SEA_PICKLE.defaultBlockState().canSurvive(level, pos.above()), "Nothing of a reef grows on a colony: " + live);

				// Beside it too.
				TerrainEdits.set(level, pos, live.state(false), MASK);
				level.setBlock(pos.east(), Blocks.WATER.defaultBlockState(), 18);
				level.getBlockState(pos).tick(level, pos, level.random);
				require(level.getBlockState(pos).is(live), "A colony beside the water died: " + live);
				level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), 18);

				// Out of it it dies, and is of the shape that it was.
				TerrainEdits.set(level, pos, Blocks.AIR.defaultBlockState(), 0);
				TerrainEdits.set(level, pos, live.state(false), MASK);
				require(level.getBlockTicks().hasScheduledTick(pos, live), "A colony out of the water is not to die: " + live);
				level.getBlockState(pos).tick(level, pos, level.random);
				BlockState dead = level.getBlockState(pos);
				require(dead.getBlock() instanceof TerrainCarrierBlock carrier && carrier.coral() && carrier != live
						&& BuiltInRegistries.BLOCK.getKey(carrier.base()).getPath().equals("dead_" + BuiltInRegistries.BLOCK.getKey(live.base()).getPath()),
						"A colony out of the water did not die: " + live + " is " + dead);
				require(TerrainStorage.mask(level, pos) == MASK, "A colony lost its shape as it died: " + live);
				// And is not to die again.
				dead.tick(level, pos, level.random);
				require(level.getBlockState(pos) == dead && TerrainStorage.mask(level, pos) == MASK, "A dead colony changed: " + live);
				TerrainEdits.set(level, pos, Blocks.AIR.defaultBlockState(), 0);
			}
			Microvoxel.LOGGER.info("[sidecar-coral-probe] PASS corals=5 livesInWater=true livesBesideWater=true diesOutOfWater=true keepsShape=true seagrass=false seaPickle=true");
		} finally {
			for (Saved cell : saved) {
				TerrainStorage.set(level.getChunkAt(cell.pos), cell.pos.getX(), cell.pos.getY(), cell.pos.getZ(), cell.mask);
				level.setBlock(cell.pos, cell.state, 18);
			}
		}
	}

	private static void require(boolean valid, String message) {
		if (!valid) throw new IllegalStateException(message);
	}
}
