package dev.microvoxel.client.debug;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Random;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Checks real More Culling and Sodium entrypoints against position-owned shapes. */
public final class MoreCullingTerrainProbe {
	private MoreCullingTerrainProbe() {}

	public static void check(Minecraft minecraft) {
		Class<?> utilities;
		try { utilities = Class.forName("ca.fxco.moreculling.utils.CullingUtils"); }
		catch (ClassNotFoundException absent) { return; }
		try {
			Method cachedFace = Class.forName("ca.fxco.moreculling.api.blockstate.StateCullingShapeCache").getMethod("moreculling$getFaceCullingShape", Direction.class);
			int cachedFaces = 0;
			for (var carrier : OctantBlocks.carriers()) for (var state : carrier.getStateDefinition().getPossibleStates()) for (Direction side : Direction.values()) {
				if (!((VoxelShape) cachedFace.invoke(state, side)).isEmpty()) throw new AssertionError("Positionless carrier cache claims occlusion: " + carrier.base() + " " + side);
				cachedFaces++;
			}
			if (((VoxelShape) cachedFace.invoke(Blocks.STONE.defaultBlockState(), Direction.UP)).isEmpty()) throw new AssertionError("Ordinary stone occlusion cache was disabled");
			Method more = utilities.getMethod("shouldDrawSideCulling", BlockState.class, BlockGetter.class, BlockPos.class, Direction.class, BlockPos.class);
			Class<?> sodium = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache");
			Object cache = sodium.getConstructor().newInstance();
			Method draw = sodium.getMethod("shouldDrawSide", BlockState.class, BlockGetter.class, BlockPos.class, Direction.class);
			var config = Class.forName("ca.fxco.moreculling.MoreCulling").getField("CONFIG").get(null);
			var enabled = config.getClass().getField("useBlockStateCulling");
			boolean original = enabled.getBoolean(config);
			Random random = new Random(0xface640L);
			int checked = 0, visible = 0, hidden = 0;
			try {
				for (boolean culling : new boolean[] {true, false}) {
					enabled.setBoolean(config, culling);
					for (Direction side : Direction.values()) for (int sample = 0; sample < 64; sample++) {
						long mask = sample == 0 ? 0xFFFFL : sample == 1 ? Long.MIN_VALUE : random.nextLong();
						long neighborMask = sample == 0 ? 0xFFFFL : sample == 1 ? 1L : random.nextLong();
						BlockState carrier = OctantBlocks.carrierOf(Blocks.GRASS_BLOCK).state(sample % 2 == 0);
						BlockState state = sample % 3 == 0 ? Blocks.STONE.defaultBlockState() : carrier;
						BlockState neighbor = sample % 3 == 1 ? Blocks.STONE.defaultBlockState() : carrier;
						BlockPos pos = new BlockPos(-17, 211, 15), neighborPos = pos.relative(side);
						BlockAndTintGetter view = (BlockAndTintGetter) Proxy.newProxyInstance(BlockAndTintGetter.class.getClassLoader(), new Class<?>[] {BlockAndTintGetter.class, TerrainView.class}, (proxy, method, args) -> {
							if (method.getName().equals("getBlockState")) return pos.equals(args[0]) ? state : neighborPos.equals(args[0]) ? neighbor : Blocks.AIR.defaultBlockState();
							if (method.getName().equals("microvoxel$mask")) return pos.equals(args[0]) && state.getBlock() instanceof TerrainCarrierBlock ? mask : neighborPos.equals(args[0]) && neighbor.getBlock() instanceof TerrainCarrierBlock ? neighborMask : 0L;
							return method.invoke(minecraft.level, args);
						});
						var face = (state.getBlock() instanceof TerrainCarrierBlock ? QuarterVoxelShapes.of(mask) : Shapes.block()).getFaceShape(side);
						var opposite = (neighbor.getBlock() instanceof TerrainCarrierBlock ? QuarterVoxelShapes.of(neighborMask) : Shapes.block()).getFaceShape(side.getOpposite());
						boolean expected = face.isEmpty() || Shapes.joinIsNotEmpty(face, opposite, BooleanOp.ONLY_FIRST);
						boolean actual = (boolean) more.invoke(null, state, view, pos, side, neighborPos);
						boolean sodiumActual = (boolean) draw.invoke(cache, state, view, pos, side);
						if (actual != expected || sodiumActual != expected) throw new AssertionError("Incorrect external terrain cull: side=" + side + " sample=" + sample + " enabled=" + culling + " expected=" + expected + " more=" + actual + " sodium=" + sodiumActual);
						checked++;
						if (expected) visible++; else hidden++;
					}
				}
			} finally { enabled.setBoolean(config, original); }
			if (visible == 0 || hidden == 0) throw new AssertionError("Culling probe did not cover both outcomes");
			Microvoxel.LOGGER.info("[sidecar-moreculling-probe] PASS facePairs={} visible={} hidden={} positionlessFaces={} enabledAndDisabled=true sodiumEntrypoint=true ordinaryCachePreserved=true", checked, visible, hidden, cachedFaces);
		} catch (ReflectiveOperationException error) { throw new AssertionError("Unsupported More Culling API", error); }
	}
}
