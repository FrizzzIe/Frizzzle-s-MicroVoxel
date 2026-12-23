package dev.microvoxel.terrain.rock;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The rocks a tilted stone can be of, by the number it is saved with. To be added to at the end only. */
public final class RockMaterials {
	public static final int ANDESITE = 0, STONE = 1, TUFF = 2, GRANITE = 3, DIORITE = 4, DEEPSLATE = 5, COBBLESTONE = 6, MOSSY_COBBLESTONE = 7;
	private static final Block[] BLOCKS = { Blocks.ANDESITE, Blocks.STONE, Blocks.TUFF, Blocks.GRANITE, Blocks.DIORITE, Blocks.DEEPSLATE,
			Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE };

	private RockMaterials() {
	}

	/** The rock of a number, and stone for a number that a later version has given a rock. */
	public static Block block(int material) {
		return material >= 0 && material < BLOCKS.length ? BLOCKS[material] : Blocks.STONE;
	}

	public static BlockState state(int material) {
		return block(material).defaultBlockState();
	}

	public static int count() {
		return BLOCKS.length;
	}
}
