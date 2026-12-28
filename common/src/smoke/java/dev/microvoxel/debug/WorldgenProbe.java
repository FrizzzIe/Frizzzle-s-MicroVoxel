package dev.microvoxel.debug;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Runs through the real loader, world generation, chunk storage and geometry packet codec. */
public final class WorldgenProbe {
	private static final long MASK = QuarterMask.FULL >>> 16;

	public static void onServerStarted(MinecraftServer server) {
		if (!Boolean.getBoolean("microvoxel.smoke")) return;
		try {
			var level = server.overworld();
   CompoundTag legacyRules = new CompoundTag(), legacyData = new CompoundTag();
   legacyRules.putString("microvoxelImpactTerrain", "false");
   legacyData.put("game_rules", legacyRules);
   var migratedRules = dev.microvoxel.sim.impact.TerrainImpacts.migrateRules(new com.mojang.serialization.Dynamic<>(net.minecraft.nbt.NbtOps.INSTANCE, legacyData));
   require(!migratedRules.get("game_rules").get("microvoxel:impact_terrain").asBoolean(true), "legacy disabled impact rule survives migration");
   //? if >=1.21.11 {
   /*var settings = net.minecraft.world.level.LevelSettings.parse(new com.mojang.serialization.Dynamic<>(net.minecraft.nbt.NbtOps.INSTANCE, legacyData), net.minecraft.world.level.WorldDataConfiguration.DEFAULT);
   require(!settings.gameRules().get(dev.microvoxel.sim.impact.TerrainImpacts.RULE), "level settings apply legacy impact rule migration");
   *///?}
   legacyRules.putBoolean("microvoxel:impact_terrain", true);
   require(dev.microvoxel.sim.impact.TerrainImpacts.migrateRules(new com.mojang.serialization.Dynamic<>(net.minecraft.nbt.NbtOps.INSTANCE, legacyData)).get("game_rules").get("microvoxel:impact_terrain").asBoolean(false), "explicit registry rule takes precedence");
			var chunk = level.getChunk(0, 0);
			BlockPos pos = new BlockPos(1, MinecraftAccess.maxYExclusive(level) - 8, 1);
			String phase = System.getProperty("microvoxel.smoke.phase", "");
			if (phase.equals("write")) TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), 0);
			boolean reloaded = level.getBlockState(pos).getBlock() instanceof TerrainCarrierBlock;
			if (phase.equals("reload")) require(reloaded, "saved terrain carrier survives reload");
			if (reloaded) require(TerrainStorage.mask(level, pos) == MASK, "saved geometry survives reload");
			else require(TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), MASK), "terrain edit applied");
			require(OctantBlocks.carrierOf(Blocks.STONE) != null, "carriers registered");
			require(TerrainStorage.mask(level, pos) == MASK, "position-owned geometry");
			require(level.getBlockState(pos).getCollisionShape(level, pos).max(net.minecraft.core.Direction.Axis.Y) == 0.75, "partial collision");
			verifyTerrainDrops(level, pos);
			CompoundTag tag = new CompoundTag();
			TerrainStorage.write(chunk, tag);
			require(tag.get("microvoxel:terrain") != null, "geometry included in NBT");
			FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
			try {
				var payload = TerrainChunkPayload.capture(chunk);
				TerrainChunkPayload.CODEC.encode(buffer, payload);
				var decoded = TerrainChunkPayload.CODEC.decode(buffer);
				require(decoded.pos().equals(chunk.getPos()) && decoded.sections().size() == payload.sections().size(), "chunk packet round trip");
			} finally { buffer.release(); }
   FriendlyByteBuf posture = new FriendlyByteBuf(Unpooled.buffer());
   try {
    var payload = new dev.microvoxel.net.PostureStatePayload(42, true, true, 0, 0, 0, 1);
    dev.microvoxel.net.PostureStatePayload.CODEC.encode(posture, payload);
    require(payload.equals(dev.microvoxel.net.PostureStatePayload.CODEC.decode(posture)), "posture packet round trip");
   } finally { posture.release(); }
			level.explode(null, 8, pos.getY(), 8, 0.25F, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
			System.out.println("MICROVOXEL_SMOKE_PASS phase=" + (reloaded ? "reload" : "write"));
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.out.println("MICROVOXEL_SMOKE_FAIL");
		} finally {
			if (server.isDedicatedServer()) server.halt(false);
		}
	}

	private static void verifyTerrainDrops(ServerLevel level, BlockPos pos) {
		for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
			if (!carrier.wood()) {
				require(carrier.getLootTable().equals(carrier.base().getLootTable()), "loot table of " + carrier);
			}
		}
		ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
		ItemStack silkPickaxe = pickaxe.copy();
		//? if >=1.21 {
		silkPickaxe.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
		//?} else {
		/*silkPickaxe.enchant(Enchantments.SILK_TOUCH, 1);
		*///?}
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.STONE), pickaxe, Items.COBBLESTONE, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.STONE), silkPickaxe, Items.STONE, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.GRASS_BLOCK), ItemStack.EMPTY, Items.DIRT, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.GRAVEL), silkPickaxe, Items.GRAVEL, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.SNOW_BLOCK), new ItemStack(Items.IRON_SHOVEL), Items.SNOWBALL, 4);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.ICE), silkPickaxe, Items.ICE, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.TUBE_CORAL_BLOCK), pickaxe, Items.DEAD_TUBE_CORAL_BLOCK, 1);
		requireDrop(level, pos, OctantBlocks.carrierOf(Blocks.TUBE_CORAL_BLOCK), silkPickaxe, Items.TUBE_CORAL_BLOCK, 1);
		requireDrop(level, pos, OctantBlocks.woodOf(Blocks.OAK_LOG), ItemStack.EMPTY, Items.OAK_LOG, 1);
		requireDrop(level, pos, OctantBlocks.fungusOf(Blocks.WARPED_STEM), ItemStack.EMPTY, Items.WARPED_STEM, 1);
		requireDrop(level, pos, OctantBlocks.leavesOf(Blocks.OAK_LEAVES), new ItemStack(Items.SHEARS), Items.OAK_LEAVES, 1);
		for (Block base : new Block[]{Blocks.ICE, Blocks.POWDER_SNOW}) {
			var carrier = OctantBlocks.carrierOf(base);
			require(Block.getDrops(carrier.defaultBlockState(), level, pos, null, null, pickaxe).isEmpty(), "ordinary mining drops of " + carrier);
		}
	}

	private static void requireDrop(ServerLevel level, BlockPos pos, Block block, ItemStack tool, Item item, int count) {
		var drops = Block.getDrops(block.defaultBlockState(), level, pos, null, null, tool);
		require(drops.size() == 1 && drops.get(0).is(item) && drops.get(0).getCount() == count, "mining drops of " + block + ": " + drops);
	}

	private static void require(boolean passed, String check) {
		if (!passed) throw new AssertionError(check);
	}
}
