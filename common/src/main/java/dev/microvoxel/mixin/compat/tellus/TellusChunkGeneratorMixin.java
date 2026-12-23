package dev.microvoxel.mixin.compat.tellus;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.compat.TellusOctants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.RandomState;

/** Tellus is optional; its own method names are identical on Fabric and NeoForge. */
@Pseudo
@Mixin(targets = "com.yucareux.tellus.worldgen.EarthChunkGenerator", remap = false)
public class TellusChunkGeneratorMixin {
	@Unique
	private TellusOctants microvoxel$tellus;

	@Unique
	private synchronized TellusOctants microvoxel$tellus() {
		if (microvoxel$tellus == null) {
			microvoxel$tellus = new TellusOctants(this);
		}
		return microvoxel$tellus;
	}

	@Inject(method = "fillTellusSurface", at = {
			@At(value = "INVOKE", target = "Lcom/yucareux/tellus/worldgen/EarthChunkGenerator$ChunkSectionWriter;finish", shift = At.Shift.AFTER),
			@At(value = "INVOKE", target = "Lcom/yucareux/tellus/worldgen/EarthChunkGenerator;recalcFilledSections", shift = At.Shift.AFTER)
	}, require = 1)
	private void microvoxel$naturalSurface(RandomState random, StructureManager structures, ChunkAccess chunk, CallbackInfo ci) {
		microvoxel$tellus().refine(chunk, null);
	}

	@Inject(method = "applyTerrainRefinementPatch", at = @At("RETURN"), require = 1)
	private void microvoxel$refinedSurface(ChunkAccess chunk, @Coerce Object refinement, CallbackInfo ci) {
		microvoxel$tellus().refine(chunk, refinement);
	}

	@Inject(method = "applyRealtimeSnowCover", at = @At("RETURN"), require = 1)
	private void microvoxel$snowSurface(WorldGenLevel level, ChunkAccess chunk, CallbackInfo ci) {
		microvoxel$tellus().settleSnow(chunk);
	}

	/** Deferred details can write to the chunk or ServerLevel without passing through WorldGenRegion. */
	@WrapMethod(method = "setChunkBlock")
	private void microvoxel$solidDetails(WorldGenLevel level, ChunkAccess chunk, BlockPos.MutableBlockPos pos,
			BlockState state, Operation<Void> original) {
		BlockState replaced = level == null ? chunk.getBlockState(pos) : level.getBlockState(pos);
		original.call(level, chunk, pos, state);
		if (chunk.getPos().x == pos.getX() >> 4 && chunk.getPos().z == pos.getZ() >> 4
				&& (level == null ? chunk.getBlockState(pos) : level.getBlockState(pos)) == state) {
			OctantGround.fillUnder(chunk, pos, replaced, state);
		}
	}
}
