package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.goal.EatBlockGoal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Actual vanilla spawn placement, goals, navigation and movement in a restored isolated fixture. */
public final class TerrainMobProbe {
	private record Saved(BlockPos pos, BlockState state, long mask) {}
	private TerrainMobProbe() {}

	public static void check(ServerLevel level, BlockPos spawn) {
		BlockPos origin = new BlockPos((spawn.getX() & ~15) + 15, level.getMaxBuildHeight() - 16, spawn.getZ());
		List<Saved> saved = new ArrayList<>();
		Cow cow = new Cow(EntityType.COW, level) { @Override protected void registerGoals() {} };
		Sheep sheep = new Sheep(EntityType.SHEEP, level) { @Override protected void registerGoals() {} };
		boolean griefing = level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
		try {
			for (int x = -2; x <= 10; x++) for (int z = -2; z <= 2; z++) for (int y = -1; y <= 6; y++) {
				BlockPos pos = origin.offset(x, y, z);
				saved.add(new Saved(pos, level.getBlockState(pos), TerrainStorage.mask(level, pos)));
				put(level, pos, y == -1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 0);
			}
			for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
				carrier.base().builtInRegistryHolder().tags().forEach(tag ->
					require(carrier.defaultBlockState().is(tag), "Missing inherited material tag: " + tag));
			}
			BlockState grass = OctantBlocks.carrierOf(Blocks.GRASS_BLOCK).state(false);
			require(!grass.is(Blocks.GRASS_BLOCK), "Carrier registry identity must remain intact");
			EnderMan enderman = new EnderMan(EntityType.ENDERMAN, level);
			try {
				enderman.setCarriedBlock(grass);
				require(enderman.getCarriedBlock().is(Blocks.GRASS_BLOCK), "Enderman retained orphan carrier state");
				enderman.setCarriedBlock(Blocks.STONE.defaultBlockState());
				require(enderman.getCarriedBlock().is(Blocks.STONE), "Ordinary carried block changed");
				enderman.setCarriedBlock(null);
				require(enderman.getCarriedBlock() == null, "Empty carried block changed");
			} finally { enderman.discard(); }
			for (int h = 1; h <= 3; h++) {
				put(level, origin, grass, slab(h));
				require(SpawnPlacements.isSpawnPositionOk(EntityType.COW, level, origin.above()), "Native cow placement rejected height " + h);
				cow.setPos(origin.getX() + .5, origin.getY() + 1, origin.getZ() + .5);
				require(cow.checkSpawnRules(level, MobSpawnType.NATURAL) && cow.checkSpawnObstruction(level), "Native natural cow spawn rules rejected quarter grass");
			}
			put(level, origin.above(), Blocks.STONE.defaultBlockState(), 0);
			require(!SpawnPlacements.isSpawnPositionOk(EntityType.COW, level, origin.above()), "Spawn ignored occupied headroom");
			put(level, origin.above(), Blocks.AIR.defaultBlockState(), 0);
			put(level, origin, grass.setValue(TerrainCarrierBlock.WATERLOGGED, true), slab(1));
			require(!SpawnPlacements.isSpawnPositionOk(EntityType.COW, level, origin.above()), "Waterlogged surface accepted spawn");
			for (long mask : new long[] {0, 1}) {
				put(level, origin, grass, mask);
				require(!SpawnPlacements.isSpawnPositionOk(EntityType.COW, level, origin.above()), "Missing or edge-only support accepted spawn");
			}
			put(level, origin, grass, slab(1));
			cow.setPos(origin.getX() + .5, origin.getY() + .25, origin.getZ() + .5);
			require(cow.getWalkTargetValue(origin, level) == 10, "Cow lost grass preference at quarter feet");
			sheep.setPos(cow.getX(), cow.getY(), cow.getZ());
			for (boolean allow : new boolean[] {false, true}) {
				level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(allow, level.getServer());
				put(level, origin, grass, slab(1));
				EatBlockGoal goal = new EatBlockGoal(sheep);
				boolean eligible = false;
				for (int attempt = 0; attempt < 20000 && !eligible; attempt++) eligible = goal.canUse();
				require(eligible, "Native sheep goal cannot recognize quarter grass");
				goal.start();
				for (int tick = 0; tick < 40; tick++) goal.tick();
				BlockState result = level.getBlockState(origin);
				require(result.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == (allow ? Blocks.DIRT : Blocks.GRASS_BLOCK), "Grazing material or mobGriefing rule changed");
				require(TerrainStorage.mask(level, origin) == slab(1), "Grazing destroyed geometry");
			}
			for (int x = -2; x <= 10; x++) for (int z = -2; z <= 2; z++) for (int y = 0; y < 4; y++) {
				int h = Math.clamp(x + 3 - y * 4, 0, 4);
				long mask = slab(h);
				put(level, origin.offset(x, y, z), h == 0 ? Blocks.AIR.defaultBlockState() : h == 4 ? Blocks.GRASS_BLOCK.defaultBlockState() : grass, h == 4 ? 0 : mask);
			}
			int ticks = 0;
			for (int direction : new int[] {1, -1}) {
				cow.setPos(origin.getX() + (direction > 0 ? -1.5 : 9.5), origin.getY() + 5, origin.getZ() + .5);
				cow.setDeltaMovement(Vec3.ZERO);
				cow.setOnGround(false);
				cow.move(MoverType.SELF, new Vec3(0, -6, 0));
				require(cow.onGround(), "Cow did not land on ramp");
				BlockPos target = origin.offset(direction > 0 ? 9 : -2, 5, 0);
				var path = cow.getNavigation().createPath(target, 0);
				require(path != null && path.canReach(), "Native navigation cannot reach quarter ramp direction=" + direction);
				if (direction > 0) require(path.getNode(0).y == origin.getY() + 1, "Quarter-height start was inside terrain");
				cow.getNavigation().moveTo(path, 1);
				for (int tick = 0; tick < 300 && !cow.getNavigation().isDone(); tick++) {
					cow.fallDistance = 0;
					cow.tick();
					require(level.noCollision(cow, cow.getBoundingBox().deflate(1e-6)), "Cow penetrated terrain during navigation");
					ticks++;
				}
				require(Math.abs(cow.getX() - target.getX() - .5) < 1.5, "Cow stuck following quarter ramp: " + cow.position());
			}
			for (int z = -2; z <= 2; z++) for (int y = 0; y <= 5; y++) put(level, origin.offset(4, y, z), Blocks.STONE.defaultBlockState(), 0);
			cow.setPos(origin.getX() - 1.5, origin.getY() + .25, origin.getZ() + .5);
			cow.setOnGround(true);
			var blocked = cow.getNavigation().createPath(origin.offset(9, 5, 0), 0);
			require(blocked == null || !blocked.canReach(), "Navigation treated solid wall as passable");
			Microvoxel.LOGGER.info("[sidecar-mob-probe] PASS inheritedTags=true nativeSpawn=true grazing=true mobGriefing=true endermanMaterial=true cowNavigationTicks={} quarterStart=true bothDirections=true wallBlocked=true penetration=false chunkBoundary=true", ticks);
		} finally {
			cow.discard(); sheep.discard();
			level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(griefing, level.getServer());
			for (Saved cell : saved) put(level, cell.pos(), cell.state(), cell.mask());
		}
	}

	private static long slab(int height) {
		return height == 4 ? QuarterMask.FULL : height == 0 ? 0 : (1L << height * 16) - 1;
	}
	private static void put(ServerLevel level, BlockPos pos, BlockState state, long mask) {
		TerrainStorage.set(level.getChunkAt(pos), pos.getX(), pos.getY(), pos.getZ(), mask);
		level.setBlock(pos, state, 18);
	}
	private static void require(boolean valid, String message) {
		if (!valid) throw new IllegalStateException(message);
	}
}
