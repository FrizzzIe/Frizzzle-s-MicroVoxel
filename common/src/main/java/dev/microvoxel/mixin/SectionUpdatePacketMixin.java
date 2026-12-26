package dev.microvoxel.mixin;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.net.TerrainPacketGeometry;
import dev.microvoxel.net.TerrainSectionPacket;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientboundSectionBlocksUpdatePacket.class)
public class SectionUpdatePacketMixin implements TerrainPacketGeometry, TerrainSectionPacket {
	@Shadow @Final private SectionPos sectionPos;
	@Shadow @Final private short[] positions;
	@Shadow @Final private BlockState[] states;
	@Unique private List<TerrainUpdatePayload.Change> microvoxel$changes;
	@Unique private TerrainUpdatePayload microvoxel$payload;

	@Inject(method = "<init>(Lnet/minecraft/core/SectionPos;Lit/unimi/dsi/fastutil/shorts/ShortSet;Lnet/minecraft/world/level/chunk/LevelChunkSection;)V", at = @At("RETURN"))
	private void microvoxel$capture(SectionPos pos, ShortSet positions, LevelChunkSection source, CallbackInfo ci) {
		boolean hasCarrier = false;
		for (BlockState state : states) hasCarrier |= state.getBlock() instanceof TerrainCarrierBlock;
		if (!hasCarrier) return;
		TerrainSectionSnapshot snapshot = ((TerrainSection) source).microvoxel$snapshot();
		List<TerrainUpdatePayload.Change> changes = new ArrayList<>(states.length);
		for (int i = 0; i < states.length; i++) {
			short local = this.positions[i];
			int index = TerrainSectionSnapshot.index(SectionPos.sectionRelativeX(local), SectionPos.sectionRelativeY(local), SectionPos.sectionRelativeZ(local));
			boolean carrier = states[i].getBlock() instanceof TerrainCarrierBlock;
			changes.add(new TerrainUpdatePayload.Change(
					index,
					states[i],
					carrier ? snapshot.mask(index) : 0,
					carrier ? snapshot.fine(index) : null,
					carrier ? snapshot.hybrid(index) : null));
		}
		microvoxel$changes = List.copyOf(changes);
	}

	@Override
	public SectionPos microvoxel$sectionPos() {
		return sectionPos;
	}

	@Override
	public int microvoxel$updateCount() {
		return positions.length;
	}

	@Override
	public boolean microvoxel$hasTerrain() {
		return microvoxel$changes != null;
	}

	@Override
	public TerrainUpdatePayload microvoxel$terrainUpdate(ServerLevel level) {
		if (microvoxel$changes == null) return null;
		if (microvoxel$payload == null || !microvoxel$payload.dimension().equals(level.dimension().location())) microvoxel$payload = new TerrainUpdatePayload(level.dimension().location(), sectionPos, microvoxel$changes);
		return microvoxel$payload;
	}
}
