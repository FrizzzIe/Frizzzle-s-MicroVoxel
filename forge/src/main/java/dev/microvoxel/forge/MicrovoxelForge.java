package dev.microvoxel.forge;

import dev.microvoxel.Microvoxel;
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
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.RegisterEvent;

@Mod(Microvoxel.MOD_ID)
public class MicrovoxelForge {
	static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
			Microvoxel.id("main"),
			() -> TerrainNetworking.PROTOCOL_VERSION,
			TerrainNetworking.PROTOCOL_VERSION::equals,
			TerrainNetworking.PROTOCOL_VERSION::equals);

	private static boolean messagesRegistered;

	public MicrovoxelForge() {
		IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
		MicrovoxelConfig.load(FMLPaths.CONFIGDIR.get());
		MicrovoxelApi.provideCarrierRegistrar(OctantBlocks::registerExternalCarrier);
		MicrovoxelApi.provide(new TerrainApi());
		MicrovoxelApi.provide(new dev.microvoxel.terrain.snow.DeepSnow());
		TerrainImpacts.registerRules();
		modBus.addListener(MicrovoxelForge::register);
		registerPayloads();
		TerrainNetworking.install((player, payload, listener) -> {
			player.connection.send(CHANNEL.toVanillaPacket(payload, NetworkDirection.PLAY_TO_CLIENT), listener);
			return true;
		});
		MinecraftForge.EVENT_BUS.addListener(MicrovoxelForge::serverStarted);
		MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> RockfallCommands.register(event.getDispatcher()));
		MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> {
			dev.microvoxel.worldgen.cave.SqueezeCaveCommands.register(event.getDispatcher());
		});
		MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> RockfallRuntime.stop(event.getServer()));
		MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> TerrainCollapse.stop(event.getServer()));
		if (DevFlags.DEV_COMMANDS || Probes.active()) {
			MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ImpactCommands.register(event.getDispatcher()));
		}
		MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent event) -> PointBlankImpacts.install());
		DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.init(modBus));
	}

	private static synchronized void registerPayloads() {
		if (messagesRegistered) return;
		messagesRegistered = true;
		int id = 0;
		CHANNEL.messageBuilder(RockfallPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((msg, buf) -> RockfallPayload.CODEC.encode(buf, msg))
				.decoder(RockfallPayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.handleRockfall(msg));
					ctx.get().setPacketHandled(true);
				})
				.add();
		CHANNEL.messageBuilder(PostureInputPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
				.encoder((msg, buf) -> PostureInputPayload.CODEC.encode(buf, msg))
				.decoder(PostureInputPayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					ServerPlayer sender = ctx.get().getSender();
					if (sender != null) msg.apply(PlayerPosture.of(sender));
					ctx.get().setPacketHandled(true);
				})
				.add();
		CHANNEL.messageBuilder(TerrainUpdatePayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((msg, buf) -> TerrainUpdatePayload.CODEC.encode(buf, msg))
				.decoder(TerrainUpdatePayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.handleTerrainUpdate(msg));
					ctx.get().setPacketHandled(true);
				})
				.add();
		CHANNEL.messageBuilder(RockDissolvePayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((msg, buf) -> RockDissolvePayload.CODEC.encode(buf, msg))
				.decoder(RockDissolvePayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.handleRockDissolve(msg));
					ctx.get().setPacketHandled(true);
				})
				.add();
		CHANNEL.messageBuilder(ImpactPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((msg, buf) -> ImpactPayload.CODEC.encode(buf, msg))
				.decoder(ImpactPayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.handleImpact(msg));
					ctx.get().setPacketHandled(true);
				})
				.add();
		CHANNEL.messageBuilder(TerrainChunkPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((msg, buf) -> TerrainChunkPayload.CODEC.encode(buf, msg))
				.decoder(TerrainChunkPayload.CODEC::decode)
				.consumerMainThread((msg, ctx) -> {
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MicrovoxelForgeClient.handleTerrainChunk(msg));
					ctx.get().setPacketHandled(true);
				})
				.add();
	}

	private static void register(RegisterEvent event) {
		if (event.getRegistryKey().equals(Registries.BLOCK)) {
			OctantBlocks.register();
		}
	}

	private static void serverStarted(ServerStartedEvent event) {
		Probes.serverStarted(event.getServer());
	}
}
