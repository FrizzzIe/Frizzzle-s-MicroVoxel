//? if <1.21 {
/*package dev.microvoxel.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

public interface CompatPayload {
	Type<? extends CompatPayload> type();

	record Type<T extends CompatPayload>(ResourceLocation id) {
	}

	static void encode(CompatPayload payload, FriendlyByteBuf buf) {
		if (payload instanceof TerrainChunkPayload p) TerrainChunkPayload.CODEC.encode(buf, p);
		else if (payload instanceof TerrainUpdatePayload p) TerrainUpdatePayload.CODEC.encode(buf, p);
		else if (payload instanceof RockfallPayload p) RockfallPayload.CODEC.encode(buf, p);
		else if (payload instanceof RockDissolvePayload p) RockDissolvePayload.CODEC.encode(buf, p);
		else if (payload instanceof ImpactPayload p) ImpactPayload.CODEC.encode(buf, p);
		else if (payload instanceof PostureInputPayload p) PostureInputPayload.CODEC.encode(buf, p);
		else if (payload instanceof PostureStatePayload p) PostureStatePayload.CODEC.encode(buf, p);
		else throw new IllegalArgumentException("Unknown Microvoxel payload: " + payload.getClass().getName());
	}
}
*///?}
