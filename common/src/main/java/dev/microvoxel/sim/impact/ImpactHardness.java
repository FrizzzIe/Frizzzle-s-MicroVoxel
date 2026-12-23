package dev.microvoxel.sim.impact;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** What a shot spends to take away a quarter cell of each material, a rifle shot being about 3. */
public final class ImpactHardness {
	private static final Map<Block, Float> HARDNESS = new IdentityHashMap<>();

	static {
		put(0.25f, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW);
		put(0.5f, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.MUD, Blocks.MOSS_BLOCK);
		put(0.7f, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.CLAY);
		put(1f, Blocks.ICE, Blocks.TUBE_CORAL_BLOCK, Blocks.BRAIN_CORAL_BLOCK, Blocks.BUBBLE_CORAL_BLOCK, Blocks.FIRE_CORAL_BLOCK,
				Blocks.HORN_CORAL_BLOCK, Blocks.DEAD_TUBE_CORAL_BLOCK, Blocks.DEAD_BRAIN_CORAL_BLOCK, Blocks.DEAD_BUBBLE_CORAL_BLOCK,
				Blocks.DEAD_FIRE_CORAL_BLOCK, Blocks.DEAD_HORN_CORAL_BLOCK);
		put(1.2f, Blocks.OAK_WOOD, Blocks.BIRCH_WOOD, Blocks.SPRUCE_WOOD, Blocks.JUNGLE_WOOD, Blocks.ACACIA_WOOD, Blocks.DARK_OAK_WOOD,
				Blocks.CHERRY_WOOD, Blocks.MANGROVE_WOOD);
		put(1.5f, Blocks.PACKED_ICE);
		put(1.8f, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.CALCITE, Blocks.TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA,
				Blocks.YELLOW_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.DRIPSTONE_BLOCK);
		put(2f, Blocks.BLUE_ICE);
		put(2.5f, Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
				Blocks.BASALT);
		put(3.5f, Blocks.DEEPSLATE);
	}

	private ImpactHardness() {
	}

	private static void put(float hardness, Block... blocks) {
		for (Block block : blocks) HARDNESS.put(block, hardness);
	}

	/** Of a material that terrain carriers are of, or infinite if shots leave it as it is. */
	public static float of(Block base) {
		Float hardness = HARDNESS.get(base);
		return hardness == null ? Float.POSITIVE_INFINITY : hardness;
	}
}
