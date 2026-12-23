package dev.microvoxel.debug;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.sim.impact.TerrainCollapse;
import dev.microvoxel.sim.impact.TerrainImpacts;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Shoots a wall of each kind high above spawn, through the queue and the edits a gun's shots go through; then sets off
 * blasts, and has terrain they leave with nothing under it fall.
 */
public final class ImpactProbe {
	private ImpactProbe() {
	}

	public static void run(MinecraftServer server) {
		ServerLevel level = server.overworld();
		BlockPos origin = level.getSharedSpawnPos().atY(level.getMaxBuildHeight() - 24);
		level.getChunk(origin);
		try {
			check(level.getGameRules().getBoolean(TerrainImpacts.RULE), "the game rule is not on by default");
			BlockPos dirt = origin, stone = origin.south(3), log = origin.south(6), planks = origin.south(9), mob = origin.south(12);
			// Each on planks, as what is shot and left with nothing under it falls.
			for (BlockPos pos : new BlockPos[]{dirt, stone, log, planks, mob}) {
				level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
				level.setBlockAndUpdate(pos.below(), Blocks.OAK_PLANKS.defaultBlockState());
			}
			level.setBlockAndUpdate(dirt, Blocks.DIRT.defaultBlockState());
			level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
			level.setBlockAndUpdate(planks, Blocks.OAK_PLANKS.defaultBlockState());
			level.setBlockAndUpdate(mob, Blocks.DIRT.defaultBlockState());

			shoot(level, dirt, 3, null);
			long dirtMask = mask(level, dirt, Blocks.DIRT);
			int dirtTaken = 64 - Long.bitCount(dirtMask);
			check(Long.bitCount(dirtMask) < 64 && (dirtMask & 1L << QuarterMask.index(0, 2, 2)) == 0, "dirt kept the cell it was shot in");

			shoot(level, stone, 1.5f, null);
			check(level.getBlockState(stone).is(Blocks.STONE), "one weak shot took stone away");
			shoot(level, stone, 1.5f, null);
			check(Long.bitCount(mask(level, stone, Blocks.STONE)) < 64, "chipped stone kept its cell");

			shoot(level, log, 3, null);
			check(Long.bitCount(mask(level, log, Blocks.OAK_WOOD)) < 64, "the log did not become wood with a hole");

			shoot(level, planks, 16, null);
			check(level.getBlockState(planks).is(Blocks.OAK_PLANKS), "planks were shot away");

			level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
			shoot(level, mob, 16, EntityType.ZOMBIE.create(level));
			check(level.getBlockState(mob).is(Blocks.DIRT), "a mob shot terrain away without mob griefing");
			level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(true, server);

			level.getGameRules().getRule(TerrainImpacts.RULE).set(false, server);
			level.setBlockAndUpdate(dirt, Blocks.DIRT.defaultBlockState());
			shoot(level, dirt, 16, null);
			check(level.getBlockState(dirt).is(Blocks.DIRT), "a shot took terrain away with the game rule off");
			level.getGameRules().getRule(TerrainImpacts.RULE).set(true, server);

			int tnt = tnt(level, origin.east(10));
			int[] fell = collapse(server, level, origin.east(20));
			Microvoxel.LOGGER.info("[impact-probe] PASS dirt={} stone={} log={} planksKept=true mobGriefing=true rule=true tntCarriers={} hanging={} blastLanded={}",
					dirtTaken, 64 - Long.bitCount(mask(level, stone, Blocks.STONE)),
					64 - Long.bitCount(mask(level, log, Blocks.OAK_WOOD)), tnt, fell[0], fell[1]);
		} catch (AssertionError failed) {
			Microvoxel.LOGGER.error("[impact-probe] FAIL {}", failed.getMessage());
		}
		server.halt(false);
	}

