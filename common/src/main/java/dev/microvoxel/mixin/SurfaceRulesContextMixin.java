package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.cliff.CliffFaces;
import dev.microvoxel.worldgen.cliff.CliffSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Corrects what the surface builder tells the rules about a block's surroundings, which it works out assuming
 * every block in the column is either whole or absent.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public class SurfaceRulesContextMixin {
	@Shadow
	@Final
	ChunkAccess chunk;
	@Shadow
	@Final
	BlockPos.MutableBlockPos pos;
	@Shadow
	int surfaceDepth;
	@Shadow
	int stoneDepthAbove;
	@Shadow
	int waterHeight;

	/** The quarter columns that nothing in the current run of solid blocks has covered yet, as a bit {@code x + 4 * z} for each. */
	@Unique
	private int microvoxel$open;
	/** How many blocks down the current one is from the last that had part of itself in an open column. */
	@Unique
	private int microvoxel$depth;
	/** A broad exposed top carries normal biome soil even when its sides are cliff faces. */
	@Unique
	private boolean microvoxel$soilCap;
	/** Y just above the highest waterlogged octant in the current run of solid blocks. */
	@Unique
	private int microvoxel$waterTop;

	@Inject(method = "updateY", at = @At("RETURN"))
	private void microvoxel$accountForOctants(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z, CallbackInfo ci) {
		if (stoneDepthAbove == 1) {
			// First solid block below air: the builder restarts its own counts here too.
			microvoxel$open = 0xFFFF;
			microvoxel$depth = 0;
			microvoxel$soilCap = false;
			microvoxel$waterTop = Integer.MIN_VALUE;
		}
		BlockState state = chunk.getBlockState(pos.set(x, y, z));
		boolean carrier = state.getBlock() instanceof TerrainCarrierBlock;
		long mask = carrier ? TerrainStorage.mask(chunk, x, y, z) : 0;
		// A block is at the surface if any of it can be seen from above, and otherwise one deeper than the
		// block over it. Counting every block that leaves the one beneath it open would do for a slope, but
		// makes a surface of every block of a cliff, the open side of which is all the same column.
		int columns = carrier ? QuarterMask.occupiedColumns(mask) : 0xFFFF;
		int newlyOpen = columns & microvoxel$open;
		microvoxel$depth = newlyOpen != 0 ? 1 : microvoxel$depth + 1;
		microvoxel$soilCap = CliffSurface.soilCap(microvoxel$soilCap, newlyOpen);
		microvoxel$open &= ~columns;
		// The face of a cliff is bare: its rock counts as lying under what soil there is here, so it is whatever
		// the rules have under that, be it sandstone or bands of terracotta.
		this.stoneDepthAbove = CliffSurface.soilDepth(((CliffFaces) chunk).microvoxel$isCliffFace(x, y, z),
				microvoxel$soilCap, microvoxel$depth, surfaceDepth);

		// The builder took waterlogged cells for solid ground, so it has not seen their water.
		int water = Math.max(waterHeight, microvoxel$waterTop);
		if (carrier && state.getValue(BlockStateProperties.WATERLOGGED) && QuarterMask.boundary(mask, 1, true) == 0) {
			// Present a submerged surface like that of a whole block one block under water.
			water = Math.max(water, y + 2);
		}
		if (carrier && state.getValue(BlockStateProperties.WATERLOGGED)) {
			// Ground that rises out of its own water is a shore, but what lies beneath it is under water.
			microvoxel$waterTop = Math.max(microvoxel$waterTop, y + 1);
		}
		this.waterHeight = water;
	}
}
