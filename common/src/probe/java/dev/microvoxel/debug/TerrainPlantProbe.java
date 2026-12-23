package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Real vanilla soil, outline, ray, stacking and neighbor-update behavior on temporary sidecar terrain. */
public final class TerrainPlantProbe {
	private record Saved(BlockPos pos, BlockState state, long mask) {}
	private record Plant(Block plant, Block soil, boolean water) {}
	private static final List<Plant> PLANTS = List.of(
			new Plant(Blocks.POPPY, Blocks.GRASS_BLOCK, false), new Plant(Blocks.DANDELION, Blocks.GRASS_BLOCK, false),
			new Plant(Blocks.SHORT_GRASS, Blocks.GRASS_BLOCK, false), new Plant(Blocks.FERN, Blocks.PODZOL, false),
			new Plant(Blocks.OAK_SAPLING, Blocks.DIRT, false), new Plant(Blocks.RED_MUSHROOM, Blocks.MYCELIUM, false),
			new Plant(Blocks.DEAD_BUSH, Blocks.RED_SAND, false), new Plant(Blocks.AZALEA, Blocks.CLAY, false),
			new Plant(Blocks.PINK_PETALS, Blocks.GRASS_BLOCK, false), new Plant(Blocks.BLUE_ORCHID, Blocks.GRASS_BLOCK, false),
			new Plant(Blocks.SEA_PICKLE, Blocks.STONE, true), new Plant(Blocks.SEAGRASS, Blocks.SAND, true));

	private TerrainPlantProbe() {}

