package dev.microvoxel.worldgen;

import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.mixin.ChunkMapAccessor;
import dev.microvoxel.mixin.NoiseGeneratorAccessor;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainRecoveryState;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainStorage;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/** Repairs legacy saves whose carrier states survived but whose serializer skipped the sidecar tag.
 * Samples only missing carrier positions. Never regenerates blocks, features, or neighboring chunks. */
public final class TerrainRecovery {
	private static final ThreadLocal<TerrainSettings> PROFILE = new ThreadLocal<>();
	private static final AtomicInteger REPAIRED_CHUNKS = new AtomicInteger(), WARNINGS = new AtomicInteger();
	private TerrainRecovery() { }

	static boolean active() { return PROFILE.get() != null; }
	public static TerrainSettings settings() {
		TerrainSettings profile = PROFILE.get();
		return profile == null ? MicrovoxelConfig.terrain() : profile;
	}

	private static ChunkAccess owner(ChunkAccess chunk) {
		return chunk instanceof ImposterProtoChunk imposter ? imposter.getWrapped() : chunk;
	}

	/** Called once after decoding, including when the old NBT extension is entirely absent. */
	public static void inspect(ChunkAccess chunk) {
		inspect(chunk, false);
	}

	/** Fast path: chunks saved with {@code microvoxel:verified == 1} skip scanning all 4096 blocks per carrier section. */
	public static void inspect(ChunkAccess chunk, boolean verified) {
		chunk = owner(chunk);
		if (verified) {
			((TerrainRecoveryState) chunk).microvoxel$needsRecovery(false);
			return;
		}
		((TerrainRecoveryState) chunk).microvoxel$needsRecovery(!missing(chunk).isEmpty());
	}

	private static BitSet missing(ChunkAccess chunk) {
		BitSet missing = new BitSet();
		for (int s = 0; s < chunk.getSectionsCount(); s++) {
			LevelChunkSection section = chunk.getSection(s);
			if (!section.maybeHas(state -> state.getBlock() instanceof TerrainCarrierBlock)) continue;
			TerrainSectionSnapshot data = ((TerrainSection) section).microvoxel$snapshot();
			for (int i = 0; i < 4096; i++) {
				if (data.mask(i) == 0 && section.getBlockState(i & 15, i >> 8, (i >> 4) & 15).getBlock() instanceof TerrainCarrierBlock) {
					missing.set(s * 4096 + i);
				}
			}
		}
		return missing;
	}

