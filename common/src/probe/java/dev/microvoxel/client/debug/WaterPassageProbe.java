package dev.microvoxel.client.debug;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import com.mojang.authlib.GameProfile;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.PlayerPostureControls;
import dev.microvoxel.debug.WaterPassageAudit;
import dev.microvoxel.entity.BodyRotation;
import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.PostureMath;
import dev.microvoxel.worldgen.cave.SubmergedPassage;
import dev.microvoxel.worldgen.water.WaterCaveConnections;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Natural-world audit: rotated collision sweeps, raw views and ordinary swimming input in both directions. */
final class WaterPassageProbe {
	private static CompletableFuture<?> pending;
	private static boolean started, done, swimming, swimSetup;
	private static SubmergedPassage.Plan route;
	private static int[] cameraIndices;
	private static int ticks, shot, swimPoint, swimTicks, swimDirection=1;
	private WaterPassageProbe() { }

	static void tick(Minecraft mc) {
		if(!Boolean.getBoolean("microvoxel.waterPassages.test") || done || mc.player==null || mc.getSingleplayerServer()==null) return;
		mc.options.pauseOnLostFocus=false; mc.options.hideGui=true;
		if(mc.screen!=null) mc.setScreen(null);
		if(mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
		if(pending!=null) { if(!pending.isDone()) return; pending.join(); pending=null; }
		if(swimming) { swim(mc); return; }
		if(!started) { started=true; pending=mc.getSingleplayerServer().submit(()->{ search(mc); return null; }); return; }
		if(ticks==0) {
			int index=cameraIndices==null?(shot==0?0:shot==1?route.sections().size()/3:route.sections().size()*2/3):cameraIndices[shot];
			var s=route.sections().get(index);var p=s.center();var f=s.forward();
			double yaw=Math.toDegrees(Math.atan2(-f.x(),f.z()));
			double pitch=-Math.toDegrees(Math.atan2(f.y(),Math.hypot(f.x(),f.z())));
			pending=mc.getSingleplayerServer().submit(()->{ command(mc,"tp @a "+p.x()+" "+(p.y()-1.62)+" "+p.z()+" "+yaw+" "+pitch); return null; });
		}
		if(++ticks==260) {
			if(!mc.levelRenderer.isSectionCompiled(BlockPos.containing(mc.player.position()))) { ticks=240; return; }
			capture(mc,new String[]{"entrance","bend","inside"}[shot]);
		}
		if(ticks==280) {
			ticks=0;
			if(++shot==3) {
				if(Boolean.getBoolean("microvoxel.waterPassages.viewsOnly")) { done=true;Microvoxel.LOGGER.info("[water-passages] VIEWS PASS screenshots=3 existingAudit=true");mc.stop(); }
				else swimming=true;
			}
		}
	}
	private static void search(Minecraft mc) {
		command(mc,"gamemode spectator @a");command(mc,"effect give @a minecraft:night_vision infinite 0 true");
		command(mc,"gamerule doDaylightCycle false");
		var level=mc.getSingleplayerServer().overworld();
		if(Boolean.getBoolean("microvoxel.waterPassages.viewsOnly")) {
			try {
				var path=mc.gameDirectory.toPath().resolve("water-passages-audit.json");
				var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
				if(json.get("seed").getAsLong()!=level.getSeed())throw new IllegalStateException("Wrong checkpoint seed");
				route=new com.google.gson.Gson().fromJson(json.get("selected"),SubmergedPassage.Plan.class);
				for(int x=((int)Math.floor(route.minX())>>4)-1;x<=((int)Math.floor(route.maxX())>>4)+1;x++)
					for(int z=((int)Math.floor(route.minZ())>>4)-1;z<=((int)Math.floor(route.maxZ())>>4)+1;z++)level.getChunk(x,z);
				audit(level,route);chooseCameras(level);
				json.add("cameraIndices",new com.google.gson.Gson().toJsonTree(cameraIndices));
				java.nio.file.Files.writeString(path,new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json));
				Microvoxel.LOGGER.info("[water-passages] views of previously verified natural world seed={}",level.getSeed());return;
			} catch(java.io.IOException e) { throw new IllegalStateException(e); }
		}
		var connections=new WaterCaveConnections((NoiseBasedChunkGenerator)level.getChunkSource().getGenerator());
		List<SubmergedPassage.Plan> found=new ArrayList<>();
		String[] coord=System.getProperty("microvoxel.waterPassages.center","0,0").split(",");
		int cx=Integer.parseInt(coord[0])>>4,cz=Integer.parseInt(coord[1])>>4;
		long start=System.nanoTime();
		for(int ring=0;ring<=16 && found.isEmpty();ring+=2) {
			for(int dx=-ring;dx<=ring;dx+=2)for(int dz=-ring;dz<=ring;dz+=2) {
				if(ring>0 && Math.abs(dx)!=ring && Math.abs(dz)!=ring)continue;
				found.addAll(connections.plans(level.getChunkSource().randomState(),level,level.getSeed(),level.getSeaLevel(),cx+dx,cz+dz));
			}
			Microvoxel.LOGGER.info("[water-passages] search seed={} radius={} candidates={} seconds={} {}",level.getSeed(),ring,found.size(),(System.nanoTime()-start)/1e9,connections.diagnostics());
		}
		if(found.isEmpty())throw new IllegalStateException("No natural submerged fracture found");
		Comparator<SubmergedPassage.Plan> order=Comparator.comparingDouble(p->p.from().center().subtract(new SubmergedPassage.Point(cx*16,0,cz*16)).length());
		if(Boolean.getBoolean("microvoxel.waterPassages.preferSteep"))order=Comparator.<SubmergedPassage.Plan>comparingDouble(p->-p.sections().stream().mapToDouble(s->Math.abs(s.forward().y())).max().orElse(0)).thenComparing(order);
		found=found.stream().distinct().sorted(order).toList();
		RuntimeException last=null;
		for(var p:found) {
			for(int x=((int)Math.floor(p.minX())>>4)-1;x<=((int)Math.floor(p.maxX())>>4)+1;x++)
				for(int z=((int)Math.floor(p.minZ())>>4)-1;z<=((int)Math.floor(p.maxZ())>>4)+1;z++)level.getChunk(x,z);
			try { audit(level,p); route=p; break; } catch(RuntimeException failure) { last=failure;Microvoxel.LOGGER.warn("[water-passages] rejected after features: {}",failure.getMessage()); }
		}
		if(route==null)throw new IllegalStateException("All natural routes blocked after features",last);
		if(WaterPassageAudit.events().stream().noneMatch(e->e.plan().equals(route)))throw new IllegalStateException("Route was not naturally carved");
		Microvoxel.LOGGER.info("[water-passages] selected seed={} from={} to={} length={} points={} naturalEvents={}",level.getSeed(),route.from().center(),route.to().center(),route.length(),route.sections().size(),WaterPassageAudit.events().size());
		chooseCameras(level);
	}
	private static void chooseCameras(ServerLevel level) {
		var generator=(NoiseBasedChunkGenerator)level.getChunkSource().getGenerator();
		List<Integer> solid=new ArrayList<>();
		for(int i=1;i<route.sections().size()-1;i++) {
			var p=route.sections().get(i).center();
			var before=generator.getBaseColumn((int)Math.floor(p.x()),(int)Math.floor(p.z()),level,level.getChunkSource().randomState()).getBlock((int)Math.floor(p.y()));
			if(!before.isAir() && before.getFluidState().isEmpty())solid.add(i);
		}
		if(solid.isEmpty())throw new IllegalStateException("No newly cut rock for the views");
		cameraIndices=new int[]{Math.max(0,solid.getFirst()-4),solid.get(solid.size()/3),solid.get(solid.size()*2/3)};
		Microvoxel.LOGGER.info("[water-passages] cameras cutRockSamples={} indices={}",solid.size(),java.util.Arrays.toString(cameraIndices));
	}

