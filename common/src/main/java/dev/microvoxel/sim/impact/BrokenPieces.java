package dev.microvoxel.sim.impact;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a shot broke off the terrain, to be seen falling. The terrain itself is told as any edit is; this only has the
 * pieces of it be seen. A blast, which has no way it went, has no {@code direction}.
 */
public record BrokenPieces(Vec3 at, Vec3 direction, List<Piece> pieces) {
	public static final int MAX_PIECES = 256;

	/** The cells taken away from a block, which looked as {@code material} does. */
	public record Piece(BlockPos pos, BlockState material, long cells) {
		public Piece {
			if (pos == null || material == null || cells == 0) {
				throw new IllegalArgumentException("Invalid impact piece");
			}
		}
	}

	public BrokenPieces {
		if (at == null || direction == null || pieces == null || pieces.isEmpty() || pieces.size() > MAX_PIECES) {
			throw new IllegalArgumentException("Invalid impact");
		}
		pieces = List.copyOf(pieces);
	}
}
