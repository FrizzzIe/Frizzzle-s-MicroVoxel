package dev.microvoxel.debug;

import java.util.BitSet;
import java.util.Locale;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Counts the faces that the solid terrain of some chunks is drawn with, and how many would be left if those that
 * lie next to each other in one plane of a section were drawn as one, under conditions of growing strictness.
 * It counts and times nothing, so what else the machine is doing does not change what it says.
 */
final class FaceMergeProbe {
	private static final String[] TIERS = {
			"as drawn now",
			"one material, all blocks",
			"one material, quarter terrain only",
			"and one light level, all blocks",
			"and one light level, quarter terrain only",
			"and no shading across it, all blocks",
			"and no shading across it, quarter terrain only",
	};
	/** A cell of a plane: that there is a face, what it is of, the light on it, and of what kind it is. */
	private static final long MATERIAL = (1L << 21) - 1, LIGHT = 0xFFFFL << 21, FLAT = 1L << 37, CARRIER = 1L << 38, DEEP = 1L << 39, OPEN = 1L << 50, TIGHT = 1L << 51;
	private static final int SNOWY = 1 << 19;

	private FaceMergeProbe() {
	}

	static void run(ServerLevel level, int centerX, int centerZ, int radius) {
		// By tier; then quarter terrain or whole blocks, near the surface or deep, and up, down or sideways.
		long[][] counts = new long[TIERS.length][12];
		long[] checked = new long[2];
		// Of the faces drawn now, near the surface and deep: those on air the sky reaches, and those in a section it reaches.
		// The same again where the sky is not let through a side that quarter terrain closes.
		long[] seen = new long[12];
		Open open = open(level, centerX, centerZ, radius + 1, false), tight = open(level, centerX, centerZ, radius + 1, true);
		long[][] planes = new long[6 * 65][];
		long[] keys = new long[4096];
		int chunks = 0;
		for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				chunks++;
				for (int section = 0; section < chunk.getSectionsCount(); section++) {
					if (chunk.getSection(section).hasOnlyAir()) {
						continue;
					}
					int reached = faces(level, chunk, section, planes, checked, open, tight);
					for (int plane = 0; plane < planes.length; plane++) {
						if (planes[plane] == null) {
							continue;
						}
						int side = plane / 65, way = side == 3 ? 0 : side == 2 ? 1 : 2;
						for (int tier = 0; tier < TIERS.length; tier++) {
							merge(planes[plane], keys, tier, way, counts[tier], tier == 0 ? seen : null, reached);
						}
						planes[plane] = null;
					}
				}
			}
		}
		Microvoxel.LOGGER.info("[merge] faces of the solid terrain of {} chunks, counted a section at a time; {} of quarter terrain by the model's own count, {} by this one",
				chunks, checked[0], counts[0][0] + counts[0][2] + counts[0][4] + counts[0][6] + counts[0][8] + counts[0][10]);
		long now = sum(counts[0], 0, 1);
		Microvoxel.LOGGER.info("[merge] of the faces drawn now, {} near the surface and {} deep are on air that the sky reaches through what is not a whole block; {} and {} are in sections that it reaches",
				seen[0], seen[1], seen[2], seen[3]);
		Microvoxel.LOGGER.info("[merge] where a side that quarter terrain closes is not a way through, {} near the surface and {} deep; {} and {} in sections",
				seen[4], seen[5], seen[6], seen[7]);
		Microvoxel.LOGGER.info("[merge] lit by no sky: {} near the surface and {} deep; lit by nothing at all: {} and {}", seen[8], seen[9], seen[10], seen[11]);
		for (int tier = 0; tier < TIERS.length; tier++) {
			long[] count = counts[tier];
			long all = sum(count, 0, 1);
			Microvoxel.LOGGER.info(String.format(Locale.ROOT,
					"[merge] %-46s %8d (%5.1f%% of now); quarter terrain %8d, whole blocks %8d; near the surface %8d, deep %8d; up %8d, down %8d, sideways %8d",
					TIERS[tier], all, 100.0 * all / Math.max(1, now), sum(count, 0, 2), sum(count, 1, 2),
					sum(count, 0, 1) - deep(count), deep(count), count[0] + count[1] + count[2] + count[3],
					count[4] + count[5] + count[6] + count[7], count[8] + count[9] + count[10] + count[11]));
		}
	}

	private static long sum(long[] count, int from, int step) {
		long sum = 0;
		for (int i = from; i < count.length; i += step) {
			sum += count[i];
		}
		return sum;
	}

	private static long deep(long[] count) {
		long sum = 0;
		for (int i = 0; i < count.length; i++) {
			sum += (i & 2) != 0 ? count[i] : 0;
		}
		return sum;
	}

	/** Fills the planes of a section with the faces that are drawn in them, a quarter cell at a time. */
	private static int faces(ServerLevel level, LevelChunk chunk, int index, long[][] planes, long[] checked, Open open, Open tight) {
		LevelChunkSection section = chunk.getSection(index);
		int bottom = chunk.getSectionYFromSectionIndex(index) << 4;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), other = new BlockPos.MutableBlockPos();
		int[] neighbors = new int[6];
		int reached = 0;
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					BlockState state = section.getBlockState(x, y, z);
					pos.set(chunk.getPos().getBlockX(x), bottom + y, chunk.getPos().getBlockZ(z));
					reached |= (open.at(pos) ? 1 : 0) | (tight.at(pos) ? 2 : 0);
					if (state.isAir()) {
						continue;
					}
					boolean carrier = state.getBlock() instanceof TerrainCarrierBlock;
					long mask = carrier ? TerrainStorage.mask(level, pos) : QuarterMask.FULL;
					if (carrier ? mask == 0 : !state.isSolidRender(level, pos)) {
						continue;
					}
					long cell = 1 | (long) material(state) << 1 | (carrier ? CARRIER : 0)
							| (pos.getY() < chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 12 ? DEEP : 0);
					for (int axis = 0; axis < 3; axis++) {
						for (int side = 0; side < 2; side++) {
							boolean positive = side == 1;
							other.set(pos).move(axis == 0 ? side * 2 - 1 : 0, axis == 1 ? side * 2 - 1 : 0, axis == 2 ? side * 2 - 1 : 0);
							int covered = neighbors[axis * 2 + side] = covered(level, other, axis, !positive);
							if (!carrier && covered == 0xFFFF) {
								continue;
							}
							long exposed = QuarterMask.exposed(mask, axis, positive);
							int block = axis == 0 ? x : axis == 1 ? y : z, u = axis == 0 ? z : x, v = axis == 1 ? z : y;
							long outside = -1, inside = -1;
							for (int coordinate = 0; coordinate < 4; coordinate++) {
								boolean edge = coordinate == (positive ? 3 : 0);
								// A whole block is drawn as vanilla draws it: all of a side that is not all hidden.
								int cells = !carrier ? edge ? 0xFFFF : 0 : QuarterMask.plane(exposed, axis, coordinate) & (edge ? ~covered : -1);
								if (cells == 0) {
									continue;
								}
								// A face is shaded from the blocks beyond it, and one that is set back also from those beside it.
								if (outside < 0) {
									outside = shading(level, other, axis);
								}
								if (!edge && inside < 0) {
									inside = shading(level, pos, axis);
								}
								long value = edge ? cell | (outside & 255) << 21 | ((outside & 256) != 0 ? FLAT : 0)
										: cell | ((outside & 255) | (inside & 255) << 8) << 21 | ((outside & inside & 256) != 0 ? FLAT : 0);
								value |= (open.at(edge ? other : pos) ? OPEN : 0) | (tight.at(edge ? other : pos) ? TIGHT : 0);
								int plane = (axis * 2 + side) * 65 + 4 * block + coordinate + side;
								if (planes[plane] == null) {
									planes[plane] = new long[4096];
								}
								for (int bits = cells; bits != 0; bits &= bits - 1) {
									int bit = Integer.numberOfTrailingZeros(bits);
									planes[plane][4 * u + (bit & 3) + 64 * (4 * v + (bit >> 2))] = value;
								}
							}
						}
					}
					if (carrier) {
						checked[0] += QuarterGeometry.faces(mask, neighbors).size();
					}
				}
			}
		}
		return reached;
	}

	/**
	 * The blocks that the sky reaches through blocks that are not whole and solid, which is all that a renderer
	 * that leaves out what is closed off can tell: it takes quarter terrain for a way through as it takes air.
	 */
	private record Open(BitSet cells, int minX, int minZ, int width, int minY, int height) {
		boolean at(BlockPos pos) {
			int x = pos.getX() - minX, y = pos.getY() - minY, z = pos.getZ() - minZ;
			return x >= 0 && x < width && z >= 0 && z < width && y >= 0 && y < height && cells.get((x * width + z) * height + y);
		}
	}

	private static Open open(ServerLevel level, int centerX, int centerZ, int radius, boolean tight) {
		int minX = centerX - radius << 4, minZ = centerZ - radius << 4, width = (radius * 2 + 1) * 16;
		int minY = level.getMinBuildHeight(), height = level.getHeight();
		BitSet cells = new BitSet(width * width * height);
		IntArrayList next = new IntArrayList();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int column = 0; column < width * width; column++) {
			cells.set(column * height + height - 1);
			next.add(column * height + height - 1);
		}
		while (!next.isEmpty()) {
			int cell = next.popInt(), y = cell % height, z = cell / height % width, x = cell / height / width;
			long mask = tight ? partial(level, pos.set(minX + x, minY + y, minZ + z)) : 0;
			for (int side = 0; side < 6; side++) {
				int toX = x + (side == 0 ? -1 : side == 1 ? 1 : 0), toY = y + (side == 2 ? -1 : side == 3 ? 1 : 0), toZ = z + (side == 4 ? -1 : side == 5 ? 1 : 0);
				int to = (toX * width + toZ) * height + toY;
				if (toX < 0 || toX >= width || toZ < 0 || toZ >= width || toY < 0 || toY >= height || cells.get(to)) {
					continue;
				}
				if (level.getBlockState(pos.set(minX + toX, minY + toY, minZ + toZ)).isSolidRender(level, pos)) {
					continue;
				}
				// Between two blocks there is a way where the cells of the side that one or the other fills leave a gap.
				if (tight && (QuarterMask.boundary(mask, side >> 1, (side & 1) != 0)
						| QuarterMask.boundary(partial(level, pos), side >> 1, (side & 1) == 0)) == 0xFFFF) {
					continue;
				}
				cells.set(to);
				next.add(to);
			}
		}
		return new Open(cells, minX, minZ, width, minY, height);
	}

	/** What a block looks like: quarter terrain looks like the block it is of, but for the snow on it. */
	private static int material(BlockState state) {
		if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
			return Block.getId(carrier.base().defaultBlockState()) | (state.getValue(TerrainCarrierBlock.SNOW) ? SNOWY : 0);
		}
		return Block.getId(state);
	}

	/** The quarter cells of a side of a block that the block hides from the one beside it. */
	private static int covered(ServerLevel level, BlockPos pos, int axis, boolean positive) {
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			return QuarterMask.boundary(TerrainStorage.mask(level, pos), axis, positive);
		}
		return state.isSolidRender(level, pos) ? 0xFFFF : 0;
	}

	/**
	 * The light in a block, and with 256 that the eight blocks around it across an axis are lit and shade as it
	 * does: a face is lit smoothly from those nine, and so evenly only where they are alike.
	 */
	private static long shading(ServerLevel level, BlockPos center, int axis) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int middle = light(level, pos.set(center));
		boolean even = true;
		for (int a = -1; a <= 1 && even; a++) {
			for (int b = -1; b <= 1 && even; b++) {
				pos.set(center.getX() + (axis == 0 ? 0 : a), center.getY() + (axis == 1 ? 0 : axis == 0 ? a : b), center.getZ() + (axis == 2 ? 0 : b));
				even = light(level, pos) == middle;
			}
		}
		return middle & 255 | (even ? 256 : 0);
	}

	/** Sky and block light as a face takes them from a block, and above them whether the block darkens a corner. */
	private static int light(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		int light = state.isSolidRender(level, pos) ? 0 : level.getBrightness(LightLayer.SKY, pos) << 4 | level.getBrightness(LightLayer.BLOCK, pos);
		return light | (state.getShadeBrightness(level, pos) < 1 ? 512 : 0);
	}

	/**
	 * Covers the faces of a plane with rectangles, each of cells with one key, and counts them. The key of a tier
	 * is what has to be the same for two cells to be drawn as one face; a cell that may not be joined to those of
	 * other blocks has its own block in its key, which leaves it as it is drawn now.
	 */
	/** The cells that quarter terrain fills of a block, and none of any other block. */
	private static long partial(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(level, pos) : 0;
	}

	private static void merge(long[] cells, long[] keys, int tier, int way, long[] count, long[] seen, int reached) {
		for (int i = 0; i < 4096; i++) {
			long cell = cells[i];
			if (cell == 0) {
				keys[i] = 0;
				continue;
			}
			boolean apart = tier == 0 || tier % 2 == 0 && (cell & CARRIER) == 0 || tier >= 5 && (cell & FLAT) == 0;
			keys[i] = cell & MATERIAL | (tier >= 3 ? cell & LIGHT : 0) | (apart ? (long) ((i >> 2 & 15 | (i >> 8 & 15) << 4) + 1) << 40 : 0);
		}
		for (int v = 0; v < 64; v++) {
			for (int u = 0; u < 64; u++) {
				long key = keys[u + 64 * v];
				if (key == 0) {
					continue;
				}
				int width = 1, height = 1;
				while (u + width < 64 && keys[u + width + 64 * v] == key) {
					width++;
				}
				rows:
				for (; v + height < 64; height++) {
					for (int i = 0; i < width; i++) {
						if (keys[u + i + 64 * (v + height)] != key) {
							break rows;
						}
					}
				}
				for (int row = 0; row < height; row++) {
					for (int i = 0; i < width; i++) {
						keys[u + i + 64 * (v + row)] = 0;
					}
				}
				long cell = cells[u + 64 * v];
				count[((cell & CARRIER) != 0 ? 0 : 1) + ((cell & DEEP) != 0 ? 2 : 0) + 4 * way]++;
				if (seen != null) {
					int deep = (cell & DEEP) != 0 ? 1 : 0;
					seen[deep] += (cell & OPEN) != 0 ? 1 : 0;
					seen[2 + deep] += reached & 1;
					seen[4 + deep] += (cell & TIGHT) != 0 ? 1 : 0;
					seen[6 + deep] += reached >> 1;
					// The light of a face is that of the block beyond it, and for one set back also that of its own.
					long light = (cell & LIGHT) >> 21;
					seen[8 + deep] += (light & 0xF0F0) == 0 ? 1 : 0;
					seen[10 + deep] += light == 0 ? 1 : 0;
				}
			}
		}
	}
}
