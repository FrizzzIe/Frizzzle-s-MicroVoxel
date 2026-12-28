package dev.microvoxel.fabric;

import dev.microvoxel.Probes;
import dev.microvoxel.api.MicrovoxelApi;
import dev.microvoxel.compat.PointBlankImpacts;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.net.ImpactPayload;
import dev.microvoxel.net.PostureInputPayload;
import dev.microvoxel.net.RockDissolvePayload;
import dev.microvoxel.net.RockfallPayload;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.net.TerrainNetworking;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.sim.impact.ImpactCommands;
import dev.microvoxel.sim.impact.TerrainCollapse;
import dev.microvoxel.sim.impact.TerrainImpacts;
import dev.microvoxel.sim.rockfall.RockfallCommands;
import dev.microvoxel.sim.rockfall.RockfallRuntime;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.storage.TerrainApi;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
//? if >=1.21 {
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
//?} else {
/*import dev.microvoxel.net.CompatPayload;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
*///?}
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

public class MicrovoxelFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		MicrovoxelConfig.load(FabricLoader.getInstance().getConfigDir());
		MicrovoxelApi.provideCarrierRegistrar(OctantBlocks::registerExternalCarrier);
		OctantBlocks.register();
		MicrovoxelApi.provide(new TerrainApi());
		MicrovoxelApi.provide(new dev.microvoxel.terrain.snow.DeepSnow());
		TerrainImpacts.registerRules();
		dev.microvoxel.sim.rockfall.RockfallRuntime.registerTickets();
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> RockfallCommands.register(dispatcher));
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
			dev.microvoxel.worldgen.cave.SqueezeCaveCommands.register(dispatcher);
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(RockfallRuntime::stop);
		ServerLifecycleEvents.SERVER_STOPPING.register(TerrainCollapse::stop);
		if (DevFlags.DEV_COMMANDS || Probes.active()) {
			CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> ImpactCommands.register(dispatcher));
		}
		ServerLifecycleEvents.SERVER_STARTING.register(server -> PointBlankImpacts.install());
		//? if <1.21 {
		/*ServerPlayNetworking.registerGlobalReceiver(PostureInputPayload.TYPE.id(), (server, player, handler, buf, responseSender) -> {
			PostureInputPayload payload = PostureInputPayload.CODEC.decode(buf);
			server.execute(() -> payload.apply(PlayerPosture.of(player)));
		});
		TerrainNetworking.install((player, payload, listener) -> {
			if (!ServerPlayNetworking.canSend(player, TerrainChunkPayload.TYPE.id()) || !ServerPlayNetworking.canSend(player, TerrainUpdatePayload.TYPE.id())) {
				player.connection.disconnect(Component.translatableWithFallback(
						"microvoxel.disconnect.protocol_required",
						"This server requires Frizzzle's MicroVoxel (terrain_chunk_v1 and terrain_update_v2) on the client."));
				return false;
			}
			FriendlyByteBuf buf = PacketByteBufs.create();
			CompatPayload.encode(payload, buf);
			player.connection.send(new ClientboundCustomPayloadPacket(payload.type().id(), buf), listener);
			return true;
		});
		*///?} else {
		PayloadTypeRegistry.playS2C().register(RockfallPayload.TYPE, RockfallPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ImpactPayload.TYPE, ImpactPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(TerrainChunkPayload.TYPE, TerrainChunkPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(TerrainUpdatePayload.TYPE, TerrainUpdatePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(RockDissolvePayload.TYPE, RockDissolvePayload.CODEC);
//? if >=1.21.8 {
/*PayloadTypeRegistry.playS2C().register(dev.microvoxel.net.PostureStatePayload.TYPE, dev.microvoxel.net.PostureStatePayload.CODEC);
  net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents.START_TRACKING.register((entity, watching) -> {
   if (entity instanceof net.minecraft.world.entity.player.Player subject) TerrainNetworking.send(watching, dev.microvoxel.net.PostureStatePayload.of(subject));
  });
*///?}
		PayloadTypeRegistry.playC2S().register(PostureInputPayload.TYPE, PostureInputPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(PostureInputPayload.TYPE, (payload, context) ->
				payload.apply(PlayerPosture.of(context.player())));
		TerrainNetworking.install((player, payload, listener) -> {
			if (!ServerPlayNetworking.canSend(player, TerrainChunkPayload.TYPE) || !ServerPlayNetworking.canSend(player, TerrainUpdatePayload.TYPE)) {
				player.connection.disconnect(Component.translatableWithFallback(
						"microvoxel.disconnect.protocol_required",
						"This server requires Frizzzle's MicroVoxel (terrain_chunk_v1 and terrain_update_v2) on the client."));
				return false;
			}
			player.connection.send(new ClientboundCustomPayloadPacket(payload), listener);
			return true;
		});
		//?}
		ServerLifecycleEvents.SERVER_STARTED.register(Probes::serverStarted);
	}
}
