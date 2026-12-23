package dev.microvoxel.client.model;

import java.util.BitSet;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Directed airtight face sealing on {@code VisGraph}. Terrain carrier blocks whose outer boundary face is 100% solid
 * (e.g., surface blocks with a full bottom layer or cliff blocks with a full back face) block sightlines across that
 * interface without falsely marking the open half of the block opaque.
 */
public interface CarrierVisGraph {
	Direction[] DIRS_3D = { Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };
	ThreadLocal<short[]> BFS_QUEUE = ThreadLocal.withInitial(() -> new short[4096]);

	/** Records sealed outer faces (Direction 3D bitmask) for a carrier block at {@code pos}. */
	void microvoxel$sealFaces(BlockPos pos, int faceBits);

	/**
	 * Resolves section face-to-face visibility when at least one cell carries directed sealed faces.
	 * Mutates {@code visited} in place (matching vanilla {@code VisGraph.resolve()}).
	 */
	static VisibilitySet resolveDirected(BitSet visited, int empty, byte[] sealed, int sealedCount, int[] edgeIndices) {
		VisibilitySet result = new VisibilitySet();
		if (empty <= 0) {
			result.setAll(false);
			return result;
		}
		// By Menger's theorem on the 16 x 16 x 16 grid graph, separating any two distinct section faces requires
		// touching at least 256 cells (whether full opaque blocks or directed-sealed blocks).
		if ((4096 - empty) + sealedCount < 256) {
			result.setAll(true);
			return result;
		}
		short[] queue = BFS_QUEUE.get();
		for (int start : edgeIndices) {
			if (visited.get(start)) {
				continue;
			}
			int head = 0, tail = 0;
			visited.set(start, true);
			queue[tail++] = (short) start;
			int edges = 0;
			while (head < tail) {
				int cell = queue[head++] & 0xFFF;
				int s = sealed[cell] & 0x3F;
				int x = cell & 15;
				int z = (cell >>> 4) & 15;
				int y = (cell >>> 8) & 15;
				if (y == 0) {
					if ((s & QuarterMask.FACE_DOWN) == 0) edges |= QuarterMask.FACE_DOWN;
				} else if ((s & QuarterMask.FACE_DOWN) == 0) {
					int next = cell - 256;
					if ((sealed[next] & QuarterMask.FACE_UP) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
				if (y == 15) {
					if ((s & QuarterMask.FACE_UP) == 0) edges |= QuarterMask.FACE_UP;
				} else if ((s & QuarterMask.FACE_UP) == 0) {
					int next = cell + 256;
					if ((sealed[next] & QuarterMask.FACE_DOWN) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
				if (z == 0) {
					if ((s & QuarterMask.FACE_NORTH) == 0) edges |= QuarterMask.FACE_NORTH;
				} else if ((s & QuarterMask.FACE_NORTH) == 0) {
					int next = cell - 16;
					if ((sealed[next] & QuarterMask.FACE_SOUTH) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
				if (z == 15) {
					if ((s & QuarterMask.FACE_SOUTH) == 0) edges |= QuarterMask.FACE_SOUTH;
				} else if ((s & QuarterMask.FACE_SOUTH) == 0) {
					int next = cell + 16;
					if ((sealed[next] & QuarterMask.FACE_NORTH) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
				if (x == 0) {
					if ((s & QuarterMask.FACE_WEST) == 0) edges |= QuarterMask.FACE_WEST;
				} else if ((s & QuarterMask.FACE_WEST) == 0) {
					int next = cell - 1;
					if ((sealed[next] & QuarterMask.FACE_EAST) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
				if (x == 15) {
					if ((s & QuarterMask.FACE_EAST) == 0) edges |= QuarterMask.FACE_EAST;
				} else if ((s & QuarterMask.FACE_EAST) == 0) {
					int next = cell + 1;
					if ((sealed[next] & QuarterMask.FACE_WEST) == 0 && !visited.get(next)) {
						visited.set(next, true);
						queue[tail++] = (short) next;
					}
				}
			}
			if (edges == 0x3F) {
				result.setAll(true);
				return result;
			}
			for (int a = edges; a != 0; a &= a - 1) {
				Direction d1 = DIRS_3D[Integer.numberOfTrailingZeros(a)];
				for (int b = edges; b != 0; b &= b - 1) {
					result.set(d1, DIRS_3D[Integer.numberOfTrailingZeros(b)], true);
				}
			}
		}
		return result;
	}
}
