package dev.microvoxel.debug;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.cliff.CliffTalus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Development-only verification/selection; baseline runs undo the entire event before later features. */
public final class CliffRockfallAudit {
	public static final boolean ENABLED = Boolean.getBoolean("microvoxel.cliffs.rockfalls");
	private static final Map<Long, CliffTalus.Event> EVENTS = new ConcurrentHashMap<>();
	private static final Map<String, java.util.concurrent.atomic.LongAdder> STAGES = new ConcurrentHashMap<>();
	private CliffRockfallAudit() { }

	public static List<CliffTalus.Event> events() { return List.copyOf(EVENTS.values()); }
	public static String stages() { return new java.util.TreeMap<>(STAGES).toString(); }
	public static void report(CliffTalus.Report report) {
		if (ENABLED) report.stages().forEach((stage, n) -> STAGES.computeIfAbsent(stage, unused -> new java.util.concurrent.atomic.LongAdder()).add(n));
	}

	public static void record(CliffTalus.Event event) {
		if (!ENABLED) return;
		ChunkAccess chunk = event.chunk();
		long removed = 0, added = 0;
		Map<BlockPos, CliffTalus.Change> changes = new java.util.HashMap<>();
		for (var c : event.changes()) {
			if (!chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(c.pos()))) throw new IllegalStateException("Cross-chunk rockfall write");
			if (changes.put(c.pos(), c) != null) throw new IllegalStateException("Overlapping source/debris writes");
			removed += Long.bitCount(c.beforeMask() & ~c.afterMask());
			added += Long.bitCount(c.afterMask() & ~c.beforeMask());
			if (!chunk.getBlockState(c.pos()).equals(c.after()) || mask(chunk, c.pos()) != c.afterMask())
				throw new IllegalStateException("Rockfall storage/state disagrees with plan");
		}
		if (removed != event.removed() || added != event.deposited() || added < removed * 0.65 || added > removed * 1.05)
			throw new IllegalStateException("Unpaired collapse volume");
		// Every added quarter must touch stone/ground or another quarter directly below it.
		for (var c : event.changes()) {
			long fresh = c.afterMask() & ~c.beforeMask();
			if (fresh != 0) {
				var block = c.after().getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : c.after().getBlock();
				if (block != event.material().getBlock()) throw new IllegalStateException("Debris material differs from source");
			}
			while (fresh != 0) {
				int bit = Long.numberOfTrailingZeros(fresh), y = bit >> 4;
				long below = y == 0 ? mask(chunk, c.pos().below()) : c.afterMask();
				int belowBit = y == 0 ? bit + 48 : bit - 16;
				if ((below & 1L << belowBit) == 0) throw new IllegalStateException("Unsupported debris quarter at " + c.pos());
				fresh &= fresh - 1;
			}
		}
		EVENTS.put(chunk.getPos().toLong(), event);
		var p = event.plan();
		Microvoxel.LOGGER.info("[cliff-rockfall] pair chunk={} source={} {} {} floor={} normal={} {} material={} removed={} deposited={} blocks={}",
				chunk.getPos(), chunk.getPos().getMinBlockX() + p.x(), p.bottom() + p.height() * 0.5,
				chunk.getPos().getMinBlockZ() + p.z(), p.floor(), p.nx(), p.nz(),
				BuiltInRegistries.BLOCK.getKey(event.material().getBlock()), removed / 64.0, added / 64.0, changes.size());
		if (Boolean.getBoolean("microvoxel.cliffs.rockfalls.baseline")) {
			TerrainStorage.beginBatch(chunk);
			try {
				for (var c : event.changes()) {
					chunk.setBlockState(c.pos(), c.before(), false);
					TerrainStorage.set(chunk, c.pos().getX(), c.pos().getY(), c.pos().getZ(),
							c.before().getBlock() instanceof TerrainCarrierBlock ? c.beforeMask() : 0);
				}
			} finally { TerrainStorage.endBatch(chunk); }
		}
	}

	private static long mask(ChunkAccess chunk, BlockPos pos) {
		var state = chunk.getBlockState(pos);
		return state.isAir() ? 0 : state.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ()) : QuarterMask.FULL;
	}
}