	/** A vanilla explosion in a cube of dirt, which leaves the edge of what it broke in quarters; returns how many blocks. */
	private static int tnt(ServerLevel level, BlockPos center) {
		fill(level, center.offset(-3, -3, -3), center.offset(3, 3, 3), Blocks.DIRT.defaultBlockState());
		level.explode(null, center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5, 2.5f, Level.ExplosionInteraction.TNT);
		TerrainImpacts.tick(level);
		int carriers = 0;
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-3, -3, -3), center.offset(3, 3, 3))) {
			if (level.getBlockState(pos).getBlock() instanceof TerrainCarrierBlock) carriers++;
		}
		check(carriers > 0, "a vanilla explosion left no quarter terrain");
		fill(level, center.offset(-4, -4, -4), center.offset(4, 4, 4), Blocks.AIR.defaultBlockState());
		return carriers;
	}

	/**
	 * Over a floor of planks: dirt hanging from planks, which falls, dirt on the floor, which stays; and a platform on
	 * a pillar, which falls once a blast takes the pillar away. Returns how many cells of each came down.
	 */
	private static int[] collapse(MinecraftServer server, ServerLevel level, BlockPos at) {
		BlockPos floor = at.below(8);
		fill(level, floor.offset(-6, 0, -6), at.offset(6, 2, 6), Blocks.AIR.defaultBlockState());
		fill(level, floor.offset(-6, 0, -6), floor.offset(6, 0, 6), Blocks.OAK_PLANKS.defaultBlockState());

		BlockPos ceiling = at.offset(-4, 0, 0), hanging = ceiling.below(), resting = floor.offset(-4, 1, 3);
		level.setBlockAndUpdate(ceiling, Blocks.OAK_PLANKS.defaultBlockState());
		level.setBlockAndUpdate(hanging, Blocks.DIRT.defaultBlockState());
		level.setBlockAndUpdate(resting, Blocks.DIRT.defaultBlockState());
		Long2LongOpenHashMap seeds = new Long2LongOpenHashMap();
		seeds.put(hanging.asLong(), QuarterMask.FULL);
		seeds.put(resting.asLong(), QuarterMask.FULL);
		TerrainCollapse.check(level, seeds, null);
		check(level.getBlockState(hanging).isAir(), "dirt hanging from planks did not fall");
		check(level.getBlockState(resting).is(Blocks.DIRT), "dirt on the floor fell");
		land(server, level);
		int hung = cells(level, floor.offset(-4, 1, 0));
		check(hung == 64, "the hanging dirt came down as " + hung + " cells");

		// A pillar of dirt with a platform of it on top, three blocks across.
		BlockPos pillar = floor.above();
		for (int y = 1; y <= 4; y++) level.setBlockAndUpdate(floor.above(y), Blocks.DIRT.defaultBlockState());
		fill(level, floor.offset(-1, 5, -1), floor.offset(1, 5, 1), Blocks.DIRT.defaultBlockState());
		BlockPos neck = floor.above(2);
		TerrainImpacts.blast(level, new Vec3(neck.getX() + 0.5, neck.getY() + 0.5, neck.getZ() + 0.5), 3, null);
		TerrainImpacts.tick(level);
		check(level.getBlockState(neck).isAir(), "the blast left the neck of the pillar: " + level.getBlockState(neck));
		for (BlockPos pos : BlockPos.betweenClosed(floor.offset(-1, 5, -1), floor.offset(1, 5, 1))) {
			check(cells(level, pos) == 0, "the platform stayed up at " + pos);
		}
		land(server, level);
		int landed = 0;
		for (BlockPos pos : BlockPos.betweenClosed(floor.offset(-1, 1, -1), floor.offset(1, 4, 1))) landed += cells(level, pos);
		check(landed > 64, "too little of the platform came down: " + landed);
		check(cells(level, pillar) > 0, "the foot of the pillar was not left");
		fill(level, floor.offset(-6, 0, -6), at.offset(6, 2, 6), Blocks.AIR.defaultBlockState());
		return new int[]{hung, landed};
	}

	/** Lets what is falling come down, as time goes on. */
	private static void land(MinecraftServer server, ServerLevel level) {
		server.getWorldData().overworldData().setGameTime(level.getGameTime() + 100);
		TerrainImpacts.tick(level);
	}

	/** The cells of terrain a block has. */
	private static int cells(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof TerrainCarrierBlock) return Long.bitCount(TerrainCarrierBlock.mask(level, pos));
		return OctantBlocks.carrierOf(state.getBlock()) != null ? 64 : 0;
	}

	private static void fill(ServerLevel level, BlockPos from, BlockPos to, BlockState state) {
		for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
			level.getChunk(pos);
			level.setBlockAndUpdate(pos, state);
		}
	}

	/** At the middle of the west face of a block, cell (0, 2, 2), going east. */
	private static void shoot(ServerLevel level, BlockPos pos, float energy, net.minecraft.world.entity.Entity source) {
		TerrainImpacts.impact(level, new Vec3(pos.getX(), pos.getY() + 0.625, pos.getZ() + 0.625), new Vec3(1, 0, 0), energy, source);
		TerrainImpacts.tick(level);
	}

	/** The cells a block has, which must be a carrier of a material. */
	private static long mask(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.Block material) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) return 0;
		check(state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == material, "not a carrier of " + material + ": " + state);
		return TerrainCarrierBlock.mask(level, pos);
	}

	private static void check(boolean condition, String failure) {
		if (!condition) throw new AssertionError(failure);
	}
}
