package dev.microvoxel.worldgen;

import dev.microvoxel.MinecraftAccess;
import java.util.concurrent.atomic.LongAdder;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainStorage;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Takes away what is left of the terrain in the air once something has been cut out from under it.
 *
 * <p>The terrain is made so that all of a block's rock is joined to more of it: {@link dev.microvoxel.worldgen.cave.CaveRelief} and
 * {@link dev.microvoxel.worldgen.cliff.CliffRelief} only bring rock out of a face that is there. But carvers come after them and take whole
 * blocks out, as do some features, and none of those know that the quarter of a block of rubble over the one
 * they took stood on it. What they leave of it would hang in the tunnel they made.
 *
 * <p>So the blocks that are part rock are gone over once the carvers are done and once more after the features,
 * and of each only that is kept which touches something solid next to the block, or is joined through the
 * block's own rock to a part that does. That is not all that could be asked for: two crumbs that touch each
 * other hold each other up. It is what can be told from a block and the six around it, and it never takes away
 * anything that is held.
 */
public final class FloatingTerrain {
	/** The quarter cells on each side of a block. */
	private static final long WEST = 0x1111111111111111L, EAST = WEST << 3, NORTH = 0x000F000F000F000FL, SOUTH = NORTH << 12;
	private static final long BOTTOM = 0xFFFFL, TOP = BOTTOM << 48;
	/** Downwards first: most of what is held stands on something. */
	private static final Direction[] SIDES = { Direction.DOWN, Direction.UP, Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH };
	/** How many more blocks are looked at than a chunk has that are part rock, for those next to what was taken away. */
	private static final int AGAIN = 4096;
	private static final LongAdder BLOCKS = new LongAdder(), CELLS = new LongAdder();

	private FloatingTerrain() {
	}

	/**
	 * Takes away the rock of a chunk that nothing holds.
	 *
	 * @param level where the chunks around it are found, to read
	 */
	public static void settle(LevelReader level, ChunkAccess chunk) {
		TerrainStorage.beginBatch(chunk);
		try {
			sweep(level, chunk, true);
		} finally {
			TerrainStorage.endBatch(chunk);
		}
	}

	/** How many quarter cells of a chunk are rock that nothing holds. */
	public static long floating(LevelReader level, ChunkAccess chunk) {
		return sweep(level, chunk, false);
	}

	/** How many blocks have had rock taken away since the game started, and how many quarter cells that was. */
	public static long[] settled() {
		return new long[] { BLOCKS.sum(), CELLS.sum() };
	}

