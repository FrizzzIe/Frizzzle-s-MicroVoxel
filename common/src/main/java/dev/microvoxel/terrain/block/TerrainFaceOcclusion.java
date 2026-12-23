package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSnow;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.snow.SnowColumns;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Face decisions for position-owned geometry must bypass caches keyed only by BlockState. */
public final class TerrainFaceOcclusion {
	private TerrainFaceOcclusion() {}

	public static boolean involvesCarrier(BlockState state, BlockState neighbor) {
		return state.getBlock() instanceof TerrainCarrierBlock || neighbor.getBlock() instanceof TerrainCarrierBlock;
	}

	public static boolean shouldDraw(BlockState state, BlockState neighbor, BlockGetter view, BlockPos pos,
			Direction side, BlockPos neighborPos) {
		if (state.skipRendering(neighbor, side)) return false;
		if (!occludes(state, neighbor)) return true;
		int axis = side.getAxis().ordinal();
		boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		if (hasExactFace64(state, view, pos)) {
			long cells64 = exactFace64(state, view, pos, axis, positive);
			if (cells64 == 0L) return true;
			if (hasExactFace64(neighbor, view, neighborPos)) {
				return (cells64 & ~exactFace64(neighbor, view, neighborPos, axis, !positive)) != 0L;
			}
		}
		VoxelShape face = faceOcclusion(state, view, pos, side);
		return face.isEmpty() || Shapes.joinIsNotEmpty(face,
				faceOcclusion(neighbor, view, neighborPos, side.getOpposite()), BooleanOp.ONLY_FIRST);
	}

	/**
	 * Matching transparent ice hides only the cells it occupies, including a whole vanilla neighbor. Leaves in
	 * quarter cells are drawn solid, and hide what is behind their cells as any other terrain does. Powder snow, which
	 * the game has hide nothing, looks as solid as snow, and snow and it hide each other: they are one sheet of snow,
	 * whose surface may be drawn lower than the cells between them are.
	 */
	public static boolean occludes(BlockState state, BlockState neighbor) {
		if (neighbor.canOcclude()) return true;
		if (neighbor.getBlock() instanceof TerrainCarrierBlock carrier && carrier.leaves()) return true;
		Block base = material(state), other = material(neighbor);
		return base == other && (base == Blocks.ICE || base == Blocks.POWDER_SNOW)
				|| SnowColumns.snow(base) && SnowColumns.snow(other);
	}

	private static Block material(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base()
				: state.getBlock();
	}

	private static boolean hasExactFace64(BlockState state, BlockGetter view, BlockPos pos) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			return !state.getValue(TerrainCarrierBlock.SNOW);
		}
		return TerrainFaceOcclusion.solidRender(state, view, pos) || state.is(Blocks.ICE) || state.is(Blocks.POWDER_SNOW);
	}

	/** Exact 64-bit 8 x 8 face coverage when {@link #hasExactFace64} is true. */
	private static long exactFace64(BlockState state, BlockGetter view, BlockPos pos, int axis, boolean positive) {
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			long mask = TerrainCarrierBlock.mask(view, pos);
			TerrainFine fine = TerrainStorage.fine(view, pos);
			if (fine != null && fine.fits(mask)) {
				return FineMask.boundary(fine, axis, positive);
			}
			return FineMask.up(QuarterMask.boundary(mask, axis, positive));
		}
		return -1L;
	}

	/**
	 * Bitmask of outer block faces (Direction 3D order: DOWN, UP, NORTH, SOUTH, WEST, EAST) completely sealed by an
	 * opaque terrain carrier block for {@code VisGraph} section occlusion culling. Snow-fitted blocks only seal DOWN
	 * because smooth snow sheets may dip or omit side/top cell faces.
	 */
	public static int sealedFaces(BlockState state, BlockGetter view, BlockPos pos) {
		if (!(state.getBlock() instanceof TerrainCarrierBlock carrier)) {
			return 0;
		}
		if (view == EmptyBlockGetter.INSTANCE || !state.canOcclude() || carrier.leaves()) {
			return 0;
		}
		long mask = TerrainCarrierBlock.mask(view, pos);
		if (mask == 0L) {
			return 0;
		}
		TerrainFine fine = TerrainStorage.fine(view, pos);
		int faces = fine != null && fine.fits(mask) ? FineMask.solidFaces(fine) : QuarterMask.solidFaces(mask);
		if (faces == 0) {
			return 0;
		}
		if (state.getValue(TerrainCarrierBlock.SNOW) || SnowColumns.snow(carrier.base())) {
			return faces & QuarterMask.FACE_DOWN;
		}
		return faces;
	}

	/** O(1) 2D face occlusion shape for any terrain carrier (quarter, 1/8 fine, or snowy), avoiding 3D VoxelShape builds. */
	public static VoxelShape carrierFaceOcclusion(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		if (level == EmptyBlockGetter.INSTANCE) {
			return Shapes.empty();
		}
		long mask = TerrainCarrierBlock.mask(level, pos);
		int axis = direction.getAxis().ordinal();
		boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		int face = QuarterMask.boundary(mask, axis, positive);
		if (state.getValue(TerrainCarrierBlock.SNOW)) {
			if (face == 0xFFFF) {
				return Shapes.block();
			}
			if (direction == Direction.UP) {
				if (face == 0) {
					return Shapes.empty();
				}
				return state.getShape(level, pos).getFaceShape(direction);
			}
			if (direction == Direction.DOWN) {
				int floor = QuarterSnow.floor(mask, OctantGround.snowSupport(level, pos.below()));
				return QuarterVoxelShapes.face(direction, face | floor);
			}
			int bottomBits = axis == 0 ? 0x1111 : 0x000F;
			int floorMask = (face & bottomBits) == bottomBits ? 0 : QuarterSnow.floor(mask, OctantGround.snowSupport(level, pos.below()));
			return QuarterVoxelShapes.snowyHorizontalFace(direction, mask, floorMask);
		}
		TerrainFine fine = TerrainStorage.fine(level, pos);
		if (fine != null && fine.fits(mask)) {
			return QuarterVoxelShapes.fineFace(direction, FineMask.boundary(fine, axis, positive));
		}
		return QuarterVoxelShapes.face(direction, face);
	}

	public static VoxelShape faceOcclusion(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
		// Carriers always need their actual chunk section, even when vanilla caches only by state.
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			return carrierFaceOcclusion(state, level, pos, side);
		}
		//? if >=1.21.2 {
		/*return state.getFaceOcclusionShape(side);
		*///?} else {
		return state.getFaceOcclusionShape(level, pos, side);
		//?}
	}
	public static boolean solidRender(BlockState state, BlockGetter level, BlockPos pos) {
		if (state.getBlock() instanceof TerrainCarrierBlock && !state.getValue(TerrainCarrierBlock.SNOW)) {
			if (level == EmptyBlockGetter.INSTANCE || !state.canOcclude()) return false;
			long mask = TerrainCarrierBlock.mask(level, pos);
			if (mask != QuarterMask.FULL) return false;
			TerrainFine fine = TerrainStorage.fine(level, pos);
			return fine == null || FineMask.solidFaces(fine) == 0x3F;
		}
		//? if >=1.21.2 {
		/*return state.isSolidRender();
		*///?} else {
		return state.isSolidRender(level, pos);
		//?}
	}

}
