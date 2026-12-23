package dev.microvoxel.terrain.block;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * The materials that a block of terrain can have as its second, by the number it is saved with, and which two of
 * them can be one block. To be added to at the end only.
 *
 * <p>A second material does nothing that the block does: grass does not spread from it, nor snow melt. So only
 * those that do nothing much are here, and none that light comes through.
 */
public final class HybridMaterials {
	public static final int STONE = 0, ANDESITE = 1, DIORITE = 2, GRANITE = 3, TUFF = 4, GRASS = 5, DIRT = 6, COARSE_DIRT = 7, PODZOL = 8,
			SAND = 9, SANDSTONE = 10, GRAVEL = 11, SNOW = 12, MOSS = 13, DEEPSLATE = 22, CLAY = 23;
	/** The woods of round trees, which are only ever a block's own material: moss grows on them. */
	private static final int FIRST_WOOD = 14, LAST_WOOD = 21;
	private static final List<Block> BLOCKS = List.of(Blocks.STONE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF,
			Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.SAND, Blocks.SANDSTONE, Blocks.GRAVEL, Blocks.SNOW_BLOCK,
			Blocks.MOSS_BLOCK, Blocks.OAK_WOOD, Blocks.BIRCH_WOOD, Blocks.SPRUCE_WOOD, Blocks.JUNGLE_WOOD, Blocks.ACACIA_WOOD,
			Blocks.DARK_OAK_WOOD, Blocks.CHERRY_WOOD, Blocks.MANGROVE_WOOD, Blocks.DEEPSLATE, Blocks.CLAY,
			Blocks.OAK_LEAVES, Blocks.BIRCH_LEAVES, Blocks.SPRUCE_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES,
			Blocks.CHERRY_LEAVES, Blocks.MANGROVE_LEAVES, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES);
	/** The leaves of round trees grown in quarter cells, of the same trees as the woods, and those of azaleas, which are of oak. */
	private static final int FIRST_LEAVES = 24, AZALEA_LEAVES = 32, FLOWERING_AZALEA_LEAVES = 33;
	private static final Map<Block, Integer> IDS = new IdentityHashMap<>();
	/** For each material, a bit for each that it can be one block with. */
	private static final long[] PAIRS = new long[BLOCKS.size()];

	static {
		for (int i = 0; i < BLOCKS.size(); i++) IDS.put(BLOCKS.get(i), i);
		// Shores.
		pair(SAND, GRASS);
		pair(SAND, GRAVEL);
		pair(SAND, SANDSTONE);
		// Where the ground of one biome or slope meets that of another.
		pair(GRASS, DIRT);
		pair(GRASS, COARSE_DIRT);
		pair(GRASS, PODZOL);
		// The edges of bare rock.
		pair(STONE, GRASS);
		pair(STONE, DIRT);
		pair(STONE, GRAVEL);
		// Strata.
		int[] rocks = {STONE, ANDESITE, DIORITE, GRANITE, TUFF};
		for (int a = 0; a < rocks.length; a++) {
			for (int b = a + 1; b < rocks.length; b++) pair(rocks[a], rocks[b]);
		}
		// Snow lines.
		pair(SNOW, STONE);
		pair(SNOW, GRASS);
		// Moss on logs, see LogMoss.
		for (int wood = FIRST_WOOD; wood <= LAST_WOOD; wood++) pair(wood, MOSS);
		// Where the moss and the clay of a lush cave give way to its rock, see QuarterLush.
		for (int rock : new int[] {STONE, ANDESITE, DIORITE, GRANITE, TUFF, DEEPSLATE, DIRT}) {
			pair(rock, MOSS);
			pair(rock, CLAY);
		}
		pair(MOSS, CLAY);
		// Twigs in the leaves at the ends of limbs, and leaves about limbs, see QuarterTrees.
		for (int wood = FIRST_WOOD; wood <= LAST_WOOD; wood++) pair(wood, FIRST_LEAVES + wood - FIRST_WOOD);
		pair(FIRST_WOOD, AZALEA_LEAVES);
		pair(FIRST_WOOD, FLOWERING_AZALEA_LEAVES);
	}

	private HybridMaterials() {
	}

	private static void pair(int a, int b) {
		PAIRS[a] |= 1L << b;
		PAIRS[b] |= 1L << a;
	}

	/** The number of a material, or -1 if it can be neither of two in a block. */
	public static int id(Block block) {
		Integer id = IDS.get(block);
		return id == null ? -1 : id;
	}

	/** The material of a number, or null for one that a later version has given a material. */
	public static Block block(int material) {
		return material >= 0 && material < BLOCKS.size() ? BLOCKS.get(material) : null;
	}

	public static boolean pairs(int a, int b) {
		return a >= 0 && a < PAIRS.length && b >= 0 && b < PAIRS.length && (PAIRS[a] >>> b & 1) != 0;
	}

	/** Whether a block of that material can have the other as its second. */
	public static boolean pairs(Block base, int material) {
		return pairs(id(base), material);
	}

	/** Grass and its like are the top of the ground, and are not to be found under another block's top. */
	public static boolean surface(int material) {
		return material == GRASS || material == PODZOL;
	}
}
