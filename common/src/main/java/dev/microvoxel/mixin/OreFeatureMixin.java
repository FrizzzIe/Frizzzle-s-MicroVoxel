package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.worldgen.cliff.CliffMaterials;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.OreFeature;

/** Blobs of granite, dirt, gravel and the like take the shape of the octants they replace. */
@Mixin(OreFeature.class)
public class OreFeatureMixin {
	@WrapOperation(method = "doPlace", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$keepShape(LevelChunkSection section, int x, int y, int z, BlockState state, boolean lock, Operation<BlockState> original,
			@Local BlockPos.MutableBlockPos pos, @Local(argsOnly = true) WorldGenLevel level) {
		BlockState before=section.getBlockState(x,y,z);
		if (CliffMaterials.rejectsSoilDeposit(level, pos, state)) return before;
		if(before.getBlock() instanceof TerrainCarrierBlock) {
			RockBody[] bodies=((TerrainSection)section).microvoxel$bodies();
			// A tilted stone is of one rock all through, and is one no longer once a part of it is another.
			for(RockBody body:bodies) {
				if(body.cells(pos.getX(),pos.getY(),pos.getZ())!=0)return before;
			}
			if(OctantBlocks.carrierOf(state.getBlock())==null) {
				long mask=((TerrainSection)section).microvoxel$mask(TerrainSectionSnapshot.index(x,y,z));
				// Unsupported full ores must not fill the empty part of a fine stone wall. This matters on
				// dry cliffs too, now that their default material is ordinary stone again.
				if(mask!=0 && mask!=QuarterMask.FULL)return before;
			}
		}
		return original.call(section, x, y, z, OctantBlocks.withShapeOf(before, state), lock);
	}
}
