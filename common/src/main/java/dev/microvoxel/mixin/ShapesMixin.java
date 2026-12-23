package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/** O(1) bitwise face occlusion for Microvoxel 2D FaceShape pairs, bypassing BitSetDiscreteVoxelShape.join in SkyLightEngine. */
@Mixin(Shapes.class)
public final class ShapesMixin {
	@WrapMethod(method = "faceShapeOccludes")
	private static boolean microvoxel$fastFaceOccludes(VoxelShape shape1, VoxelShape shape2, Operation<Boolean> original) {
		if (shape1 instanceof QuarterVoxelShapes.FaceShape f1) {
			if (shape2 instanceof QuarterVoxelShapes.FaceShape f2 && f1.axis == f2.axis) {
				return (f1.mask64 | f2.mask64) == -1L;
			}
			if (shape2 == Shapes.empty()) {
				return f1.mask64 == -1L;
			}
			if (shape2 == Shapes.block()) {
				return true;
			}
		} else if (shape2 instanceof QuarterVoxelShapes.FaceShape f2) {
			if (shape1 == Shapes.empty()) {
				return f2.mask64 == -1L;
			}
			if (shape1 == Shapes.block()) {
				return true;
			}
		}
		return original.call(shape1, shape2);
	}
}