	/** Native density sampling is synchronous and uses cached structure starts only, including on IO workers.
	 * If a referenced structure has not loaded yet, defer until sending/saving instead of requesting a chunk. */
	public static void recover(ServerLevel level, ChunkAccess supplied) {
		ChunkAccess chunk = owner(supplied);
		TerrainRecoveryState state = (TerrainRecoveryState) chunk;
		if (!state.microvoxel$needsRecovery()) return;
		BitSet missing = missing(chunk);
		if (missing.isEmpty()) { state.microvoxel$needsRecovery(false); return; }
		if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator) || chunk.getBlendingData() != null) {
			warn(chunk, "generator or blended legacy terrain cannot be reconstructed safely");
			state.microvoxel$needsRecovery(false);
			return;
		}
		TerrainSettings current = MicrovoxelConfig.terrain();
		PROFILE.set(new TerrainSettings(true, current.superSmooth(), current.stepWidth(), current.snow(), current.tellus(),
				current.cliffs(), current.caves(), true, true, true, current.stoneSeas(), true, true, current.erosion(), current.fineCorals(),
				current.nether(), current.fineLeaves(), current.deepSnow()));
		try {
			NoiseChunk noise = ((NoiseGeneratorAccessor) (Object) generator).microvoxel$createNoiseChunk(chunk, cachedStructures(level, chunk),
					Blender.empty(), level.getChunkSource().randomState());
			OctantFill fill = ((OctantNoiseChunk) noise).microvoxel$fill();
			if (fill == null) {
				warn(chunk, "unsupported default terrain material");
				state.microvoxel$needsRecovery(false);
				return;
			}
			int width = noise.cellWidth(), height = noise.cellHeight();
			BitSet cells = new BitSet();
			int firstCellY = Math.floorDiv(generator.generatorSettings().value().noiseSettings().clampToHeightAccessor(chunk).minY(), height);
			for (int i = missing.nextSetBit(0); i >= 0; i = missing.nextSetBit(i + 1)) {
				int y = chunk.getSectionYFromSectionIndex(i >> 12) * 16 + ((i >> 8) & 15);
				int cellY = Math.floorDiv(y, height) - firstCellY;
				if (cellY >= 0 && cellY < noise.cellCountY) cells.set((((i & 15) / width) * (16 / width)
						+ (((i >> 4) & 15) / width)) * noise.cellCountY + cellY);
			}
			IntArrayList positions = new IntArrayList();
			LongArrayList masks = new LongArrayList();
			noise.initializeForFirstCellX();
			try {
				for (int cx = 0; cx < 16 / width; cx++) {
					noise.advanceCellX(cx);
					for (int cz = 0; cz < 16 / width; cz++) for (int cy = noise.cellCountY - 1; cy >= 0; cy--) {
						if (!cells.get((cx * (16 / width) + cz) * noise.cellCountY + cy)) continue;
						noise.selectCellYZ(cy, cz);
						fill.selectCell(noise, cy, cz);
						int startY = (firstCellY + cy) * height;
						for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) {
							int bx = cx * width + x, bz = cz * width + z, by = startY + y;
							int index = chunk.getSectionIndex(by) * 4096 + TerrainSectionSnapshot.index(bx, by, bz);
							if (!missing.get(index)) continue;
							long mask = fill.quarterMask(x, y, z);
							if (mask == 0 || mask == QuarterMask.FULL) continue;
							positions.add(index);
							masks.add(mask);
						}
					}
					noise.swapSlices();
				}
			} finally { noise.stopInterpolation(); }
			// Publish only after successful sampling; preserve every existing mask and every block state.
			TerrainStorage.beginBatch(chunk);
			try {
				for (int i = 0; i < positions.size(); i++) {
					int pos = positions.getInt(i);
					((TerrainSection) chunk.getSection(pos >> 12)).microvoxel$setMask(pos & 4095, masks.getLong(i));
				}
			} finally { TerrainStorage.endBatch(chunk); }
			if (!positions.isEmpty()) {
				MinecraftAccess.markUnsaved(chunk);
				int repaired = REPAIRED_CHUNKS.incrementAndGet();
				if (repaired <= 8 || repaired % 256 == 0) Microvoxel.LOGGER.info("[terrain-recovery] restored {} masks in {}; repairedChunks={}", positions.size(), chunk.getPos(), repaired);
			}
			if (positions.size() != missing.cardinality()) warn(chunk, "some shapes differ from the current generation settings; existing blocks were preserved");
			state.microvoxel$needsRecovery(false);
		} catch (MissingStructure notReady) {
			// No blocking lookup, no partial publication. The FULL chunk send/save retries with a warmer cache.
		} finally { PROFILE.remove(); }
	}

	private static StructureManager cachedStructures(ServerLevel level, ChunkAccess owner) {
		return new CachedStructureManager(level, owner);
	}

	// Named subclass avoids anonymous constructor forwarding of obfuscated parameter names when CI skips recompilation.
	private static final class CachedStructureManager extends StructureManager {
		private final ServerLevel level;
		private final ChunkAccess owner;

		private CachedStructureManager(ServerLevel level, ChunkAccess owner) {
			super(level, level.getServer().getWorldData().worldGenOptions(), null);
			this.level = level;
			this.owner = owner;
		}

		@Override public List<StructureStart> startsForStructure(ChunkPos pos, Predicate<Structure> predicate) {
			List<StructureStart> starts = new ArrayList<>();
			owner.getAllReferences().forEach((structure, references) -> {
				if (!predicate.test(structure)) return;
				for (long reference : references) {
					ChunkPos startPos = new ChunkPos(reference);
					var holder = ((ChunkMapAccessor) level.getChunkSource().chunkMap).microvoxel$visibleChunk(reference);
					ChunkAccess startChunk = startPos.equals(owner.getPos()) ? owner
							//? if >=1.21 {
							: holder == null ? null : holder.getChunkIfPresentUnchecked(ChunkStatus.STRUCTURE_STARTS);
							//?} else {
							/*: holder == null ? null : holder.getFutureIfPresentUnchecked(ChunkStatus.STRUCTURE_STARTS)
									.getNow(net.minecraft.server.level.ChunkHolder.UNLOADED_CHUNK).left().orElse(null);
							*///?}
					if (startChunk == null) throw new MissingStructure();
					StructureStart start = startChunk.getStartForStructure(structure);
					if (start != null && start.isValid()) starts.add(start);
				}
			});
			return starts;
		}
	}
	private static final class MissingStructure extends RuntimeException {
		private MissingStructure() { super(null, null, false, false); }
	}
	private static void warn(ChunkAccess chunk, String reason) {
		if (WARNINGS.incrementAndGet() <= 8) Microvoxel.LOGGER.warn("[terrain-recovery] {}: {}", chunk.getPos(), reason);
	}
}
