package dev.microvoxel.client;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.sim.rockfall.RockfallSimulation;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Point;
import dev.microvoxel.net.RockfallPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Upload bounded parts once, then change only time/camera uniforms for each instanced draw. */
public final class RockfallRenderer {
	private static final Map<UUID, Event> BATCHES = new LinkedHashMap<>();
	private static ClientLevel world;
	private static int program, vao;
	private static boolean failed;
	private static int viewUniform, projectionUniform, originUniform, ageUniform, spriteUniform;
	private static long draws;
	private static int lastBatchSize;
	private static java.util.function.ToIntFunction<net.minecraft.client.renderer.texture.AbstractTexture> textureId = texture -> {
		//? if >=1.21.5 {
		/*return ((com.mojang.blaze3d.opengl.GlTexture) texture.getTexture()).glId();
		*///?} else {
		return texture.getId();
		//?}
	};
	/** Loaders can unwrap their GPU validation layer before the OpenGL renderer binds the atlas. */
	public static void textureId(java.util.function.ToIntFunction<net.minecraft.client.renderer.texture.AbstractTexture> lookup) {
		textureId = java.util.Objects.requireNonNull(lookup);
	}
	private static final class Event {
		final RockfallPayload header;
		final Batch[] parts;
		int received;
		float end = 20;
		Event(RockfallPayload header) { this.header = header; parts = new Batch[header.partCount()]; }
		boolean complete() { return received == parts.length; }
		boolean accepts(RockfallPayload part) {
			return header.partCount() == part.partCount() && header.startTick() == part.startTick()
					&& header.origin().equals(part.origin()) && header.material() == part.material();
		}
		void close() { for (Batch part : parts) if (part != null) part.close(); }
	}
	private static final class Batch {
		final RockfallPayload payload;
		final boolean[] dust;
		int buffer, texture;
		Batch(RockfallPayload payload) { this.payload = payload; dust = new boolean[payload.tracks().size()]; }
		void close() {
			if (texture != 0) GL11.glDeleteTextures(texture);
			if (buffer != 0) GL15.glDeleteBuffers(buffer);
		}
	}
	private RockfallRenderer() { }
	public static void receive(RockfallPayload payload) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || !mc.level.dimension().location().equals(payload.dimension())) return;
		ensureWorld(mc.level);
		if (payload.tracks().isEmpty()) {
			Event old = BATCHES.remove(payload.id()); if (old != null) old.close(); return;
		}
		Event event = BATCHES.get(payload.id());
		if (event == null) {
			// Bound both event count and total reserved tracks, including incomplete incoming events.
			while (BATCHES.size() >= 8 || BATCHES.values().stream().mapToInt(e -> e.parts.length * RockfallPayload.STONES_PER_PART).sum()
					+ payload.partCount() * RockfallPayload.STONES_PER_PART > 2 * RockfallSimulation.MAX_STONES) {
				var iterator = BATCHES.values().iterator(); iterator.next().close(); iterator.remove();
			}
			event = new Event(payload); BATCHES.put(payload.id(), event);
		}
		if (!event.accepts(payload)) return;
		Batch old = event.parts[payload.partIndex()];
		if (old == null) event.received++; else old.close();
		event.parts[payload.partIndex()] = new Batch(payload);
		if (event.complete()) {
			int count = 0; event.end = 0;
			for (Batch part : event.parts) {
				count += part.dust.length;
				for (var track : part.payload.tracks()) event.end = Math.max(event.end, track.end());
			}
			lastBatchSize = count;
		}
	}
	public static void tick(Minecraft mc) {
		ensureWorld(mc.level);
		if (mc.level == null) return;
		int dustBursts = 0;
		for (Event event : BATCHES.values()) {
			if (!event.complete()) continue;
			for (Batch batch : event.parts) {
				float age = (mc.level.getGameTime() - batch.payload.startTick()) / 20f;
				for (int i = 0; i < batch.dust.length; i++) {
					var track = batch.payload.tracks().get(i);
					if (batch.dust[i] || age < track.end()) continue;
					batch.dust[i] = true;
					// Late viewers do not replay an old impact's dust burst.
					if (age > track.end() + .25f || ++dustBursts > 16) continue;
					Point p = track.points().get(track.points().size() - 1); BlockPos origin = batch.payload.origin();
					for (int j = 0; j < 3; j++) {
						mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, batch.payload.material().defaultBlockState()),
								origin.getX() + p.x(), origin.getY() + p.y() - .09, origin.getZ() + p.z(),
								(mc.level.random.nextDouble() - .5) * .07, .03, (mc.level.random.nextDouble() - .5) * .07);
					}
				}
			}
		}
		var iterator = BATCHES.values().iterator();
		while (iterator.hasNext()) {
			Event event = iterator.next();
			if (mc.level.getGameTime() - event.header.startTick() > (event.end + 1) * 20) { event.close(); iterator.remove(); }
		}
	}
	private static void ensureWorld(ClientLevel level) {
		if (world == level) return;
		BATCHES.values().forEach(Event::close); BATCHES.clear(); world = level;
	}

	public static void render(Camera camera, Matrix4f view, Matrix4f projection, float partial) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || BATCHES.isEmpty() || failed) return;
		RenderSystem.assertOnRenderThread();
		// Raw GL calls preserve all bindings they touch, keeping Minecraft's cached GL state consistent.
		int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), previousVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
		int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), previousBuffer = GL11.glGetInteger(GL31.GL_TEXTURE_BUFFER);
		GL13.glActiveTexture(GL13.GL_TEXTURE0); int previousAtlas = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		GL13.glActiveTexture(GL13.GL_TEXTURE0 + 3); int previousPaths = GL11.glGetInteger(GL31.GL_TEXTURE_BINDING_BUFFER);
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
		boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK); int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			if (program == 0) createProgram(mc);
			GL20.glUseProgram(program); GL30.glBindVertexArray(vao);
			GL11.glEnable(GL11.GL_DEPTH_TEST); GL11.glDepthFunc(GL11.GL_LEQUAL); GL11.glDepthMask(true); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_BLEND);
			GL20.glUniformMatrix4fv(viewUniform, false, view.get(stack.mallocFloat(16)));
			GL20.glUniformMatrix4fv(projectionUniform, false, projection.get(stack.mallocFloat(16)));
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId.applyAsInt(mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS)));
			GL13.glActiveTexture(GL13.GL_TEXTURE0 + 3);
			for (Event event : BATCHES.values()) {
				if (!event.complete()) continue;
				for (Batch batch : event.parts) {
					if (batch.texture == 0) upload(mc, batch);
					GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, batch.texture);
					BlockPos origin = batch.payload.origin(); var eye = camera.getPosition();
					GL20.glUniform3f(originUniform, (float) (origin.getX() - eye.x), (float) (origin.getY() - eye.y), (float) (origin.getZ() - eye.z));
					GL20.glUniform1f(ageUniform, (mc.level.getGameTime() - batch.payload.startTick() + partial) / 20f);
					//? if >=1.21.5 {
/*var sprite = mc.getBlockRenderer().getBlockModel(batch.payload.material().defaultBlockState()).particleIcon();
*///?} else {
var sprite = mc.getBlockRenderer().getBlockModel(batch.payload.material().defaultBlockState()).getParticleIcon();
//?}
					GL20.glUniform4f(spriteUniform, sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
					GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 36, batch.payload.tracks().size()); draws++;
				}
			}
		} catch (IOException | RuntimeException error) {
			failed = true; Microvoxel.LOGGER.error("Could not render GPU rockfall trajectories", error);
		} finally {
			GL20.glUseProgram(previousProgram); GL30.glBindVertexArray(previousVao); GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, previousBuffer);
			GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, previousPaths);
			GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousAtlas); GL13.glActiveTexture(previousActive);
			set(GL11.GL_DEPTH_TEST, depth); set(GL11.GL_CULL_FACE, cull); set(GL11.GL_BLEND, blend); GL11.glDepthMask(depthMask); GL11.glDepthFunc(depthFunc);
		}
	}
	private static void set(int capability, boolean enabled) { if (enabled) GL11.glEnable(capability); else GL11.glDisable(capability); }
	private static void upload(Minecraft mc, Batch batch) {
		int count = batch.payload.tracks().size(), frames = batch.payload.tracks().stream().mapToInt(t -> t.points().size()).sum();
		FloatBuffer data = MemoryUtil.memAllocFloat((count * 2 + frames) * 4);
		try {
			int offset = count * 2;
			for (int i = 0; i < count; i++) {
				var track = batch.payload.tracks().get(i); Point first = track.points().get(0), second = track.points().get(1);
				float launch = first.x() == second.x() && first.y() == second.y() && first.z() == second.z() ? second.time() : 0;
				data.put(offset).put(track.points().size()).put(launch).put(track.end());
				BlockPos pos = batch.payload.origin().offset((int) first.x(), (int) first.y(), (int) first.z());
				int brightness = mc.level.getMaxLocalRawBrightness(pos);
				for (Direction direction : Direction.values()) brightness = Math.max(brightness, mc.level.getMaxLocalRawBrightness(pos.relative(direction)));
				float light = Math.max(.18f, brightness / 15f);
				int stone = batch.payload.partIndex() * RockfallPayload.STONES_PER_PART + i;
				data.put(1.5f + stone % 3).put(2.2f + stone % 5).put(.8f + stone % 4).put(light); offset += track.points().size();
			}
			for (var track : batch.payload.tracks()) for (Point p : track.points()) data.put(p.x()).put(p.y()).put(p.z()).put(p.time());
			data.flip(); batch.buffer = GL15.glGenBuffers(); GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, batch.buffer);
			GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, data, GL15.GL_STATIC_DRAW);
			batch.texture = GL11.glGenTextures(); GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, batch.texture); GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, batch.buffer);
			Microvoxel.LOGGER.debug("Uploaded {} GPU rockfall instances ({} keyframes)", count, frames);
		} finally { MemoryUtil.memFree(data); }
	}
	private static void createProgram(Minecraft mc) throws IOException {
		int vertex = compile(mc, "rockfall.vert", GL20.GL_VERTEX_SHADER), fragment = 0;
		try {
			fragment = compile(mc, "rockfall.frag", GL20.GL_FRAGMENT_SHADER); program = GL20.glCreateProgram();
			GL20.glAttachShader(program, vertex); GL20.glAttachShader(program, fragment); GL20.glLinkProgram(program);
			if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) throw new IllegalStateException(GL20.glGetProgramInfoLog(program));
			vao = GL30.glGenVertexArrays(); GL20.glUseProgram(program);
			GL20.glUniform1i(GL20.glGetUniformLocation(program, "Atlas"), 0); GL20.glUniform1i(GL20.glGetUniformLocation(program, "Paths"), 3);
			viewUniform = GL20.glGetUniformLocation(program, "View"); projectionUniform = GL20.glGetUniformLocation(program, "Projection");
			originUniform = GL20.glGetUniformLocation(program, "Origin"); ageUniform = GL20.glGetUniformLocation(program, "Age"); spriteUniform = GL20.glGetUniformLocation(program, "Sprite");
		} finally { GL20.glDeleteShader(vertex); if (fragment != 0) GL20.glDeleteShader(fragment); }
	}
	private static int compile(Minecraft mc, String file, int type) throws IOException {
		String source;
		try (var stream = mc.getResourceManager().getResourceOrThrow(Microvoxel.id("shaders/" + file)).open()) { source = new String(stream.readAllBytes(), StandardCharsets.UTF_8); }
		int shader = GL20.glCreateShader(type); GL20.glShaderSource(shader, source); GL20.glCompileShader(shader);
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) { String message = GL20.glGetShaderInfoLog(shader); GL20.glDeleteShader(shader); throw new IllegalStateException(message); }
		return shader;
	}
	public static long drawCount() { return draws; }
	public static int lastBatchSize() { return lastBatchSize; }
	public static boolean failed() { return failed; }
}
