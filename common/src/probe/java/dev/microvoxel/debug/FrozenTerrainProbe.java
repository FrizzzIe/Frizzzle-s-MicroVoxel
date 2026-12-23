package dev.microvoxel.debug;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.ice.FrozenOceans;
import dev.microvoxel.worldgen.ice.IceRelief;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;

/** Real world generation, collision, powder-snow effects and pickup on both loaders. */
public final class FrozenTerrainProbe {
	private FrozenTerrainProbe() { }

	public static void run(MinecraftServer server) {
		try {
			ServerLevel level = server.overworld();
			BlockPos pos = level.getSharedSpawnPos().above(100);
			level.getChunkAt(pos);
			long mask = 0;
			for (int z = 0; z < 4; z++) for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) mask |= 1L << QuarterMask.index(x, y, z);
			for (Block base : new Block[] { Blocks.POWDER_SNOW, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE }) {
				require(OctantBlocks.isTerrain(base) && OctantBlocks.carrierOf(base) != null, "Missing material " + base);
				TerrainEdits.set(level, pos, base.defaultBlockState(), mask);
				require(TerrainStorage.mask(level, pos) == mask, "Material lost its shape: " + base);
				require(level.getBlockState(pos).getShape(level, pos).max(Direction.Axis.Y) == 0.5, "Wrong outline " + base);
				require(OctantBlocks.carrierOf(base).getFriction() == base.getFriction(), "Wrong ice friction " + base);
			}
			TerrainEdits.set(level, pos, Blocks.POWDER_SNOW.defaultBlockState(), mask);
			var powder = level.getBlockState(pos);
			var mob = EntityType.ZOMBIE.create(level);
			require(mob != null, "Could not create collision subject");
			mob.setPos(pos.getX() + 0.25, pos.getY() + 0.5, pos.getZ() + 0.5);
			require(powder.getCollisionShape(level, pos, CollisionContext.of(mob)).isEmpty(), "Bare feet cannot sink");
			mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
			require(!powder.getCollisionShape(level, pos, CollisionContext.of(mob)).isEmpty(), "Leather boots cannot stand on a half-height surface");
			long uneven = mask;
			for (int z = 0; z < 4; z++) for (int y = 0; y < 4; y++) for (int x = 2; x < 4; x++) uneven |= 1L << QuarterMask.index(x, y, z);
			TerrainEdits.set(level, pos, Blocks.POWDER_SNOW.defaultBlockState(), uneven);
			mob.setPos(pos.getX() + 0.125, pos.getY() + 0.5, pos.getZ() + 0.5);
			require(!powder.getCollisionShape(level, pos, CollisionContext.of(mob)).isEmpty(), "Higher snow beside the feet prevents standing on a lower surface");
			TerrainEdits.set(level, pos, Blocks.POWDER_SNOW.defaultBlockState(), mask);
			mob.setShiftKeyDown(true);
			require(powder.getCollisionShape(level, pos, CollisionContext.of(mob)).isEmpty(), "Crouching boots cannot sink");
			mob.setShiftKeyDown(false);
			mob.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
			mob.fallDistance = 4;
			var falling = powder.getCollisionShape(level, pos, CollisionContext.of(mob));
			require(!falling.isEmpty() && Math.abs(falling.max(Direction.Axis.Y) - 0.4) < 1e-5, "Powder snow lost its soft fall surface");
			mob.fallDistance = 0;
			mob.setPos(pos.getX() + 0.25, pos.getY() + 0.1, pos.getZ() + 0.5);
			powder.entityInside(level, pos, mob);
			require(mob.isInPowderSnow, "Partial powder snow does not freeze entities");
			mob.setIsInPowderSnow(false);
			mob.setPos(pos.getX() + 0.85, pos.getY() + 0.1, pos.getZ() + 0.5);
			powder.entityInside(level, pos, mob);
			require(!mob.isInPowderSnow, "Empty powder-snow volume freezes entities");
			ItemStack bucket = ((BucketPickup) powder.getBlock()).pickupBlock(null, level, pos, powder);
			require(bucket.is(Items.POWDER_SNOW_BUCKET), "Cannot collect powder snow");
			require(level.getBlockState(pos).isAir() && TerrainStorage.mask(level, pos) == 0, "Pickup left geometry behind");
			require(OctantBlocks.carrierOf(Blocks.ICE).defaultBlockState().isRandomlyTicking(), "Ice never melts");
			Microvoxel.LOGGER.info("[ice-probe] PASS materials, friction, bare feet, leather boots, crouching, falling, freezing, empty volume, bucket, ice ticking");
			seamRegression(level);

			for (String biomeName : new String[] { "frozen_ocean", "deep_frozen_ocean" }) {
				var found = level.findClosestBiome3d(b -> b.is(ResourceLocation.parse("minecraft:" + biomeName)), level.getSharedSpawnPos(), 6400, 32, 64);
				require(found != null, "No frozen ocean near spawn");
				int centerX = found.getFirst().getX() >> 4, centerZ = found.getFirst().getZ() >> 4;
				int seaIce = 0, glacier = 0, blue = 0, snow = 0, wholeGlacier = 0, fragments = 0, drifts = 0;
				BlockPos driftView = null;
				int sea = level.getChunkSource().getGenerator().getSeaLevel();
				BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
				for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
					var chunk = level.getChunk(centerX + dx, centerZ + dz);
					for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = sea - 20; y < sea + 60; y++) {
						cursor.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
						if (chunk.getBlockState(cursor).is(Blocks.PACKED_ICE) || chunk.getBlockState(cursor).is(Blocks.BLUE_ICE)) wholeGlacier++;
						if (chunk.getBlockState(cursor).getBlock() instanceof TerrainCarrierBlock carrier) {
							long cells = TerrainStorage.mask(level, cursor);
							if (carrier.base() == Blocks.ICE) {
								if (chunk.getBlockState(cursor).getValue(TerrainCarrierBlock.WATERLOGGED)) { fragments++; continue; }
								seaIce++;
								if (chunk.getBlockState(cursor).getValue(TerrainCarrierBlock.SNOW)) {
									drifts++;
									if (driftView == null) driftView = cursor.immutable();
								}
								require((cells & 0xFFFFFFFFL) == 0xFFFFFFFFL, "Sea ice lost its supporting half");
							} else if (carrier.base() == Blocks.PACKED_ICE) glacier++;
							else if (carrier.base() == Blocks.BLUE_ICE) blue++;
							else if (carrier.base() == Blocks.SNOW_BLOCK) snow++;
							if (y < sea && (carrier.base() == Blocks.PACKED_ICE || carrier.base() == Blocks.BLUE_ICE)) {
								require(chunk.getBlockState(cursor).getValue(TerrainCarrierBlock.WATERLOGGED), "Submerged iceberg has an air pocket");
							}
						}
					}
				}
				Microvoxel.LOGGER.info("[ice-probe] natural frozen ocean at {} seaIce={} packedIce={} blueIce={} snow={} wholeGlacier={} fragments={} drifts={}", found.getFirst(), seaIce, glacier, blue, snow, wholeGlacier, fragments, drifts);
				if (driftView != null) Microvoxel.LOGGER.info("[ice-probe] snow-covered sea ice viewpoint {}", driftView);
				if (biomeName.equals("frozen_ocean")) require(seaIce > 0 && drifts > 0, "Frozen sea surface and snow patches were never refined");
				else require(glacier + blue > 0, "Frozen-ocean icebergs were never refined");
				Microvoxel.LOGGER.info("[ice-probe] PASS natural frozen ocean at {} seaIce={} packedIce={} blueIce={} snow={}", found.getFirst(), seaIce, glacier, blue, snow);
				if (biomeName.equals("deep_frozen_ocean")) {
					var generator = level.getChunkSource().getGenerator();
					BlockPos origin = new BlockPos(centerX * 16 + 8, sea, centerZ * 16 + 8);
					require(Feature.ICEBERG.place(new FeaturePlaceContext<>(Optional.empty(), level, generator,
							RandomSource.create(3), origin, new BlockStateConfiguration(Blocks.PACKED_ICE.defaultBlockState()))), "Vanilla iceberg placement failed");
					for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) FrozenOceans.refine(level, level.getChunk(centerX + dx, centerZ + dz), sea);
					int caps = 0;
					for (BlockPos cap : BlockPos.betweenClosed(origin.offset(-12, 1, -12), origin.offset(12, 48, 12))) {
						if (level.getBlockState(cap).getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == Blocks.SNOW_BLOCK) caps++;
					}
					require(caps > 0, "Placed vanilla iceberg snow cap was never refined");
					Microvoxel.LOGGER.info("[ice-probe] PASS vanilla placed iceberg snowCaps={}", caps);
				}
			}
		} catch (Throwable failure) {
			Microvoxel.LOGGER.error("[ice-probe] FAILED", failure);
			throw failure;
		} finally {
			server.halt(false);
		}
	}

	private static void require(boolean condition, String message) {
		if (!condition) throw new IllegalStateException(message);
	}

	/** Freeze the same sea sheet before/after its one-block halo, as adjacent FEATURES tasks do. */
	private static void seamRegression(ServerLevel level) {
		int sea = level.getChunkSource().getGenerator().getSeaLevel();
		var found = level.findClosestBiome3d(b -> b.is(ResourceLocation.parse("minecraft:frozen_ocean")),
				level.getSharedSpawnPos(), 6400, 32, 64);
		require(found != null, "No frozen-ocean fixture site");
		int cx = found.getFirst().getX() >> 4, cz = found.getFirst().getZ() >> 4;
		BlockPos origin = null;
		var biomes = level.getChunkSource().getGenerator().getBiomeSource();
		var sampler = level.getChunkSource().randomState().sampler();
		search: for (int dx = -24; dx <= 24; dx++) {
			candidate: for (int dz = -24; dz <= 24; dz++) {
				int sx = (cx + dx) * 16, sz = (cz + dz) * 16;
				for (int z = -1; z <= 16; z++) for (int x = -1; x <= 16; x++) {
					BlockPos p = new BlockPos(sx + x, sea, sz + z);
					var biome = biomes.getNoiseBiome(p.getX() >> 2, sea >> 2, p.getZ() >> 2, sampler);
					if (!biome.is(ResourceLocation.parse("minecraft:frozen_ocean")) || !biome.value().coldEnoughToSnow(p.below())) continue candidate;
				}
				origin = new BlockPos(sx, sea - 1, sz);
				break search;
			}
		}
		require(origin != null, "No continuous cold frozen-ocean fixture site");
		for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.getChunk((origin.getX() >> 4) + x, (origin.getZ() >> 4) + z);
		auditSeaSheet(level, origin);
		long[][] masks = new long[2][256];
		for (int pass = 0; pass < 2; pass++) {
			for (int z = -1; z <= 16; z++) for (int x = -1; x <= 16; x++) {
				BlockPos p = origin.offset(x, 0, z);
				for (int y = sea; y <= sea + 65; y++) level.setBlock(new BlockPos(p.getX(), y, p.getZ()), Blocks.AIR.defaultBlockState(), 2);
				level.setBlock(p.below(), Blocks.WATER.defaultBlockState(), 2);
				boolean halo = x == -1 || x == 16 || z == -1 || z == 16;
				TerrainEdits.set(level, p, (pass == 0 && halo ? Blocks.WATER : Blocks.ICE).defaultBlockState(), QuarterMask.FULL);
			}
			FrozenOceans.refine(level, level.getChunkAt(origin), sea);
			if (pass == 0) for (int z = -1; z <= 16; z++) for (int x = -1; x <= 16; x++) {
				if (x == -1 || x == 16 || z == -1 || z == 16) require(level.getBlockState(origin.offset(x, 0, z)).is(Blocks.WATER), "Refinement wrote into neighboring water");
			}
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				BlockPos p = origin.offset(x, 0, z);
				masks[pass][x + 16 * z] = level.getBlockState(p).is(Blocks.ICE) ? QuarterMask.FULL : TerrainStorage.mask(level, p);
			}
		}
		int differences = 0, interior = 0;
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			if (masks[0][x + 16 * z] != masks[1][x + 16 * z]) {
				differences++;
				if (x > 0 && x < 15 && z > 0 && z < 15) interior++;
			}
		}
		Microvoxel.LOGGER.info("[ice-probe] freeze-order fixture at {} differences={} interior={}", origin, differences, interior);
		require(differences == 0, "Neighbor freeze order changed " + differences + " ice masks (interior=" + interior + ")");
		Microvoxel.LOGGER.info("[ice-probe] PASS continuous sea ice is independent of neighboring freeze order");
	}

	private static boolean seaIce(ServerLevel level, BlockPos pos) {
		var state = level.getBlockState(pos);
		return state.is(Blocks.ICE) || state.getBlock() instanceof TerrainCarrierBlock carrier
				&& carrier.base() == Blocks.ICE && !state.getValue(TerrainCarrierBlock.WATERLOGGED);
	}

	/** In a flat sheet only the world-space fractures and explicit snow patches may lower its top. */
	private static void auditSeaSheet(ServerLevel level, BlockPos origin) {
		IceRelief relief = new IceRelief(level.getSeed());
		int checked = 0, boundaries = 0, excessCuts = 0;
		for (int z = -16; z < 32; z++) for (int x = -16; x < 32; x++) {
			BlockPos p = origin.offset(x, 0, z);
			if (!seaIce(level, p) || !level.getBlockState(p.below()).is(Blocks.WATER)
					|| !(level.getBlockState(p.above()).isAir() || level.getBlockState(p.above()).is(Blocks.SNOW))
					|| !seaIce(level, p.west()) || !seaIce(level, p.east()) || !seaIce(level, p.north()) || !seaIce(level, p.south())
					|| !seaIce(level, p.north().west()) || !seaIce(level, p.north().east())
					|| !seaIce(level, p.south().west()) || !seaIce(level, p.south().east())) continue;
			long expected = 0;
			for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) for (int qy = 0; qy < 4; qy++) {
				double cut = relief.cutDepth(p.getX() + qx * .25 + .125, p.getZ() + qz * .25 + .125, true, false);
				if (qy < 2 || qy * .25 + .125 <= 1 - cut) expected |= 1L << QuarterMask.index(qx, qy, qz);
			}
			var state = level.getBlockState(p);
			if (state.hasProperty(TerrainCarrierBlock.SNOW) && state.getValue(TerrainCarrierBlock.SNOW)) expected &= 0xFFFFFFFFFFFFL;
			long actual = state.is(Blocks.ICE) ? QuarterMask.FULL : TerrainStorage.mask(level, p);
			checked++;
			if ((p.getX() & 15) == 0 || (p.getX() & 15) == 15 || (p.getZ() & 15) == 0 || (p.getZ() & 15) == 15) boundaries++;
			if ((expected & ~actual) != 0) excessCuts++;
		}
		Microvoxel.LOGGER.info("[ice-probe] natural continuous sheet at {} checked={} chunkEdges={} excessCuts={}", origin, checked, boundaries, excessCuts);
		require(checked >= 256 && boundaries >= 40, "Continuous sea-ice audit did not cover enough chunk boundaries");
		require(excessCuts == 0, "Continuous sea ice contains " + excessCuts + " unintended cuts");
	}
}
