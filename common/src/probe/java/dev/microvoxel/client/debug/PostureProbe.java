package dev.microvoxel.client.debug;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.PlayerPostureControls;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.BodyRotation;
import dev.microvoxel.entity.PostureMath;
import dev.microvoxel.net.PostureInputPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import dev.microvoxel.terrain.storage.TerrainEdits;
import net.minecraft.client.CameraType;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Opt-in runtime regression, run only in a disposable copied development save. */
final class PostureProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.posture.test");
	private enum Phase { START, WALK_READY, WALK_ENTRY, JUMP_READY, JUMP_ENTRY, SURFACE_BANK, SURFACE_GAP, SURFACE_RETURN,
		STABLE_ENTRY, STABLE_BANK, STABLE_MOVE, STABLE_DRY, STABLE_BLOCKED_ENTRY, FLAT, TUNNEL, EXIT, RAMP, DOWNHILL, SMOOTH_UP, SMOOTH_DOWN, DETAIL, WATER, BLOCKED, BACKOFF, ROLL, SLOT,
		BODY_WATER, BODY_BANK, BODY_MOUSE, BODY_DRIFT, BODY_RISE, BODY_SINK, BODY_FINE_BANK, BODY_STRAFE, BODY_INVERT, INVERT_RISE, BODY_POLE, POLE_FORWARD, POLE_RISE, RESET, DONE }
	private static Phase phase = Phase.START;
	private static int ticks;
	private static BlockPos base;
	private static UUID id;
	private static CompletableFuture<?> pending;
	private static boolean crawl = true;
	private static int roll;
	private static double startX;
	private static double previousEye, previousFeet, maxEyeStep;
	private static float previousPitch, maxPitchStep;
	private static int smoothSamples, quarterSteps;
	private static double detailPeak;
	private static float detailUp, detailDown;
	private static Vec3 startPosition;
	private static Vec3 passiveMovement;
	private static Quaternionf mouseRotation;
	private static Quaternionf stableRotation;
	private static Quaternionf movementRotation;
	private static Quaternionf entryModel, entryCamera;
	private static boolean entryDiving;
	private static int entryTicks;
	private static float entryMaxStep;

	private PostureProbe() { }

	static void tick(Minecraft mc) {
		if (!ENABLED || phase == Phase.DONE || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
		mc.options.pauseOnLostFocus = false;
		if (mc.screen != null) mc.setScreen(null);
		// Keep mouse motion outside this disposable test window from changing its measured view angles.
		if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
		try {
			if (++ticks > 500) throw new AssertionError("timeout at " + mc.player.position());
			if (pending != null) {
				if (!pending.isDone()) return;
				pending.join(); pending = null;
			}
			mc.options.keyUp.setDown(phase == Phase.TUNNEL || phase == Phase.EXIT || phase == Phase.BLOCKED || phase == Phase.SLOT
					|| phase == Phase.WALK_ENTRY || phase == Phase.JUMP_ENTRY
					|| (phase == Phase.SMOOTH_UP || phase == Phase.SMOOTH_DOWN || phase == Phase.DETAIL) && ticks >= 35
					|| phase == Phase.POLE_FORWARD && ticks >= 4 && ticks <= 15);
			mc.options.keyDown.setDown(phase == Phase.BACKOFF);
			mc.options.keyLeft.setDown(phase == Phase.BODY_STRAFE && ticks >= 4 && ticks <= 15);
			mc.options.keyJump.setDown((phase == Phase.BODY_RISE || phase == Phase.INVERT_RISE || phase == Phase.POLE_RISE) && ticks >= 4 && ticks <= 15
					|| phase == Phase.JUMP_ENTRY && ticks >= 2 && ticks <= 3);
			mc.options.keyShift.setDown(phase == Phase.BODY_SINK && ticks >= 4 && ticks <= 15);
			// Being submerged no longer lays the body down: the entries sprint-swim, the later phases hold the crawl key.
			mc.options.keySprint.setDown(phase == Phase.WALK_ENTRY || phase == Phase.JUMP_ENTRY);
			PlayerPostureControls.ROLL_RIGHT.setDown(roll > 0);
			PlayerPostureControls.ROLL_LEFT.setDown(roll < 0);
			if (phase != Phase.START) require(PlayerPostureControls.submit(mc, crawl, roll), "posture channel unavailable");
			PlayerPosture posture = PlayerPosture.of(mc.player);
			switch (phase) {
				case START -> {
					if (ticks < 40) return;
					base = new BlockPos(mc.player.getBlockX(), mc.level.getMaxBuildHeight() - 48, mc.player.getBlockZ());
					id = mc.player.getUUID();
					mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
					crawl = false;
					move(Phase.WALK_READY, task(mc, level -> {
						level.setDayTime(6000);
						level.setWeatherParameters(0, 6000, false, false);
						build(level);
						ServerPlayer p = player(level);
						p.setGameMode(GameType.SURVIVAL); p.setHealth(p.getMaxHealth());
						p.teleportTo(level, base.getX() - 7.5, base.getY() + 13, base.getZ() + 18.5, -90, 27);
					}));
				}
				case WALK_READY, JUMP_READY -> {
					if (ticks < 30) return;
					require(!posture.active(), "entry test did not start from standing");
					boolean jump = phase == Phase.JUMP_READY;
					if (jump) { mc.player.turn(20 / 0.15, 0); mc.player.turn(0, 37 / 0.15); }
					entryModel = modelRotation(mc, 1);
					mc.gameRenderer.getMainCamera().setup(mc.level, mc.player, false, false, 1);
					entryCamera = new Quaternionf(mc.gameRenderer.getMainCamera().rotation());
					entryDiving = false; entryTicks = 0; entryMaxStep = 0;
					move(jump ? Phase.JUMP_ENTRY : Phase.WALK_ENTRY, null);
				}
				case WALK_ENTRY, JUMP_ENTRY -> {
					Quaternionf model = modelRotation(mc, 1);
					mc.gameRenderer.getMainCamera().setup(mc.level, mc.player, false, false, 1);
					Quaternionf camera = new Quaternionf(mc.gameRenderer.getMainCamera().rotation());
					if (posture.diving() && !entryDiving) {
						float step = BodyRotation.difference(entryModel, model);
						float cameraStep = BodyRotation.difference(entryCamera, camera);
						Microvoxel.LOGGER.info("[posture-probe] {} first dive frame modelStep={} cameraStep={}", phase, step, cameraStep);
						require(step < 20, "water entry snapped the rendered body: " + step);
						require(cameraStep < 0.05, "water entry rotated the camera: " + cameraStep);
					}
					if (posture.diving()) {
						checkHead(mc, posture, 0.5F); checkHead(mc, posture, 1);
						entryMaxStep = Math.max(entryMaxStep, BodyRotation.difference(entryModel, model));
						if (++entryTicks >= 16) {
							require(entryMaxStep < 20, "water entry body transition jumped: " + entryMaxStep);
							checkViews(mc, posture);
							Microvoxel.LOGGER.info("[posture-probe] {} continuous entry maxModelStep={}", phase, entryMaxStep);
							mc.options.keyUp.setDown(false);
							if (phase == Phase.WALK_ENTRY) {
								move(Phase.JUMP_READY, task(mc, level -> player(level).teleportTo(level, base.getX() - 7.5, base.getY() + 13, base.getZ() + 18.5, -90, 0)));
							} else {
								crawl = true; roll = 1;
								require(PlayerPostureControls.submit(mc, crawl, roll), "posture channel unavailable");
								move(Phase.SURFACE_BANK, null);
							}
							return;
						}
					}
					entryModel = model; entryCamera = camera; entryDiving = posture.diving();
				}
				case SURFACE_BANK -> {
					if (Math.abs(posture.roll(1)) >= 74 && Math.abs(posture.roll(1)) <= 81) {
						stopRoll(mc); stableRotation = posture.rotation(1);
						move(Phase.SURFACE_GAP, task(mc, level -> player(level).teleportTo(level, base.getX() + 4.5, base.getY() + 14, base.getZ() + 18.5, player(level).getYRot(), player(level).getXRot())));
					}
				}
				case SURFACE_GAP -> {
					if (mc.player.isInWater()) return;
					require(posture.diving() && BodyRotation.difference(stableRotation, posture.rotation(1)) < 0.01, "brief surface gap reset the bank");
					move(Phase.SURFACE_RETURN, task(mc, level -> player(level).teleportTo(level, base.getX() + 4.5, base.getY() + 11, base.getZ() + 18.5, player(level).getYRot(), player(level).getXRot())));
				}
				case SURFACE_RETURN -> {
					if (ticks < 10) return;
					require(posture.diving() && BodyRotation.difference(stableRotation, posture.rotation(1)) < 0.01, "surface reentry rotated the banked body");
					Microvoxel.LOGGER.info("[posture-probe] brief surface gap/reentry preserved body orientation");
					crawl = false;
					move(Phase.STABLE_ENTRY, task(mc, level -> {
						// A sustained dry interval starts a fresh session for the existing entry regression.
						player(level).teleportTo(level, base.getX() - 7.5, base.getY() + 13, base.getZ() + 18.5, -90, 0);
					}));
				}
				case STABLE_ENTRY -> {
					if (ticks == 12) { crawl = true; pending = task(mc, level -> player(level).teleportTo(level, base.getX() + 4.5, base.getY() + 7, base.getZ() + 18.5, -90, 27)); return; }
					if (ticks < 25) return;
					require(posture.diving(), "entry stability pool did not activate diving");
					require(BodyRotation.difference(BodyRotation.fromAngles(-90, 27, 0), posture.rotation(1)) < 0.01, "water entry changed the view without input");
					Quaternionf expected = posture.rotation(1);
					roll = 1; move(Phase.STABLE_BANK, task(mc, level -> {
						PlayerPosture serverPosture = PlayerPosture.of(player(level));
						require(BodyRotation.difference(expected, serverPosture.rotation(1)) < 0.1, "server changed entry orientation");
						var land = BodyRotation.fromAngles(-90, 0, 0);
						new PostureInputPayload(true, false, 0, 0, land.x(), land.y(), land.z(), land.w()).apply(serverPosture);
						serverPosture.tick();
						float drift = BodyRotation.difference(expected, serverPosture.rotation(1));
						Microvoxel.LOGGER.info("[posture-probe] late land heartbeat after water entry orientationChange={}", drift);
						require(drift < 0.1, "land heartbeat rotated the swimmer on the server");
					}));
				}
				case STABLE_BANK -> {
					if (posture.roll(1) >= 89 && posture.roll(1) <= 96) {
						stopRoll(mc); stableRotation = posture.rotation(1); move(Phase.STABLE_MOVE, null);
					}
				}
				case STABLE_MOVE -> {
					if (ticks == 3) {
						// Displacement can come from fast motion, knockback or a position correction, not a turn.
						mc.player.setPos(mc.player.getX() + 2, mc.player.getY(), mc.player.getZ() + 1);
						posture.tick();
						float drift = BodyRotation.difference(stableRotation, posture.rotation(1));
						Microvoxel.LOGGER.info("[posture-probe] no-turn displacement=(2,0,1) orientationChange={}", drift);
						require(drift < 0.01, "translation reset the bank without rotation input: " + drift);
						checkViews(mc, posture);
						Quaternionf expected = new Quaternionf(stableRotation);
						pending = task(mc, level -> {
							ServerPlayer p = player(level);
							PlayerPosture serverPosture = PlayerPosture.of(p);
							p.setPos(p.getX() + 2, p.getY(), p.getZ() + 1);
							serverPosture.tick();
							float serverDrift = BodyRotation.difference(expected, serverPosture.rotation(1));
							Microvoxel.LOGGER.info("[posture-probe] server no-turn displacement orientationChange={}", serverDrift);
							require(serverDrift < 0.1, "translation rotated the swimmer on the server");
						});
					}
					if (ticks < 18) return;
					require(BodyRotation.difference(stableRotation, posture.rotation(1)) < 0.01, "moving or drifting changed body orientation");
					crawl = true;
					move(Phase.STABLE_DRY, task(mc, level -> player(level).teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, -90, 0)));
				}
				case STABLE_DRY -> {
					if (ticks < 30) return;
					require(posture.crawling() && Math.abs(posture.pitch(1)) < 0.01, "did not level before blocked entry");
					move(Phase.STABLE_BLOCKED_ENTRY, task(mc, level -> player(level).teleportTo(level, base.getX() + 1.5, base.getY() + 1, base.getZ() + 10.5, -90, 27)));
				}
				case STABLE_BLOCKED_ENTRY -> {
					if (ticks == 5) {
						require(posture.crawling() && !posture.diving(), "blocked swim initialization switched the camera to the old crawl attitude");
						Camera camera = mc.gameRenderer.getMainCamera();
						camera.setup(mc.level, mc.player, false, false, 1);
						require(Math.abs(camera.getXRot() - 27) < 0.01, "blocked water entry snapped the view away from its 27 degree aim");
						pending = task(mc, level -> require(PlayerPosture.of(player(level)).crawling(), "server accepted a blocked water entry orientation"));
						Microvoxel.LOGGER.info("[posture-probe] blocked water entry retained viewPitch={} until the torso could fit", camera.getXRot());
					}
					if (ticks == 8) mc.player.turn(0, -27 / 0.15);
					if (ticks < 18) return;
					require(posture.diving(), "valid orientation did not complete the delayed dive entry");
					checkViews(mc, posture);
					move(Phase.FLAT, task(mc, level -> {
						require(PlayerPosture.of(player(level)).diving(), "server did not complete the delayed dive entry");
						player(level).teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, -90, 0);
					}));
				}
				case FLAT -> {
					if (ticks < 30) return;
					require(posture.crawling() && mc.player.getPose() == Pose.SWIMMING, "did not lie down");
					require(Math.abs(mc.player.getBbHeight() - 0.4) < 0.001, "wrong crawl height");
					mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
					shot(mc, "flat");
					move(Phase.TUNNEL, task(mc, level -> require(PlayerPosture.of(player(level)).crawling(), "server did not crawl")));
				}
				case TUNNEL -> {
					if (mc.player.getX() > base.getX() + 5) {
						crawl = false;
						mc.options.keyUp.setDown(false);
						move(Phase.EXIT, null);
					}
				}
				case EXIT -> {
					if (ticks == 12) {
						require(posture.crawling(), "stood up inside the half-block tunnel");
						pending = task(mc, level -> require(PlayerPosture.of(player(level)).crawling(), "server stood in tunnel"));
						Microvoxel.LOGGER.info("[posture-probe] half-block tunnel entered; standing blocked on client and server");
					}
					if (ticks > 12 && !posture.active()) {
						crawl = true;
						move(Phase.RAMP, task(mc, level -> player(level).teleportTo(level, base.getX() + 1.1, base.getY() + 1.5, base.getZ() + 4.5, -90, 0)));
					}
				}
				case RAMP -> {
					// A quarter step per block: sample across the boundary between steps, facing uphill.
					if (ticks < 35) return;
					Microvoxel.LOGGER.info("[posture-probe] uphill bodyPitch={} viewPitch={} local={}", posture.pitch(1), mc.player.getXRot(), mc.player.isLocalPlayer());
					require(posture.pitch(1) < -5, "uphill body did not tilt: " + posture.pitch(1));
					require(mc.player.getXRot() < -5, "uphill camera did not tilt");
					shot(mc, "uphill");
					move(Phase.DOWNHILL, task(mc, level -> {
						require(PlayerPosture.of(player(level)).pitch(1) < -5, "server missed uphill slope");
						player(level).teleportTo(level, base.getX() + 1.1, base.getY() + 1.5, base.getZ() + 4.5, 90, 0);
					}));
				}
				case DOWNHILL -> {
					if (ticks < 35) return;
					require(posture.pitch(1) > 5, "downhill body did not tilt");
					require(mc.player.getXRot() > 5, "downhill camera did not tilt");
					shot(mc, "downhill");
					Microvoxel.LOGGER.info("[posture-probe] uphill/downhill body and camera follow quarter terrain");
					mc.options.setCameraType(CameraType.FIRST_PERSON);
					move(Phase.SMOOTH_UP, task(mc, level -> player(level).teleportTo(level, base.getX() - 1.25, base.getY() + 1, base.getZ() + 4.5, -90, 0)));
				}
				case SMOOTH_UP, SMOOTH_DOWN -> {
					if (ticks < 35) return;
					measureSlope(mc, posture);
					boolean uphill = phase == Phase.SMOOTH_UP;
					if (uphill ? mc.player.getX() > base.getX() + 4.75 : mc.player.getX() < base.getX() - 1.25) {
						require(quarterSteps >= 3 && smoothSamples >= 60, "continuous crawl did not cross enough quarter steps");
						require(maxEyeStep < 0.045, "camera hopped on steps: " + maxEyeStep);
						require(maxPitchStep < 2.5, "slope pitch jumped: " + maxPitchStep);
						Microvoxel.LOGGER.info("[posture-probe] smooth {} samples={} quarterSteps={} maxEyeStep={} maxPitchStep={}", uphill ? "uphill/crest" : "downhill/flat", smoothSamples, quarterSteps, maxEyeStep, maxPitchStep);
						shot(mc, uphill ? "smooth-uphill" : "smooth-downhill");
						if (uphill) {
							move(Phase.SMOOTH_DOWN, task(mc, level -> player(level).teleportTo(level, base.getX() + 4.75, base.getY() + 2, base.getZ() + 4.5, 90, 0)));
						} else {
							move(Phase.DETAIL, task(mc, level -> player(level).teleportTo(level, base.getX(), base.getY() + 1, base.getZ() + 8.5, -90, 0)));
						}
					}
				}
				case DETAIL -> {
					if (ticks < 35) return;
					measureSlope(mc, posture);
					detailPeak = Math.max(detailPeak, previousEye - base.getY() - 1.32);
					detailUp = Math.min(detailUp, posture.pitch(1)); detailDown = Math.max(detailDown, posture.pitch(1));
					if (mc.player.getX() > base.getX() + 4.5) {
						require(detailPeak > 0.08 && detailUp < -5 && detailDown > 5, "quarter-cell relief was flattened away");
						require(maxEyeStep < 0.045 && maxPitchStep < 2.5, "quarter-cell detail caused camera jitter: " + maxEyeStep + "/" + maxPitchStep);
						Microvoxel.LOGGER.info("[posture-probe] quarter-cell detail peak={} uphillPitch={} downhillPitch={} maxEyeStep={} maxPitchStep={}", detailPeak, detailUp, detailDown, maxEyeStep, maxPitchStep);
						crawl = false;
						move(Phase.WATER, task(mc, level -> player(level).teleportTo(level, base.getX() + 1.5, base.getY() + 2.5, base.getZ() - 3.5, -90, 0)));
					}
				}
				case WATER -> {
					mc.options.setCameraType(CameraType.FIRST_PERSON);
					if (ticks == 9) require(mc.player.isUnderWater() && !posture.active(), "submersion alone laid the body down");
					if (ticks >= 10) crawl = true;
					if (ticks == 15) mc.player.setXRot(0);
					if (ticks < 25) return;
					require(posture.diving(), "crawl key did not start a dive under water");
					startX = mc.player.getX();
					move(Phase.BLOCKED, null);
				}
				case BLOCKED -> {
					if (ticks < 85) return;
					require(mc.player.getX() < base.getX() + 5, "unrolled torso passed half-block slot");
					require(mc.player.getX() > startX + 0.5, "swimming input did not move player");
					move(Phase.BACKOFF, null);
				}
				case BACKOFF -> {
					if (ticks < 25) return;
					roll = 1;
					Microvoxel.LOGGER.info("[posture-probe] rotating clear of wall; pitch={} roll={} water={}", posture.pitch(1), posture.roll(1), posture.diving());
					move(Phase.ROLL, null);
				}
				case ROLL -> {
					if (posture.roll(1) >= 85 && posture.roll(1) <= 100) {
						roll = 0;
						require(mc.player.getBoundingBox().getZsize() < 0.5, "rolled torso is too wide for slot");
						move(Phase.SLOT, null);
					}
				}
				case SLOT -> {
					if (ticks == 3) {
						require(Math.abs(mc.gameRenderer.getMainCamera().getUpVector().y()) < 0.2, "first-person camera did not roll");
						shot(mc, "water-roll");
					}
					if (mc.player.getX() > base.getX() + 8.5) {
						Microvoxel.LOGGER.info("[posture-probe] rolled body crossed half-block underwater slot; roll={}", posture.roll(1));
						move(Phase.BODY_WATER, task(mc, level -> {
							require(player(level).getX() > base.getX() + 8, "server did not cross slot");
							player(level).teleportTo(level, base.getX() + 4.5, base.getY() + 7, base.getZ() + 18.5, -90, 0);
							player(level).setAirSupply(player(level).getMaxAirSupply());
						}));
					}
				}
				case BODY_WATER -> {
					if (ticks < 25) return;
					require(posture.diving(), "deep pool did not activate body controls");
					roll = 1; move(Phase.BODY_BANK, null);
				}
				case BODY_BANK -> {
					if (posture.roll(1) >= 89 && posture.roll(1) <= 96) { stopRoll(mc); move(Phase.BODY_MOUSE, null); }
				}
				case BODY_MOUSE -> {
					if (ticks == 3) {
						var before = posture.rotation(1);
						float bank = posture.roll(1);
						mouseRotation = BodyRotation.look(BodyRotation.look(before, posture.yaw(1), 20, 0), posture.yaw(1), 0, 12);
						mc.player.turn(20 / 0.15, 0);
						mc.player.turn(0, 12 / 0.15);
						require(BodyRotation.difference(mouseRotation, posture.rotation(1)) < 0.01, "banked mouse look left the screen axes");
						require(Math.abs(PostureMath.wrap(posture.roll(1) - bank)) < 0.05, "mouse look tilted the horizon: " + posture.roll(1));
						require(BodyRotation.difference(mouseRotation, posture.rotation(0)) < 0.01, "mouse input was delayed by render interpolation");
						checkViews(mc, posture);
						mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
					}
					if (ticks == 7) shot(mc, "body-third-back");
					if (ticks == 8) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
					if (ticks == 12) shot(mc, "body-third-front");
					if (ticks == 15) {
						Quaternionf expected = new Quaternionf(mouseRotation);
						pending = task(mc, level -> require(BodyRotation.difference(expected, PlayerPosture.of(player(level)).rotation(1)) < 0.1, "server lost body mouse orientation"));
						mc.player.turn(0, -12 / 0.15);
						mc.player.turn(-20 / 0.15, 0);
						mc.options.setCameraType(CameraType.FIRST_PERSON);
						move(Phase.BODY_DRIFT, pending);
					}
				}
				case BODY_DRIFT -> {
					if (ticks == 3) { mc.player.setDeltaMovement(Vec3.ZERO); startPosition = mc.player.position(); movementRotation = posture.rotation(1); }
					if (ticks < 18) return;
					require(BodyRotation.difference(movementRotation, posture.rotation(1)) < 0.01, "passive drift rotated the swimmer");
					passiveMovement = mc.player.position().subtract(startPosition);
					Microvoxel.LOGGER.info("[posture-probe] passive water gravity displacement={}", passiveMovement);
					move(Phase.BODY_RISE, null);
				}
				case BODY_RISE, BODY_SINK, BODY_STRAFE, INVERT_RISE, POLE_FORWARD, POLE_RISE -> {
					if (ticks == 3) { mc.player.setDeltaMovement(Vec3.ZERO); startPosition = mc.player.position(); movementRotation = posture.rotation(1); }
					if (ticks < 18) return;
					require(BodyRotation.difference(movementRotation, posture.rotation(1)) < 0.01, "native movement keys rotated the swimmer: " + phase);
					Vec3 displacement = mc.player.position().subtract(startPosition);
					Vec3 thrust = displacement.subtract(passiveMovement);
					var frame = BodyRotation.frame(posture.rotation(1));
					boolean strafe = phase == Phase.BODY_STRAFE;
					boolean forward = phase == Phase.POLE_FORWARD;
					Vec3 axis = vector(strafe ? frame.right() : forward ? frame.forward() : frame.up()).scale(phase == Phase.BODY_SINK ? -1 : 1);
					double directed = thrust.dot(axis);
					require(directed > (strafe ? 0.3 : 0.8), "native key did not thrust in body frame: " + phase + " displacement=" + displacement);
					require(thrust.subtract(axis.scale(directed)).length() < 0.05, "native key added thrust outside its body axis: " + phase + " thrust=" + thrust);
					if (phase == Phase.INVERT_RISE) require(displacement.y < -0.8, "inverted Space did not move down");
					checkViews(mc, posture);
					Microvoxel.LOGGER.info("[posture-probe] body controls phase={} displacement={} thrust={} alongBodyAxis={}", phase, displacement, thrust, directed);
					if (phase == Phase.BODY_RISE) move(Phase.BODY_SINK, null);
					else if (phase == Phase.BODY_SINK) { roll = 1; move(Phase.BODY_FINE_BANK, null); }
					else if (strafe) { roll = 1; move(Phase.BODY_INVERT, null); }
					else if (phase == Phase.INVERT_RISE) move(Phase.BODY_POLE, null);
					else if (forward) move(Phase.POLE_RISE, null);
					else {
						Quaternionf expected = posture.rotation(1);
						move(Phase.RESET, task(mc, level -> {
							require(BodyRotation.difference(expected, PlayerPosture.of(player(level)).rotation(1)) < 0.1, "server lost pole orientation");
							player(level).teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, -90, 0);
						}));
					}
				}
				case BODY_FINE_BANK -> {
					if (posture.roll(1) >= 94 && posture.roll(1) <= 100) { stopRoll(mc); move(Phase.BODY_STRAFE, null); }
				}
				case BODY_INVERT -> {
					if (Math.abs(posture.roll(1)) >= 179) { stopRoll(mc); move(Phase.INVERT_RISE, null); }
				}
				case BODY_POLE -> {
					if (ticks < 3) return;
					mc.player.turn(0, 90 / 0.15);
					require(Math.abs(BodyRotation.frame(posture.rotation(1)).forward().y()) > 0.999, "could not swim vertically");
					var vertical = posture.rotation(1);
					float bank = posture.roll(1);
					mc.player.turn(0, 12 / 0.15);
					require(BodyRotation.difference(vertical, posture.rotation(1)) < 0.01, "mouse pitch passed the pole and flipped the horizon");
					mc.player.turn(30 / 0.15, 0);
					require(BodyRotation.difference(BodyRotation.look(vertical, posture.yaw(1), 30, 0), posture.rotation(1)) < 0.01, "mouse yaw did not turn the vertical swimmer");
					require(Math.abs(PostureMath.wrap(posture.roll(1) - bank)) < 0.5, "mouse yaw at the pole tilted the horizon: " + posture.roll(1));
					checkViews(mc, posture);
					Microvoxel.LOGGER.info("[posture-probe] vertical view stopped at the pole; roll={} unchanged by the mouse and all views aligned", posture.roll(1));
					move(Phase.POLE_FORWARD, null);
				}
				case RESET -> {
					// Released only after the server has compared the swimmer's last orientation.
					crawl = false;
					if (ticks < 30) return;
					require(!posture.active() && mc.player.getPose() == Pose.STANDING, "did not return to standing on land");
					require(posture.roll(1) == 0, "roll leaked onto standing player");
					var standingModel = ((PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(mc.player)).getModel();
					standingModel.setupAnim(mc.player, 0, 0, mc.player.tickCount + 1, 0, mc.player.getViewXRot(1));
					require(Math.abs(standingModel.head.zRot) < 1.0E-6 && Math.abs(standingModel.hat.zRot) < 1.0E-6, "head roll leaked onto standing player");
					Microvoxel.LOGGER.info("[posture-probe] PASS walkEntry=true jumpEntry=true surfaceReentry=true entryStable=true translationStable=true crawl=true tunnel=true slopes=true smooth=true roll=true slot=true bodyMouse=true bodyRise=true inverted=true poles=true thirdPerson=true reset=true");
					phase = Phase.DONE;
					mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false); mc.options.keyLeft.setDown(false);
					mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false); mc.stop();
				}
				case DONE -> { }
			}
		} catch (Throwable failure) {
			Microvoxel.LOGGER.error("[posture-probe] FAIL phase={} position={}", phase, mc.player.position(), failure);
			phase = Phase.DONE;
			mc.stop();
		}
	}

	private static void build(ServerLevel level) {
		for (int x = -3; x <= 13; x++) for (int z = -5; z <= 10; z++) {
			level.setBlockAndUpdate(base.offset(x, 0, z), Blocks.STONE.defaultBlockState());
			for (int y = 1; y <= 6; y++) level.setBlockAndUpdate(base.offset(x, y, z), Blocks.AIR.defaultBlockState());
		}
		for (int x = 3; x <= 8; x++) for (int z = -1; z <= 1; z++) {
			TerrainEdits.set(level, base.offset(x, 1, z), Blocks.STONE.defaultBlockState(), 0xFFFFFFFF00000000L);
		}
		// The flat torso fits beneath this flooded half-block roof, but a 27 degree dive cannot fit.
		for (int x = 0; x <= 2; x++) {
			BlockPos pos = base.offset(x, 1, 10);
			TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), 0xFFFFFFFF00000000L);
			level.setBlockAndUpdate(pos, level.getBlockState(pos).setValue(TerrainCarrierBlock.WATERLOGGED, true));
		}
		for (int x = 0; x <= 5; x++) for (int z = 3; z <= 5; z++) {
			long mask = 0;
			for (int y = 0; y < Math.min(4, x + 1); y++) for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) mask |= 1L << QuarterMask.index(a, y, b);
			TerrainEdits.set(level, base.offset(x, 1, z), Blocks.STONE.defaultBlockState(), mask);
		}
		// One quarter-cell-wide ridge, between ordinary block centres, to verify retained fine relief.
		long ridge = 0;
		for (int z = 0; z < 4; z++) ridge |= 1L << QuarterMask.index(1, 0, z);
		for (int z = 7; z <= 9; z++) TerrainEdits.set(level, base.offset(2, 1, z), Blocks.STONE.defaultBlockState(), ridge);
		for (int x = -2; x <= 12; x++) for (int z = -5; z <= -3; z++) for (int y = 1; y <= 4; y++) {
			level.setBlockAndUpdate(base.offset(x, y, z), Blocks.WATER.defaultBlockState());
		}
		for (int x = -3; x <= 13; x++) for (int y = 1; y <= 4; y++) {
			level.setBlockAndUpdate(base.offset(x, y, -6), Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(base.offset(x, y, -2), Blocks.STONE.defaultBlockState());
		}
		for (int z = -5; z <= -3; z++) for (int y = 1; y <= 4; y++) {
			level.setBlockAndUpdate(base.offset(-3, y, z), Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(base.offset(13, y, z), Blocks.STONE.defaultBlockState());
		}
		long slit = 0;
		for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z : new int[] { 0, 3 }) slit |= 1L << QuarterMask.index(x, y, z);
		for (int x = 5; x <= 7; x++) for (int y = 1; y <= 4; y++) {
			TerrainEdits.set(level, base.offset(x, y, -4), Blocks.STONE.defaultBlockState(), slit);
			var state = level.getBlockState(base.offset(x, y, -4));
			level.setBlockAndUpdate(base.offset(x, y, -4), state.setValue(TerrainCarrierBlock.WATERLOGGED, true));
		}
		// Open deep pool for real native Space/Shift and inverted / vertical camera controls.
		for (int x = -6; x <= 16; x++) for (int z = 12; z <= 25; z++) for (int y = 0; y <= 14; y++) {
			boolean boundary = y == 0 || y <= 12 && (x == -6 || x == 16 || z == 12 || z == 25);
			level.setBlockAndUpdate(base.offset(x, y, z), (boundary ? Blocks.STONE : y <= 12 ? Blocks.WATER : Blocks.AIR).defaultBlockState());
		}
		for (int x = -10; x <= -6; x++) for (int z = 17; z <= 20; z++) {
			level.setBlockAndUpdate(base.offset(x, 12, z), Blocks.STONE.defaultBlockState());
			for (int y = 13; y <= 18; y++) level.setBlockAndUpdate(base.offset(x, y, z), Blocks.AIR.defaultBlockState());
		}
	}

	private static Quaternionf modelRotation(Minecraft mc, float partial) {
		try {
			PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(mc.player);
			var method = PlayerRenderer.class.getDeclaredMethod("setupRotations", AbstractClientPlayer.class, PoseStack.class, float.class, float.class, float.class, float.class);
			method.setAccessible(true);
			PoseStack poses = new PoseStack();
			float yaw = net.minecraft.util.Mth.rotLerp(partial, mc.player.yBodyRotO, mc.player.yBodyRot);
			method.invoke(renderer, mc.player, poses, mc.player.tickCount + partial, yaw, partial, mc.player.getScale());
			return new Quaternionf().setFromNormalized(poses.last().normal());
		} catch (ReflectiveOperationException failure) { throw new AssertionError("could not inspect entry model rotation", failure); }
	}

	private static Vec3 vector(PostureMath.Vector v) { return new Vec3(v.x(), v.y(), v.z()); }
	private static void checkHead(Minecraft mc, PlayerPosture posture, float partial) {
		PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(mc.player);
		var model = renderer.getModel();
		model.setupAnim(mc.player, 0, 0, mc.player.tickCount + partial, 0, mc.player.getViewXRot(partial));
		var local = new Quaternionf().rotationZYX(model.head.zRot, model.head.yRot, model.head.xRot);
		var actual = modelRotation(mc, partial).rotateZ((float) Math.PI).mul(local);
		var expected = BodyRotation.camera(posture.rotation(partial), false).rotateZ((float) Math.PI);
		require(BodyRotation.difference(actual, expected) < 0.01, "transitioning head stopped following the view");
		require(model.hat.xRot == model.head.xRot && model.hat.yRot == model.head.yRot && model.hat.zRot == model.head.zRot, "hat lost head orientation");
	}
	private static void stopRoll(Minecraft mc) {
		roll = 0;
		PlayerPostureControls.ROLL_LEFT.setDown(false); PlayerPostureControls.ROLL_RIGHT.setDown(false);
		require(PlayerPostureControls.submit(mc, crawl, 0), "could not stop roll");
	}
	private static void checkViews(Minecraft mc, PlayerPosture posture) {
		checkHead(mc, posture, 1);
		var frame = BodyRotation.frame(posture.rotation(1));
		require(mc.player.getLookAngle().distanceTo(vector(frame.forward())) < 0.001, "picking direction differs from body forward");
		Camera camera = mc.gameRenderer.getMainCamera();
		for (CameraType type : CameraType.values()) {
			boolean front = type == CameraType.THIRD_PERSON_FRONT;
			camera.setup(mc.level, mc.player, type != CameraType.FIRST_PERSON, front, 1);
			require(new Vec3(camera.getUpVector()).distanceTo(vector(frame.up())) < 0.001, type + " camera lost body up");
			require(new Vec3(camera.getLookVector()).distanceTo(vector(frame.forward()).scale(front ? -1 : 1)) < 0.001, type + " camera lost body forward");
		}
		try {
			PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(mc.player);
			var method = PlayerRenderer.class.getDeclaredMethod("setupRotations", AbstractClientPlayer.class, PoseStack.class, float.class, float.class, float.class, float.class);
			method.setAccessible(true);
			PoseStack poses = new PoseStack();
			method.invoke(renderer, mc.player, poses, (float) mc.player.tickCount, posture.yaw(1), 1F, mc.player.getScale());
			require(new Vec3(new Vector3f(0, 0, 1).mul(poses.last().normal())).distanceTo(vector(frame.up())) < 0.001, "rendered model lost body up");
			require(new Vec3(new Vector3f(0, 1, 0).mul(poses.last().normal())).distanceTo(vector(frame.forward())) < 0.001, "rendered model lost body forward");
		} catch (ReflectiveOperationException failure) { throw new AssertionError("could not inspect player renderer", failure); }
	}

	private static void shot(Minecraft mc, String name) {
		Screenshot.grab(mc.gameDirectory, "posture-" + name + ".png", mc.getMainRenderTarget(), message -> Microvoxel.LOGGER.info("[posture-probe] {}", message.getString()));
	}
	private static void measureSlope(Minecraft mc, PlayerPosture posture) {
		require(posture.crawling(), "crawl stopped on the ramp");
		Camera camera = mc.gameRenderer.getMainCamera();
		camera.setup(mc.level, mc.player, false, false, 0);
		double start = camera.getPosition().y;
		float angle = camera.getXRot();
		camera.setup(mc.level, mc.player, false, false, 1);
		double eye = camera.getPosition().y;
		float pitch = camera.getXRot();
		camera.setup(mc.level, mc.player, false, false, 0.5F);
		require(Math.abs(camera.getPosition().y - (start + eye) / 2) < 0.001, "camera height not interpolated between ticks");
		require(Math.abs(camera.getXRot() - (angle + pitch) / 2) < 0.001, "camera pitch not interpolated between ticks");
		require(mc.player.getEyePosition(0.5F).distanceTo(camera.getPosition()) < 0.001, "picking origin differs from camera on the slope");
		// Actual mouse changes must bypass the slope interpolation, including between game ticks.
		float raw = mc.player.getXRot();
		mc.player.setXRot(raw + 2);
		require(Math.abs(mc.player.getViewXRot(0.5F) - camera.getXRot() - 2) < 0.001, "mouse look was delayed");
		mc.player.setXRot(raw);
		if (smoothSamples++ > 0) {
			maxEyeStep = Math.max(maxEyeStep, Math.abs(eye - previousEye));
			maxPitchStep = Math.max(maxPitchStep, Math.abs(pitch - previousPitch));
			if ((int) Math.floor((mc.player.getY() - base.getY() - 1) * 4 + 0.001)
					!= (int) Math.floor((previousFeet - base.getY() - 1) * 4 + 0.001)) quarterSteps++;
		}
		previousEye = eye; previousPitch = pitch; previousFeet = mc.player.getY();
	}
	private static void move(Phase next, CompletableFuture<?> future) {
		phase = next; ticks = 0; pending = future;
		smoothSamples = quarterSteps = 0; maxEyeStep = maxPitchStep = 0;
	}
	private static CompletableFuture<?> task(Minecraft mc, Consumer<ServerLevel> action) {
		return mc.getSingleplayerServer().submit(() -> { action.accept(mc.getSingleplayerServer().overworld()); return null; });
	}
	private static ServerPlayer player(ServerLevel level) { return level.getServer().getPlayerList().getPlayer(id); }
	private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
