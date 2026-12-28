package dev.microvoxel.entity;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.PowderSnowTerrainBlock;
import dev.microvoxel.terrain.block.SnowTerrainBlock;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainPowderSnow;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterNavigation;
import dev.microvoxel.terrain.snow.DeepSnow;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainReads;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Micro-voxel pathfinding semantics and step-vs-jump movement control helpers. */
public final class TerrainNavigation {
	private TerrainNavigation() {
	}

	/** Vanilla rounds low-height feet into the carrier cell; blocked carriers need the cell above them. */
	public static int nodeY(Mob mob, int rounded) {
		if (!mob.onGround() || mob.isInWaterOrBubble() || mob.isInLava()) {
			return rounded;
		}
		BlockPos pos = mob.blockPosition();
		if (rounded != pos.getY()) {
			return rounded;
		}
		BlockState state = TerrainReads.blockState(mob.level(), pos);
		return isSupportedInsideBlockedCarrier(mob, state, pos) ? rounded + 1 : rounded;
	}

	/** Effective solid occupancy mask for walking/collision at {@code pos}. */
	public static long collisionMask(BlockState state, BlockGetter level, BlockPos pos) {
		long mask = TerrainStorage.mask(level, pos);
		if (mask == 0) {
			return QuarterMask.FULL;
		}
		if (state.getBlock() instanceof SnowTerrainBlock && state.getValue(SnowTerrainBlock.PACKED)
				&& !state.getValue(TerrainCarrierBlock.SNOW) && level instanceof Level) {
			return DeepSnow.held(level, pos, mask);
		}
		return mask;
	}

