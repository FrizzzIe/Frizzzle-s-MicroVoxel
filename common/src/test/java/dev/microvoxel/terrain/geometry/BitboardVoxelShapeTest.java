package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import dev.microvoxel.terrain.storage.TerrainFine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

class BitboardVoxelShapeTest {
	private static final class ReferenceFineShape extends ArrayVoxelShape {
		private static final double[] POINTS = { 0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1 };
		ReferenceFineShape(BitSetDiscreteVoxelShape cells) {
			super(cells, POINTS, POINTS, POINTS);
		}
	}

	private static VoxelShape referenceShape(TerrainFine fine) {
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(8, 8, 8);
		for (int y = 0; y < 8; y++) {
			for (long rem = fine.layer(y); rem != 0L; rem &= rem - 1L) {
				int bit = Long.numberOfTrailingZeros(rem);
				cells.fill(bit & 7, y, bit >>> 3);
			}
		}
		return new ReferenceFineShape(cells).optimize();
	}

	@Test
	void collideClipBoundsAndFacesMatchVanillaOptimizedShapeExactly() {
		Random rng = new Random(0xB17B0A4DL);
		BlockPos origin = new BlockPos(17, 64, -23);

		for (int trial = 0; trial < 30; trial++) {
			long[] layers = new long[8];
			for (int y = 0; y < 8; y++) {
				// Mix dense heightfields and sparse arbitrary 1/8 shapes
				layers[y] = trial < 15
						? (y < 4 ? rng.nextLong() : rng.nextLong() & rng.nextLong())
						: rng.nextLong();
			}
			TerrainFine fine = TerrainFine.of(layers);
			if (fine == null) continue;

			BitboardVoxelShape fast = new BitboardVoxelShape(fine);
			VoxelShape ref = referenceShape(fine);

			assertEquals(ref.isEmpty(), fast.isEmpty());
			for (Direction.Axis axis : Direction.Axis.values()) {
				assertEquals(ref.min(axis), fast.min(axis), 1e-12, "min " + axis);
				assertEquals(ref.max(axis), fast.max(axis), 1e-12, "max " + axis);
			}
			assertEquals(ref.bounds(), fast.bounds());

			// Verify 64-bit FaceShape occlusion matches vanilla getFaceShape on all 6 faces
			for (Direction dir : Direction.values()) {
				VoxelShape fastFace = fast.getFaceShape(dir);
				VoxelShape refFace = ref.getFaceShape(dir);
				assertEquals(Shapes.faceShapeOccludes(refFace, Shapes.empty()),
						Shapes.faceShapeOccludes(fastFace, Shapes.empty()), "face occludes empty " + dir);
				assertEquals(Shapes.faceShapeOccludes(refFace, Shapes.block()),
						Shapes.faceShapeOccludes(fastFace, Shapes.block()), "face occludes block " + dir);
			}

			// Collide 150 random AABBs across all 3 axes and +/- distances (including exact 0.125 grid boundaries)
			for (int i = 0; i < 150; i++) {
				double x0 = (i % 5 == 0) ? (rng.nextInt(11) - 1) * 0.125 : rng.nextDouble() * 1.4 - 0.2;
				double y0 = (i % 5 == 1) ? (rng.nextInt(11) - 1) * 0.125 : rng.nextDouble() * 1.4 - 0.2;
				double z0 = (i % 5 == 2) ? (rng.nextInt(11) - 1) * 0.125 : rng.nextDouble() * 1.4 - 0.2;
				double w = 0.05 + rng.nextDouble() * 0.6;
				double h = 0.05 + rng.nextDouble() * 0.6;
				double d = 0.05 + rng.nextDouble() * 0.6;
				AABB box = new AABB(x0, y0, z0, x0 + w, y0 + h, z0 + d);
				double maxDist = (rng.nextBoolean() ? 1.0 : -1.0) * (rng.nextDouble() * 1.5);
				for (Direction.Axis axis : Direction.Axis.values()) {
					double expected = ref.collide(axis, box, maxDist);
					double actual = fast.collide(axis, box, maxDist);
					assertEquals(expected, actual, 1e-9, "collide mismatch trial=" + trial + " axis=" + axis + " maxDist=" + maxDist + " box=" + box);
				}
			}

			// Clip 60 random rays against both shapes
			for (int r = 0; r < 60; r++) {
				Vec3 start = new Vec3(origin.getX() + rng.nextDouble() * 2.0 - 0.5,
						origin.getY() + rng.nextDouble() * 2.0 - 0.5,
						origin.getZ() + rng.nextDouble() * 2.0 - 0.5);
				Vec3 end = new Vec3(origin.getX() + rng.nextDouble() * 2.0 - 0.5,
						origin.getY() + rng.nextDouble() * 2.0 - 0.5,
						origin.getZ() + rng.nextDouble() * 2.0 - 0.5);
				BlockHitResult refHit = ref.clip(start, end, origin);
				BlockHitResult fastHit = fast.clip(start, end, origin);
				if (refHit == null) {
					assertNull(fastHit, "Expected miss for ray " + start + " -> " + end);
				} else {
					assertNotNull(fastHit, "Expected hit for ray " + start + " -> " + end);
					assertEquals(refHit.isInside(), fastHit.isInside());
					assertEquals(refHit.getLocation().distanceTo(start), fastHit.getLocation().distanceTo(start), 1e-5,
							"hit distance mismatch");
					if (!refHit.isInside()) {
						assertEquals(refHit.getDirection(), fastHit.getDirection(), "hit face mismatch");
					}
				}
			}
		}
	}
}
