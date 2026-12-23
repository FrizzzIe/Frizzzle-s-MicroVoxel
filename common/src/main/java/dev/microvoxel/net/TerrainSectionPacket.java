package dev.microvoxel.net;

import net.minecraft.core.SectionPos;

/** The vanilla packet's bounded section coordinates, also available after client-side decoding. */
public interface TerrainSectionPacket {
	SectionPos microvoxel$sectionPos();
	int microvoxel$updateCount();
}
