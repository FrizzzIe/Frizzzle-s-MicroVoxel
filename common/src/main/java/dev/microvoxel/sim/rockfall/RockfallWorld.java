package dev.microvoxel.sim.rockfall;

import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Server-thread capture and validation, separated from the world-free trajectory worker. */
final class RockfallWorld {
	static final List<Block> ROCKS = List.of(Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE,
			Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.BASALT,
			Blocks.TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA,
			Blocks.BROWN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE);

	record Snapshot(BlockPos origin, int width, int height, int depth, Block material, BlockState[] states,
			long[] masks, RockfallSimulation.Grid grid, List<RockfallSimulation.Cell> sources, Direction direction) {
		BlockPos pos(int index) { return origin.offset(index % width, index / (width * depth), index / width % depth); }
		BlockPos pos(RockfallSimulation.Cell cell) { return origin.offset(cell.x() >> 2, cell.y() >> 2, cell.z() >> 2); }
		boolean unchanged(ServerLevel level) {
			for (int i = 0; i < states.length; i++) {
				BlockPos pos = pos(i);
				if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || level.getBlockState(pos) != states[i] || TerrainStorage.mask(level, pos) != masks[i]) return false;
			}
			return true;
		}
	}

	static Snapshot capture(ServerLevel level, BlockPos anchor, Direction direction, int limit) {
		if (direction == Direction.DOWN || limit < 1 || limit > RockfallSimulation.MAX_STONES || level.isDebug()) throw new IllegalArgumentException("microvoxel.command.rockfall.invalid_side");
		BlockState at = level.getBlockState(anchor); Block material = base(at);
		if (!ROCKS.contains(material) || !dry(at) || OctantBlocks.carrierOf(material) == null) {
			throw new IllegalArgumentException("microvoxel.command.rockfall.invalid_material");
		}
		int radius = Math.max(5, (int) Math.ceil(Math.sqrt(limit) / 2));
		int horizontalRadius = Math.max(6, (radius + 3) / 4 + 4);
		int bottom = Math.max(MinecraftAccess.minY(level), anchor.getY() - 32);
		BlockPos origin = new BlockPos(anchor.getX() - horizontalRadius, bottom, anchor.getZ() - horizontalRadius);
		int w = horizontalRadius * 2 + 1, h = Math.min(MinecraftAccess.maxYExclusive(level), anchor.getY() + (radius + 3) / 4 + 2) - bottom, d = w;
		BlockState[] states = new BlockState[w * h * d]; long[] masks = new long[states.length], collision = new long[states.length];
		boolean[] writable = new boolean[states.length];
		for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
			BlockPos pos = origin.offset(x, y, z);
			if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || !level.getWorldBorder().isWithinBounds(pos)) throw new IllegalArgumentException("microvoxel.command.rockfall.unloaded");
			int i = y * w * d + z * w + x;
			BlockState state = states[i] = level.getBlockState(pos); masks[i] = TerrainStorage.mask(level, pos);
			writable[i] = state.isAir() || base(state) == material && dry(state);
			// Other materials and non-terrain shapes are conservative obstacles. A carrier cannot mix materials.
			collision[i] = state.isAir() ? 0 : writable[i] ? volume(level, pos) : QuarterMask.FULL;
		}
		RockfallSimulation.Grid grid = new RockfallSimulation.Grid(w, h, d, collision, writable);
		List<RockfallSimulation.Cell> sources = new ArrayList<>();
		int ax = (anchor.getX() - origin.getX()) * 4 + 2, ay = (anchor.getY() - origin.getY()) * 4 + 2, az = (anchor.getZ() - origin.getZ()) * 4 + 2;
		for (int y = ay - radius; y <= ay + radius; y++) for (int z = az - radius; z <= az + radius; z++) for (int x = ax - radius; x <= ax + radius; x++) {
			var cell = new RockfallSimulation.Cell(x, y, z);
			if (!grid.inside(cell) || !grid.occupied(cell) || grid.occupied(new RockfallSimulation.Cell(x + direction.getStepX(), y + direction.getStepY(), z + direction.getStepZ()))) continue;
			BlockPos pos = origin.offset(x >> 2, y >> 2, z >> 2);
			BlockState state = level.getBlockState(pos);
			if (base(state) == material && dry(state)) sources.add(cell);
		}
		sources.sort(Comparator.comparingDouble(c -> Math.pow(c.x() - ax, 2) + Math.pow(c.y() - ay, 2) + Math.pow(c.z() - az, 2)));
		if (sources.isEmpty()) throw new IllegalArgumentException("microvoxel.command.rockfall.no_surface");
		return new Snapshot(origin, w, h, d, material, states, masks, grid, List.copyOf(sources.subList(0, Math.min(limit, sources.size()))), direction);
	}

	static Block base(BlockState state) { return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock(); }
	static boolean dry(BlockState state) {
		return state.getFluidState().isEmpty() && (!state.hasProperty(TerrainCarrierBlock.SNOW) || !state.getValue(TerrainCarrierBlock.SNOW));
	}
	static long bit(int index) { return 1L << index; }
	static int index(RockfallSimulation.Cell cell) { return (cell.x() & 3) + (cell.z() & 3) * 4 + (cell.y() & 3) * 16; }
	static long volume(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof TerrainCarrierBlock) return TerrainStorage.mask(level, pos);
		return state.isAir() || !state.getFluidState().isEmpty() || !state.isCollisionShapeFullBlock(level, pos) ? 0 : QuarterMask.FULL;
	}
	static boolean accepts(ServerLevel level, BlockPos pos, Block material) {
		if (level.isOutsideBuildHeight(pos) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || !level.getWorldBorder().isWithinBounds(pos)) return false;
		BlockState state = level.getBlockState(pos);
		return state.isAir() || base(state) == material && dry(state);
	}
}
