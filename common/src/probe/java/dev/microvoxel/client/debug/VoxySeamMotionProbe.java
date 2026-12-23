package dev.microvoxel.client.debug;

import dev.microvoxel.Microvoxel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** Save successive views of an actual seam while the camera moves through sub-block offsets. */
public final class VoxySeamMotionProbe {
	private static int ticks;
	private static double x, y, z;
	private static float yaw, pitch;
	private VoxySeamMotionProbe() {}

	public static void tick(Minecraft minecraft) {
		if (!Boolean.getBoolean("microvoxel.voxySeam.motionTest") || minecraft.player == null) return;
		if (++ticks == 400) {
			x = minecraft.player.getX(); y = minecraft.player.getY(); z = minecraft.player.getZ();
			yaw = minecraft.player.getYRot(); pitch = minecraft.player.getXRot();
		}
		if (ticks < 400 || ticks > 472) return;
		int frame = ticks - 400;
		minecraft.player.setPos(x + 0.25*Math.sin(frame*0.12), y + 0.04*Math.sin(frame*0.07), z + 0.25*Math.cos(frame*0.12));
		minecraft.player.setYRot(yaw + 0.12f*(float)Math.sin(frame*0.08));
		minecraft.player.setXRot(pitch);
		if (frame % 4 == 0 && frame < 64) {
			String name = String.format(java.util.Locale.ROOT,"voxy-seam-motion-%02d.png",frame/4);
			Screenshot.grab(minecraft.gameDirectory,name,minecraft.getMainRenderTarget(),message -> Microvoxel.LOGGER.info("[voxy-seam-motion] {}",message.getString()));
		}
		if (ticks == 472) {
			minecraft.player.setPos(x,y,z); minecraft.player.setYRot(yaw);
			Microvoxel.LOGGER.info("[voxy-seam-motion] CAPTURED frames=16 ticks=72 x={} y={} z={} yaw={} pitch={}",x,y,z,yaw,pitch);
		}
	}
}
