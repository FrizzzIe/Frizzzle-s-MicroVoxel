package dev.microvoxel.neoforge;

import java.util.Arrays;
import java.util.Map;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.HybridTint;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.client.MicrovoxelConfigScreen;
import dev.microvoxel.client.ClientProbes;
import dev.microvoxel.client.RockfallRenderer;
import dev.microvoxel.client.PlayerPostureControls;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
//? if <1.21.5 {
import net.minecraft.client.resources.model.BakedModel;
//?}
//? if <1.21.5 {
import net.minecraft.client.resources.model.ModelResourceLocation;
//?}
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = Microvoxel.MOD_ID, dist = Dist.CLIENT)
public class MicrovoxelNeoForgeClient {
	public MicrovoxelNeoForgeClient(IEventBus modBus, ModContainer container) {
		//? if >=1.21.7 {
		/*RockfallRenderer.textureId(texture -> {
			var gpu = texture.getTexture();
			while (gpu instanceof net.neoforged.neoforge.client.blaze3d.validation.ValidationGpuTexture wrapper) gpu = wrapper.getRealTexture();
			return ((com.mojang.blaze3d.opengl.GlTexture) gpu).glId();
		});
		*///?}
		modBus.addListener(MicrovoxelNeoForgeClient::registerKeys);
		//? if >=1.21.7 {
/*PlayerPostureControls.install(payload -> { net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(payload); return true; });
*///?} else {
PlayerPostureControls.install(payload -> { PacketDistributor.sendToServer(payload); return true; });
//?}

		container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new MicrovoxelConfigScreen(parent));
		modBus.addListener(MicrovoxelNeoForgeClient::registerModels);
		modBus.addListener(MicrovoxelNeoForgeClient::replaceModels);
		modBus.addListener(MicrovoxelNeoForgeClient::registerColors);
		modBus.addListener(MicrovoxelNeoForgeClient::setRenderLayers);
		DarkTerrain.lod(Arrays.stream(DarkTerrain.LOD_MODS).anyMatch(ModList.get()::isLoaded));
		dev.microvoxel.terrain.snow.DeepSnow.drawn = dev.microvoxel.client.model.SnowTrenches::dig;
		NeoForge.EVENT_BUS.addListener(MicrovoxelNeoForgeClient::clientTick);
	}
