package dev.microvoxel.mixin;

import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.PlayerPostureAccess;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerPostureMixin extends LivingEntity implements PlayerPostureAccess {
//? if >=1.21.8 {
/*@Unique private boolean microvoxel$crawl, microvoxel$active, microvoxel$diving;
 @Unique private Quaternionf microvoxel$rotation = new Quaternionf();
*///?} else {
	@Unique private static final EntityDataAccessor<Boolean> MICROVOXEL_CRAWL = SynchedEntityData.defineId(Player.class, EntityDataSerializers.BOOLEAN);
	@Unique private static final EntityDataAccessor<Boolean> MICROVOXEL_PRONE = SynchedEntityData.defineId(Player.class, EntityDataSerializers.BOOLEAN);
	@Unique private static final EntityDataAccessor<Boolean> MICROVOXEL_DIVING = SynchedEntityData.defineId(Player.class, EntityDataSerializers.BOOLEAN);
	@Unique private static final EntityDataAccessor<Float> MICROVOXEL_QX = SynchedEntityData.defineId(Player.class, EntityDataSerializers.FLOAT);
	@Unique private static final EntityDataAccessor<Float> MICROVOXEL_QY = SynchedEntityData.defineId(Player.class, EntityDataSerializers.FLOAT);
	@Unique private static final EntityDataAccessor<Float> MICROVOXEL_QZ = SynchedEntityData.defineId(Player.class, EntityDataSerializers.FLOAT);
	@Unique private static final EntityDataAccessor<Float> MICROVOXEL_QW = SynchedEntityData.defineId(Player.class, EntityDataSerializers.FLOAT);
//?}

	@Unique private final PlayerPosture microvoxel$posture = new PlayerPosture((Player) (Object) this);

	protected PlayerPostureMixin(EntityType<? extends LivingEntity> type, Level level) { super(type, level); }

//? if >=1.21.8 {
/*@Override public PlayerPosture microvoxel$posture() { return microvoxel$posture; }
 @Override public boolean microvoxel$crawlRequested() { return microvoxel$crawl; }
 @Override public void microvoxel$setCrawlRequested(boolean requested) { microvoxel$crawl = requested; }
 @Override public boolean microvoxel$bodyActive() { return microvoxel$active; }
 @Override public boolean microvoxel$bodyDiving() { return microvoxel$diving; }
 @Override public Quaternionf microvoxel$bodyRotation() { return new Quaternionf(microvoxel$rotation); }
 @Override public void microvoxel$syncBody(boolean active, boolean diving, Quaternionfc rotation) {
  boolean changed = active != microvoxel$active || diving != microvoxel$diving || !microvoxel$rotation.equals(rotation, 0.00001f);
  microvoxel$active = active; microvoxel$diving = diving; microvoxel$rotation.set(rotation);
  if (changed && (Object)this instanceof net.minecraft.server.level.ServerPlayer player) dev.microvoxel.net.PostureStatePayload.broadcast(player);
 }

*///?} else {
	//? if <1.21 {
	/*@Inject(method = "defineSynchedData", at = @At("TAIL"))
	private void microvoxel$definePosture(CallbackInfo ci) {
		this.entityData.define(MICROVOXEL_CRAWL, false); this.entityData.define(MICROVOXEL_PRONE, false); this.entityData.define(MICROVOXEL_DIVING, false);
		this.entityData.define(MICROVOXEL_QX, 0F); this.entityData.define(MICROVOXEL_QY, 0F); this.entityData.define(MICROVOXEL_QZ, 0F); this.entityData.define(MICROVOXEL_QW, 1F);
	}
	*///?} else {
	@Inject(method = "defineSynchedData", at = @At("TAIL"))
	private void microvoxel$definePosture(SynchedEntityData.Builder builder, CallbackInfo ci) {
		builder.define(MICROVOXEL_CRAWL, false); builder.define(MICROVOXEL_PRONE, false); builder.define(MICROVOXEL_DIVING, false);
		builder.define(MICROVOXEL_QX, 0F); builder.define(MICROVOXEL_QY, 0F); builder.define(MICROVOXEL_QZ, 0F); builder.define(MICROVOXEL_QW, 1F);
	}
	//?}

	@Override public PlayerPosture microvoxel$posture() { return microvoxel$posture; }
	@Override public boolean microvoxel$crawlRequested() { return entityData.get(MICROVOXEL_CRAWL); }
	@Override public void microvoxel$setCrawlRequested(boolean requested) { entityData.set(MICROVOXEL_CRAWL, requested); }
	@Override public boolean microvoxel$bodyActive() { return entityData.get(MICROVOXEL_PRONE); }
	@Override public boolean microvoxel$bodyDiving() { return entityData.get(MICROVOXEL_DIVING); }
	@Override public Quaternionf microvoxel$bodyRotation() {
		return new Quaternionf(entityData.get(MICROVOXEL_QX), entityData.get(MICROVOXEL_QY), entityData.get(MICROVOXEL_QZ), entityData.get(MICROVOXEL_QW));
	}
	@Override public void microvoxel$syncBody(boolean active, boolean diving, Quaternionfc q) {
		entityData.set(MICROVOXEL_PRONE, active); entityData.set(MICROVOXEL_DIVING, diving);
		entityData.set(MICROVOXEL_QX, q.x()); entityData.set(MICROVOXEL_QY, q.y());
		entityData.set(MICROVOXEL_QZ, q.z()); entityData.set(MICROVOXEL_QW, q.w());
	}

//?}

	@Inject(method = "updatePlayerPose", at = @At("HEAD"), cancellable = true)
	private void microvoxel$updatePosture(CallbackInfo ci) {
		microvoxel$posture.tick();
		if (microvoxel$posture.active()) ci.cancel();
	}

//? if <1.21 {
/*	@Inject(method = "getDimensions", at = @At("HEAD"), cancellable = true)
	private void microvoxel$postureDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
		if (pose == Pose.SWIMMING && microvoxel$posture != null && microvoxel$posture.active()) cir.setReturnValue(microvoxel$posture.dimensions());
	}

	@Inject(method = "getStandingEyeHeight", at = @At("HEAD"), cancellable = true)
	private void microvoxel$postureEyeHeight(Pose pose, EntityDimensions dimensions, CallbackInfoReturnable<Float> cir) {
		if (pose == Pose.SWIMMING && microvoxel$posture != null && microvoxel$posture.active()) cir.setReturnValue(microvoxel$posture.eyeHeight());
	}
*///?} else if <1.21.9 {
	@Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
	private void microvoxel$postureDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
		if (pose == Pose.SWIMMING && microvoxel$posture != null && microvoxel$posture.active()) cir.setReturnValue(microvoxel$posture.dimensions());
	}

//?}

	@Inject(method = "getSpeed", at = @At("RETURN"), cancellable = true)
	private void microvoxel$crawlSpeed(CallbackInfoReturnable<Float> cir) {
		// Vanilla already scales a crawling LocalPlayer's input to 30%.
		if (microvoxel$posture != null && microvoxel$posture.crawling()) cir.setReturnValue(cir.getReturnValueF() * 0.85F);
	}

	@Inject(method = "travel", at = @At("HEAD"), cancellable = true)
	private void microvoxel$travelInBodyFrame(Vec3 input, CallbackInfo ci) {
		if (microvoxel$posture.diving()) {
			setDeltaMovement(getDeltaMovement().add(microvoxel$posture.swimRise()));
			super.travel(microvoxel$posture.swimInput(input));
			ci.cancel();
		} else if (microvoxel$posture.crawling()) setSprinting(false);
	}
}
