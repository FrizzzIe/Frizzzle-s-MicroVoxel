package dev.microvoxel.worldgen.cliff;

import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.microvoxel.worldgen.WorldgenProbes;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Commits a complete scar and grounded debris together, using only the owning chunk's surface snapshot. */
public final class CliffTalus {
	private CliffTalus() { }

	public record Change(BlockPos pos, BlockState before, long beforeMask, BlockState after, long afterMask) { }
	public record Event(ChunkAccess chunk, CliffRockfall.Plan plan, BlockState material,
			long removed, long deposited, List<Change> changes) { }
	public record Report(Map<String, Integer> stages) { }

	static void apply(ChunkAccess chunk, CliffGeology geology, long seed, int seaLevel) {
		long local = CliffRelief.hash(chunk.getPos().x, chunk.getPos().z, seed, 90);
		if (CliffRockfall.unit(local, 0) > 0.55) return;
		Snapshot snapshot = new Snapshot(chunk);
		for (CliffRockfall.Plan plan : CliffRockfall.candidates(snapshot, local, seaLevel, MinecraftAccess.maxYExclusive(chunk))) {
			Event event = prepare(snapshot, plan, geology);
			if (event == null) continue;
			TerrainStorage.beginBatch(chunk);
			try {
				for (Change change : event.changes) {
					dev.microvoxel.MinecraftAccess.setBlockState(chunk, change.pos, change.after);
					TerrainStorage.set(chunk, change.pos.getX(), change.pos.getY(), change.pos.getZ(),
							change.afterMask == QuarterMask.FULL ? 0 : change.afterMask);
				}
			} finally { TerrainStorage.endBatch(chunk); }
			WorldgenProbes.rockfall(event);
			WorldgenProbes.rockfallReport(new Report(snapshot.stages));
			return;
		}
		WorldgenProbes.rockfallReport(new Report(snapshot.stages));
	}