	private static Quaternionf rotation(SubmergedPassage.Section s,int direction) {
		var r=s.right().scale(direction);var u=s.up();var f=s.forward().scale(direction);
		return new Quaternionf().setFromNormalized(new Matrix3f((float)r.x(),(float)r.y(),(float)r.z(),(float)u.x(),(float)u.y(),(float)u.z(),(float)f.x(),(float)f.y(),(float)f.z())).normalize();
	}
	private static void clearKeys(Minecraft mc) {
		mc.options.keyUp.setDown(false);mc.options.keyDown.setDown(false);mc.options.keyLeft.setDown(false);mc.options.keyRight.setDown(false);
		mc.options.keyJump.setDown(false);mc.options.keyShift.setDown(false);mc.options.keySprint.setDown(false);
		PlayerPostureControls.ROLL_LEFT.setDown(false);PlayerPostureControls.ROLL_RIGHT.setDown(false);
	}
	private static void swim(Minecraft mc) {
		var sections=route.sections();
		if(!swimSetup) {
			clearKeys(mc);swimSetup=true;swimPoint=swimDirection>0?1:sections.size()-2;swimTicks=0;
			var s=swimDirection>0?sections.getFirst():sections.getLast();var p=s.center();
			var angles=BodyRotation.angles(rotation(s,swimDirection),0);
			pending=mc.getSingleplayerServer().submit(()->{
				command(mc,"gamemode survival @a");command(mc,"effect give @a minecraft:water_breathing infinite 0 true");
				command(mc,"tp @a "+p.x()+" "+(p.y()-s.body().y()/2)+" "+p.z()+" "+angles.yaw()+" "+angles.pitch());return null;
			});return;
		}
		var posture=PlayerPosture.of(mc.player);
		// Being under water no longer lays the body down, so the swimmer asks for it as a player would with the crawl key.
		if(++swimTicks>=5 && !posture.diving() && !PlayerPostureControls.submit(mc,true,0))throw new IllegalStateException("Posture channel unavailable");
		if(swimTicks<20)return;
		if(!posture.diving())throw new IllegalStateException("Real player did not dive at "+mc.player.position());
		if(!mc.level.noCollision(mc.player,mc.player.getBoundingBox().deflate(1e-5)))throw new IllegalStateException("Real player penetrated rock");
		var center=mc.player.getBoundingBox().getCenter();
		var target=sections.get(swimPoint);
		Vec3 delta=new Vec3(target.center().x(),target.center().y(),target.center().z()).subtract(center);
		if(delta.length()<.28) {
			swimPoint+=swimDirection;
			if(swimPoint<0 || swimPoint>=sections.size()) {
				clearKeys(mc);
				Microvoxel.LOGGER.info("[water-passages] real-input PASS direction={} ticks={} end={} diving={} height={}",swimDirection,swimTicks,center,posture.diving(),mc.player.getBbHeight());
				if(swimDirection>0) { swimDirection=-1;swimSetup=false;return; }
				finish(mc);return;
			}
			target=sections.get(swimPoint);delta=new Vec3(target.center().x(),target.center().y(),target.center().z()).subtract(center);
		}
		// Steer as the mouse does: yaw about the world's vertical, pitch within the poles, roll only on the roll keys.
		var now=BodyRotation.angles(posture.rotation(1),posture.yaw(1));
		var want=BodyRotation.angles(rotation(target,swimDirection),now.yaw());
		float yawError=PostureMath.wrap(want.yaw()-now.yaw()),pitchError=want.pitch()-now.pitch(),roll=PostureMath.wrap(want.roll()-now.roll());
		double bank=Math.toRadians(now.roll()),c=Math.cos(bank),sn=Math.sin(bank);
		float yaw=(float)(yawError*c+pitchError*sn),pitch=(float)(pitchError*c-yawError*sn);
		posture.turn((float)Math.clamp(yaw,-4,4),(float)Math.clamp(pitch,-4,4));
		PlayerPostureControls.ROLL_RIGHT.setDown(roll>3);PlayerPostureControls.ROLL_LEFT.setDown(roll<-3);
		var frame=BodyRotation.frame(posture.rotation(1));
		double forward=dot(delta,frame.forward()),right=dot(delta,frame.right()),up=dot(delta,frame.up());
		mc.options.keyUp.setDown(forward>.04);mc.options.keyDown.setDown(forward<-.12);
		mc.options.keyLeft.setDown(right>.06);mc.options.keyRight.setDown(right<-.06);
		mc.options.keyJump.setDown(up>.035);mc.options.keyShift.setDown(up<-.035);mc.options.keySprint.setDown(true);
		if(swimTicks%100==0)Microvoxel.LOGGER.info("[water-passages] real-input progress direction={} point={} center={} error={} yaw={} pitch={} roll={}",swimDirection,swimPoint,center,delta,posture.yaw(1),posture.pitch(1),posture.roll(1));
		if(swimDirection>0 && swimPoint>=sections.size()/2 && shot==3) { shot=4;capture(mc,"swimming"); }
		if(swimTicks>2400)throw new IllegalStateException("Real-input swim timed out at "+center+" point="+swimPoint);
	}
	private static double dot(Vec3 v,dev.microvoxel.entity.PostureMath.Vector a) { return v.x*a.x()+v.y*a.y()+v.z*a.z(); }
	private static void finish(Minecraft mc) {
		try {
			var paths=WaterPassageAudit.events().stream().map(WaterCaveConnections.Event::plan).distinct().toList();
			String json=new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(java.util.Map.of("seed",mc.getSingleplayerServer().overworld().getSeed(),"selected",route,"naturalRoutes",paths,"cameraIndices",cameraIndices));
			java.nio.file.Files.writeString(mc.gameDirectory.toPath().resolve("water-passages-audit.json"),json);
		} catch(java.io.IOException e) { throw new IllegalStateException(e); }
		done=true;Microvoxel.LOGGER.info("[water-passages] PASS natural=true water=true rotatedBody=true forward=true reverse=true realInput=true screenshots=4");mc.stop();
	}
	private static AABB box(SubmergedPassage.Point p,dev.microvoxel.entity.PostureMath.Size s) {
		return new AABB(p.x()-s.x()/2,p.y()-s.y()/2,p.z()-s.z()/2,p.x()+s.x()/2,p.y()+s.y()/2,p.z()+s.z()/2);
	}
	private static final class CollisionBody extends Player {
		private dev.microvoxel.entity.PostureMath.Size testedSize;
		CollisionBody(ServerLevel level,BlockPos p) { super(level,p,0,new GameProfile(new UUID(0,0x57a7),"PassageAudit")); }
		@Override public boolean isSpectator() { return false; }
		@Override public boolean isCreative() { return false; }
		@Override protected AABB makeBoundingBox() {
			if(testedSize==null)return super.makeBoundingBox();
			return new AABB(getX()-testedSize.x()/2,getY(),getZ()-testedSize.z()/2,getX()+testedSize.x()/2,getY()+testedSize.y(),getZ()+testedSize.z()/2);
		}
	}
	private static void audit(ServerLevel level,SubmergedPassage.Plan plan) {
		CollisionBody body=new CollisionBody(level,BlockPos.containing(plan.from().center().x(),plan.from().center().y(),plan.from().center().z()));
		int blocked=0,moves=0;
		try {
			body.setPose(Pose.SWIMMING);body.refreshDimensions();
			for(int direction:new int[]{1,-1}) {
				var list=new ArrayList<>(plan.sections());if(direction<0)java.util.Collections.reverse(list);
				var initial=list.getFirst();var c=initial.center();var size=initial.body();
				body.testedSize=size;body.setPos(c.x(),c.y()-size.y()/2,c.z());body.setBoundingBox(box(c,size));
				for(int i=1;i<list.size();i++) {
					var a=list.get(i-1);var b=list.get(i);int count=(int)Math.ceil(b.center().subtract(a.center()).length()/.10);
					for(int step=1;step<=count;step++) {
						double t=step/(double)count;var q=rotation(a,direction).slerp(rotation(b,direction),(float)t);
						var nextSize=dev.microvoxel.entity.PostureMath.size(BodyRotation.frame(q));
						var now=body.getBoundingBox().getCenter();
						body.testedSize=nextSize;
						// Rotation changes the actual torso envelope before the swept move.
						body.setPos(now.x,now.y-nextSize.y()/2,now.z);
						body.setBoundingBox(new AABB(now.x-nextSize.x()/2,now.y-nextSize.y()/2,now.z-nextSize.z()/2,now.x+nextSize.x()/2,now.y+nextSize.y()/2,now.z+nextSize.z()/2));
						if(!level.noCollision(body,body.getBoundingBox().deflate(1e-6)))throw new IllegalStateException("Rotation blocked at "+now);
						var target=a.center().scale(1-t).add(b.center().scale(t));
						body.move(MoverType.SELF,new Vec3(target.x()-now.x,target.y()-now.y,target.z()-now.z));moves++;
						var actual=body.getBoundingBox().getCenter();
						if(actual.distanceTo(new Vec3(target.x(),target.y(),target.z()))>.01 || !level.noCollision(body,body.getBoundingBox().deflate(1e-6))) {
							var intended=box(target,nextSize);
							for(var at:BlockPos.betweenClosed(BlockPos.containing(intended.minX,intended.minY,intended.minZ),BlockPos.containing(intended.maxX,intended.maxY,intended.maxZ))) {
								var state=level.getBlockState(at);
								if(state.getCollisionShape(level,at).isEmpty())continue;
								Microvoxel.LOGGER.warn("[water-passages] obstruction at={} state={} mask={}",at,state,Long.toUnsignedString(dev.microvoxel.terrain.storage.TerrainStorage.mask(level.getChunkAt(at),at.getX(),at.getY(),at.getZ()),16));
							}
							throw new IllegalStateException("Rotated swimmer stuck at "+actual+" target="+target+" size="+nextSize);
						}
						if(!level.getFluidState(BlockPos.containing(actual)).is(FluidTags.WATER))throw new IllegalStateException("Dry gap");
						if(!level.noCollision(body,new AABB(actual.x-.3,actual.y-nextSize.y()/2,actual.z-.3,actual.x+.3,actual.y-nextSize.y()/2+1.8,actual.z+.3)))blocked++;
					}
				}
			}
			Microvoxel.LOGGER.info("[water-passages] movement PASS moves={} standingBlockedSamples={} rotatedBody=true",moves,blocked);
		} finally { body.discard(); }
	}
	private static void capture(Minecraft mc,String view) { Screenshot.grab(mc.gameDirectory,"water-passage-"+view+".png",mc.getMainRenderTarget(),m->Microvoxel.LOGGER.info("[water-passages] {}",m.getString())); }
	private static void command(Minecraft mc,String command) { var server=mc.getSingleplayerServer();server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),command); }
}