//? if >=1.21.5 {
/*
 private static final Map<ResourceLocation, net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel>> OWN_MODELS = new java.util.HashMap<>();
 private static void registerModels(ModelEvent.RegisterStandalone event) {
  for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
   ResourceLocation own = OctantBlocks.model(block);
   if (own.getNamespace().equals(Microvoxel.MOD_ID)) {
    var key = OWN_MODELS.computeIfAbsent(own, MicrovoxelNeoForgeClient::standaloneKey);
    registerStandalone(event, key, own);
   }
  }
 }
 private static void replaceModels(ModelEvent.ModifyBakingResult event) {
  var result = event.getBakingResult();
  var models = result.blockStateModels();
  BlockState snowState = Blocks.SNOW.defaultBlockState();
  var snow = models.get(snowState);
  SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
  for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
   BlockState baseState = block.base().defaultBlockState();
   BlockState snowyState = baseState.hasProperty(BlockStateProperties.SNOWY) ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState;
   ResourceLocation own = OctantBlocks.model(block);
   var base = own.getNamespace().equals(Microvoxel.MOD_ID) ? result.standaloneModels().get(OWN_MODELS.get(own)) : models.get(baseState);
   var snowy = own.getNamespace().equals(Microvoxel.MOD_ID) ? base : models.get(snowyState);
   if (base == null || snowy == null || snow == null) throw new IllegalStateException("Missing model for " + own);
   var bare = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, base, baseState, null, null));
   var snowed = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, snowy, snowyState, snow, snowState));
   for (BlockState state : block.getStateDefinition().getPossibleStates()) models.put(state, state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
  }
  java.util.Set<Block> snowBlocks = new java.util.HashSet<>();
  snowBlocks.add(Blocks.SNOW);
  for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
   if (carrier.ground()) snowBlocks.add(carrier.base());
  }
  for (Block block : snowBlocks) {
   for (BlockState state : block.getStateDefinition().getPossibleStates()) {
    var original = models.get(state);
    if (original != null) models.put(state, new SnowNeoForgeModel(original, sidecarCache));
   }
  }
 }

*///?} else if >=1.21.4 {
/* private static void registerModels(ModelEvent.RegisterAdditional event) {
  for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
   ResourceLocation own = OctantBlocks.model(block);
   if (own.getNamespace().equals(Microvoxel.MOD_ID)) {
    event.register(own);
   }
  }
 }
 private static void replaceModels(ModelEvent.ModifyBakingResult event) {
  var result = event.getBakingResult();
  var models = result.blockStateModels();
  BlockState snowState = Blocks.SNOW.defaultBlockState();
  var snow = models.get(BlockModelShaper.stateToModelLocation(snowState));
  SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
  for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
   BlockState baseState = block.base().defaultBlockState();
   BlockState snowyState = baseState.hasProperty(BlockStateProperties.SNOWY) ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState;
   ResourceLocation own = OctantBlocks.model(block);
   var base = own.getNamespace().equals(Microvoxel.MOD_ID) ? result.standaloneModels().get(own) : models.get(BlockModelShaper.stateToModelLocation(baseState));
   var snowy = own.getNamespace().equals(Microvoxel.MOD_ID) ? base : models.get(BlockModelShaper.stateToModelLocation(snowyState));
   if (base == null || snowy == null || snow == null) throw new IllegalStateException("Missing model for " + own);
   var bare = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, base, baseState, null, null));
   var snowed = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, snowy, snowyState, snow, snowState));
   for (BlockState state : block.getStateDefinition().getPossibleStates()) models.put(BlockModelShaper.stateToModelLocation(state), state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
  }
  java.util.Set<Block> snowBlocks = new java.util.HashSet<>();
  snowBlocks.add(Blocks.SNOW);
  for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
   if (carrier.ground()) snowBlocks.add(carrier.base());
  }
  for (Block block : snowBlocks) {
   for (BlockState state : block.getStateDefinition().getPossibleStates()) {
    var original = models.get(BlockModelShaper.stateToModelLocation(state));
    if (original != null) models.put(BlockModelShaper.stateToModelLocation(state), new SnowNeoForgeModel(original, sidecarCache));
   }
  }
 }

*///?} else {

	/** The models of the carriers that have their own, which no block state of vanilla's has baked. */
	private static void registerModels(ModelEvent.RegisterAdditional event) {
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			ResourceLocation own = OctantBlocks.model(block);
			if (own.getNamespace().equals(Microvoxel.MOD_ID)) event.register(ModelResourceLocation.standalone(own));
		}
	}

	/**
	 * The blockstate files give every carrier state its base block's model, which only keeps the model loader
	 * quiet; the real models are cut from the baked base models here.
	 */
	private static void replaceModels(ModelEvent.ModifyBakingResult event) {
		Map<ModelResourceLocation, BakedModel> models = event.getModels();
		BlockState snowState = Blocks.SNOW.defaultBlockState();
		BakedModel snow = models.get(BlockModelShaper.stateToModelLocation(snowState));
		SidecarModelSet.Cache sidecarCache = new SidecarModelSet.Cache();
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			BlockState baseState = block.base().defaultBlockState();
			BlockState snowyState = baseState.hasProperty(BlockStateProperties.SNOWY) ? baseState.setValue(BlockStateProperties.SNOWY, true) : baseState;
			ResourceLocation own = OctantBlocks.model(block);
			BakedModel base = own.getNamespace().equals(Microvoxel.MOD_ID) ? models.get(ModelResourceLocation.standalone(own))
					: models.get(BlockModelShaper.stateToModelLocation(baseState));
			BakedModel snowy = own.getNamespace().equals(Microvoxel.MOD_ID) ? base : models.get(BlockModelShaper.stateToModelLocation(snowyState));
			if (base == null || snowy == null || snow == null) {
				throw new IllegalStateException("Missing base model for Microvoxel carrier " + block.base());
			}
			BakedModel bare = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, base, baseState, null, null));
			BakedModel snowed = new SidecarNeoForgeModel(new SidecarModelSet(sidecarCache, snowy, snowyState, snow, snowState));
			for (BlockState state : block.getStateDefinition().getPossibleStates()) models.put(BlockModelShaper.stateToModelLocation(state), state.getValue(TerrainCarrierBlock.SNOW) ? snowed : bare);
		}
		// Full snow blocks (including tagged wind slab and crust), snow-covered full ground blocks, and snow layers.
		java.util.Set<Block> snowBlocks = new java.util.HashSet<>();
		snowBlocks.add(Blocks.SNOW);
		for (TerrainCarrierBlock carrier : OctantBlocks.carriers()) {
			if (carrier.ground()) snowBlocks.add(carrier.base());
		}
		for (Block block : snowBlocks) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				ModelResourceLocation location = BlockModelShaper.stateToModelLocation(state);
				BakedModel original = models.get(location);
				if (original != null) models.put(location, new SnowNeoForgeModel(original, sidecarCache));
			}
		}
	}

//?}

//? if >=1.21.6 {
/*private static net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel> standaloneKey(ResourceLocation id) {
 return new net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<>(() -> id.toString());
 }
 private static void registerStandalone(ModelEvent.RegisterStandalone event, net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel> key, ResourceLocation id) {
  event.register(key, net.neoforged.neoforge.client.model.standalone.SimpleUnbakedStandaloneModel.blockStateModel(id));
 }
*///?} else if >=1.21.5 {
/*private static net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel> standaloneKey(ResourceLocation id) {
 return new net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<>(id);
 }
 private static void registerStandalone(ModelEvent.RegisterStandalone event, net.neoforged.neoforge.client.model.standalone.StandaloneModelKey<net.minecraft.client.renderer.block.model.BlockStateModel> key, ResourceLocation id) {
  event.register(key, net.neoforged.neoforge.client.model.standalone.StandaloneModelBaker.blockStateModel());
 }
*///?}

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
				// Leaves in quarter cells are drawn solid, as fast leaves are.
				//? if >=1.21.6 {
/*ItemBlockRenderTypes.setRenderLayer(block, block.leaves() ? net.minecraft.client.renderer.chunk.ChunkSectionLayer.SOLID : ItemBlockRenderTypes.getChunkRenderType(block.base().defaultBlockState()));
*///?} else {
ItemBlockRenderTypes.setRenderLayer(block, block.leaves() ? RenderType.solid() : ItemBlockRenderTypes.getChunkRenderType(block.base().defaultBlockState()));
//?}

			}
		});
	}

	private static void registerKeys(RegisterKeyMappingsEvent event) {
		event.register(PlayerPostureControls.CRAWL);
		event.register(PlayerPostureControls.ROLL_LEFT);
		event.register(PlayerPostureControls.ROLL_RIGHT);
	}

	private static void clientTick(ClientTickEvent.Post event) {
		RockfallRenderer.tick(Minecraft.getInstance());
		PlayerPostureControls.tick(Minecraft.getInstance());
		DarkTerrain.tick(Minecraft.getInstance());
		ClientProbes.clientTick(Minecraft.getInstance());
	}
}