	private static Event prepare(Snapshot s, CliffRockfall.Plan p, CliffGeology geology) {
		List<Change> cuts = new ArrayList<>();
		Map<Block, Long> materials = new HashMap<>();
		long removed = 0;
		for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
			for (int y = (int) Math.floor(p.bottom() - 1); y <= Math.ceil(p.bottom() + p.height() + 1); y++) {
				long cut = mask(p, x, y, z, true, 1);
				if (cut == 0) continue;
				BlockState before = s.state(x, y, z);
				if (before.isAir()) continue;
				if (!before.getFluidState().isEmpty() || !rock(before)) { s.stage("reject-source-block"); return null; }
				long old = s.mask(x, y, z), next = old & ~cut;
				long count = Long.bitCount(old ^ next);
				if (count == 0) continue;
				// Check the backing of the actual cut, not only a few nominal face samples.
				long removedCells = old ^ next;
				while (removedCells != 0) {
					int bit = Long.numberOfTrailingZeros(removedCells);
					double qx = x + 0.125 + (bit & 3) * 0.25, qy = y + 0.125 + (bit >> 4) * 0.25,
							qz = z + 0.125 + (bit >> 2 & 3) * 0.25;
					if (p.outward(qx, qz) < -1.75 && (!s.rock(qx - p.nx() * 1.5, qy, qz - p.nz() * 1.5)
							|| !s.rock(qx - p.nx() * 2, qy, qz - p.nz() * 2))) { s.stage("reject-core"); return null; }
					removedCells &= removedCells - 1;
				}
				removed += count;
				Block base = base(before);
				materials.merge(base, count, Long::sum);
				cuts.add(new Change(s.pos(x, y, z), before, old, before, next));
			}
		}
		if (removed < 18 * 64 || removed > 110 * 64) { s.stage("reject-source-volume"); return null; }
		BlockState material = materials.entrySet().stream().max(Map.Entry.<Block, Long>comparingByValue()
				.thenComparing(entry -> BuiltInRegistries.BLOCK.getKey(entry.getKey()).toString()))
				.map(entry -> entry.getKey().defaultBlockState()).orElseGet(() ->
						CliffMaterials.material(geology.rock(s.wx + p.x(), s.wz + p.z())));
		double lo = 0.4, hi = 1.55;
		List<Change> debris = null;
		for (int iteration = 0; iteration < 7; iteration++) {
			double scale = (lo + hi) * 0.5;
			debris = debris(s, p, material, scale);
			if (debris == null) { s.stage("reject-debris"); return null; }
			if (added(debris) < removed * 0.82) lo = scale; else hi = scale;
		}
		long deposited = added(debris);
		if (deposited < removed * 0.65 || deposited > removed * 1.05) { s.stage("reject-budget"); return null; }
		Map<BlockPos, Change> changes = new java.util.LinkedHashMap<>();
		for (Change cut : cuts) {
			BlockState exposed = base(cut.before) == Blocks.STONE ? material : base(cut.before).defaultBlockState();
			changes.put(cut.pos, new Change(cut.pos, cut.before, cut.beforeMask, shaped(exposed, cut.afterMask), cut.afterMask));
		}
		// A cut landing on a whole-block boundary also exposes the formerly buried block behind it.
		// Recolor that face too; otherwise a matched sandstone scar can acquire a plain stone back wall.
		for (Change cut : cuts) for (Direction direction : Direction.values()) {
			if (QuarterMask.boundary(cut.beforeMask & ~cut.afterMask, direction.getAxis().ordinal(),
					direction.getAxisDirection() == Direction.AxisDirection.POSITIVE) == 0) continue;
			BlockPos pos = cut.pos.relative(direction);
			int x = pos.getX() - s.wx, z = pos.getZ() - s.wz, y = pos.getY();
			if (x < 0 || x >= 16 || z < 0 || z >= 16 || changes.containsKey(pos)) continue;
			BlockState before = s.state(x, y, z);
			if (base(before) != Blocks.STONE) continue;
			long old = s.mask(x, y, z);
			changes.put(pos, new Change(pos, before, old, OctantBlocks.withShapeOf(before, material), old));
		}
		for (Change change : debris) changes.put(change.pos, change);
		return new Event(s.chunk, p, material, removed, deposited, List.copyOf(changes.values()));
	}

	private static List<Change> debris(Snapshot s, CliffRockfall.Plan p, BlockState material, double scale) {
		List<Change> changes = new ArrayList<>();
		for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
			for (int y = (int) Math.floor(p.floor() - 5); y <= Math.ceil(p.floor() + 7); y++) {
				long add = mask(p, x, y, z, false, scale);
				if (add == 0) continue;
				BlockState before = s.state(x, y, z);
				if (!before.getFluidState().isEmpty()) return null;
				long old = before.isAir() ? 0 : s.mask(x, y, z);
				add &= ~old;
				for (int bit = 0; bit < 64; bit++) if ((add & 1L << bit) != 0) {
					double qx = x + 0.125 + (bit & 3) * 0.25, qz = z + 0.125 + (bit >> 2 & 3) * 0.25;
					double floor = s.landing(qx, qz, p.floor());
					if (!Double.isFinite(floor) || Math.abs(floor - p.floor()) > 3.5) return null;
					if (y + 0.125 + (bit >> 4) * 0.25 < floor) add &= ~(1L << bit);
				}
				if (add == 0) continue;
				if (!before.isAir() && !(before.getBlock() instanceof TerrainCarrierBlock)) return null;
				long next = old | add;
				changes.add(new Change(s.pos(x, y, z), before, old, shaped(material, next), next));
			}
		}
		return changes;
	}

	private static long added(List<Change> changes) {
		long total = 0;
		for (Change c : changes) total += Long.bitCount(c.afterMask & ~c.beforeMask);
		return total;
	}

	private static long mask(CliffRockfall.Plan p, int x, int y, int z, boolean scar, double scale) {
		double u = p.tangent(x + 0.5, z + 0.5), d = p.outward(x + 0.5, z + 0.5);
		if (Math.abs(u) > 4 || (scar ? d < -3.5 || d > 1.5 : d < 1 || d > 7.5)) return 0;
		long result = 0;
		for (int bit = 0; bit < 64; bit++) {
			double qx = x + 0.125 + (bit & 3) * 0.25, qy = y + 0.125 + (bit >> 4) * 0.25,
					qz = z + 0.125 + (bit >> 2 & 3) * 0.25;
			if (scar ? p.scar(qx, qy, qz) : p.fragment(qx, qy, qz, scale) >= 0) result |= 1L << bit;
		}
		return result;
	}

	private static BlockState shaped(BlockState material, long mask) {
		return mask == 0 ? Blocks.AIR.defaultBlockState() : mask == QuarterMask.FULL ? material
				: OctantBlocks.carrierOf(material.getBlock()).state(false);
	}

	private static Block base(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock();
	}

	private static boolean rock(BlockState state) {
		Block base = base(state);
		return OctantBlocks.carrierOf(base) != null && (base == Blocks.STONE || base == Blocks.GRANITE || base == Blocks.ANDESITE || base == Blocks.DIORITE
				|| base == Blocks.CALCITE || base == Blocks.BASALT || base == Blocks.SMOOTH_BASALT || base == Blocks.TUFF
				|| base == Blocks.SANDSTONE || base == Blocks.RED_SANDSTONE || base.defaultBlockState().is(BlockTags.TERRACOTTA));
	}

	/** Immutable reads until the whole event is accepted. No adjacent chunk or mutable worldgen random reads. */
	private static final class Snapshot implements CliffRockfall.Ground {
		final ChunkAccess chunk;
		final int wx, wz;
		final int[] tops = new int[256];
		final double[] floors = new double[4096];
		final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		final Map<String, Integer> stages = new HashMap<>();
		@Override public void stage(String stage) { if (WorldgenProbes.rockfallAuditing()) stages.merge(stage, 1, Integer::sum); }

		Snapshot(ChunkAccess chunk) {
			this.chunk = chunk; wx = chunk.getPos().getMinBlockX(); wz = chunk.getPos().getMinBlockZ();
			Arrays.fill(floors, Double.NaN);
			for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
				tops[x * 16 + z] = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) + 1;
		}

		BlockPos pos(int x, int y, int z) { return new BlockPos(wx + x, y, wz + z); }
		BlockState state(int x, int y, int z) { return chunk.getBlockState(cursor.set(wx + x, y, wz + z)); }
		long mask(int x, int y, int z) {
			BlockState state = state(x, y, z);
			return state.isAir() ? 0 : state.getBlock() instanceof TerrainCarrierBlock
					? TerrainStorage.mask(chunk, wx + x, y, wz + z) : QuarterMask.FULL;
		}
		@Override public double height(double x, double z) {
			if (x < 0 || x >= 16 || z < 0 || z >= 16) return Double.NaN;
			int qx = (int) (x * 4), qz = (int) (z * 4), index = qx * 64 + qz;
			if (!Double.isNaN(floors[index])) return floors[index];
			int bx = qx >> 2, bz = qz >> 2, top = tops[bx * 16 + bz];
			for (int y = top; y >= Math.max(MinecraftAccess.minY(chunk), top - 6); y--) {
				BlockState state = state(bx, y, bz);
				if (!state.getFluidState().isEmpty()) return floors[index] = Double.NEGATIVE_INFINITY;
				int h = QuarterMask.height(mask(bx, y, bz), qx & 3, qz & 3);
				if (h != 0) return floors[index] = y + h * 0.25;
			}
			return floors[index] = Double.NEGATIVE_INFINITY;
		}
		@Override public boolean rock(double x, double y, double z) {
			if (x < 0 || x >= 16 || z < 0 || z >= 16 || y < MinecraftAccess.minY(chunk) || y >= MinecraftAccess.maxYExclusive(chunk)) return false;
			int bx = (int) x, by = (int) Math.floor(y), bz = (int) z;
			return CliffTalus.rock(state(bx, by, bz)) && QuarterMask.occupied(mask(bx, by, bz),
					(int) (x * 4) & 3, (int) Math.floor(y * 4) & 3, (int) (z * 4) & 3);
		}
		double landing(double x, double z, double reference) {
			int qx = (int) (x * 4), qz = (int) (z * 4), bx = qx >> 2, bz = qz >> 2;
			for (int y = (int) Math.floor(reference + 3); y >= Math.floor(reference - 4); y--) {
				if (!state(bx, y, bz).getFluidState().isEmpty()) return Double.NaN;
				int h = QuarterMask.height(mask(bx, y, bz), qx & 3, qz & 3);
				if (h != 0) return y + h * 0.25;
			}
			return Double.NaN;
		}
	}
}
