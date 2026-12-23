package dev.microvoxel.sim.rockfall;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RockfallDebrisTest {
	@BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
	@Test void maximumInFlightVolumeSurvivesASavedDataRoundtrip() {
		RockfallDebris debris = new RockfallDebris();
		for (int i = 0; i < RockfallSimulation.MAX_STONES; i++) {
			debris.add(new RockfallDebris.Parcel(new BlockPos(i >> 6, 80, 0), i & 63, new BlockPos(i >> 6, 64, 4), i & 63, Blocks.STONE));
		}
		CompoundTag saved = debris.save(new CompoundTag(), null);
		assertEquals(debris.parcels, RockfallDebris.load(saved, null).parcels);
		saved.getList("stones", 10).add(saved.getList("stones", 10).getCompound(0).copy());
		assertThrows(IllegalArgumentException.class, () -> RockfallDebris.load(saved, null));
	}
}
