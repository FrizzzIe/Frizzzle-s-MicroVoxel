package dev.microvoxel.fabric;

import java.util.Arrays;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.HybridTint;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.ClientProbes;
import dev.microvoxel.client.ImpactDebris;
import dev.microvoxel.client.RockfallRenderer;
import dev.microvoxel.client.net.RockBodyUpdates;
import dev.microvoxel.net.ImpactPayload;
import dev.microvoxel.net.RockDissolvePayload;
import dev.microvoxel.net.RockfallPayload;
import dev.microvoxel.client.PlayerPostureControls;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.net.TerrainInbox;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.client.net.TerrainClientUpdates;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public class MicrovoxelFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		dev.microvoxel.terrain.snow.DeepSnow.drawn = dev.microvoxel.client.model.SnowTrenches::dig;
		//? if <1.21 {
		/*ClientPlayNetworking.registerGlobalReceiver(RockfallPayload.TYPE.id(), (client, handler, buf, responseSender) -> {
			RockfallPayload payload = RockfallPayload.CODEC.decode(buf);
			client.execute(() -> RockfallRenderer.receive(payload));
		});
		ClientTickEvents.END_CLIENT_TICK.register(RockfallRenderer::tick);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.CRAWL);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.ROLL_LEFT);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.ROLL_RIGHT);
		PlayerPostureControls.install(payload -> {
			if (!ClientPlayNetworking.canSend(payload.type().id())) return false;
			net.minecraft.network.FriendlyByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
			dev.microvoxel.net.CompatPayload.encode(payload, buf);
			ClientPlayNetworking.send(payload.type().id(), buf);
			return true;
		});
		ClientTickEvents.END_CLIENT_TICK.register(PlayerPostureControls::tick);
		DarkTerrain.lod(Arrays.stream(DarkTerrain.LOD_MODS).anyMatch(FabricLoader.getInstance()::isModLoaded));
		ClientTickEvents.END_CLIENT_TICK.register(DarkTerrain::tick);
		ClientPlayNetworking.registerGlobalReceiver(TerrainUpdatePayload.TYPE.id(), (client, handler, buf, responseSender) -> {
			TerrainUpdatePayload payload = TerrainUpdatePayload.CODEC.decode(buf);
			client.execute(() -> {
				if (client.level != null) TerrainClientUpdates.receive(client.level, payload);
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(RockDissolvePayload.TYPE.id(), (client, handler, buf, responseSender) -> {
			RockDissolvePayload payload = RockDissolvePayload.CODEC.decode(buf);
			client.execute(() -> {
				if (client.level != null) RockBodyUpdates.receive(client.level, payload);
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(ImpactPayload.TYPE.id(), (client, handler, buf, responseSender) -> {
			ImpactPayload payload = ImpactPayload.CODEC.decode(buf);
			client.execute(() -> {
				if (client.level != null) ImpactDebris.receive(client.level, payload.broken());
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(TerrainChunkPayload.TYPE.id(), (client, handler, buf, responseSender) -> {
			TerrainChunkPayload payload = TerrainChunkPayload.CODEC.decode(buf);
			client.execute(() -> {
				if (client.level != null) ((TerrainInbox) client.level.getChunkSource()).microvoxel$stage(payload);
			});
		});
		ModelLoadingPlugin.register(plugin -> {
			SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
			java.util.Map<ResourceLocation, SidecarUnbakedModel> carrierModels = new java.util.HashMap<>();
			for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
				ResourceLocation base = OctantBlocks.model(block);
				BlockState baseState = block.base().defaultBlockState();
				boolean snowy = baseState.hasProperty(BlockStateProperties.SNOWY);
				SidecarUnbakedModel bare = new SidecarUnbakedModel(sidecarCache, base, baseState, false);
				SidecarUnbakedModel snowed = new SidecarUnbakedModel(sidecarCache,
						snowy ? ResourceLocation.withDefaultNamespace("block/grass_block_snow") : base,
						snowy ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState, true);
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					carrierModels.put(net.minecraft.client.renderer.block.BlockModelShaper.stateToModelLocation(state),
							state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
				}
			}
			plugin.modifyModelOnLoad().register((original, context) -> {
				SidecarUnbakedModel replacement = carrierModels.get(context.id());
				return replacement != null ? replacement : original;
			});
			java.util.Set<net.minecraft.world.level.block.Block> snowBlocks = new java.util.HashSet<>();
			snowBlocks.add(Blocks.SNOW);
			for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
				if (carrier.ground()) snowBlocks.add(carrier.base());
			}
			java.util.Set<ResourceLocation> snow = new java.util.HashSet<>();
			for (net.minecraft.world.level.block.Block block : snowBlocks) {
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					snow.add(net.minecraft.client.renderer.block.BlockModelShaper.stateToModelLocation(state));
				}
			}
			plugin.modifyModelAfterBake().register((model, context) ->
					model != null && context.id() != null && snow.contains(context.id()) ? new SnowFabricModel(model, sidecarCache) : model);
		});
		*///?} else {
