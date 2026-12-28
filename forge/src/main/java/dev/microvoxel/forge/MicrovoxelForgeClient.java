package dev.microvoxel.forge;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.ClientProbes;
import dev.microvoxel.client.ImpactDebris;
import dev.microvoxel.client.MicrovoxelConfigScreen;
import dev.microvoxel.client.PlayerPostureControls;
import dev.microvoxel.client.RockfallRenderer;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.HybridTint;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.net.RockBodyUpdates;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.net.ImpactPayload;
import dev.microvoxel.net.RockDissolvePayload;
import dev.microvoxel.net.RockfallPayload;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.net.TerrainInbox;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

final class MicrovoxelForgeClient {
	private MicrovoxelForgeClient() {}

	static void init(IEventBus modBus) {
		modBus.addListener(MicrovoxelForgeClient::registerKeys);
		PlayerPostureControls.install(payload -> {
			MicrovoxelForge.CHANNEL.sendToServer(payload);
			return true;
		});
		ModLoadingContext.get().registerExtensionPoint(
				ConfigScreenHandler.ConfigScreenFactory.class,
				() -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new MicrovoxelConfigScreen(parent)));
		modBus.addListener(MicrovoxelForgeClient::registerModels);
		modBus.addListener(MicrovoxelForgeClient::replaceModels);
		modBus.addListener(MicrovoxelForgeClient::registerColors);
		modBus.addListener(MicrovoxelForgeClient::setRenderLayers);
		DarkTerrain.lod(Arrays.stream(DarkTerrain.LOD_MODS).anyMatch(ModList.get()::isLoaded));
		dev.microvoxel.terrain.snow.DeepSnow.drawn = dev.microvoxel.client.model.SnowTrenches::dig;
		MinecraftForge.EVENT_BUS.addListener(MicrovoxelForgeClient::clientTick);
	}

	static void handleRockfall(RockfallPayload payload) {
		RockfallRenderer.receive(payload);
	}

	static void handleTerrainUpdate(TerrainUpdatePayload payload) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) TerrainClientUpdates.receive(level, payload);
	}

	static void handleRockDissolve(RockDissolvePayload payload) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) RockBodyUpdates.receive(level, payload);
	}

	static void handleImpact(ImpactPayload payload) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) ImpactDebris.receive(level, payload.broken());
	}

	static void handleTerrainChunk(TerrainChunkPayload payload) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) ((TerrainInbox) level.getChunkSource()).microvoxel$stage(payload);
	}

	private static void registerModels(ModelEvent.RegisterAdditional event) {
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			ResourceLocation own = OctantBlocks.model(block);
			if (own.getNamespace().equals(Microvoxel.MOD_ID)) event.register(own);
		}
	}

	private static void replaceModels(ModelEvent.ModifyBakingResult event) {
		Map<ResourceLocation, BakedModel> models = event.getModels();
		BlockState snowState = Blocks.SNOW.defaultBlockState();
		BakedModel snow = models.get(BlockModelShaper.stateToModelLocation(snowState));
		SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			BlockState baseState = block.base().defaultBlockState();
			BlockState snowyState = baseState.hasProperty(BlockStateProperties.SNOWY) ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState;
			ResourceLocation own = OctantBlocks.model(block);
			BakedModel base = own.getNamespace().equals(Microvoxel.MOD_ID) ? models.get(own)
					: models.get(BlockModelShaper.stateToModelLocation(baseState));
			BakedModel snowy = own.getNamespace().equals(Microvoxel.MOD_ID) ? base : models.get(BlockModelShaper.stateToModelLocation(snowyState));
			if (base == null || snowy == null || snow == null) {
				throw new IllegalStateException("Missing base model for Microvoxel carrier " + block.base());
			}
			BakedModel bare = new SidecarForgeModel(new SidecarModelSet(sidecarCache, base, baseState, null, null));
			BakedModel snowed = new SidecarForgeModel(new SidecarModelSet(sidecarCache, snowy, snowyState, snow, snowState));
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				models.put(BlockModelShaper.stateToModelLocation(state), state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
			}
		}
		Set<Block> snowBlocks = new HashSet<>();
		snowBlocks.add(Blocks.SNOW);
		for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
			if (carrier.ground()) snowBlocks.add(carrier.base());
		}
		for (Block block : snowBlocks) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				ModelResourceLocation location = BlockModelShaper.stateToModelLocation(state);
				BakedModel original = models.get(location);
				if (original != null) models.put(location, new SnowForgeModel(original, sidecarCache));
			}
		}
	}

	private static void registerColors(RegisterColorHandlersEvent.Block event) {
		BlockColors colors = event.getBlockColors();
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			BlockState base = block.base().defaultBlockState();
			event.register((state, level, pos, tintIndex) -> HybridTint.color(colors, base, level, pos, tintIndex), block);
		}
	}

	@SuppressWarnings("deprecation")
	private static void setRenderLayers(FMLClientSetupEvent event) {
		event.enqueueWork(() -> {
			for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
				ItemBlockRenderTypes.setRenderLayer(block, block.leaves() ? RenderType.solid() : ItemBlockRenderTypes.getChunkRenderType(block.base().defaultBlockState()));
			}
		});
	}

	private static void registerKeys(RegisterKeyMappingsEvent event) {
		event.register(PlayerPostureControls.CRAWL);
		event.register(PlayerPostureControls.ROLL_LEFT);
		event.register(PlayerPostureControls.ROLL_RIGHT);
	}

	private static void clientTick(TickEvent.ClientTickEvent event) {
		if (event.phase != TickEvent.Phase.END) return;
		Minecraft mc = Minecraft.getInstance();
		RockfallRenderer.tick(mc);
		PlayerPostureControls.tick(mc);
		DarkTerrain.tick(mc);
		ClientProbes.clientTick(mc);
	}
}
