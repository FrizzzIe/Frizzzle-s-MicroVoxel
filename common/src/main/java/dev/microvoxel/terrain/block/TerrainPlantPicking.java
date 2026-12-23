package dev.microvoxel.terrain.block;

import dev.microvoxel.mixin.ClipContextAccessor;
import dev.microvoxel.terrain.storage.TerrainReads;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Outline picking for the part of a lowered plant that occupies the native cell below its owner. */
public final class TerrainPlantPicking {
	private static final double EPSILON = 1e-7;

	private TerrainPlantPicking() {
	}

	public static BlockHitResult clip(BlockGetter level, ClipContext context, BlockHitResult original) {
		if (((ClipContextAccessor) context).microvoxel$blockMode() != ClipContext.Block.OUTLINE) return original;
		Vec3 from = context.getFrom();
		Vec3 end = original.getType() == HitResult.Type.MISS ? context.getTo() : original.getLocation();
		BlockPos.MutableBlockPos candidate = new BlockPos.MutableBlockPos();
		BlockHitResult plant = BlockGetter.traverseBlocks(from, end, context, (query, cell) -> {
			BlockHitResult nearest = null;
			double distance = Double.MAX_VALUE;
			// Random X/Z offsets can cross either horizontal edge. The one-cell halo handles corners too.
			for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
				candidate.set(cell.getX() + dx, cell.getY() + 1, cell.getZ() + dz);
				if (level.isOutsideBuildHeight(candidate)) continue;
				var state = TerrainReads.blockState(level, candidate);
				if (!OctantGround.hasCutSupport(state, level, candidate)) continue;
				var shape = query.getBlockShape(state, level, candidate);
				if (shape.isEmpty() || shape.min(net.minecraft.core.Direction.Axis.Y) >= 0) continue;
				BlockHitResult hit = shape.clip(from, end, candidate);
				if (hit == null || !inCell(hit.getLocation(), cell)) continue;
				double squared = from.distanceToSqr(hit.getLocation());
				if (squared < distance) {
					nearest = hit.withPosition(candidate.immutable());
					distance = squared;
				}
			}
			return nearest;
		}, query -> null);
		return plant == null || original.getType() != HitResult.Type.MISS && from.distanceToSqr(original.getLocation()) < from.distanceToSqr(plant.getLocation()) ? original : plant;
	}

	private static boolean inCell(Vec3 hit, BlockPos cell) {
		return hit.x >= cell.getX() - EPSILON && hit.x <= cell.getX() + 1 + EPSILON
				&& hit.y >= cell.getY() - EPSILON && hit.y <= cell.getY() + 1 + EPSILON
				&& hit.z >= cell.getZ() - EPSILON && hit.z <= cell.getZ() + 1 + EPSILON;
	}
}
