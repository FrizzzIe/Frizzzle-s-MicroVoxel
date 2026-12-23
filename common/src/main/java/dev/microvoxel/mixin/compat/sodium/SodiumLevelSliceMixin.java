package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.DarkTerrainSlice;
import dev.microvoxel.client.compat.SodiumTerrainContext;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Worker-local geometry has exactly the lifetime and coordinates of Sodium's block snapshot. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public class SodiumLevelSliceMixin implements TerrainView, DarkTerrainSlice {
	@Shadow @Final private static int SECTION_ARRAY_LENGTH;
	@Shadow private int originBlockX;
	@Shadow private int originBlockY;
	@Shadow private int originBlockZ;
	@Unique private SodiumTerrainContext microvoxel$terrain;
	@Unique private DarkTerrain.Section microvoxel$dark;

	@Inject(method = "copyData", at = @At("RETURN"))
	private void microvoxel$capture(@Coerce Object context, CallbackInfo ci) {
		microvoxel$terrain = (SodiumTerrainContext) context;
		// The section that is built is the middle one of those that are copied.
		int middle = SECTION_ARRAY_LENGTH / 2;
		if (microvoxel$dark == null) microvoxel$dark = new DarkTerrain.Section();
		microvoxel$dark.begin((originBlockX >> 4) + middle, (originBlockY >> 4) + middle, (originBlockZ >> 4) + middle);
	}

	@Override
	public void microvoxel$completeDark() {
		if (microvoxel$terrain != null && microvoxel$dark != null) {
			microvoxel$dark.end();
		}
	}

	@Override
	public TerrainSectionSnapshot microvoxel$relativeSection(int rx, int ry, int rz) {
		if (microvoxel$terrain == null) return null;
		int middle = SECTION_ARRAY_LENGTH / 2;
		int x = middle + rx, y = middle + ry, z = middle + rz;
		if ((x | y | z) < 0 || x >= SECTION_ARRAY_LENGTH || y >= SECTION_ARRAY_LENGTH || z >= SECTION_ARRAY_LENGTH) return null;
		return microvoxel$terrain.microvoxel$terrainSection((y * SECTION_ARRAY_LENGTH + z) * SECTION_ARRAY_LENGTH + x);
	}

	@Override
	public DarkTerrain.Section microvoxel$darkSection() {
		return microvoxel$dark;
	}

	@Inject(method = "reset", at = @At("HEAD"))
	private void microvoxel$release(CallbackInfo ci) {
		if (microvoxel$dark != null) microvoxel$dark.cancel();
		microvoxel$terrain = null;
	}

	@Override
	public long microvoxel$mask(BlockPos pos) {
		if (microvoxel$terrain == null) return 0;
		int x = (pos.getX() - originBlockX) >> 4, y = (pos.getY() - originBlockY) >> 4, z = (pos.getZ() - originBlockZ) >> 4;
		if ((x | y | z) < 0 || x >= SECTION_ARRAY_LENGTH || y >= SECTION_ARRAY_LENGTH || z >= SECTION_ARRAY_LENGTH) return 0;
		long mask = microvoxel$terrain.microvoxel$terrainSection((y * SECTION_ARRAY_LENGTH + z) * SECTION_ARRAY_LENGTH + x).mask(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
		// Only in the section that is built: what those around it are drawn as is not known to this build, and
		// their own shapes hide no face of this one that a whole block of theirs would not.
		int middle = SECTION_ARRAY_LENGTH / 2;
		if (mask != 0 && mask != QuarterMask.FULL && x == middle && y == middle && z == middle) {
			if (microvoxel$dark.whole((BlockAndTintGetter) (Object) this, pos)) return QuarterMask.FULL;
			if (microvoxel$dark.halved()) return QuarterMask.halved(mask);
		}
		return mask;
	}

	@Override
	public RockBody[] microvoxel$bodies(BlockPos pos) {
		if (microvoxel$terrain == null) return RockBody.NONE;
		int x = (pos.getX() - originBlockX) >> 4, y = (pos.getY() - originBlockY) >> 4, z = (pos.getZ() - originBlockZ) >> 4;
		if ((x | y | z) < 0 || x >= SECTION_ARRAY_LENGTH || y >= SECTION_ARRAY_LENGTH || z >= SECTION_ARRAY_LENGTH) return RockBody.NONE;
		RockBody[] bodies = microvoxel$terrain.microvoxel$terrainSection((y * SECTION_ARRAY_LENGTH + z) * SECTION_ARRAY_LENGTH + x).bodies();
		// At the edge the blocks of a tilted stone are whole as the others are, and it is not drawn apart from them.
		int middle = SECTION_ARRAY_LENGTH / 2;
		if (bodies.length != 0 && x == middle && y == middle && z == middle && microvoxel$dark.edge()) {
			return RockBody.NONE;
		}
		return bodies;
	}

	@Override
	public TerrainHybrid microvoxel$hybrid(BlockPos pos) {
		if (microvoxel$terrain == null) return null;
		int x = (pos.getX() - originBlockX) >> 4, y = (pos.getY() - originBlockY) >> 4, z = (pos.getZ() - originBlockZ) >> 4;
		if ((x | y | z) < 0 || x >= SECTION_ARRAY_LENGTH || y >= SECTION_ARRAY_LENGTH || z >= SECTION_ARRAY_LENGTH) return null;
		TerrainSectionSnapshot section = microvoxel$terrain.microvoxel$terrainSection((y * SECTION_ARRAY_LENGTH + z) * SECTION_ARRAY_LENGTH + x);
		if (section.hybridCount() == 0) return null;
		TerrainHybrid hybrid = section.hybrid(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
		// A block that is drawn whole far away is drawn as its own material, see microvoxel$mask, and one that is
		// drawn at half the resolution has its second material so too, where that is still the lesser part.
		int middle = SECTION_ARRAY_LENGTH / 2;
		if (hybrid != null && x == middle && y == middle && z == middle) {
			if (microvoxel$dark.whole((BlockAndTintGetter) (Object) this, pos)) return null;
			if (microvoxel$dark.halved()) {
				long cells = QuarterMask.halved(hybrid.cells());
				long mask = QuarterMask.halved(section.mask(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ())));
				return !TerrainHybrid.fits(mask, cells) ? null : cells == hybrid.cells() ? hybrid : new TerrainHybrid(cells, hybrid.material());
			}
		}
		return hybrid;
	}

	@Override
	public TerrainFine microvoxel$fine(BlockPos pos) {
		if (microvoxel$terrain == null) return null;
		int x = (pos.getX() - originBlockX) >> 4, y = (pos.getY() - originBlockY) >> 4, z = (pos.getZ() - originBlockZ) >> 4;
		if ((x | y | z) < 0 || x >= SECTION_ARRAY_LENGTH || y >= SECTION_ARRAY_LENGTH || z >= SECTION_ARRAY_LENGTH) return null;
		TerrainSectionSnapshot section = microvoxel$terrain.microvoxel$terrainSection((y * SECTION_ARRAY_LENGTH + z) * SECTION_ARRAY_LENGTH + x);
		if (section.fineCount() == 0) return null;
		TerrainFine fine = section.fine(TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()));
		// Far away it is drawn as its mask is there, see microvoxel$mask, and nothing of it is finer than that.
		int middle = SECTION_ARRAY_LENGTH / 2;
		if (fine != null && x == middle && y == middle && z == middle
				&& (microvoxel$dark.halved() || microvoxel$dark.whole((BlockAndTintGetter) (Object) this, pos))) {
			return null;
		}
		return fine;
	}
}
