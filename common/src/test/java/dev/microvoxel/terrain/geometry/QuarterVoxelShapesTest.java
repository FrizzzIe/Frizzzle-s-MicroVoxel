package dev.microvoxel.terrain.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.microvoxel.terrain.storage.TerrainFine;
import java.util.SplittableRandom;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

class QuarterVoxelShapesTest {
	@Test
	void fineShapesAreSolidExactlyWhereTheirEighthCellsAre() {
		long[] layers = TerrainFine.whole(QuarterMask.FULL);
		layers[7] &= ~(1L << TerrainFine.index(7, 7));
		layers[0] &= ~(1L << TerrainFine.index(0, 0) | 1L << TerrainFine.index(1, 0));
		TerrainFine fine = TerrainFine.of(layers);
		var shape = QuarterVoxelShapes.of(fine);
		double volume = 0;
		for (AABB box : shape.toAabbs()) {
			volume += box.getXsize() * box.getYsize() * box.getZsize();
		}
		assertEquals(509 / 512.0, volume, 1e-9);
		for (int y = 0; y < 8; y++) for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) {
			double px = (x + .5) / 8, py = (y + .5) / 8, pz = (z + .5) / 8;
			boolean solid = shape.toAabbs().stream().anyMatch(box -> box.contains(px, py, pz));
			assertEquals(fine.has(x, y, z), solid, x + "," + y + "," + z);
		}
		assertSame(shape, QuarterVoxelShapes.of(TerrainFine.of(layers)));
	}

	@Test
	void snowyShapesMatchTheUnionOfTheBlockAndItsSnowBoxes() {
		SplittableRandom random = new SplittableRandom(7);
		long[] masks = new long[2000];
		masks[1] = QuarterMask.FULL;
		masks[2] = QuarterMask.fromCorners(1, 4, 2, 3);
		for (int i = 3; i < masks.length; i++) {
			byte[] heights = new byte[16];
			for (int cell = 0; cell < 16; cell++) heights[cell] = (byte) random.nextInt(5);
			masks[i] = i % 2 == 0 ? QuarterMask.fromColumns(heights) : random.nextLong();
		}
		for (long mask : masks) {
			int support = random.nextInt(1 << 16);
			assertSameShape(reference(mask, 0), QuarterVoxelShapes.withSnow(mask), mask);
			assertSameShape(reference(mask, QuarterSnow.floor(mask, support)), QuarterVoxelShapes.withSnow(mask, support), mask);
			assertSameShape(reference(mask, QuarterSnow.floor(mask, 0xFFFF)), QuarterVoxelShapes.withSnow(mask, 0xFFFF), mask);
		}
	}

	/** Snow as it was first built: a box over each column and on each floor cell, unioned one at a time. */
	private static VoxelShape reference(long mask, int floor) {
		VoxelShape shape = QuarterVoxelShapes.of(mask);
		for (int cell = 0; cell < 16; cell++) {
			int x = cell & 3, z = cell >> 2, height = QuarterMask.height(mask, x, z);
			if (height > 0) shape = Shapes.or(shape, Shapes.box(x * 0.25, height * 0.25, z * 0.25, (x + 1) * 0.25, height * 0.25 + 0.125, (z + 1) * 0.25));
			if ((floor & 1 << cell) != 0) shape = Shapes.or(shape, Shapes.box(x * 0.25, 0, z * 0.25, (x + 1) * 0.25, 0.125, (z + 1) * 0.25));
		}
		return shape;
	}

	private static void assertSameShape(VoxelShape expected, VoxelShape actual, long mask) {
		assertFalse(Shapes.joinIsNotEmpty(expected, actual, BooleanOp.NOT_SAME), Long.toHexString(mask));
		assertEquals(expected.isEmpty(), actual.isEmpty(), Long.toHexString(mask));
		if (!expected.isEmpty()) assertEquals(expected.bounds(), actual.bounds(), Long.toHexString(mask));
	}
}
