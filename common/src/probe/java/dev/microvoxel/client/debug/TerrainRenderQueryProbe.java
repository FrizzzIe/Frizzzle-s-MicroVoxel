package dev.microvoxel.client.debug;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Random;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.storage.TerrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

/** Compare render shortcuts with real shape queries, including snow and ordinary non-carrier neighbours. */
public final class TerrainRenderQueryProbe {
	private static final BlockPos POS = new BlockPos(0, 8, 0);

	private record View(BlockState state, long mask, BlockState neighbor, long neighborMask, Direction side)
			implements BlockGetter, TerrainView {
		@Override public BlockState getBlockState(BlockPos pos) {
			return pos.equals(POS) ? state : pos.equals(POS.relative(side)) ? neighbor : Blocks.AIR.defaultBlockState();
		}
		@Override public long microvoxel$mask(BlockPos pos) {
			return pos.equals(POS) ? mask : pos.equals(POS.relative(side)) ? neighborMask : 0;
		}
		@Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
		@Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
		@Override public int getHeight() { return 32; }
		@Override public int getMinBuildHeight() { return 0; }
	}

	private TerrainRenderQueryProbe() {}

	public static void check(Minecraft minecraft) {
		Random random = new Random(20261012);
		int shapeChecks = checkShapes();
		int fullCubeChecks = 0, faceChecks = 0, cacheChecks = 0;
		for (TerrainCarrierBlock block : OctantBlocks.carriers()) {
			for (boolean snow : new boolean[] {false, true}) {
				BlockState state = block.state(false).setValue(TerrainCarrierBlock.SNOW, snow);
				for (long mask : new long[] {0, -1L, Long.MIN_VALUE, 1L, 0xFFFFL, 0xFFFF000000000000L, random.nextLong()}) {
					View view = new View(state, mask, Blocks.STONE.defaultBlockState(), 0, Direction.DOWN);
					checkFullCube(state, view); fullCubeChecks++;
				}
				checkFullCube(state, EmptyBlockGetter.INSTANCE); fullCubeChecks++;
			}
			var models = ((SidecarModelAccess) minecraft.getBlockRenderer().getBlockModel(block.state(false))).microvoxel$models();
			for (int sample = 0; sample < 8; sample++) {
				long mask = random.nextLong(), low = random.nextLong();
				int high = random.nextInt();
				if (models.model(mask, low, high) != models.model(mask, QuarterMask.coveredLow(mask, low), QuarterMask.coveredHigh(mask, high))) {
					throw new AssertionError("Irrelevant neighbour coverage split the model cache");
				}
				cacheChecks++;
			}
		}
		Object sodium = null; Method draw = null;
		try {
			Class<?> type = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache");
			sodium = type.getConstructor().newInstance();
			draw = type.getMethod("shouldDrawSide", BlockState.class, BlockGetter.class, BlockPos.class, Direction.class);
		} catch (ClassNotFoundException absent) {
			// The same probe also verifies the native renderer when Sodium is absent.
		} catch (ReflectiveOperationException error) { throw new AssertionError("Unsupported Sodium face API", error); }
		BlockState carrier = OctantBlocks.carrierOf(Blocks.STONE).state(false);
		List<BlockState> neighbors = List.of(carrier, carrier.setValue(TerrainCarrierBlock.SNOW, true),
				Blocks.STONE.defaultBlockState(), Blocks.GLASS.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState(),
				Blocks.OAK_STAIRS.defaultBlockState(), Blocks.AIR.defaultBlockState());
		for (int sample = 0; sample < 256; sample++) {
			BlockState state = sample % 3 == 0 ? neighbors.get(sample % neighbors.size()) : carrier;
			if (state.getBlock() instanceof TerrainCarrierBlock && sample % 11 == 0) state = state.setValue(TerrainCarrierBlock.SNOW, true);
			BlockState neighbor = neighbors.get(sample % neighbors.size());
			long mask = sample == 0 ? 0 : sample == 1 ? -1L : random.nextLong();
			long neighborMask = sample == 2 ? -1L : random.nextLong();
			for (Direction side : Direction.values()) {
				View view = new View(state, mask, neighbor, neighborMask, side);
				BlockPos next = POS.relative(side);
				boolean expected;
				if (state.skipRendering(neighbor, side)) expected = false;
				else if (!neighbor.canOcclude()) expected = true;
				else {
					var face = state.getFaceOcclusionShape(view, POS, side);
					expected = face.isEmpty() || Shapes.joinIsNotEmpty(face,
							neighbor.getFaceOcclusionShape(view, next, side.getOpposite()), BooleanOp.ONLY_FIRST);
				}
				boolean actual;
				try { actual = draw == null ? Block.shouldRenderFace(state, view, POS, side, next) : (boolean) draw.invoke(sodium, state, view, POS, side); }
				catch (ReflectiveOperationException error) { throw new AssertionError("Sodium face query failed", error); }
				if (actual != expected) throw new AssertionError("Face query differs from shape reference: " + state + " / " + neighbor + " / " + side);
				faceChecks++;
			}
		}
		Microvoxel.LOGGER.info("[terrain-render-query-probe] PASS shapeChecks={} fullCubeChecks={} faceChecks={} canonicalCacheChecks={} sodium={}",
				shapeChecks, fullCubeChecks, faceChecks, cacheChecks, sodium != null);
	}

	private static int checkShapes() {
		Random random = new Random(20261013);
		int checks = 0;
		for (int sample = 0; sample < 642; sample++) {
			long mask = sample == 0 ? 0 : sample == 1 ? -1L : sample < 66 ? 1L << (sample - 2)
					: sample < 130 ? ~(1L << (sample - 66)) : random.nextLong();
			var actual = QuarterVoxelShapes.of(mask);
			var expected = Shapes.empty();
			for (QuarterGeometry.Box box : QuarterGeometry.boxes(mask)) {
				expected = Shapes.or(expected, Shapes.box(box.x() * 0.25, box.y() * 0.25, box.z() * 0.25,
						(box.x() + box.width()) * 0.25, (box.y() + box.height()) * 0.25, (box.z() + box.depth()) * 0.25));
			}
			if (Shapes.joinIsNotEmpty(actual, expected, BooleanOp.NOT_SAME)) {
				throw new AssertionError("Voxel grid differs from box union: " + Long.toHexString(mask));
			}
			for (Direction side : Direction.values()) {
				if (Shapes.joinIsNotEmpty(actual.getFaceShape(side), expected.getFaceShape(side), BooleanOp.NOT_SAME)) {
					throw new AssertionError("Voxel grid face differs from box union: " + Long.toHexString(mask) + " / " + side);
				}
			}
			checks++;
		}
		return checks;
	}

	private static void checkFullCube(BlockState state, BlockGetter view) {
		boolean opaque = state.canOcclude() && Block.isShapeFullBlock(state.getOcclusionShape(view, POS));
		if (state.isSolidRender(view, POS) != opaque) throw new AssertionError("Full occlusion shortcut differs from shape");
		boolean solid = Block.isShapeFullBlock(state.getCollisionShape(view, POS));
		if (state.isCollisionShapeFullBlock(view, POS) != solid) throw new AssertionError("Full collision shortcut differs from shape");
	}
}