	public static void check(ServerLevel level, BlockPos ground) {
		List<Saved> saved = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(ground.offset(-2, 0, -2), ground.offset(2, 4, 2))) {
			BlockPos immutable = pos.immutable();
			saved.add(new Saved(immutable, level.getBlockState(immutable), TerrainStorage.mask(level, immutable)));
			require(level.getBlockState(immutable).isAir(), "Plant fixture must be empty: " + immutable);
		}
		try {
			BlockPos plantPos = ground.above();
			for (Plant plant : PLANTS) {
				clearAbove(level, ground);
				BlockState state = plant.plant.defaultBlockState();
				putGround(level, ground, plant.soil, plant.water, -2L);
				level.setBlock(plantPos, state, 18);
				Vec3 nativeOffset = state.getOffset(level, plantPos);
				var nativeShape = state.getShape(level, plantPos);
				require(state.canSurvive(level, plantPos), "Original material rule rejected " + plant.plant);
				for (int height = 1; height <= 3; height++) {
					putGround(level, ground, plant.soil, plant.water, uniform(height));
					Vec3 offset = state.getOffset(level, plantPos);
					double delta = height * 0.25 - 1;
					require(offset.x == nativeOffset.x && offset.z == nativeOffset.z && close(offset.y, nativeOffset.y + delta), "Plant/model anchor differs: " + plant.plant);
					require(state.canSurvive(level, plantPos), "Supported plant was rejected: " + plant.plant);
					var outline = state.getShape(level, plantPos);
					require(outline.toAabbs().equals(nativeShape.move(0, delta, 0).toAabbs()), "Selection has a missing or doubled offset: " + plant.plant);
					if (plant.plant == Blocks.AZALEA) {
						require(state.getCollisionShape(level, plantPos).toAabbs().equals(outline.toAabbs()), "Plant collision used a position-independent cache");
						require(state.hasLargeCollisionShape(), "Lowered collision cannot be discovered from the cell below");
					}
				}
			}
			checkPicking(level, ground);
			checkStacks(level, ground);
			checkSupportUpdates(level, ground);
			checkFoundations(level, ground);
			Microvoxel.LOGGER.info("[sidecar-plant-probe] PASS plantTypes=12 anchorCases=36 soilRules=true outline=true collision=true lowerCellPicking=true occluder=true doublePlant=true caneStack=true waterRules=true voidRemoval=true foundations=true");
		} finally {
			for (Saved cell : saved) {
				TerrainStorage.set(level.getChunkAt(cell.pos), cell.pos.getX(), cell.pos.getY(), cell.pos.getZ(), cell.mask);
				level.setBlock(cell.pos, cell.state, 18);
			}
		}
	}

	private static void checkPicking(ServerLevel level, BlockPos ground) {
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, uniform(1));
		BlockPos pos = ground.above();
		BlockState flower = Blocks.POPPY.defaultBlockState();
		level.setBlock(pos, flower, 18);
		var box = flower.getShape(level, pos).bounds();
		Vec3 from = new Vec3(ground.getX() - 1.5, ground.getY() + 0.5, pos.getZ() + (box.minZ + box.maxZ) / 2);
		Vec3 to = from.add(4, 0, 0);
		var outline = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
		require(outline.getType() == HitResult.Type.BLOCK && outline.getBlockPos().equals(pos), "DDA could not pick the flower entirely below its native cell: bounds=" + box + " from=" + from + " hit=" + outline.getType() + "/" + outline.getBlockPos()
				+ " direct=" + flower.getShape(level, pos).clip(from, to, pos));
		require(close(outline.getLocation().x, pos.getX() + box.minX), "Picking moved the hit away from the visible outline");
		for (ClipContext.Block mode : List.of(ClipContext.Block.COLLIDER, ClipContext.Block.VISUAL)) {
			require(level.clip(new ClipContext(from, to, mode, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS, "Outline adaptation leaked into " + mode);
		}
		level.setBlock(ground.west(), Blocks.STONE.defaultBlockState(), 18);
		var blocked = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
		require(blocked.getBlockPos().equals(ground.west()), "Picking selected a plant through an earlier solid hit");
		level.setBlock(ground.west(), Blocks.AIR.defaultBlockState(), 18);
	}

	private static void checkStacks(ServerLevel level, BlockPos ground) {
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, uniform(1));
		BlockState lower = Blocks.LILAC.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER);
		BlockState upper = lower.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER);
		level.setBlock(ground.above(), lower, 18);
		level.setBlock(ground.above(2), upper, 18);
		require(lower.canSurvive(level, ground.above()) && upper.canSurvive(level, ground.above(2)), "Double plant lost its native half rule");
		require(lower.getOffset(level, ground.above()).equals(upper.getOffset(level, ground.above(2))), "Double plant halves have different root anchors");
		var lowerBox = lower.getShape(level, ground.above()).bounds();
		var upperBox = upper.getShape(level, ground.above(2)).bounds();
		require(close(lowerBox.maxY, upperBox.minY + 1), "Double plant outlines are discontinuous");
		// Pick a horizontal corner that spills outside both native X/Z coordinates. Vanilla DDA never
		// visits the owning column on this ray; the halo must still return its immutable logical position.
		double px = lowerBox.minX < 0 ? lowerBox.minX + 0.02 : lowerBox.maxX - 0.02;
		double pz = lowerBox.minZ < 0 ? lowerBox.minZ + 0.02 : lowerBox.maxZ - 0.02;
		double direction = px < 0 ? -1 : 1;
		Vec3 corner = new Vec3(ground.getX() + px, ground.getY() + 0.5, ground.getZ() + pz);
		var cornerHit = level.clip(new ClipContext(corner.add(direction * 0.5, 0, 0), corner, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
		require(cornerHit.getType() == HitResult.Type.BLOCK && cornerHit.getBlockPos().equals(ground.above()) && !(cornerHit.getBlockPos() instanceof BlockPos.MutableBlockPos), "Picking missed a lowered plant across a horizontal corner");
		clearAbove(level, ground);
		putGround(level, ground, Blocks.SAND, false, uniform(1));
		level.setBlock(ground.east(), Blocks.WATER.defaultBlockState(), 18);
		BlockState cane = Blocks.SUGAR_CANE.defaultBlockState();
		for (int height = 1; height <= 3; height++) {
			level.setBlock(ground.above(height), cane, 18);
			require(cane.canSurvive(level, ground.above(height)), "Cane lost water/material support");
			require(close(cane.getOffset(level, ground.above(height)).y, -0.75), "Cane segments did not follow their common root");
			require(close(cane.getShape(level, ground.above(height)).min(Direction.Axis.Y), -0.75), "Cane selection stayed at logical height");
		}
		level.setBlock(ground.east(), Blocks.AIR.defaultBlockState(), 18);
		require(!cane.canSurvive(level, ground.above()), "Cane no longer requires adjacent water");
	}

	private static void checkSupportUpdates(ServerLevel level, BlockPos ground) {
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, true, uniform(1));
		require(!Blocks.POPPY.defaultBlockState().canSurvive(level, ground.above()), "Land vegetation survived on open water");
		BlockState lily = Blocks.LILY_PAD.defaultBlockState();
		level.setBlock(ground.above(), lily, 18);
		require(lily.canSurvive(level, ground.above()) && lily.getOffset(level, ground.above()).y == 0, "Floating lily was lowered into terrain");
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, uniform(1));
		BlockState flower = Blocks.POPPY.defaultBlockState();
		level.setBlock(ground.above(), flower, 18);
		BlockState before = level.getBlockState(ground);
		TerrainEdits.set(level, ground, before, Long.MIN_VALUE);
		require(level.getBlockState(ground) == before, "Support check changed the carrier state");
		require(!flower.canSurvive(level, ground.above()) && level.getBlockState(ground.above()).isAir(), "Geometry-only void change left an unsupported plant");
	}

	private static void checkFoundations(ServerLevel level, BlockPos ground) {
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, uniform(1));
		var chunk = level.getChunkAt(ground);
		BlockPos above = ground.above();
		BlockState trunk = Blocks.OAK_LOG.defaultBlockState();
		chunk.setBlockState(above, trunk, false);
		OctantGround.fillUnder(chunk, above, Blocks.AIR.defaultBlockState(), trunk);
		require(chunk.getBlockState(ground).is(Blocks.GRASS_BLOCK) && TerrainStorage.mask(level, ground) == 0, "Solid feature left a floating foundation or orphan geometry");
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, -2L);
		chunk.setBlockState(above, trunk, false);
		OctantGround.fillUnder(chunk, above, Blocks.AIR.defaultBlockState(), trunk);
		require(TerrainStorage.mask(level, ground) == -2L, "Foundation filled a volume that already has a complete top face");
		clearAbove(level, ground);
		putGround(level, ground, Blocks.GRASS_BLOCK, false, uniform(1));
		putGround(level, above, Blocks.STONE, false, 1L);
		OctantGround.fillUnder(chunk, above, Blocks.AIR.defaultBlockState(), level.getBlockState(above));
		require(TerrainStorage.mask(level, ground) == uniform(1), "Placing another carrier completed the surface beneath it");
	}

	private static void clearAbove(ServerLevel level, BlockPos ground) {
		for (int height = 1; height <= 4; height++) level.setBlock(ground.above(height), Blocks.AIR.defaultBlockState(), 18);
	}

	private static void putGround(ServerLevel level, BlockPos pos, Block material, boolean water, long mask) {
		TerrainStorage.set(level.getChunkAt(pos), pos.getX(), pos.getY(), pos.getZ(), mask);
		level.setBlock(pos, OctantBlocks.carrierOf(material).state(water), 18);
	}

	private static long uniform(int height) { return (1L << (16 * height)) - 1; }
	private static boolean close(double a, double b) { return Math.abs(a - b) < 1e-8; }
	private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
