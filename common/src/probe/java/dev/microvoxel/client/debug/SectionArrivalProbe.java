package dev.microvoxel.client.debug;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.storage.TerrainSection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * When each section of a world that is come into was given to Sodium and when it was first drawn, to tell
 * whether the ground that is seen waits behind the sections under it.
 * <p>
 * {@code gradlew :neoforge:runClient -PmicrovoxelSectionArrival -PmicrovoxelClientTestName=<name> [-PmicrovoxelWorld=<save name>]}
 * with Sodium among the mods of that directory. It is looked at once a tick, so that the times are to the
 * twentieth of a second, and the game is left when nothing has been built for a while. What is found is put
 * in {@code section-arrival.csv} and {@code section-arrival-ticks.csv} of the game's directory.
 * <p>
 * With {@code -PmicrovoxelSectionArrivalPlace=<x,z,yaw,pitch>} nothing is looked at: the player is stood on the
 * ground there and the game is left, for the world to be come into at that place the next time.
 */
public final class SectionArrivalProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.sectionArrival");
	/** The game is left when nothing has been built for this long, or after {@link #LONGEST} at the most. */
	private static final long QUIET = Long.getLong("microvoxel.sectionArrival.quiet", 10_000), SOONEST = 20_000,
			LONGEST = Long.getLong("microvoxel.sectionArrival.longest", 180_000);
	private static final String PLACE = System.getProperty("microvoxel.sectionArrival.place");
	private static int placing, placed, settled;
	private static final Map<Long, Seen> SECTIONS = new LinkedHashMap<>();
	private static final List<String> TICKS = new ArrayList<>();
	private static long start, last;
	private static boolean done;
	private static Field manager, sections;
	private static Method renderer, built, meshSize, visibleFrame, submittedFrame, position;

	private SectionArrivalProbe() {
	}

	private static final class Seen {
		final long added;
		long built = -1, mesh;
		int carriers, lowest, highest, visible, submitted;
		boolean air;

		Seen(long added) {
			this.added = added;
		}
	}

	public static void tick(Minecraft minecraft) {
		if (!ENABLED || done) {
			return;
		}
		ClientLevel level = minecraft.level;
		if (level == null || minecraft.player == null) {
			return;
		}
		if (PLACE != null) {
			place(minecraft);
			return;
		}
		long now = System.nanoTime() / 1_000_000;
		if (start == 0) {
			start = last = now;
			minecraft.options.pauseOnLostFocus = false;
			Microvoxel.LOGGER.info("[section-arrival] in the world at {}, {} chunks of view", minecraft.player.position(),
					minecraft.options.getEffectiveRenderDistance());
		}
		if (minecraft.screen != null) {
			// A menu, which the game is given when its window is not the one in front, would stop the server.
			minecraft.setScreen(null);
		}
		long at = now - start;
		int total = 0, drawn = 0;
		try {
			for (Object section : sections()) {
				total++;
				SectionPos pos = (SectionPos) position.invoke(section);
				Seen seen = SECTIONS.get(pos.asLong());
				if (seen == null) {
					SECTIONS.put(pos.asLong(), seen = new Seen(at));
					describe(level, pos, seen);
					last = now;
				}
				if ((boolean) built.invoke(section)) {
					drawn++;
					if (seen.built < 0) {
						seen.built = at;
						if (!seen.air) {
							last = now;
						}
					}
				}
				seen.mesh = (long) meshSize.invoke(section);
				seen.visible = (int) visibleFrame.invoke(section);
				seen.submitted = (int) submittedFrame.invoke(section);
			}
		} catch (ReflectiveOperationException error) {
			throw new AssertionError("Unsupported Sodium section API", error);
		}
		TICKS.add(at + "," + level.getChunkSource().getLoadedChunksCount() + "," + total + "," + drawn + "," + minecraft.getFps());
		if (at > SOONEST && now - last > QUIET || at > LONGEST) {
			done = true;
			write(minecraft, at);
			minecraft.stop();
		}
	}

	private static void place(Minecraft minecraft) {
		IntegratedServer server = minecraft.getSingleplayerServer();
		if (server == null) {
			return;
		}
		if (minecraft.screen != null) {
			minecraft.setScreen(null);
		}
		String[] fields = PLACE.split(",");
		if (placing == 0) {
			minecraft.options.pauseOnLostFocus = false;
			for (String command : List.of("gamemode creative @a", "time set noon", "weather clear", "gamerule doDaylightCycle false",
					"gamerule doWeatherCycle false", "tp @a " + fields[0] + " 250 " + fields[1])) {
				run(server, command);
			}
		} else if (placing == 200) {
			// The height of the ground is not known before the chunk is there.
			run(server, "execute as @a at @s positioned over motion_blocking run tp @s ~ ~1 ~ " + fields[2] + " " + fields[3]);
		} else if (placing >= 300) {
			// Left when all that is to be seen from there has been made, which is when no more chunks come.
			int chunks = minecraft.level.getChunkSource().getLoadedChunksCount();
			if (chunks != placed) {
				placed = chunks;
				settled = placing;
			}
			if (placing - settled >= 300 || placing >= 24_000) {
				Microvoxel.LOGGER.info("[section-arrival] placed at {} with {} chunks after {} ticks", minecraft.player.position(), chunks, placing);
				done = true;
				minecraft.stop();
			}
		}
		placing++;
	}

	private static void run(IntegratedServer server, String command) {
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
	}

	private static void describe(ClientLevel level, SectionPos pos, Seen seen) {
		LevelChunk chunk = level.getChunkSource().getChunk(pos.x(), pos.z(), false);
		if (chunk == null) {
			return;
		}
		int index = chunk.getSectionIndexFromSectionY(pos.y());
		if (index < 0 || index >= chunk.getSectionsCount()) {
			return;
		}
		LevelChunkSection section = chunk.getSection(index);
		seen.air = section.hasOnlyAir();
		seen.carriers = ((TerrainSection) section).microvoxel$snapshot().size();
		seen.lowest = Integer.MAX_VALUE;
		seen.highest = Integer.MIN_VALUE;
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				int height = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
				seen.lowest = Math.min(seen.lowest, height);
				seen.highest = Math.max(seen.highest, height);
			}
		}
	}

	private static Collection<?> sections() throws ReflectiveOperationException {
		if (renderer == null) {
			Class<?> world = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
			Class<?> section = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSection");
			manager = world.getDeclaredField("renderSectionManager");
			manager.setAccessible(true);
			sections = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager").getDeclaredField("sectionByPosition");
			sections.setAccessible(true);
			built = section.getMethod("isBuilt");
			meshSize = section.getMethod("getLastMeshResultSize");
			visibleFrame = section.getMethod("getLastVisibleFrame");
			submittedFrame = section.getMethod("getLastSubmittedFrame");
			position = section.getMethod("getPosition");
			renderer = world.getMethod("instanceNullable");
		}
		Object world = renderer.invoke(null);
		Object held = world == null ? null : manager.get(world);
		return held == null ? List.of() : ((Map<?, ?>) sections.get(held)).values();
	}

	private static void write(Minecraft minecraft, long at) {
		Vec3 eye = minecraft.player.getEyePosition();
		try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(minecraft.gameDirectory.toPath().resolve("section-arrival.csv")))) {
			out.println("# eye " + eye.x + " " + eye.y + " " + eye.z + " yaw " + minecraft.player.getYRot() + " pitch " + minecraft.player.getXRot()
					+ " view " + minecraft.options.getEffectiveRenderDistance() + " ended " + at);
			out.println("x,y,z,added,built,air,carriers,lowest,highest,mesh,visible,submitted");
			for (Map.Entry<Long, Seen> entry : SECTIONS.entrySet()) {
				long pos = entry.getKey();
				Seen seen = entry.getValue();
				out.println(SectionPos.x(pos) + "," + SectionPos.y(pos) + "," + SectionPos.z(pos) + "," + seen.added + "," + seen.built + ","
						+ (seen.air ? 1 : 0) + "," + seen.carriers + "," + seen.lowest + "," + seen.highest + "," + seen.mesh + "," + seen.visible + ","
						+ seen.submitted);
			}
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(minecraft.gameDirectory.toPath().resolve("section-arrival-ticks.csv")))) {
			out.println("at,chunks,sections,built,fps");
			TICKS.forEach(out::println);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		Microvoxel.LOGGER.info("[section-arrival] {} sections written after {} ms", SECTIONS.size(), at);
	}
}
