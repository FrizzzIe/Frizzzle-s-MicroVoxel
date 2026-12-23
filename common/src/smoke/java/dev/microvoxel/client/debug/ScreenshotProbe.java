package dev.microvoxel.client.debug;

import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;

/** Exercises the real client, resource bake, chunk renderer and third person player renderer. */
public final class ScreenshotProbe {
 private static int ticks, loaded;
 private static boolean finished, rockfallSent;
 private static volatile boolean serverPosture;
 private static long firstRockfallDraw;
 public static void onClientTick(Minecraft minecraft) {
  if (!Boolean.getBoolean("microvoxel.smoke") || finished) return;
  minecraft.options.pauseOnLostFocus = false;
  if (++ticks > 3000) { fail(minecraft, new AssertionError("Client smoke timed out: loaded=" + loaded + " serverPosture=" + serverPosture)); return; }
  if (minecraft.level == null || minecraft.player == null) return;
  if (minecraft.screen != null || minecraft.isPaused()) return;
  minecraft.options.setCameraType(CameraType.THIRD_PERSON_BACK);
  try {
   ++loaded;
   if (loaded == 10) {
    var id = minecraft.player.getId();
    var uuid = minecraft.player.getUUID();
    var server = minecraft.getSingleplayerServer();
    server.execute(() -> {
     var player = server.getPlayerList().getPlayers().stream().filter(candidate -> candidate.getId() == id).findFirst().orElse(null);
     if (player != null) {
      System.out.println("MICROVOXEL_SMOKE_PLAYER entity=" + id + " clientUUID=" + uuid + " serverUUID=" + player.getUUID());
      player.teleportTo(1.5, dev.microvoxel.MinecraftAccess.maxYExclusive(player.level()) - 8 + 0.75, 1.5);
     } else throw new AssertionError("Integrated server contains the logged-in client entity " + id);
    });
   }
   if (loaded == 40 && !dev.microvoxel.client.PlayerPostureControls.submit(minecraft, true, 0)) throw new AssertionError("Posture input transport available");
   if (loaded >= 60 && loaded % 10 == 0 && !serverPosture) {
    var id = minecraft.player.getId();
    var server = minecraft.getSingleplayerServer();
    server.execute(() -> {
     var player = server.getPlayerList().getPlayers().stream().filter(candidate -> candidate.getId() == id).findFirst().orElse(null);
     serverPosture |= player != null && dev.microvoxel.entity.PlayerPosture.of(player).crawling();
     if (!serverPosture && player != null) System.out.println("MICROVOXEL_POSTURE_OBSERVE requested="
       + ((dev.microvoxel.entity.PlayerPostureAccess) player).microvoxel$crawlRequested()
       + " active=" + dev.microvoxel.entity.PlayerPosture.of(player).active()
       + " diving=" + dev.microvoxel.entity.PlayerPosture.of(player).diving()
       + " eligible=" + dev.microvoxel.entity.PlayerPosture.eligible(player)
       + " pos=" + player.position());
    });
   }
   if (loaded >= 80 && serverPosture && !rockfallSent) {
    rockfallSent = true;
    if (!dev.microvoxel.entity.PlayerPosture.of(minecraft.player).crawling()) throw new AssertionError("Client enters crawling posture");
    firstRockfallDraw = dev.microvoxel.client.RockfallRenderer.drawCount();
    var id = minecraft.player.getId();
    var server = minecraft.getSingleplayerServer();
    server.execute(() -> {
     var player = server.getPlayerList().getPlayers().stream().filter(candidate -> candidate.getId() == id).findFirst().orElse(null);
     if (player != null) {
      Cell source = new Cell(0, 8, 0), target = new Cell(8, 0, 0);
      var track = new Track(source, target, java.util.List.of(source.center(0), target.center(10)));
      var level = dev.microvoxel.MinecraftAccess.serverLevel(player);
      dev.microvoxel.net.TerrainNetworking.send(player, new dev.microvoxel.net.RockfallPayload(java.util.UUID.randomUUID(),
        level.dimension().location(), player.blockPosition().above(3), level.getGameTime(), Blocks.STONE, java.util.List.of(track)));
     }
    });
    var pos = minecraft.player.blockPosition().above();
    dev.microvoxel.client.ImpactDebris.receive(minecraft.level, new dev.microvoxel.sim.impact.BrokenPieces(
     net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.world.phys.Vec3.ZERO,
     java.util.List.of(new dev.microvoxel.sim.impact.BrokenPieces.Piece(pos, Blocks.STONE.defaultBlockState(), 15L))));
   }
   if (loaded < 180) return;
   if (dev.microvoxel.client.RockfallRenderer.failed()) throw new AssertionError("Networked rockfall reaches the GPU renderer");
   if (!serverPosture || dev.microvoxel.client.RockfallRenderer.drawCount() <= firstRockfallDraw) return;
   dev.microvoxel.client.PlayerPostureControls.submit(minecraft, false, 0);
   var fixture = new net.minecraft.core.BlockPos(1, dev.microvoxel.MinecraftAccess.maxYExclusive(minecraft.level) - 8, 1);
   if (!minecraft.level.hasChunkAt(fixture)) return;
   if (dev.microvoxel.terrain.storage.TerrainStorage.mask(minecraft.level, fixture) != (QuarterMask.FULL >>> 16)) throw new AssertionError("Client receives saved chunk geometry");
   var chunk = minecraft.level.getChunk(0, 0);
   //? if >=1.21.6 {
   /*var constructor = net.minecraft.client.renderer.chunk.SectionCopy.class.getDeclaredConstructor(net.minecraft.world.level.chunk.LevelChunk.class, int.class);
   constructor.setAccessible(true);
   var snapshot = constructor.newInstance(chunk, chunk.getSectionIndex(fixture.getY()));
   *///?} else {
   var constructor = net.minecraft.client.renderer.chunk.RenderChunk.class.getDeclaredConstructor(net.minecraft.world.level.chunk.LevelChunk.class);
   constructor.setAccessible(true);
   var snapshot = constructor.newInstance(chunk);
   //?}
   if (((dev.microvoxel.terrain.storage.TerrainView) (Object) snapshot).microvoxel$mask(fixture) != (QuarterMask.FULL >>> 16)) throw new AssertionError("Render snapshot preserves chunk geometry");
   var state = OctantBlocks.carrierOf(Blocks.STONE).defaultBlockState();
   var baked = minecraft.getBlockRenderer().getBlockModel(state);
   if (!(baked instanceof SidecarModelAccess access)) throw new AssertionError("Terrain model registered");
   var model = access.microvoxel$models().model(QuarterMask.FULL >>> 16, 0, 0);
   int count = model.getQuads(state, null, RandomSource.create(42)).size();
   for (Direction side : Direction.values()) count += model.getQuads(state, side, RandomSource.create(42)).size();
   if (count == 0) throw new AssertionError("Partial terrain baked into quads");
   System.out.println("MICROVOXEL_CLIENT_SMOKE_PASS quads=" + count + " rockfallDraws=" + (dev.microvoxel.client.RockfallRenderer.drawCount() - firstRockfallDraw));
   finished = true;
   minecraft.stop();
  } catch (Throwable failure) { fail(minecraft, failure); }
 }
 private static void fail(Minecraft minecraft, Throwable failure) {
  failure.printStackTrace();
  System.out.println("MICROVOXEL_CLIENT_SMOKE_FAIL");
  finished = true;
  minecraft.stop();
 }
}
