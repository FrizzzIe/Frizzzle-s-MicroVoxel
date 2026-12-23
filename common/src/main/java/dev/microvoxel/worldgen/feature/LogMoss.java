package dev.microvoxel.worldgen.feature;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * The carpets of moss that features lay where they have come to be on terrain that is finer than blocks. A carpet
 * lies on the top of the block under it, which a log that is round is lower than, so that it hangs over the wood.
 * On wood the moss grows into the top of the log instead, as its second material, and the carpet is taken away; on
 * ground of moss that does not come up to the top of its block the carpet is moss over moss, and is taken away.
 */
public final class LogMoss {
	private static final int UP = 1;
	/** The cells of a block whose columns are on the one squares of a chequerboard. */
	private static final long EVEN;

	static {
		long even = 0;
		for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
			if ((x + z & 1) == 0) even |= 1L << QuarterMask.index(x, y, z);
		}
		EVEN = even;
	}

	private LogMoss() {
	}

	/** @param hybrids whether blocks may be of two materials; where not, the carpets on logs are only taken away */
	public static void apply(ChunkAccess chunk, boolean hybrids) {
		if (chunk instanceof ImposterProtoChunk) {
			return;
		}
		int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
		LevelChunkSection[] sections = chunk.getSections();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		TerrainStorage.beginBatch(chunk);
		try {
			for (int index = 0; index < sections.length; index++) {
				LevelChunkSection section = sections[index];
				if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(Blocks.MOSS_CARPET))) {
					continue;
				}
				int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
				for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
					if (section.getBlockState(x, y, z).is(Blocks.MOSS_CARPET)) {
						carpet(chunk, pos.set(startX + x, bottom + y, startZ + z), hybrids);
					}
				}
			}
		} finally {
			TerrainStorage.endBatch(chunk);
		}
	}

	private static void carpet(ChunkAccess chunk, BlockPos.MutableBlockPos pos, boolean hybrids) {
		int x = pos.getX(), y = pos.getY() - 1, z = pos.getZ();
		if (y < MinecraftAccess.minY(chunk)) {
			return;
		}
		BlockState under = chunk.getBlockState(pos.setY(y));
		pos.setY(y + 1);
		if (!(under.getBlock() instanceof TerrainCarrierBlock carrier)) {
			return;
		}
		long mask = TerrainStorage.mask(chunk, x, y, z);
		if (mask == 0) {
			return;
		}
		if (carrier.wood()) {
			if (hybrids) {
				TerrainHybrid moss = moss(mask, TerrainStorage.hybrid(chunk, x, y, z));
				if (moss != null) {
					TerrainStorage.setHybrid(chunk, x, y, z, moss);
				}
			}
		} else if (carrier.base() != Blocks.MOSS_BLOCK || QuarterMask.boundary(mask, UP, true) == 0xFFFF) {
			// A carpet on the whole top of a block lies on it, and one on ground of another material is left as it is.
			return;
		}
		dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, Blocks.AIR.defaultBlockState());
	}

	/**
	 * The moss of the top of a log: the cells that have none over them, which the carpet was on. A block has room for
	 * a second material in no more than half of itself; in one of a thin limb that has less, it grows in a chequer.
	 *
	 * @return the second material that the block is to have, or null if it is to keep what it has
	 */
	static TerrainHybrid moss(long mask, TerrainHybrid old) {
		if (old != null && old.material() != HybridMaterials.MOSS) {
			return null;
		}
		long cells = QuarterMask.exposed(mask, UP, true) | (old == null ? 0 : old.cells());
		int room = Long.bitCount(mask) / 2;
		if (Long.bitCount(cells) > room) {
			long kept = 0;
			for (long part : new long[] { cells & EVEN, cells & ~EVEN }) {
				for (; part != 0 && Long.bitCount(kept) < room; part &= part - 1) {
					kept |= part & -part;
				}
			}
			cells = kept;
		}
		return TerrainHybrid.fits(mask, cells) ? new TerrainHybrid(cells, HybridMaterials.MOSS) : null;
	}
}
