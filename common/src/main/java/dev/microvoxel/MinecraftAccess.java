package dev.microvoxel;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Minecraft boundary operations whose names or range conventions changed during 1.21. */
public final class MinecraftAccess {
	private MinecraftAccess() {}

	public static int minY(LevelHeightAccessor level) {
		//? if >=1.21.2 {
		/*return level.getMinY();
		*///?} else {
		return level.getMinBuildHeight();
		//?}
	}

	/** The first Y outside the world; newer Minecraft's getMaxY is inclusive. */
	public static int maxYExclusive(LevelHeightAccessor level) {
		return minY(level) + level.getHeight();
	}

	public static int minSectionY(LevelHeightAccessor level) {
		return Math.floorDiv(minY(level), 16);
	}

	public static int maxSectionYExclusive(LevelHeightAccessor level) {
		return minSectionY(level) + level.getSectionsCount();
	}

	public static void markUnsaved(ChunkAccess chunk) {
		//? if >=1.21.2 {
		/*chunk.markUnsaved();
		*///?} else {
		chunk.setUnsaved(true);
		//?}
	}

 public static net.minecraft.world.level.block.state.BlockState setBlockState(ChunkAccess chunk, net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
//? if >=1.21.5 {
/*return chunk.setBlockState(pos, state, 0);
*///?} else {
return chunk.setBlockState(pos, state, false);
//?}
 }

 public static net.minecraft.server.level.ServerLevel serverLevel(net.minecraft.server.level.ServerPlayer player) {
  //? if >=1.21.6 {
  /*return player.level();
  *///?} else {
  return player.serverLevel();
  //?}
 }

	public static boolean canManageWorld(net.minecraft.commands.CommandSourceStack source) {
  //? if >=1.21.11 {
  /*return net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS).test(source);
  *///?} else {
  return source.hasPermission(2);
  //?}
 }

	public static net.minecraft.resources.ResourceLocation id(String namespace, String path) {
		//? if >=1.21 {
		return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(namespace, path);
		//?} else {
		/*return new net.minecraft.resources.ResourceLocation(namespace, path);
		*///?}
	}

	public static net.minecraft.resources.ResourceLocation vanillaId(String path) {
		//? if >=1.21 {
		return net.minecraft.resources.ResourceLocation.withDefaultNamespace(path);
		//?} else {
		/*return new net.minecraft.resources.ResourceLocation(path);
		*///?}
	}

	public static net.minecraft.resources.ResourceLocation parseId(String raw) {
		//? if >=1.21 {
		return net.minecraft.resources.ResourceLocation.parse(raw);
		//?} else {
		/*return new net.minecraft.resources.ResourceLocation(raw);
		*///?}
	}

}
