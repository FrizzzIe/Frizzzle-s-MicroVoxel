package dev.microvoxel.worldgen.nether;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.NetherTerrainBlock;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * The nether, refined: its floors, roofs and walls are quarter cells wherever the density passes through a block,
 * as {@link dev.microvoxel.worldgen.OctantFill} finds them, and the blocks at the shores of its lava seas hold lava in what they leave
 * open.
 *
 * <p>Nothing of the overworld's refinement is done there. There is no surface to look for the terrain near, so
 * every block on a face is refined, but only from the density that is interpolated anyway, which takes little.
 * What the nether's features put on its terrain or into it is fitted to it here: they know its materials by
 * identity, which a carrier is not, and they hang from roofs as much as they stand on floors.
 */
public final class NetherTerrain {
	private NetherTerrain() {
	}

	/** Whether terrain whose default block this is, and that has no octants, is refined as the nether's. */
	public static boolean refines(TerrainSettings settings, Block defaultBlock) {
		if (!settings.enabled() || !settings.nether() || OctantBlocks.isTerrain(defaultBlock)) return false;
		TerrainCarrierBlock carrier = OctantBlocks.carrierOf(defaultBlock);
		return carrier != null && carrier.ground();
	}

	/** Whether a generator makes its terrain of something the overworld's refinement is not for, as the nether's. */
	public static boolean foreign(ChunkGenerator generator) {
		return generator instanceof NoiseBasedChunkGenerator noise
				&& !OctantBlocks.isTerrain(noise.generatorSettings().value().defaultBlock().getBlock());
	}

	/** Whether a generator's terrain is refined as the nether's. */
	public static boolean refines(ChunkGenerator generator) {
		return generator instanceof NoiseBasedChunkGenerator noise
				&& refines(MicrovoxelConfig.terrain(), noise.generatorSettings().value().defaultBlock().getBlock());
	}

	/** What a block of nether terrain is made of, or null if it is not nether terrain finer than blocks. */
	@Nullable
	private static Block material(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier && (carrier instanceof NetherTerrainBlock || carrier.base() == Blocks.BASALT)
				? carrier.base() : null;
	}

	/** Whether a state is a block, or nether terrain made of it, as a feature that asks for the block means it. */
	public static boolean is(BlockState state, Block block) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == block;
	}

	/** As {@link #is(BlockState, Block)}, for the blocks of a feature's list. */
	public static boolean is(BlockState state, HolderSet<Block> blocks) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base().defaultBlockState().is(blocks);
	}

	/**
	 * What a feature puts in place of nether terrain, as the same quarter cells of it: a blob of basalt, the
	 * wart of a crimson roof, the magma at the rim of a delta.
	 */
	public static BlockState replacing(BlockState existing, BlockState replacement) {
		if (!(existing.getBlock() instanceof TerrainCarrierBlock) || replacement.getBlock() instanceof TerrainCarrierBlock) return replacement;
		TerrainCarrierBlock carrier = OctantBlocks.carrierOf(replacement.getBlock());
		if (carrier == null || material(existing) == null && !(carrier instanceof NetherTerrainBlock)) return replacement;
		// Basalt is a pillar; the carrier stands it upright, as the blobs and columns have it.
		return replacement == replacement.getBlock().defaultBlockState() ? carrier.holding(existing) : replacement;
	}

	/**
	 * Completes the nether terrain a feature has put something against: the roof that glowstone or vines hang
	 * from, and the floor that vines grow up from. What is solid has the floor under it completed already, see
	 * {@link OctantGround#fillUnder}, and plants stand on what floor there is.
	 */
	public static void fill(ChunkAccess chunk, BlockPos pos, BlockState replaced, BlockState placed) {
		if (placed.isAir() || placed.getBlock() instanceof TerrainCarrierBlock || placed.getBlock() instanceof LiquidBlock || OctantGround.isPlant(placed)) {
			return;
		}
		if (!replaced.isAir() && !replaced.canBeReplaced() || !replaced.getFluidState().isEmpty()) return;
		BlockPos above = pos.above();
		BlockState roof = chunk.getBlockState(above);
		Block material = material(roof);
		if (material != null && QuarterMask.boundary(TerrainStorage.mask(chunk, above), 1, false) != 0xFFFF) {
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, above, material.defaultBlockState());
		}
		if (placed.getCollisionShape(chunk, pos).isEmpty()) {
			BlockPos below = pos.below();
			BlockState floor = chunk.getBlockState(below);
			material = material(floor);
			if (material != null && QuarterMask.boundary(TerrainStorage.mask(chunk, below), 1, true) != 0xFFFF) {
				dev.microvoxel.MinecraftAccess.setBlockState(chunk, below, material.defaultBlockState());
			}
		}
	}
}
