package dev.microvoxel.terrain.block;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public final class PowderSnowTerrainBlock extends TerrainCarrierBlock implements BucketPickup {
	public PowderSnowTerrainBlock() { super(Blocks.POWDER_SNOW); }
	@Override public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return TerrainPowderSnow.collision(getShape(state, level, pos, context), level, pos, context);
	}
	//? if >=1.21.2 {
	/*	@Override public VoxelShape getOcclusionShape(BlockState state) { return Shapes.empty(); }
	*///?} else {
	@Override public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) { return Shapes.empty(); }
	//?}
	@Override public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return Shapes.empty(); }
	//? if >=1.21.10 {
/*@Override public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, net.minecraft.world.entity.InsideBlockEffectApplier effects, boolean moving) { TerrainPowderSnow.inside(state, level, pos, entity, effects, moving); }
*///?} else {
	//? if >=1.21.5 {
/*@Override public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, net.minecraft.world.entity.InsideBlockEffectApplier effects) { TerrainPowderSnow.inside(state, level, pos, entity, effects); }
*///?} else {
@Override public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) { TerrainPowderSnow.inside(state, level, pos, entity); }
//?}
//?}
	@Override public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity,
//? if >=1.21.5 {
/*double distance
*///?} else {
float distance
//?}
) { Blocks.POWDER_SNOW.fallOn(level, state, pos, entity, distance); }
	//? if <1.21 {
	/*@Override public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos, PathComputationType type) { return true; }
	@Override public ItemStack pickupBlock(LevelAccessor level, BlockPos pos, BlockState state) { return TerrainPowderSnow.pickup(null, level, pos, state); }
	*///?} else {
	@Override public boolean isPathfindable(BlockState state, PathComputationType type) { return true; }
	@Override public ItemStack pickupBlock(//? if >=1.21.5 {
/*@Nullable net.minecraft.world.entity.LivingEntity player, LevelAccessor level
*///?} else {
@Nullable Player player, LevelAccessor level
//?}
, BlockPos pos, BlockState state) { return TerrainPowderSnow.pickup(player, level, pos, state); }
	//?}
	@Override public Optional<SoundEvent> getPickupSound() { return Optional.of(SoundEvents.BUCKET_FILL_POWDER_SNOW); }
	//? if <1.21 {
	/*@Override public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) { return new ItemStack(Items.POWDER_SNOW_BUCKET); }
	*///?} else {
	@Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state
//? if >=1.21.4 {
/*, boolean includeData
*///?} else {

//?}
) { return new ItemStack(Items.POWDER_SNOW_BUCKET); }
	//?}
}
