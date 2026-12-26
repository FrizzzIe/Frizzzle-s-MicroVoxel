package dev.microvoxel.neoforge;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.Probes;
import dev.microvoxel.api.MicrovoxelApi;
import dev.microvoxel.client.ImpactDebris;
import dev.microvoxel.client.RockfallRenderer;
import dev.microvoxel.client.net.RockBodyUpdates;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.compat.PointBlankImpacts;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.net.ImpactPayload;
import dev.microvoxel.net.PostureInputPayload;
import dev.microvoxel.net.RockDissolvePayload;
import dev.microvoxel.net.RockfallPayload;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.net.TerrainInbox;
import dev.microvoxel.net.TerrainNetworking;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.sim.impact.ImpactCommands;
import dev.microvoxel.sim.impact.TerrainCollapse;
import dev.microvoxel.sim.impact.TerrainImpacts;
import dev.microvoxel.sim.rockfall.RockfallCommands;
import dev.microvoxel.sim.rockfall.RockfallRuntime;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.storage.TerrainApi;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@Mod(Microvoxel.MOD_ID)
public class MicrovoxelNeoForge {
	public MicrovoxelNeoForge(IEventBus modBus) {
		MicrovoxelConfig.load(FMLPaths.CONFIGDIR.get());
		MicrovoxelApi.provideCarrierRegistrar(OctantBlocks::registerExternalCarrier);
		MicrovoxelApi.provide(new TerrainApi());
		MicrovoxelApi.provide(new dev.microvoxel.terrain.snow.DeepSnow());
		//? if <1.21.11 {
TerrainImpacts.registerRules();
//?}
		modBus.addListener(MicrovoxelNeoForge::register);
		modBus.addListener(MicrovoxelNeoForge::registerPayloads);
		TerrainNetworking.install((player, payload, listener) -> {
			player.connection.send(new ClientboundCustomPayloadPacket(payload), listener);
			return true;
		});
//? if >=1.21.8 {
/*NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking event) -> {
 if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer watching && event.getTarget() instanceof net.minecraft.world.entity.player.Player subject) TerrainNetworking.send(watching, dev.microvoxel.net.PostureStatePayload.of(subject));
});
*///?}
		NeoForge.EVENT_BUS.addListener(MicrovoxelNeoForge::serverStarted);
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> RockfallCommands.register(event.getDispatcher()));
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> {
			dev.microvoxel.worldgen.cave.SqueezeCaveCommands.register(event.getDispatcher());
		});
		NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> RockfallRuntime.stop(event.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> TerrainCollapse.stop(event.getServer()));
		if (DevFlags.DEV_COMMANDS || Probes.active()) {
			NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ImpactCommands.register(event.getDispatcher()));
		}
		NeoForge.EVENT_BUS.addListener((ServerStartingEvent event) -> PointBlankImpacts.install());
	}

	private static void registerPayloads(RegisterPayloadHandlersEvent event) {
		var registrar = event.registrar(TerrainNetworking.PROTOCOL_VERSION);
//? if >=1.21.8 {
/*registrar.playToClient(dev.microvoxel.net.PostureStatePayload.TYPE, dev.microvoxel.net.PostureStatePayload.CODEC, (payload, context) -> {
 if (context.player().level().getEntity(payload.entityId()) instanceof net.minecraft.world.entity.player.Player player) payload.apply(player);
});
*///?}
		registrar.playToClient(RockfallPayload.TYPE, RockfallPayload.CODEC, (payload, context) -> RockfallRenderer.receive(payload));
		registrar.playToServer(PostureInputPayload.TYPE, PostureInputPayload.CODEC, (payload, context) -> {
			if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
				payload.apply(PlayerPosture.of(player));
			}
		});
		registrar.playToClient(TerrainUpdatePayload.TYPE, TerrainUpdatePayload.CODEC, (payload, context) -> {
			if (context.player().level() instanceof ClientLevel level) TerrainClientUpdates.receive(level, payload);
		});
		registrar.playToClient(RockDissolvePayload.TYPE, RockDissolvePayload.CODEC, (payload, context) -> {
			if (context.player().level() instanceof ClientLevel level) RockBodyUpdates.receive(level, payload);
		});
		registrar.playToClient(ImpactPayload.TYPE, ImpactPayload.CODEC, (payload, context) -> {
			if (context.player().level() instanceof ClientLevel level) ImpactDebris.receive(level, payload.broken());
		});
		registrar.playToClient(TerrainChunkPayload.TYPE, TerrainChunkPayload.CODEC, (payload, context) -> {
			if (context.player().level() instanceof ClientLevel level) {
				((TerrainInbox) level.getChunkSource()).microvoxel$stage(payload);
			}
		});
	}

	private static void register(RegisterEvent event) {
//? if >=1.21.11 {
/*if (event.getRegistryKey().equals(Registries.GAME_RULE)) TerrainImpacts.registerRules();
*///?}

		//? if >=1.21.5 {
		/*if (event.getRegistryKey().equals(Registries.TICKET_TYPE)) RockfallRuntime.registerTickets();
		*///?}

		if (event.getRegistryKey().equals(Registries.BLOCK)) {
			OctantBlocks.register();
		}
	}

	private static void serverStarted(ServerStartedEvent event) {
		Probes.serverStarted(event.getServer());
	}
}
