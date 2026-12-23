package dev.microvoxel.client;

import java.util.function.Predicate;
import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.PlayerPostureAccess;
import dev.microvoxel.net.PostureInputPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

/** Loader-neutral remappable controls with local prediction and a server input heartbeat. */
public final class PlayerPostureControls {
//? if >=1.21.9 {
/*private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(dev.microvoxel.Microvoxel.id("movement"));
*///?} else {
private static final String CATEGORY = "key.categories.microvoxel.movement";
//?}
	public static final KeyMapping CRAWL = new KeyMapping("key.microvoxel.crawl", GLFW.GLFW_KEY_C, CATEGORY);
	public static final KeyMapping ROLL_LEFT = new KeyMapping("key.microvoxel.roll_left", GLFW.GLFW_KEY_Z, CATEGORY);
	public static final KeyMapping ROLL_RIGHT = new KeyMapping("key.microvoxel.roll_right", GLFW.GLFW_KEY_X, CATEGORY);
	private static Predicate<PostureInputPayload> sender;
	private static LocalPlayer previousPlayer;
	private static boolean lastCrawl;
	private static int lastRoll, ticks;

	private PlayerPostureControls() { }
	public static void install(Predicate<PostureInputPayload> transport) { sender = transport; }

	/** Also used by the development probe to exercise the real client-to-server transport. */
	public static boolean submit(Minecraft minecraft, boolean crawl, int roll) {
		if (minecraft.player == null || sender == null || !sender.test(payload(minecraft.player, crawl, roll))) return false;
		PlayerPosture.of(minecraft.player).input(crawl, roll);
		lastCrawl = crawl; lastRoll = roll; ticks = 0;
		return true;
	}

	private static PostureInputPayload payload(LocalPlayer player, boolean crawl, int roll) {
		PlayerPosture posture = PlayerPosture.of(player);
		var q = posture.rotation(1);
		return new PostureInputPayload(crawl, posture.diving(), roll, posture.rise(), q.x(), q.y(), q.z(), q.w());
	}

	public static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null) {
			previousPlayer = null;
			while (CRAWL.consumeClick()) { }
			return;
		}
		boolean fresh = player != previousPlayer;
		if (fresh) { previousPlayer = player; ticks = 0; lastRoll = 0; lastCrawl = false; }
		PlayerPostureAccess access = (PlayerPostureAccess) player;
		boolean crawl = access.microvoxel$crawlRequested();
		boolean controls = minecraft.screen == null && PlayerPosture.eligible(player);
		while (CRAWL.consumeClick()) if (controls) crawl = !crawl;
		int roll = controls && PlayerPosture.of(player).diving() ? (ROLL_RIGHT.isDown() ? 1 : 0) - (ROLL_LEFT.isDown() ? 1 : 0) : 0;
		if (!PlayerPosture.eligible(player)) crawl = false;
		PostureInputPayload input = payload(player, crawl, roll);
		if (sender != null && (fresh || PlayerPosture.of(player).diving() || crawl != lastCrawl || roll != lastRoll || ++ticks >= 10)) {
			if (sender.test(input)) {
				lastCrawl = crawl; lastRoll = roll; ticks = 0;
				PlayerPosture.of(player).input(crawl, roll);
			}
		} else if (sender != null) PlayerPosture.of(player).input(crawl, roll);
	}
}
