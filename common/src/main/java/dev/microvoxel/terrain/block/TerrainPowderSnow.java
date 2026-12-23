package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.storage.TerrainEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Powder snow reacts only where its position-owned volume actually touches an entity. */
public final class TerrainPowderSnow {
	private TerrainPowderSnow() { }

	public static boolean is(BlockState state) {
		return state.is(Blocks.POWDER_SNOW)
				|| state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == Blocks.POWDER_SNOW;
	}

	public static boolean contains(BlockGetter level, BlockPos pos, Vec3 point) {
		BlockState state = level.getBlockState(pos);
		if (!is(state)) return false;
		return contains(state.getShape(level, pos), point.x - pos.getX(), point.y - pos.getY(), point.z - pos.getZ());
	}

	private static boolean contains(VoxelShape shape, double x, double y, double z) {
		return shape.toAabbs().stream().anyMatch(box -> box.contains(x, y, z));
	}

	/**
	 * What of a block of powder snow is in the way of whom: as the game's own powder snow would be to them, standing
	 * on it, which a mod may have changed, as Ski does for skiers. Who is held up by it is held by all of it but where
	 * they are in it already, from the sides too, so that a slope of it is walked up a quarter at a time as one of snow
	 * is, and not gone into at the first step up; and who is in powder already is held only once above where they
	 * stand, to climb out as from the game's own.
	 */
	static VoxelShape collision(VoxelShape shape, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (!(context instanceof EntityCollisionContext collision) || collision.getEntity() == null) return Shapes.empty();
		Entity entity = collision.getEntity();
		AABB box = entity.getBoundingBox();
		// The game's own powder, just under the feet, which holds whom it holds there and lets the rest through.
		BlockPos under = BlockPos.containing(entity.getX(), box.minY - 1, entity.getZ());
		VoxelShape own = Blocks.POWDER_SNOW.defaultBlockState().getCollisionShape(level, under, context);
		if (own.isEmpty()) return Shapes.empty();
		double held = own.max(Direction.Axis.Y);
		if (held < 1 - 1.0E-5) {
			// Less than all of it, as for one who falls on to it: they go into this as far into that.
			return Shapes.join(shape, Shapes.box(0, 0, 0, 1, Math.max(0, shape.max(Direction.Axis.Y) - (1 - held)), 1), BooleanOp.AND);
		}
		var bounds = box.move(-pos.getX(), -pos.getY(), -pos.getZ());
		if (Shapes.joinIsNotEmpty(shape, Shapes.create(bounds.deflate(1.0E-6)), BooleanOp.AND)) return Shapes.empty();
		if (!entity.isInPowderSnow && !entity.wasInPowderSnow) return shape;
		VoxelShape beneath = Shapes.join(shape, Shapes.box(bounds.minX, 0, bounds.minZ, bounds.maxX, 1, bounds.maxZ), BooleanOp.AND);
		// Higher snow beside the feet must not prevent boots standing on a lower part of the same block.
		return context.isAbove(beneath.isEmpty() ? shape : beneath, pos, false) ? shape : Shapes.empty();
	}

	static void inside(BlockState state, Level level, BlockPos pos, Entity entity
//? if >=1.21.10 {
/*, net.minecraft.world.entity.InsideBlockEffectApplier effects, boolean moving
*///?} else {
//? if >=1.21.5 {
/*, net.minecraft.world.entity.InsideBlockEffectApplier effects
*///?} else {

//?}
//?}
) {
		VoxelShape shape = state.getShape(level, pos);
		if (!Shapes.joinIsNotEmpty(shape, Shapes.create(entity.getBoundingBox().move(-pos.getX(), -pos.getY(), -pos.getZ())), BooleanOp.AND)) return;
		// Vanilla owns freezing, extinguishing and melting when a burning entity enters.
		//? if >=1.21.10 {
/*Blocks.POWDER_SNOW.defaultBlockState().entityInside(level, pos, entity, effects, moving);
*///?} else {
//? if >=1.21.5 {
/*Blocks.POWDER_SNOW.defaultBlockState().entityInside(level, pos, entity, effects);
*///?} else {
Blocks.POWDER_SNOW.defaultBlockState().entityInside(level, pos, entity);
//?}
//?}
		if (entity instanceof LivingEntity && contains(shape, entity.getX() - pos.getX(), entity.getY() - pos.getY() + 0.001, entity.getZ() - pos.getZ())) {
			entity.makeStuckInBlock(state, new Vec3(0.9, 1.5, 0.9));
			if (level.isClientSide() && (entity.xOld != entity.getX() || entity.zOld != entity.getZ()) && level.random.nextBoolean()) {
				level.addParticle(ParticleTypes.SNOWFLAKE, entity.getX(), entity.getY() + 0.2, entity.getZ(), 0, 0.05, 0);
			}
		}
	}

	static ItemStack pickup(//? if >=1.21.5 {
/*@Nullable net.minecraft.world.entity.LivingEntity player, LevelAccessor level
*///?} else {
@Nullable Player player, LevelAccessor level
//?}
, BlockPos pos, BlockState state) {
		if (level instanceof ServerLevel server && state.getBlock() instanceof TerrainCarrierBlock) {
			TerrainEdits.set(server, pos, state, 0);
		} else {
			level.setBlock(pos, state.getFluidState().createLegacyBlock(), 11);
		}
		if (!level.isClientSide()) level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(state));
		return new ItemStack(Items.POWDER_SNOW_BUCKET);
	}
}