//? if >=1.21.8 {
/*ClientPlayNetworking.registerGlobalReceiver(dev.microvoxel.net.PostureStatePayload.TYPE, (payload, context) -> {
 if (context.client().level != null && context.client().level.getEntity(payload.entityId()) instanceof net.minecraft.world.entity.player.Player player) payload.apply(player);
});
*///?}
		ClientPlayNetworking.registerGlobalReceiver(RockfallPayload.TYPE, (payload, context) -> RockfallRenderer.receive(payload));
		ClientTickEvents.END_CLIENT_TICK.register(RockfallRenderer::tick);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.CRAWL);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.ROLL_LEFT);
		KeyBindingHelper.registerKeyBinding(PlayerPostureControls.ROLL_RIGHT);
		PlayerPostureControls.install(payload -> {
			if (!ClientPlayNetworking.canSend(payload.type())) return false;
			ClientPlayNetworking.send(payload);
			return true;
		});
		ClientTickEvents.END_CLIENT_TICK.register(PlayerPostureControls::tick);
		DarkTerrain.lod(Arrays.stream(DarkTerrain.LOD_MODS).anyMatch(FabricLoader.getInstance()::isModLoaded));
		ClientTickEvents.END_CLIENT_TICK.register(DarkTerrain::tick);
		ClientPlayNetworking.registerGlobalReceiver(TerrainUpdatePayload.TYPE, (payload, context) -> {
			if (context.client().level != null) TerrainClientUpdates.receive(context.client().level, payload);
		});
		ClientPlayNetworking.registerGlobalReceiver(RockDissolvePayload.TYPE, (payload, context) -> {
			if (context.client().level != null) RockBodyUpdates.receive(context.client().level, payload);
		});
		ClientPlayNetworking.registerGlobalReceiver(ImpactPayload.TYPE, (payload, context) -> {
			if (context.client().level != null) ImpactDebris.receive(context.client().level, payload.broken());
		});
		ClientPlayNetworking.registerGlobalReceiver(TerrainChunkPayload.TYPE, (payload, context) -> {
			if (context.client().level != null) {
				((TerrainInbox) context.client().level.getChunkSource()).microvoxel$stage(payload);
			}
		});
		ModelLoadingPlugin.register(plugin -> {
			SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
			for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
				plugin.registerBlockStateResolver(block, context -> {
					ResourceLocation base = OctantBlocks.model(block);
					BlockState baseState = block.base().defaultBlockState();
					boolean snowy = baseState.hasProperty(BlockStateProperties.SNOWY);
					SidecarUnbakedModel bare = new SidecarUnbakedModel(sidecarCache, base, baseState, false);
					SidecarUnbakedModel snowed = new SidecarUnbakedModel(sidecarCache,
							snowy ? ResourceLocation.withDefaultNamespace("block/grass_block_snow") : base,
							snowy ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState, true);
					for (BlockState state : block.getStateDefinition().getPossibleStates()) context.setModel(state, state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
				});
			}
			// Full snow blocks (including tagged wind slab and crust), snow-covered full ground blocks, and snow layers.
			java.util.Set<net.minecraft.world.level.block.Block> snowBlocks = new java.util.HashSet<>();
			snowBlocks.add(Blocks.SNOW);
			for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
				if (carrier.ground()) snowBlocks.add(carrier.base());
			}
//? if >=1.21.5 {
/*plugin.modifyBlockModelAfterBake().register((model, context) ->
    snowBlocks.contains(context.state().getBlock()) ? new SnowFabricModel(model, sidecarCache) : model);
*///?} else {
			java.util.Set<net.minecraft.client.resources.model.ModelResourceLocation> snow = new java.util.HashSet<>();
			for (net.minecraft.world.level.block.Block block : snowBlocks) {
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					snow.add(net.minecraft.client.renderer.block.BlockModelShaper.stateToModelLocation(state));
				}
			}
			//? if >=1.21.4 {
			/*plugin.modifyBlockModelAfterBake().register((model, context) ->
					model != null && snow.contains(context.id()) ? new SnowFabricModel(model, sidecarCache) : model);
			*///?} else {
			plugin.modifyModelAfterBake().register((model, context) ->
					model != null && context.topLevelId() != null && snow.contains(context.topLevelId()) ? new SnowFabricModel(model, sidecarCache) : model);
			//?}
//?}

		});
		//?}

		// Choose ice explicitly: Iris's world-specific
		// render-type overrides are unavailable during this client entrypoint. Leaves in quarter cells are solid,
		// as fast leaves are, or a clump of them would be hollow to whoever looked into it.
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			BlockState base = block.base().defaultBlockState();
			//? if >=1.21.6 {
/*BlockRenderLayerMap.putBlock(block, block.base() == Blocks.ICE ? net.minecraft.client.renderer.chunk.ChunkSectionLayer.TRANSLUCENT : net.minecraft.client.renderer.chunk.ChunkSectionLayer.SOLID);
*///?} else {
BlockRenderLayerMap.INSTANCE.putBlock(block, block.base() == Blocks.ICE ? RenderType.translucent() : RenderType.solid());
//?}

			ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> HybridTint.color(Minecraft.getInstance().getBlockColors(), base, level, pos, tint), block);
		}

		ClientTickEvents.END_CLIENT_TICK.register(ClientProbes::clientTick);
	}
}
