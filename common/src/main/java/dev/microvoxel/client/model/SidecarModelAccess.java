package dev.microvoxel.client.model;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.state.BlockState;

/** Allows the runtime texture probe to inspect the actual loader-installed model set. */
public interface SidecarModelAccess {
	SidecarModelSet microvoxel$models();

	/** The layer used by this loader's chunk renderer; NeoForge selects it through the model. */
	default boolean microvoxel$translucent(BlockState state) {
		//? if >=1.21.6 {
/*return ItemBlockRenderTypes.getChunkRenderType(state) == net.minecraft.client.renderer.chunk.ChunkSectionLayer.TRANSLUCENT;
*///?} else {
return ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent();
//?}

	}
}
