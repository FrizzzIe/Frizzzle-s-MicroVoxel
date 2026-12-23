package dev.microvoxel.worldgen.nether;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Has the floors of the basalt deltas the tops of columns of basalt, as lava that has cooled slowly sets: a
 * pavement of hexagons, each a little higher than the ones around it or lower, and parted from them by a joint.
 *
 * <p>It is done once the deltas' own columns and pools are there, so that their tops are paved too. Each hexagon
 * is raised from the floor as it is by as much as three quarters of a block, by what is drawn for it from where
 * it is, so that the chunks it is part of agree on it without looking at each other, and its joints by one less.
 * The floor keeps its slope under that. Nothing is lowered, so no floor is opened beside a pool of lava, and only
 * floors that are open for two blocks over them and solid for a block under them are raised.
 */
public final class BasaltColumns {
	/** How far apart the middles of the hexagons are, in quarters of a block. */
	private static final double SPACING = 10;
	/** How much clear space a floor has to have over it, and how much ground under it, in quarters. */
	private static final int CLEAR = 8, GROUND = 4;
	/** The highest the nether's floors are, which is under its roof of bedrock. */
	private static final int TOP = 127;
	private static final double SQRT3 = Math.sqrt(3);

	private BasaltColumns() {
	}

	public static void apply(WorldGenLevel region, ChunkAccess chunk) {
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int quartY = QuartPos.fromBlock(Math.max(MinecraftAccess.minY(chunk), region.getSeaLevel()));
		boolean any = false;
		boolean[] deltas = new boolean[16];
		for (int i = 0; i < 16; i++) {
			deltas[i] = chunk.getNoiseBiome(QuartPos.fromBlock(minX) + (i & 3), quartY, QuartPos.fromBlock(minZ) + (i >> 2)).is(Biomes.BASALT_DELTAS);
			any |= deltas[i];
		}
		if (!any) return;
		long seed = region.getSeed() * 0x9E3779B97F4A7C15L + 0x5851F42D4C957F2DL;
		// The deltas' floors are about the level of the lava sea, which is left alone as what is under fluid is.
		int low = Math.max(MinecraftAccess.minY(chunk), region.getSeaLevel() - 8), high = Math.min(MinecraftAccess.maxYExclusive(chunk) - 1, TOP);
		int blocks = high - low + 1;
		BlockState[] states = new BlockState[blocks];
		long[] masks = new long[blocks], changed = new long[blocks];
		// What each block that may be changed is made of, and null for the others.
		Block[] materials = new Block[blocks];
		boolean[] solid = new boolean[blocks * 4];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				if (!deltas[(x >> 2) + (z >> 2) * 4]) continue;
				int wx = minX + x, wz = minZ + z;
				for (int i = 0; i < blocks; i++) {
					BlockState state = chunk.getBlockState(pos.set(wx, low + i, wz));
					states[i] = state;
					materials[i] = null;
					if (state.isAir()) {
						masks[i] = 0;
					} else if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
						masks[i] = TerrainStorage.mask(chunk, wx, low + i, wz);
						if (carrier.ground() && state.getFluidState().isEmpty()) materials[i] = carrier.base();
					} else {
						masks[i] = QuarterMask.FULL;
						TerrainCarrierBlock carrier = OctantBlocks.carrierOf(state.getBlock());
						if (carrier != null && carrier.ground() && !OctantBlocks.isTerrain(state.getBlock()) && state.getFluidState().isEmpty()) {
							materials[i] = state.getBlock();
						}
					}
					changed[i] = masks[i];
				}
				for (int column = 0; column < 16; column++) {
					int qx = column & 3, qz = column >> 2;
					for (int i = 0; i < blocks; i++) {
						int bits = states[i].isAir() ? 0 : states[i].getFluidState().isEmpty() || materials[i] != null ? QuarterMask.column(masks[i], qx, qz) : 0;
						// Fluids are neither ground nor clear space; they are left out of both.
						boolean fluid = !states[i].getFluidState().isEmpty();
						for (int q = 0; q < 4; q++) {
							solid[i * 4 + q] = fluid || (bits >> q & 1) != 0;
						}
					}
					int d = offset(seed, wx * 4 + qx, wz * 4 + qz);
					if (d == 0) continue;
					for (int top = solid.length - 2; top >= GROUND; top--) {
						if (!solid[top] || solid[top + 1] || !clear(states, solid, top + 1)) continue;
						if (!grounded(solid, top)) continue;
						raise(states, materials, changed, solid, top, d, qx, qz);
					}
				}
				for (int i = 0; i < blocks; i++) {
					if (changed[i] != masks[i]) write(chunk, pos.set(wx, low + i, wz), states[i], materials[i], changed[i]);
				}
			}
		}
	}

	/** Whether the quarters over a floor are open air as far up as it needs to be clear. */
	private static boolean clear(BlockState[] states, boolean[] solid, int from) {
		if (from + CLEAR > solid.length) return false;
		for (int q = from; q < from + CLEAR; q++) {
			if (solid[q] || !states[q / 4].isAir() && !(states[q / 4].getBlock() instanceof TerrainCarrierBlock)) return false;
		}
		return true;
	}

	private static boolean grounded(boolean[] solid, int top) {
		for (int q = top - GROUND + 1; q <= top; q++) {
			if (!solid[q]) return false;
		}
		return true;
	}

	/** Raises the top of a floor by some quarters, which are clear already. */
	private static void raise(BlockState[] states, Block[] materials, long[] changed, boolean[] solid, int top, int d, int qx, int qz) {
		Block material = materials[top / 4];
		if (material == null) return;
		for (int q = top + 1; q <= top + d; q++) {
			int block = q / 4;
			changed[block] |= 1L << QuarterMask.index(qx, q & 3, qz);
			// What was air is of the floor under it now.
			if (materials[block] == null) materials[block] = material;
			solid[q] = true;
		}
	}

	private static void write(ChunkAccess chunk, BlockPos pos, BlockState old, Block material, long mask) {
		if (mask == 0) {
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, Blocks.AIR.defaultBlockState());
		} else if (mask == QuarterMask.FULL) {
			BlockState whole = material.defaultBlockState();
			if (old != whole) dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, whole);
		} else {
			TerrainCarrierBlock carrier = OctantBlocks.carrierOf(material);
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
			if (old.getBlock() != carrier) dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, carrier.state(false));
		}
	}

	/**
	 * How many quarters the column at a place is raised, by the hexagon it is in, and one less on the joints along
	 * the hexagon's sides.
	 */
	static int offset(long seed, int x, int z) {
		long cell = hexagon(x, z);
		int d = height(seed, cell);
		if (hexagon(x + 1, z) != cell || hexagon(x, z + 1) != cell) d--;
		return d;
	}

	/** From one to three quarters. */
	private static int height(long seed, long cell) {
		long h = (cell ^ seed) * 0xD1B54A32D192ED03L;
		h ^= h >>> 29;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 32;
		return 1 + (int) Long.remainderUnsigned(h, 3);
	}

	/** The hexagon a quarter column is in, as its axial coordinates packed together. */
	static long hexagon(int x, int z) {
		double px = x + 0.5, pz = z + 0.5;
		double q = (SQRT3 / 3 * px - pz / 3) / (SPACING / SQRT3), r = (2.0 / 3 * pz) / (SPACING / SQRT3);
		double s = -q - r;
		long rq = Math.round(q), rr = Math.round(r), rs = Math.round(s);
		double dq = Math.abs(rq - q), dr = Math.abs(rr - r), ds = Math.abs(rs - s);
		if (dq > dr && dq > ds) {
			rq = -rr - rs;
		} else if (dr > ds) {
			rr = -rq - rs;
		}
		return rq << 32 | rr & 0xFFFFFFFFL;
	}
}
