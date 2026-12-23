package dev.microvoxel.worldgen.ice;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.FrozenSources;
import dev.microvoxel.terrain.storage.TerrainReads;
import dev.microvoxel.worldgen.FeatureWriter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Reconstructs a continuous glacier surface before applying local fractures and snow relief. */
public final class FrozenOceans {
	private static final int PAD = 2, WIDTH = 16 + PAD * 2, AREA = WIDTH * WIDTH;
	private static final int[] NEIGHBORS = { -1, 1, -WIDTH, WIDTH, -AREA, AREA };
	private FrozenOceans() { }

	private static Block material(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base()
				: state.getBlock();
	}

	private static boolean glacier(Block block) {
		return block == Blocks.PACKED_ICE || block == Blocks.BLUE_ICE || block == Blocks.SNOW_BLOCK;
	}

	private static boolean ice(Block block) { return block == Blocks.ICE || glacier(block); }

	private static boolean mayContainFrozenOcean(WorldGenLevel level, ChunkAccess center, int seaLevel) {
		int minSec = center.getSectionIndex(seaLevel - 2);
		int maxSec = center.getSectionIndex(seaLevel + 2);
		int secCount = center.getSectionsCount();
		if (minSec < 0) minSec = 0;
		if (maxSec >= secCount) maxSec = secCount - 1;
		int cx = center.getPos().x, cz = center.getPos().z;
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				ChunkAccess c = (dx == 0 && dz == 0) ? center : level.getChunk(cx + dx, cz + dz, net.minecraft.world.level.chunk.status.ChunkStatus.BIOMES, false);
				if (c == null) return true;
				for (int s = minSec; s <= maxSec; s++) {
					if (c.getSection(s).getBiomes().maybeHas(b -> b.is(Biomes.FROZEN_OCEAN) || b.is(Biomes.DEEP_FROZEN_OCEAN))) {
						return true;
					}
				}
			}
		}
		return false;
	}

	public static void refine(WorldGenLevel level, ChunkAccess chunk, int seaLevel) {
		var settings = MicrovoxelConfig.terrain();
		if (!settings.enabled()) return;
		if (!mayContainFrozenOcean(level, chunk, seaLevel)) return;
		boolean[] ocean = new boolean[256];
		boolean any = false;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
		int highest = seaLevel;
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			pos.set(startX + x, seaLevel, startZ + z);
			var biome = level.getBiome(pos);
			boolean frozen = biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN);
			ocean[x + 16 * z] = frozen;
			any |= frozen;
			if (frozen) highest = Math.max(highest, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1);
		}
		if (!any) return;
		int bottom = Math.max(MinecraftAccess.minY(chunk), seaLevel - 21);
		int top = Math.min(MinecraftAccess.maxYExclusive(chunk) - 1, Math.min(seaLevel + 65, highest + 3));
		BlockState[] original = new BlockState[AREA * (top - bottom + 1)];
		int[] tops = new int[AREA];
		// Preserve the pre-refinement field even where a neighbor removed an entire block or
		// added ice into a stair's empty corner. Reading live shapes would progressively erode/grow it.
		for (int z = -PAD; z < 16 + PAD; z++) for (int x = -PAD; x < 16 + PAD; x++) {
			int column = x + PAD + WIDTH * (z + PAD);
			tops[column] = bottom;
			pos.set(startX + x, seaLevel - 1, startZ + z);
			ChunkAccess neighbor = TerrainReads.chunk(level, pos);
			// FEATURES only guarantees CARVERS in neighbors. Predict their vanilla surface freeze
			// in the read-only halo so unfinished water cannot carve straight chunk-border grooves.
			boolean frozenHalo = (x < 0 || x >= 16 || z < 0 || z >= 16) && freezesSurface(level, pos);
			for (int y = bottom; y <= top; y++) {
				pos.set(startX + x, y, startZ + z);
				BlockState state = neighbor == null ? Blocks.AIR.defaultBlockState()
						: FrozenSources.original(neighbor, pos, neighbor.getBlockState(pos));
				// Older fragments have no saved source. They represent original water, not an ice seed.
				if (y == seaLevel - 1 && state.getBlock() instanceof TerrainCarrierBlock carrier
						&& carrier.base() == Blocks.ICE && state.getValue(TerrainCarrierBlock.WATERLOGGED)) state = Blocks.WATER.defaultBlockState();
				state = material(state).defaultBlockState();
				if (frozenHalo && y == seaLevel - 1 && state.is(Blocks.WATER)) state = Blocks.ICE.defaultBlockState();
				original[column + (y - bottom) * AREA] = state;
				if (ice(state.getBlock())) tops[column] = y + 1;
			}
		}
		IceSurface surfaceField = new IceSurface(original, WIDTH, bottom);
		IceRelief relief = new IceRelief(level.getSeed());
		FeatureWriter writer = new FeatureWriter(level);
		try {
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				if (!ocean[x + z * 16]) continue;
				int column = x + PAD + WIDTH * (z + PAD), surface = tops[column];
				IceRelief.Fracture centerFracture = null;
				IceRelief.Fracture[] fractures = null;
				double[] caps = null;
				for (int y = bottom + 1; y < top; y++) {
					int index = column + (y - bottom) * AREA;
					BlockState old = original[index];
					Block base = old.getBlock();
					boolean seaIce = base == Blocks.ICE && surface <= seaLevel + 1;
					boolean originalGlacier = glacier(base);
					int neighbors = surfaceField.neighbors(index);
					boolean filling = (old.isAir() || old.is(Blocks.WATER)) && neighbors > 0;
					pos.set(startX + x, y, startZ + z);
					if (!seaIce && !originalGlacier && !filling) {
						fragments(level, chunk, writer, original, index, relief, pos, seaLevel);
						continue;
					}
					if (!seaIce && neighbors == 27 && surface - y > 3) continue;
					if (fractures == null) {
						centerFracture = relief.fracture(startX + x + 0.5, startZ + z + 0.5);
						fractures = new IceRelief.Fracture[16];
						for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
							fractures[qx + qz * 4] = relief.fracture(startX + x + qx * 0.25 + 0.125, startZ + z + qz * 0.25 + 0.125);
						}
					}
					if (!seaIce && caps == null) {
						caps = new double[16];
						for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) caps[qx + qz * 4] = surfaceField.top(column, qx, qz, tops);
					}
					boolean exposed = neighbors != 27;
					if (seaIce) {
						exposed = false;
						for (int offset : NEIGHBORS) if (!ice(original[index + offset].getBlock())) { exposed = true; break; }
					}
					Block palette = originalGlacier || seaIce ? base : surfaceField.palette(index);
					boolean drift = settings.snow() && seaIce && y == seaLevel - 1 && surface == seaLevel
							&& relief.snowPatch(startX + x + 0.5, startZ + z + 0.5, centerFracture);
					long mask = 0;
					for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
						double wx = startX + x + qx * 0.25 + 0.125, wz = startZ + z + qz * 0.25 + 0.125;
						int quarter = qx + qz * 4;
						double cut = relief.cutDepth(wx, wz, seaIce, palette == Blocks.SNOW_BLOCK, fractures[quarter]);
						if (!seaIce) {
							// The reconstructed cap supplies a continuous slope, rather than the old voxel stairs.
							double slopeX = (caps[3 + qz * 4] - caps[qz * 4]) / 0.75;
							double slopeZ = (caps[qx + 12] - caps[qx]) / 0.75;
							double opening = 0.72 + 0.28 * Math.min(1, Math.hypot(slopeX, slopeZ));
							cut = Math.max(palette == Blocks.SNOW_BLOCK ? Math.min(cut, 0.5) : 0, fractures[quarter].glacierCut() * opening);
						}
						for (int qy = 0; qy < 4; qy++) {
							double wy = y + qy * 0.25 + 0.125;
							boolean solid;
							if (seaIce) {
								solid = wy <= surface - cut && (!exposed || seaDensity(original, index, qx, qy, qz) >= 0.5);
								if (qy < 2) solid = true;
							} else {
								solid = surfaceField.density(index, qx, qy, qz) >= IceSurface.LEVEL + relief.waterline(wy, seaLevel)
										&& (cut == 0 || wy <= caps[quarter] - cut);
							}
							if (solid) mask |= 1L << QuarterMask.index(qx, qy, qz);
						}
					}
					if (mask == 0 && !originalGlacier) {
						fragments(level, chunk, writer, original, index, relief, pos, seaLevel);
						continue;
					}
					if (drift) mask &= 0xFFFFFFFFFFFFL;
					if (palette == Blocks.PACKED_ICE && (exposed || mask != QuarterMask.FULL)
							&& relief.blue(startX + x + 0.5, y + 0.5, startZ + z + 0.5, centerFracture)) palette = Blocks.BLUE_ICE;
					BlockState live = chunk.getBlockState(pos);
					if (mask == QuarterMask.FULL && live.is(palette)) continue;
					BlockState state = mask == 0 ? (y < seaLevel ? Blocks.WATER : Blocks.AIR).defaultBlockState()
							: mask == QuarterMask.FULL ? palette.defaultBlockState()
							: OctantBlocks.carrierOf(palette).state(y < seaLevel && !seaIce).setValue(TerrainCarrierBlock.SNOW, drift);
					FrozenSources.remember(chunk, pos, old);
					writer.set(pos, live, state, mask);
					BlockPos above = pos.above();
					if (mask != QuarterMask.FULL && level.getBlockState(above).is(Blocks.SNOW)) {
						level.setBlock(above, Blocks.AIR.defaultBlockState(), 2);
						if (mask != 0 && settings.snow() && OctantGround.holdsSnow(state, level, pos)) OctantGround.snow(level, above, 2);
					}
				}
			}
		} finally { writer.close(); }
	}

	private static void fragments(WorldGenLevel level, ChunkAccess chunk, FeatureWriter writer, BlockState[] original,
			int index, IceRelief relief, BlockPos pos, int seaLevel) {
		if (pos.getY() != seaLevel - 1 || !original[index].is(Blocks.WATER)) return;
		int neighbors = 0;
		for (int side = 0; side < 4; side++) {
			Block block = original[index + NEIGHBORS[side]].getBlock();
			if (block == Blocks.ICE || block == Blocks.PACKED_ICE || block == Blocks.BLUE_ICE) neighbors |= 1 << side;
		}
		long mask = relief.fragments(pos.getX(), pos.getZ(), neighbors);
		if (mask != 0) {
			FrozenSources.remember(chunk, pos, original[index]);
			writer.set(pos, chunk.getBlockState(pos), OctantBlocks.carrierOf(Blocks.ICE).state(true), mask);
		}
	}

	/** Matches SnowAndFreezeFeature's exposed-water height and biome/temperature/light checks. */
	private static boolean freezesSurface(WorldGenLevel level, BlockPos pos) {
		ChunkAccess neighbor = TerrainReads.chunk(level, pos);
		return neighbor != null && neighbor.getBlockState(pos).is(Blocks.WATER)
				&& neighbor.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX() & 15, pos.getZ() & 15) == pos.getY()
				&& level.getBiome(pos.above()).value().shouldFreeze(level, pos, false);
	}

	/** Ordinary thin sea ice keeps its original walking surface and uses only shallow edge rounding. */
	private static double seaDensity(BlockState[] states, int index, int qx, int qy, int qz) {
		int corner = index - (qx < 2 ? 1 : 0) - (qy < 2 ? AREA : 0) - (qz < 2 ? WIDTH : 0);
		double tx = (qx * 0.25 + 0.625) % 1, ty = (qy * 0.25 + 0.625) % 1, tz = (qz * 0.25 + 0.625) % 1;
		double density = 0;
		for (int dz = 0; dz < 2; dz++) for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
			if (ice(states[corner + dx + WIDTH * dz + AREA * dy].getBlock())) {
				density += (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty) * (dz == 0 ? 1 - tz : tz);
			}
		}
		return density;
	}
}