	/**
	 * Whether a carrier block sits strictly below half a block ({@code < 0.5}) and rests on solid ground,
	 * so land path nodes sit inside it (like vanilla thin snow) instead of being pushed a full block up.
	 */
	public static boolean isLowWalkableCarrier(BlockState state, BlockGetter level, BlockPos pos) {
		if (!(state.getBlock() instanceof TerrainCarrierBlock) || state.getBlock() instanceof PowderSnowTerrainBlock) {
			return false;
		}
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED) || state.getValue(TerrainCarrierBlock.LAVALOGGED)) {
			return false;
		}
		long mask = collisionMask(state, level, pos);
		boolean snow = state.getValue(TerrainCarrierBlock.SNOW);
		TerrainFine fine = snow || level == EmptyBlockGetter.INSTANCE ? null : TerrainStorage.fine(level, pos);
		if (!QuarterNavigation.isLowTerrain(mask, snow, fine)) {
			return false;
		}
		BlockPos belowPos = pos.below();
		BlockState below = TerrainReads.blockState(level, belowPos);
		if (below.isAir() || !below.getFluidState().isEmpty()) {
			return false;
		}
		if (below.getBlock() instanceof TerrainCarrierBlock) {
			if (below.getBlock() instanceof PowderSnowTerrainBlock) {
				return false;
			}
			long belowMask = collisionMask(below, level, belowPos);
			return (QuarterMask.boundary(belowMask, 1, true) & QuarterMask.occupiedColumns(mask)) != 0;
		}
		return below.isFaceSturdy(level, belowPos, Direction.UP);
	}

	/**
	 * Classifies a {@link TerrainCarrierBlock} for {@link WalkNodeEvaluator#getPathTypeFromState},
	 * returning {@code null} for non-carrier blocks so vanilla handles them unchanged.
	 */
	@Nullable
	public static PathType carrierPathType(BlockGetter level, BlockPos pos) {
		BlockState state = TerrainReads.blockState(level, pos);
		if (!(state.getBlock() instanceof TerrainCarrierBlock)) {
			return null;
		}
		if (TerrainPowderSnow.is(state)) {
			return PathType.POWDER_SNOW;
		}
		if (state.getValue(TerrainCarrierBlock.LAVALOGGED)) {
			return PathType.LAVA;
		}
		if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
			long mask = collisionMask(state, level, pos);
			return QuarterNavigation.isShallowWaterTerrain(mask) ? PathType.WATER : PathType.BLOCKED;
		}
		return isLowWalkableCarrier(state, level, pos) ? PathType.OPEN : PathType.BLOCKED;
	}

	/**
	 * Fast bitwise floor height for {@link WalkNodeEvaluator#getFloorLevel(BlockGetter, BlockPos)},
	 * returning {@link Double#NaN} when neither {@code pos} nor {@code pos.below()} is a carrier.
	 */
	public static double floorLevel(BlockGetter level, BlockPos pos) {
		BlockState atPos = TerrainReads.blockState(level, pos);
		if (atPos.getBlock() instanceof TerrainCarrierBlock && isLowWalkableCarrier(atPos, level, pos)) {
			return pos.getY() + representativeHeight(atPos, level, pos, true);
		}
		BlockPos belowPos = pos.below();
		BlockState below = TerrainReads.blockState(level, belowPos);
		if (below.getBlock() instanceof TerrainCarrierBlock && !(below.getBlock() instanceof PowderSnowTerrainBlock)) {
			return belowPos.getY() + representativeHeight(below, level, belowPos, false);
		}
		return Double.NaN;
	}

	/** Footprint-aware ground Y for {@link net.minecraft.world.entity.ai.navigation.PathNavigation#getGroundY}. */
	public static double targetGroundY(Mob mob, Level level, Vec3 target) {
		BlockPos blockPos = BlockPos.containing(target);
		double halfW = mob.getBbWidth() * 0.5;
		BlockState atPos = TerrainReads.blockState(level, blockPos);
		if (atPos.getBlock() instanceof TerrainCarrierBlock && isLowWalkableCarrier(atPos, level, blockPos)) {
			double h = footprintHeight(atPos, level, blockPos, target.x - halfW, target.x + halfW, target.z - halfW, target.z + halfW);
			return h > 0.0 ? blockPos.getY() + h : blockPos.getY();
		}
		BlockPos belowPos = blockPos.below();
		BlockState below = TerrainReads.blockState(level, belowPos);
		if (below.getBlock() instanceof TerrainCarrierBlock && !(below.getBlock() instanceof PowderSnowTerrainBlock)) {
			double h = footprintHeight(below, level, belowPos, target.x - halfW, target.x + halfW, target.z - halfW, target.z + halfW);
			return belowPos.getY() + (h > 0.0 ? h : representativeHeight(below, level, belowPos, false));
		}
		return Double.NaN;
	}

	/**
	 * Vertical distance to the active path waypoint. Uses a fast threshold exit so vanilla blocks pay
	 * a single comparison; on micro-voxel nodes, compares against the real floor height rather than
	 * the integer node Y so mobs on low/fine surfaces never stall at waypoint centers.
	 */
	public static double waypointVerticalDistance(Mob mob, Level level, BlockPos nodePos, double vanillaDy) {
		if (vanillaDy < 0.85) {
			return vanillaDy;
		}
		double floorY = floorLevel(level, nodePos);
		if (Double.isNaN(floorY)) {
			return vanillaDy;
		}
		return Math.min(vanillaDy, Math.abs(mob.getY() - floorY));
	}

	/** Whether {@code pos} is a stable random-stroll destination supported by a micro-voxel carrier. */
	public static boolean isStableDestination(Level level, BlockPos pos) {
		BlockState atPos = TerrainReads.blockState(level, pos);
		if (atPos.getBlock() instanceof TerrainCarrierBlock && isLowWalkableCarrier(atPos, level, pos)) {
			return true;
		}
		BlockPos belowPos = pos.below();
		BlockState below = TerrainReads.blockState(level, belowPos);
		if (!(below.getBlock() instanceof TerrainCarrierBlock) || below.getBlock() instanceof PowderSnowTerrainBlock) {
			return false;
		}
		if (below.getValue(TerrainCarrierBlock.WATERLOGGED) || below.getValue(TerrainCarrierBlock.LAVALOGGED)) {
			return false;
		}
		return QuarterNavigation.hasStableSupport(collisionMask(below, level, belowPos));
	}

	/** Pulls a target resolved immediately above a low-walkable carrier back into the carrier cell itself. */
	public static BlockPos resolveTargetPos(Level level, BlockPos resolved) {
		BlockPos below = resolved.below();
		BlockState state = TerrainReads.blockState(level, below);
		return state.getBlock() instanceof TerrainCarrierBlock && isLowWalkableCarrier(state, level, below) ? below : resolved;
	}

	/**
	 * Allows diagonal movement across a micro-voxel slope when one or both adjacent cardinal nodes sit
	 * one integer Y higher solely because a carrier crossed 0.5, yet the real floor step is within
	 * {@link Mob#maxUpStep()}.
	 */
	public static boolean canDiagonalStepUp(Mob mob, BlockGetter level, Node root, @Nullable Node adj1, @Nullable Node adj2) {
		if (adj1 == null || adj2 == null) {
			return false;
		}
		if (adj1.y > root.y + 1 || adj2.y > root.y + 1 || (adj1.y <= root.y && adj2.y <= root.y)) {
			return false;
		}
		if (adj1.type == PathType.WALKABLE_DOOR || adj2.type == PathType.WALKABLE_DOOR
				|| adj1.type == PathType.FENCE || adj2.type == PathType.FENCE) {
			return false;
		}
		if ((adj1.y >= root.y && adj1.costMalus < 0.0F) || (adj2.y >= root.y && adj2.costMalus < 0.0F)) {
			return false;
		}
		double rootFloor = WalkNodeEvaluator.getFloorLevel(level, new BlockPos(root.x, root.y, root.z));
		double maxStep = mob.maxUpStep();
		if (adj1.y == root.y + 1 && !isGentleCarrierStep(level, adj1, rootFloor, maxStep)) {
			return false;
		}
		if (adj2.y == root.y + 1 && !isGentleCarrierStep(level, adj2, rootFloor, maxStep)) {
			return false;
		}
		return true;
	}

	private static boolean isGentleCarrierStep(BlockGetter level, Node adj, double rootFloor, double maxStep) {
		BlockPos below = new BlockPos(adj.x, adj.y - 1, adj.z);
		if (!(TerrainReads.blockState(level, below).getBlock() instanceof TerrainCarrierBlock)) {
			return false;
		}
		double adjFloor = WalkNodeEvaluator.getFloorLevel(level, new BlockPos(adj.x, adj.y, adj.z));
		return adjFloor - rootFloor <= maxStep + 1e-4;
	}

	/**
	 * Whether a mob that is supported inside a blocked (non-low) carrier at {@code pos} needs its
	 * start/surface node Y shifted up to {@code pos.getY() + 1}. Supports quarter, eighth ({@link TerrainFine}),
	 * snowy and packed-snow carriers.
	 */
	public static boolean isSupportedInsideBlockedCarrier(Mob mob, BlockState state, BlockPos pos) {
		if (!(state.getBlock() instanceof TerrainCarrierBlock) || state.getBlock() instanceof PowderSnowTerrainBlock) {
			return false;
		}
		if (isLowWalkableCarrier(state, mob.level(), pos)) {
			return false;
		}
		AABB box = mob.getBoundingBox();
		double h = footprintHeight(state, mob.level(), pos, box.minX, box.maxX, box.minZ, box.maxZ);
		if (h <= 0.0) {
			return false;
		}
		double localY = mob.getY() - pos.getY();
		return localY > 1e-4 && localY <= h + 1e-3;
	}

	/**
	 * Replaces vanilla's whole-block {@code max(Y)} jump trigger with a short forward step-vs-jump probe
	 * whenever a mob is walking on or onto micro-voxel terrain. Returns {@code false} when the mob can
	 * walk flat, downhill, or auto-step smoothly via {@code Entity.collide()}.
	 */
	public static boolean shouldJump(Mob mob, double wantedX, double wantedY, double wantedZ) {
		if (mob.isInWater() || mob.isInLava() || mob.onClimbable()) {
			return true;
		}
		Level level = mob.level();
		if (!isNearCarrier(level, mob, wantedX, wantedY, wantedZ)) {
			return true;
		}
		double dx = wantedX - mob.getX();
		double dz = wantedZ - mob.getZ();
		double horizSqr = dx * dx + dz * dz;
		double maxUpStep = mob.maxUpStep();
		if (horizSqr < 1e-6) {
			return wantedY - mob.getY() > maxUpStep;
		}
		double horizDist = Math.sqrt(horizSqr);
		double probeDist = Math.min(horizDist, Math.max(0.28, mob.getSpeed() * 1.25));
		double stepX = dx / horizDist * probeDist;
		double stepZ = dz / horizDist * probeDist;
		AABB box = mob.getBoundingBox();
		// Flat or downhill ahead: never hop.
		if (level.noCollision(mob, box.move(stepX, 0.01, stepZ))) {
			return false;
		}
		// Auto-steppable ahead: let Entity.collide() climb smoothly without jumping.
		if (maxUpStep > 0.01 && level.noCollision(mob, box.move(stepX, maxUpStep - 1e-4, stepZ))) {
			return false;
		}
		// Low-ceiling fallback for a single quarter step when full maxUpStep grazed a ceiling.
		if (maxUpStep > 0.26 && level.noCollision(mob, box.move(stepX, 0.26, stepZ))) {
			return false;
		}
		// Genuinely blocked beyond maxUpStep: jump only if jumping can clear the ledge.
		return canClearByJumping(mob, level, box, stepX, stepZ, maxUpStep);
	}

	/**
	 * Fallback jump check invoked only when {@code mob.horizontalCollision && mob.onGround()} is true
	 * on micro-voxel terrain, catching {@code >= 0.75} lips when {@code wantedY} was lower than the lip.
	 */
	public static boolean shouldJumpOverLip(Mob mob, double wantedX, double wantedY, double wantedZ) {
		if (!mob.horizontalCollision || !mob.onGround() || mob.isInWater() || mob.isInLava() || mob.onClimbable()) {
			return false;
		}
		Level level = mob.level();
		if (!isNearCarrier(level, mob, wantedX, wantedY, wantedZ)) {
			return false;
		}
		double dx = wantedX - mob.getX();
		double dz = wantedZ - mob.getZ();
		double horizSqr = dx * dx + dz * dz;
		if (horizSqr < 1e-6) {
			return false;
		}
		double horizDist = Math.sqrt(horizSqr);
		double probeDist = Math.min(horizDist, Math.max(0.28, mob.getSpeed() * 1.25));
		double stepX = dx / horizDist * probeDist;
		double stepZ = dz / horizDist * probeDist;
		BlockPos ahead = BlockPos.containing(mob.getX() + stepX, mob.getY() + 0.1, mob.getZ() + stepZ);
		BlockState aheadState = TerrainReads.blockState(level, ahead);
		if (aheadState.is(BlockTags.DOORS) || aheadState.is(BlockTags.FENCES) || aheadState.is(BlockTags.WALLS)) {
			return false;
		}
		AABB box = mob.getBoundingBox();
		double maxUpStep = mob.maxUpStep();
		if (level.noCollision(mob, box.move(stepX, 0.01, stepZ))) {
			return false;
		}
		if (maxUpStep > 0.01 && level.noCollision(mob, box.move(stepX, maxUpStep - 1e-4, stepZ))) {
			return false;
		}
		if (maxUpStep > 0.26 && level.noCollision(mob, box.move(stepX, 0.26, stepZ))) {
			return false;
		}
		return canClearByJumping(mob, level, box, stepX, stepZ, maxUpStep);
	}

	private static boolean canClearByJumping(Mob mob, Level level, AABB box, double stepX, double stepZ, double maxUpStep) {
		double lowJump = Math.max(0.76, maxUpStep + 0.15);
		return level.noCollision(mob, box.move(stepX, lowJump, stepZ))
				|| level.noCollision(mob, box.move(stepX, 1.01, stepZ))
				|| level.noCollision(mob, box.move(stepX, 1.13, stepZ));
	}

	private static boolean isNearCarrier(Level level, Mob mob, double wantedX, double wantedY, double wantedZ) {
		BlockPos feetPos = mob.blockPosition();
		if (TerrainReads.blockState(level, feetPos).getBlock() instanceof TerrainCarrierBlock
				|| TerrainReads.blockState(level, feetPos.below()).getBlock() instanceof TerrainCarrierBlock) {
			return true;
		}
		BlockPos targetPos = BlockPos.containing(wantedX, wantedY - 0.1, wantedZ);
		return TerrainReads.blockState(level, targetPos).getBlock() instanceof TerrainCarrierBlock
				|| TerrainReads.blockState(level, targetPos.above()).getBlock() instanceof TerrainCarrierBlock;
	}

	private static double representativeHeight(BlockState state, BlockGetter level, BlockPos pos, boolean fallbackToZeroWhenCenterEmpty) {
		long mask = collisionMask(state, level, pos);
		boolean snow = state.getValue(TerrainCarrierBlock.SNOW);
		int belowTop = snow ? OctantGround.snowSupport(level, pos.below()) : 0;
		TerrainFine fine = snow || level == EmptyBlockGetter.INSTANCE ? null : TerrainStorage.fine(level, pos);
		return QuarterNavigation.representativeFloorHeight(mask, snow, belowTop, fine, fallbackToZeroWhenCenterEmpty);
	}

	private static double footprintHeight(BlockState state, BlockGetter level, BlockPos pos,
			double worldMinX, double worldMaxX, double worldMinZ, double worldMaxZ) {
		long mask = collisionMask(state, level, pos);
		boolean snow = state.getValue(TerrainCarrierBlock.SNOW);
		int belowTop = snow ? OctantGround.snowSupport(level, pos.below()) : 0;
		TerrainFine fine = snow || level == EmptyBlockGetter.INSTANCE ? null : TerrainStorage.fine(level, pos);
		return QuarterNavigation.heightInRegion(mask, snow, belowTop, fine,
				worldMinX - pos.getX(), worldMaxX - pos.getX(),
				worldMinZ - pos.getZ(), worldMaxZ - pos.getZ());
	}
}
