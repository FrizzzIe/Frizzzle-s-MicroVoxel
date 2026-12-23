package dev.microvoxel.client.debug;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeMap;

import com.google.gson.GsonBuilder;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.levelgen.Heightmap;

/** Opt-in counts in completed natural terrain; never included in release jars. */
final class CliffSurfaceAudit {
	static void write(Minecraft minecraft, int centerX, int centerZ) {
		try {
			var level = minecraft.getSingleplayerServer().overworld();
			int radius = 48, low = level.getSeaLevel() - 8;
			var volume = new TreeMap<String, Long>();
			var caps = new TreeMap<String, Integer>();
			var shapes = MessageDigest.getInstance("SHA-256");
			var bytes = ByteBuffer.allocate(20);
			var pos = new BlockPos.MutableBlockPos();
			for (int cx = (centerX-radius)>>4; cx <= (centerX+radius-1)>>4; cx++)
				for (int cz = (centerZ-radius)>>4; cz <= (centerZ+radius-1)>>4; cz++) level.getChunk(cx,cz);
			for (int x = centerX-radius; x < centerX+radius; x++) for (int z = centerZ-radius; z < centerZ+radius; z++) {
				var chunk = level.getChunk(x>>4,z>>4);
				int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15);
				boolean cap = false;
				for (int y=top;y>=low;y--) {
					var state=chunk.getBlockState(pos.set(x,y,z));
					var base=state.getBlock() instanceof TerrainCarrierBlock b ? b.base() : state.getBlock();
					if (!OctantBlocks.isGround(base.defaultBlockState())) continue;
					long mask=state.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk,x,y,z) : QuarterMask.FULL;
					if (mask==0) throw new IllegalStateException("Missing terrain shape at "+pos);
					String name=BuiltInRegistries.BLOCK.getKey(base).toString();
					volume.merge(name,(long)Long.bitCount(mask),Long::sum);
					if(!cap) { caps.merge(name,1,Integer::sum);cap=true; }
					bytes.clear();bytes.putInt(x).putInt(y).putInt(z).putLong(mask);shapes.update(bytes.array());
				}
			}
			var data = new TreeMap<String,Object>();
			data.put("seed",level.getSeed());data.put("center",new int[]{centerX,centerZ});data.put("radius",radius);
			data.put("lowY",low);data.put("quarterVolume",volume);data.put("columnCaps",caps);
			data.put("groundShapeSha256",HexFormat.of().formatHex(shapes.digest()));
			Files.writeString(minecraft.gameDirectory.toPath().resolve("cliff-surface-audit.json"),new GsonBuilder().setPrettyPrinting().create().toJson(data));
			Microvoxel.LOGGER.info("[cliff-surface] PASS seed={} caps={} shapeHash={}",level.getSeed(),caps,data.get("groundShapeSha256"));
		} catch(Exception error) { throw new IllegalStateException("Surface audit failed",error); }
	}
}
