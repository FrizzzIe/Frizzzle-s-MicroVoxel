package dev.microvoxel.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/** Predicted locally, validated on the server, and synchronized with tracking clients. */
public final class PlayerPosture {
	private final Player player;
	private boolean active, water;
	private float yaw, pitch, roll, oldYaw, oldPitch, oldRoll;
	private final Quaternionf attitude = new Quaternionf(), oldAttitude = new Quaternionf();
	private Quaternionf requestedAttitude;
	private int rollInput, riseInput, lastInputTick, dryTicks;
	private final PostureTransition transition = new PostureTransition();
	private CrawlTerrain.Fit terrain = CrawlTerrain.Fit.NONE;
	private double shownGround, oldShownGround, lastX, lastY, lastZ;
	private boolean groundInitialized, oldWater;
	private float cameraStep;

	public PlayerPosture(Player player) { this.player = player; }

	public static PlayerPosture of(Player player) { return ((PlayerPostureAccess) player).microvoxel$posture(); }
	private PlayerPostureAccess access() { return (PlayerPostureAccess) player; }
	public boolean active() { return active; }
	public boolean crawling() { return active && !water; }
	public boolean diving() { return active && water; }
	public float yaw(float partial) { return Mth.rotLerp(partial, oldYaw, yaw); }
	public float pitch(float partial) { return Mth.lerp(partial, oldPitch, pitch); }
	public float roll(float partial) { return Mth.rotLerp(partial, oldRoll, roll); }
	public Quaternionf rotation(float partial) { return new Quaternionf(oldAttitude).slerp(attitude, partial).normalize(); }
	public int rise() { return riseInput; }
	public boolean transitioning() { return transition.active(); }
	/** Rendering has an entry/exit offset; collision, mouse and movement keep the actual body attitude. */
	public Quaternionf modelRotation(float partial) { return transition.rotation(modelTarget(partial), partial); }
	public double modelCenter(float partial) { return transition.center(centerTarget(partial), partial); }
	private Quaternionf modelTarget(float partial) {
		if (active) return BodyRotation.model(rotation(partial));
		float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
		float swim = player.getSwimAmount(partial);
		float angle = swim * (-90 - (player.isInWater() ? player.getViewXRot(partial) : 0));
		return new Quaternionf().rotationY((float) Math.toRadians(180 - bodyYaw)).rotateX((float) Math.toRadians(angle));
	}
	private double centerTarget(float partial) {
		return active ? lift(partial) / player.getScale() + (crawling() ? 0.2 : player.getBbHeight() / (2 * player.getScale())) : 1;
	}
	public void rise(int direction) { riseInput = Mth.clamp(direction, -1, 1); }
	/** Smooth only the automatic slope adjustment; mouse look remains immediate. */
	public float viewPitch(float partial) { return diving() ? BodyRotation.angles(rotation(partial), yaw).pitch() : player.getXRot() - cameraStep * (1 - partial); }
	public float viewYaw(float partial) { return BodyRotation.angles(rotation(partial), yaw).yaw(); }
	public double lift(float partial) {
		return crawling() && groundInitialized ? Mth.clamp(Mth.lerp(partial, oldShownGround, shownGround)
				- Mth.lerp(partial, player.yo, player.getY()), -0.6, 0.35) : 0;
	}
	/** Camera and picking share the same ground height and stop short of a solid surface. */
	public Vec3 liftPosition(Vec3 position, float partial) {
		double lift = lift(partial);
		if (Math.abs(lift) < 1.0E-6) return position;
		Vec3 by = new Vec3(0, lift, 0), to = position.add(by);
		HitResult hit = player.level().clip(new ClipContext(position, to.add(0, Math.copySign(0.05, lift), 0), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
		return hit.getType() == HitResult.Type.MISS ? to
				: position.add(by.scale(Math.max(0, hit.getLocation().distanceTo(position) - 0.05) / Math.abs(lift)));
	}

	public static boolean eligible(Player player) {
		return player.isAlive() && !player.isSpectator() && !player.getAbilities().flying && !player.isFallFlying()
				&& !player.isPassenger() && !player.isSleeping() && !player.isAutoSpinAttack();
	}

	public void input(boolean requested, int direction) {
		if (!eligible(player)) { requested = false; direction = 0; }
		access().microvoxel$setCrawlRequested(requested);
		rollInput = direction;
		lastInputTick = player.tickCount;
	}

	/** What the player's client asked for: as {@link #input(boolean, int)}, and how they would turn and rise in water. */
	public void input(boolean crawl, int rollDirection, boolean diving, int rise, Quaternionf rotation) {
		input(crawl, rollDirection);
		// A land heartbeat can arrive after the server has entered water. Its terrain attitude is not a swim request.
		riseInput = eligible(player) && diving ? rise : 0;
		requestedAttitude = eligible(player) && diving ? rotation : null;
	}

	/** Mouse look never banks the swimmer: the horizon stays where the roll keys left it. */
	public void turn(float mouseYaw, float mousePitch) {
		Quaternionf next = BodyRotation.look(attitude, yaw, mouseYaw, mousePitch);
		if (!fitsRotation(next)) return;
		// Apply the same mouse delta to both endpoints; only automatic banking is interpolated.
		oldAttitude.set(BodyRotation.look(oldAttitude, yaw, mouseYaw, mousePitch));
		attitude.set(next);
		projectAttitude();
		player.refreshDimensions();
	}

	private void projectAttitude() {
		BodyRotation.Angles angles = BodyRotation.angles(attitude, yaw);
		yaw = angles.yaw(); pitch = angles.pitch(); roll = angles.roll();
		if (diving()) { player.setYRot(yaw); player.setXRot(pitch); }
	}

	/** Runs before the vanilla pose decision, once per player tick. */
	public void tick() {
		Quaternionf previousModel = player.level().isClientSide() ? modelRotation(1) : null;
		double previousCenter = modelCenter(1);
		transition.tick();
		oldYaw = yaw; oldPitch = pitch; oldRoll = roll;
		oldAttitude.set(attitude);
		boolean wasActive = active;
		boolean wasDiving = diving();
		boolean moved = !groundInitialized || Math.abs(player.getX() - lastX) + Math.abs(player.getY() - lastY) + Math.abs(player.getZ() - lastZ) > 2;
		terrain = !player.isInWater() && (active || access().microvoxel$crawlRequested()) ? CrawlTerrain.fit(player) : CrawlTerrain.Fit.NONE;
		PostureMath.Size before = size();
		if (player.level().isClientSide() && !player.isLocalPlayer()) {
			active = access().microvoxel$bodyActive();
			water = active && access().microvoxel$bodyDiving();
			attitude.set(access().microvoxel$bodyRotation()).normalize();
			projectAttitude();
		} else {
			advance();
			access().microvoxel$syncBody(active, diving(), attitude);
		}
		cameraStep = 0;
		if (player.isLocalPlayer() && !diving()) {
			// Keep mouse aiming and block picking in the same coordinate system as the slope-following camera.
			float cameraDelta = (crawling() ? pitch : 0) - (wasActive && !oldWater && !moved ? oldPitch : 0);
			float beforePitch = player.getXRot();
			player.setXRot(Mth.clamp(beforePitch + cameraDelta, -90, 90));
			cameraStep = player.getXRot() - beforePitch;
		}
		oldWater = water;
		oldShownGround = shownGround;
		double ground = crawling() && terrain.valid() && player.getY() - terrain.height() < 0.65 ? terrain.height() : player.getY();
		shownGround = Mth.clamp(ground, player.getY() - 0.6, player.getY() + 0.35);
		if (moved || !wasActive || !crawling()) oldShownGround = shownGround;
		groundInitialized = true;
		lastX = player.getX(); lastY = player.getY(); lastZ = player.getZ();
		if (active) player.setPose(Pose.SWIMMING);
		if (wasActive != active || active && !before.equals(size())) player.refreshDimensions();
		if (!eligible(player)) transition.finish();
		else if (previousModel != null && (wasActive != active || wasDiving != diving())) {
			transition.begin(previousModel, modelTarget(1), previousCenter, centerTarget(1));
		}
	}

	private void advance() {
		if (!eligible(player)) {
			active = water = false;
			pitch = roll = 0;
			rollInput = riseInput = 0;
			dryTicks = 0;
			requestedAttitude = null;
			access().microvoxel$setCrawlRequested(false);
			return;
		}
		if (player.tickCount - lastInputTick > 30) { rollInput = riseInput = 0; requestedAttitude = null; }
		boolean wasDiving = diving();
		boolean inWater = player.isInWater(), crawl = access().microvoxel$crawlRequested();
		if (inWater) dryTicks = 0; else dryTicks = Math.min(5, dryTicks + 1);
		// Crossing a wave or briefly leaving a water block must not discard a banked swimmer's frame.
		boolean surfaceGap = wasDiving && !inWater && !player.onGround() && dryTicks <= 4;
		// Being under water is not a request to lie down: only vanilla swimming or the crawl key starts a dive.
		boolean swim = inWater && (player.isSwimming() || crawl && (player.isUnderWater() || wasDiving));
		boolean wanted = crawl || swim || surfaceGap;
		// A body with no room to stand stays as it is: a swimmer keeps swimming, a crawler keeps crawling.
		boolean held = !wanted && active && !canExit();
		boolean nextWater = swim || surfaceGap || held && wasDiving && inWater;
		if (!wanted && !held) {
			// A banked swimmer who stands up levels the horizon over a few ticks instead of snapping it back.
			active = water = false; pitch = 0; roll = PostureMath.approach(roll, 0, 15);
			attitude.set(BodyRotation.fromAngles(player.getYRot(), 0, 0));
			riseInput = 0; requestedAttitude = null;
			return;
		}
		if (nextWater) {
			// Translation never changes attitude. Only a new dive initializes from the current view, and it starts level.
			float startPitch = Mth.clamp(player.getXRot(), -BodyRotation.MAX_PITCH, BodyRotation.MAX_PITCH);
			Quaternionf next = !player.isLocalPlayer() && requestedAttitude != null ? new Quaternionf(requestedAttitude)
					: !wasDiving ? BodyRotation.fromAngles(player.getYRot(), startPitch, 0)
					: player.isLocalPlayer() ? BodyRotation.turn(attitude, 0, 0, rollInput * 5) : new Quaternionf(attitude);
			if (fitsRotation(next)) {
				// A horizon still levelling from the last dive finishes within this tick rather than jumping.
				if (!wasDiving) oldAttitude.set(roll == 0 ? next : BodyRotation.fromAngles(player.getYRot(), startPitch, roll));
				active = water = true;
				attitude.set(next);
				projectAttitude();
			}
			return;
		}
		water = false;
		riseInput = 0; requestedAttitude = null;
		float nextYaw = player.getYRot();
		float nextPitch = pitch + Mth.clamp((terrainPitch() - pitch) * 0.35F, -5, 5);
		float nextRoll = PostureMath.approach(roll, 0, 5);
		Quaternionf next = BodyRotation.fromAngles(nextYaw, nextPitch, nextRoll);
		// Rotation cannot push a player through terrain, even if the endpoint would be clear.
		if (fitsRotation(next)) {
			if (!active) { oldYaw = nextYaw; oldPitch = nextPitch; oldRoll = nextRoll; oldAttitude.set(next); }
			active = true;
			yaw = nextYaw; pitch = nextPitch; roll = nextRoll;
			attitude.set(next);
		}
		if (crawling()) player.setSprinting(false);
	}

	private boolean canExit() {
		Pose exit = player.isShiftKeyDown() ? Pose.CROUCHING : Pose.STANDING;
		return clear(player.getDimensions(exit).makeBoundingBox(player.position()));
	}

	private boolean clear(AABB box) { return player.level().noCollision(player, box.deflate(1.0E-6)); }
	private boolean fitsRotation(Quaternionfc next) {
		if (!clear(box(next))) return false;
		if (!active) return true;
		int steps = Math.max(1, Mth.ceil(BodyRotation.difference(attitude, next) / 5));
		for (int step = 1; step < steps; step++) {
			if (!clear(box(new Quaternionf(attitude).slerp(next, (float) step / steps)))) return false;
		}
		return true;
	}

	private float terrainPitch() {
		return terrain.valid() && player.getY() - terrain.height() < 0.65 ? terrain.pitch(player.getYRot()) : 0;
	}

	public PostureMath.Size size() { return PostureMath.size(BodyRotation.frame(attitude)); }
	public AABB box() { return box(attitude); }

	private AABB box(Quaternionfc rotation) {
		PostureMath.Size s = PostureMath.size(BodyRotation.frame(rotation));
		//? if >=1.21 {
		double scale = player.getScale();
		//?} else {
		/*double scale = 1.0;
		*///?}
		return new AABB(player.getX() - s.x() * scale / 2, player.getY(), player.getZ() - s.z() * scale / 2,
				player.getX() + s.x() * scale / 2, player.getY() + s.y() * scale, player.getZ() + s.z() * scale / 2);
	}

	public float eyeHeight() {
		return crawling() ? 0.32F : (float) size().y() * 0.8F;
	}

	public EntityDimensions dimensions() {
		PostureMath.Size s = size();
		//? if >=1.21 {
		return EntityDimensions.scalable((float) Math.max(s.x(), s.z()), (float) s.y()).withEyeHeight(eyeHeight());
		//?} else {
		/*return EntityDimensions.scalable((float) Math.max(s.x(), s.z()), (float) s.y());
		*///?}
	}

	/** LivingEntity applies yaw itself; convert our three-dimensional swim direction back into its input frame. */
	public Vec3 swimInput(Vec3 input) {
		PostureMath.Vector world = BodyRotation.frame(attitude).transform(input.x, input.y, input.z);
		double y = Math.toRadians(player.getYRot()), c = Math.cos(y), s = Math.sin(y);
		return new Vec3(world.x() * c + world.z() * s, world.y(), world.z() * c - world.x() * s);
	}

	/** Space/Shift thrust uses the same up vector as the rendered body and camera. */
	public Vec3 swimRise() {
		PostureMath.Vector up = BodyRotation.frame(attitude).up().scale(riseInput * 0.04);
		return new Vec3(up.x(), up.y(), up.z());
	}
}