	private static long sweep(LevelReader level, ChunkAccess chunk, boolean settle) {
		ChunkPos at = chunk.getPos();
		int minX = at.getMinBlockX(), minZ = at.getMinBlockZ();
		int minY = MinecraftAccess.minY(chunk), maxY = MinecraftAccess.maxYExclusive(chunk);
		int secCount = chunk.getSectionsCount();
		LevelChunkSection[] sections = chunk.getSections();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		LongArrayFIFOQueue queue = null;

		// Pass 1: Scan non-empty sections directly. Over 95% of non-full terrain blocks are grounded heightfields
		// resting on a full non-carrier block immediately below them — verify those in O(1) without touching the queue.
		for (int secIdx = 0; secIdx < secCount; secIdx++) {
			LevelChunkSection section = sections[secIdx];
			if (section.hasOnlyAir()) {
				continue;
			}
			TerrainSectionSnapshot snap = ((TerrainSection) section).microvoxel$snapshot();
			if (snap.size() == 0) {
				continue;
			}
			int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(secIdx));
			LevelChunkSection belowSec = secIdx > 0 ? sections[secIdx - 1] : null;
			LongArrayFIFOQueue[] qBox = { queue };
			snap.forEach((cell, mask) -> {
				if (mask == QuarterMask.FULL) {
					return;
				}
				int lx = cell & 15, lz = (cell >> 4) & 15, ly = cell >> 8;
				BlockState state = section.getBlockState(lx, ly, lz);
				if (!(state.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.ground()) {
					return;
				}
				int wx = minX + lx, wy = bottom + ly, wz = minZ + lz;
				// Fast grounded check: if all rock cells connect to BOTTOM and block directly below is an immutable
				// full solid block (or world bottom), this block can never float even across cascading removals.
				long bottomTouch = mask & BOTTOM;
				if (bottomTouch != 0L && joined(mask, bottomTouch) == mask) {
					if (wy <= minY) {
						return;
					}
					BlockState below = ly > 0 ? section.getBlockState(lx, ly - 1, lz)
							: (belowSec != null && !belowSec.hasOnlyAir() ? belowSec.getBlockState(lx, 15, lz) : null);
					if (below != null && !(below.getBlock() instanceof TerrainCarrierBlock)
							&& below.isCollisionShapeFullBlock(level, pos.set(wx, wy - 1, wz))) {
						return;
					}
				}
				if (qBox[0] == null) {
					qBox[0] = new LongArrayFIFOQueue(64);
				}
				qBox[0].enqueue(BlockPos.asLong(wx, wy, wz));
			});
			queue = qBox[0];
		}
		if (queue == null || queue.isEmpty()) {
			return 0L;
		}

		// Lazily cached 4 horizontal neighbor chunks so border lookups avoid repeated WorldGenRegion chunk fetches.
		ChunkAccess[] nbrChunks = new ChunkAccess[4]; // 0=W, 1=E, 2=N, 3=S
		long floating = 0;
		for (int left = queue.size() + AGAIN; left > 0 && !queue.isEmpty(); left--) {
			long packed = queue.dequeueLong();
			int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
			int secIdx = chunk.getSectionIndex(y);
			LevelChunkSection sec = sections[secIdx];
			BlockState state = sec.hasOnlyAir() ? chunk.getBlockState(pos.set(x, y, z)) : sec.getBlockState(x & 15, y & 15, z & 15);
			// A tree holds its own limbs up, and so does a coral.
			long mask = state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground() ? TerrainStorage.mask(chunk, x, y, z) : 0;
			if (mask == 0 || mask == QuarterMask.FULL) {
				continue;
			}
			// A tilted stone is one piece, and lies where it was laid however little of it touches anything.
			long held = TerrainStorage.bodyCells(chunk, x, y, z) & mask;
			if (held != 0) {
				held = joined(mask, held);
			}
			for (Direction side : SIDES) {
				long next = touching(occupancy(level, chunk, at, sections, nbrChunks, minY, maxY,
						pos.set(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ())), side) & mask & ~held;
				if (next != 0) {
					held = joined(mask, held | next);
					if (held == mask) {
						break;
					}
				}
			}
			if (held == mask) {
				continue;
			}
			floating += Long.bitCount(mask & ~held);
			if (!settle) {
				continue;
			}
			BLOCKS.increment();
			CELLS.add(Long.bitCount(mask & ~held));
			if (held == 0) {
				// What the block was under, if anything, fills it.
				dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos.set(x, y, z), state.getFluidState().createLegacyBlock());
			} else {
				TerrainStorage.set(chunk, x, y, z, held);
			}
			// What stood on the rock that is gone, or hung from it, is to be looked at again.
			for (Direction side : SIDES) {
				int nextX = x + side.getStepX(), nextY = y + side.getStepY(), nextZ = z + side.getStepZ();
				if (SectionPos.blockToSectionCoord(nextX) == at.x && SectionPos.blockToSectionCoord(nextZ) == at.z && nextY >= minY
						&& nextY < maxY) {
					queue.enqueue(BlockPos.asLong(nextX, nextY, nextZ));
				}
			}
		}
		return floating;
	}

	/** The quarter cells of a block that are solid enough to hold what touches them; all of them under the world. */
	private static long occupancy(LevelReader level, ChunkAccess chunk, ChunkPos at, LevelChunkSection[] sections,
			ChunkAccess[] nbrChunks, int minY, int maxY, BlockPos pos) {
		int y = pos.getY();
		if (y < minY) {
			return QuarterMask.FULL;
		}
		if (y >= maxY) {
			return 0;
		}
		int cx = SectionPos.blockToSectionCoord(pos.getX());
		int cz = SectionPos.blockToSectionCoord(pos.getZ());
		ChunkAccess owner;
		BlockState state;
		if (cx == at.x && cz == at.z) {
			owner = chunk;
			LevelChunkSection sec = sections[chunk.getSectionIndex(y)];
			if (sec.hasOnlyAir()) {
				return 0;
			}
			state = sec.getBlockState(pos.getX() & 15, y & 15, pos.getZ() & 15);
		} else {
			int slot = cx < at.x ? 0 : (cx > at.x ? 1 : (cz < at.z ? 2 : 3));
			owner = nbrChunks[slot];
			if (owner == null) {
				owner = level.getChunk(cx, cz);
				nbrChunks[slot] = owner;
			}
			state = owner.getBlockState(pos);
		}
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			long mask = TerrainStorage.mask(owner, pos.getX(), y, pos.getZ());
			// One that has lost its shape is whole until that is found again.
			return mask == 0 ? QuarterMask.FULL : mask;
		}
		return state.isCollisionShapeFullBlock(level, pos) ? QuarterMask.FULL : 0;
	}

	/**
	 * The quarter cells of a block that touch rock of the block next to it.
	 *
	 * @param neighbour the quarter cells of that block which are rock
	 * @param side      where it is from the block
	 */
	public static long touching(long neighbour, Direction side) {
		return switch (side) {
			case DOWN -> neighbour >>> 48 & BOTTOM;
			case UP -> (neighbour & BOTTOM) << 48;
			case WEST -> (neighbour & EAST) >>> 3;
			case EAST -> (neighbour & WEST) << 3;
			case NORTH -> (neighbour & SOUTH) >>> 12;
			case SOUTH -> (neighbour & NORTH) << 12;
		};
	}

	/**
	 * The quarter cells of a block that are joined to some of them through its rock, face to face.
	 *
	 * @param mask the quarter cells that are rock
	 * @param held those to begin with, which are among them
	 */
	public static long joined(long mask, long held) {
		while (true) {
			long grown = (held | (held & ~EAST) << 1 | (held & ~WEST) >>> 1 | (held & ~SOUTH) << 4 | (held & ~NORTH) >>> 4 | held << 16 | held >>> 16) & mask;
			if (grown == held) {
				return held;
			}
			held = grown;
		}
	}
}
