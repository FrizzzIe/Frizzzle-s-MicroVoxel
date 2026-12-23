package dev.microvoxel.client.debug;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.compat.VoxyNativeDepth;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL45C.*;

/** Read the actual Voxy boundary shaders' GPU depth against an independent ray/box intersection. */
public final class VoxyBoundaryProbe {
	private static boolean done;
	private static int runtimeTicks;
	private VoxyBoundaryProbe() {}

	public static void tick(Minecraft minecraft) {
		if (!Boolean.getBoolean("microvoxel.voxyBoundary.test") || minecraft.level == null) return;
		if (done) {
			if (++runtimeTicks == 220) {
				try {
					var captured = VoxyNativeDepth.class.getDeclaredField("captures"); captured.setAccessible(true);
					var bound = VoxyNativeDepth.class.getDeclaredField("bindings"); bound.setAccessible(true);
					if (captured.getInt(null)<50 || bound.getInt(null)<50) throw new AssertionError("Live Voxy native-depth bindings did not run");
					Microvoxel.LOGGER.info("[voxy-boundary-probe] RUNTIME PASS nativeDepthCaptures={} guardedBoundaryDraws={}",captured.getInt(null),bound.getInt(null));
				} catch (ReflectiveOperationException error) { throw new AssertionError(error); }
			}
			return;
		}
		done = true;
		try { check(); }
		catch (ReflectiveOperationException | java.io.IOException error) { throw new AssertionError("Voxy boundary API", error); }
	}

	private static void check() throws ReflectiveOperationException, java.io.IOException {
		Class<?> loader = Class.forName("me.cortex.voxy.client.core.gl.shader.ShaderLoader");
		Method parse = loader.getMethod("parse", String.class);
		String previous = System.getProperty("microvoxel.voxyBoundaryOverlap");
		String[] original, fixed;
		try {
			System.setProperty("microvoxel.voxyBoundaryOverlap", "false");
			original = sources(parse);
			System.setProperty("microvoxel.voxyBoundaryOverlap", "true");
			fixed = sources(parse);
		} finally {
			if (previous == null) System.clearProperty("microvoxel.voxyBoundaryOverlap");
			else System.setProperty("microvoxel.voxyBoundaryOverlap", previous);
			sources(parse);
		}
		if (!fixed[1].contains("planeDistance")) throw new AssertionError("Voxy shader integration did not apply");
		String[] previousOverlap = {fixed[0], Files.readString(Path.of(System.getProperty("microvoxel.voxyBoundary.previousShader")))};
		int oldDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), oldRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
		int oldProgram = glGetInteger(GL_CURRENT_PROGRAM), oldVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
		int oldUbo = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0), oldSsbo = glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING, 1);
		int oldDepth = glGetInteger(GL_DEPTH_FUNC), oldFront = glGetInteger(GL_FRONT_FACE);
		int oldActive = glGetInteger(GL_ACTIVE_TEXTURE); glActiveTexture(GL_TEXTURE0);
		int oldTexture = glGetInteger(GL_TEXTURE_BINDING_2D), oldSampler = glGetIntegeri(GL_SAMPLER_BINDING, 0);
		glActiveTexture(oldActive);
		boolean oldDepthTest = glIsEnabled(GL_DEPTH_TEST), oldCull = glIsEnabled(GL_CULL_FACE), oldBlend = glIsEnabled(GL_BLEND);
		boolean oldDepthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
		int[] oldViewport = new int[4]; glGetIntegerv(GL_VIEWPORT, oldViewport);
		int framebuffer = glCreateFramebuffers(), texture = glCreateTextures(GL_TEXTURE_2D), nativeTexture = glCreateTextures(GL_TEXTURE_2D);
		int vao = glCreateVertexArrays(), indices = glCreateBuffers(), ubo = glCreateBuffers(), ssbo = glCreateBuffers();
		int baseline = 0, patched = 0, overlap = 0, checks = 0, baselineHoles = 0, overlapConflicts = 0, guarded = 0;
		try {
			glTextureStorage2D(texture, 1, GL_DEPTH_COMPONENT24, 16, 16);
			// Different native resolution and projection exercise the conversion used by Iris/TAAU.
			glTextureStorage2D(nativeTexture, 1, GL_DEPTH_COMPONENT32F, 8, 8);
			glTextureParameteri(nativeTexture, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
			glTextureParameteri(nativeTexture, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
			glNamedFramebufferTexture(framebuffer, GL_DEPTH_ATTACHMENT, texture, 0);
			glNamedFramebufferDrawBuffer(framebuffer, GL_NONE); glNamedFramebufferReadBuffer(framebuffer, GL_NONE);
			if (glCheckNamedFramebufferStatus(framebuffer, GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) throw new AssertionError("Boundary depth framebuffer");
			// Exactly Voxy's cube index format: x bit 0, z bit 1, y bit 2, CCW exterior faces.
			byte[] cube = {0,4,6,0,6,2, 1,3,7,1,7,5, 0,2,3,0,3,1, 4,5,7,4,7,6, 0,1,5,0,5,4, 2,6,7,2,7,3};
			var indexData = BufferUtils.createByteBuffer(cube.length*2);
			for (int base : new int[] {0,8}) for (int triangle = 0; triangle < cube.length; triangle += 3) {
				indexData.put((byte) (cube[triangle]+base)).put((byte) (cube[triangle+2]+base)).put((byte) (cube[triangle+1]+base));
			}
			indexData.flip();
			glNamedBufferData(indices, indexData, GL_STATIC_DRAW); glVertexArrayElementBuffer(vao, indices);
			baseline = program(original); patched = program(fixed); overlap = program(previousOverlap);
			glBindFramebuffer(GL_FRAMEBUFFER, framebuffer); glViewport(0, 0, 16, 16); glBindVertexArray(vao);
			glEnable(GL_DEPTH_TEST); glEnable(GL_CULL_FACE); glDisable(GL_BLEND); glDepthMask(true);
			glDepthFunc(GL_GREATER); glFrontFace(GL_CW);
			glBindBufferBase(GL_UNIFORM_BUFFER, 0, ubo); glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, ssbo);
			glBindTextureUnit(0, nativeTexture); glBindSampler(0, 0);
			for (int[] baseCamera : new int[][] {{8,8,24}, {8,8,32}, {8,8,96}, {24,8,32}, {32,8,24}, {8,32,24}}) {
				for (boolean adjacent : new boolean[] {false, true}) {
				for (int frame = 0; frame < 8; frame++) {
					float[] camera = {baseCamera[0] + 0.12f*(float)Math.sin(frame), baseCamera[1] + 0.08f*(float)Math.cos(frame), baseCamera[2] + frame*0.04f};
					float jitterX = ((frame*3)%8 - 3.5f)/128, jitterY = ((frame*5)%8 - 3.5f)/128;
					Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 1, 0.05f, 1000);
					Matrix4f nativeProjection = new Matrix4f().perspective((float) Math.toRadians(70), 1, 0.1f, 512);
					Matrix4f view = new Matrix4f().lookAt(0, 0, 0, 8-camera[0], 8-camera[1], 8-camera[2], 0, 1, 0);
					Matrix4f matrix = new Matrix4f(projection).mul(view), nativeMatrix = new Matrix4f(nativeProjection).mul(view);
					Vector3f fraction = new Vector3f(camera[0]-(float)Math.floor(camera[0]), camera[1]-(float)Math.floor(camera[1]), camera[2]-(float)Math.floor(camera[2]));
					var data = BufferUtils.createByteBuffer(128);
					new Matrix4f(matrix).translate(-fraction.x,-fraction.y,-fraction.z).get(data.asFloatBuffer());
					for (int axis = 0; axis < 3; axis++) {
						data.putInt(64 + 4*axis, (int)Math.floor(camera[axis]));
						data.putFloat(80 + 4*axis, fraction.get(axis));
					}
					data.putFloat(92, 128); glNamedBufferData(ubo, data, GL_STREAM_DRAW);
					var positions = BufferUtils.createIntBuffer(adjacent ? 4 : 2);
					put(positions, SectionPos.asLong(0,0,0)); if (adjacent) put(positions, SectionPos.asLong(0,0,1));
					positions.flip(); glNamedBufferData(ssbo, positions, GL_STREAM_DRAW);
					Vector3f ray = new Vector3f(0.0625f-jitterX, 0.0625f-jitterY, 1).mulProject(new Matrix4f(matrix).invert()).normalize();
					float expected = -1, notch = -1, farExit = -1, notchNative = -1, backgroundNative = -1;
					for (int z = 0; z <= (adjacent ? 1 : 0); z++) {
						float enter = Float.NEGATIVE_INFINITY, exit = Float.POSITIVE_INFINITY; int exitAxis = -1;
						for (int axis = 0; axis < 3; axis++) {
							float min = (axis == 2 ? z*16 : 0)-camera[axis], max = min+16;
							float a = min/ray.get(axis), b = max/ray.get(axis);
							enter = Math.max(enter, Math.min(a,b));
							if (Math.max(a,b) < exit) { exit = Math.max(a,b); exitAxis = axis; }
						}
						if (exit < Math.max(enter, 0)) continue;
						expected = Math.max(expected, depth(matrix, ray, exit-1/Math.abs(ray.get(exitAxis))));
						notch = Math.max(notch, depth(matrix, ray, exit-0.75f/Math.abs(ray.get(exitAxis))));
						farExit = Math.max(farExit, depth(matrix, ray, exit));
						notchNative = Math.max(notchNative, depth(nativeMatrix, ray, exit-0.75f/Math.abs(ray.get(exitAxis))));
						backgroundNative = Math.max(backgroundNative, depth(nativeMatrix, ray, exit+4/Math.abs(ray.get(exitAxis))));
					}
					for (int shader : new int[] {baseline, patched, overlap}) { glUseProgram(shader); glUniform2f(30,jitterX,jitterY); }
					glUseProgram(patched);
					glUniformMatrix4fv(20,false,new Matrix4f(projection).mul(new Matrix4f(nativeProjection).invert()).get(new float[16]));
					glUniform2i(24,16,16); glUniform1i(25,1);
					glClearTexImage(nativeTexture,0,GL_DEPTH_COMPONENT,GL_FLOAT,new float[] {1});
					float old = draw(baseline, adjacent ? 2 : 1), actual = draw(patched, adjacent ? 2 : 1);
					if (expected < 0 || Math.abs(actual-expected) > 0.000002f) throw new AssertionError("GPU boundary differs from box oracle: " + actual + " / " + expected);
					if (actual >= notch) throw new AssertionError("Quarter recess remains hidden by LOD mask");
					if (old > notch) baselineHoles++;
					if (draw(overlap,adjacent ? 2 : 1) < notch) overlapConflicts++;
					// Native surface rounding varies with motion; every variant must retain the near owner.
					for (float perturbation : new float[] {-1f/16777215,0,1f/16777215}) {
						glClearTexImage(nativeTexture,0,GL_DEPTH_COMPONENT,GL_FLOAT,new float[] {notchNative+perturbation});
						float protectedDepth = draw(patched,adjacent ? 2 : 1);
						if (protectedDepth < farExit-0.0000002f || protectedDepth <= notch+0.0000001f) throw new AssertionError("Near/LOD overlap owner changes under motion or depth rounding");
						guarded++;
					}
					// A background behind the section must not suppress filling its empty recess.
					glClearTexImage(nativeTexture,0,GL_DEPTH_COMPONENT,GL_FLOAT,new float[] {backgroundNative});
					if (Math.abs(draw(patched,adjacent ? 2 : 1)-expected)>0.000002f) throw new AssertionError("Background incorrectly prevents seam filling");
					glUseProgram(patched); glUniform1i(25,0);
					float fallback = draw(patched,adjacent ? 2 : 1);
					if (fallback<farExit-0.0000002f || fallback<=notch) throw new AssertionError("Missing native depth must keep overlap closed: "+fallback+" / "+farExit);
					checks++;
				}
				}
			}
			if (baselineHoles != checks) throw new AssertionError("Missing-face baseline did not reproduce in all cases: " + baselineHoles);
			if (overlapConflicts != checks) throw new AssertionError("Previous overlap conflict did not reproduce");
			Microvoxel.LOGGER.info("[voxy-boundary-probe] PASS gpuCases={} baselineHidden={} fixedVisible={} previousOverlapConflicts={} nearOwnerChecks={} movingCamera=true taaFrames=8 projectionConversion=true renderScale=true", checks, baselineHoles, checks, overlapConflicts, guarded);
		} finally {
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, oldDraw); glBindFramebuffer(GL_READ_FRAMEBUFFER, oldRead);
			glViewport(oldViewport[0],oldViewport[1],oldViewport[2],oldViewport[3]); glBindVertexArray(oldVao); glUseProgram(oldProgram);
			glBindBufferBase(GL_UNIFORM_BUFFER,0,oldUbo); glBindBufferBase(GL_SHADER_STORAGE_BUFFER,1,oldSsbo);
			glBindTextureUnit(0,oldTexture); glBindSampler(0,oldSampler); glActiveTexture(oldActive);
			glDepthFunc(oldDepth); glFrontFace(oldFront); glDepthMask(oldDepthMask);
			set(GL_DEPTH_TEST,oldDepthTest); set(GL_CULL_FACE,oldCull); set(GL_BLEND,oldBlend);
			if (baseline != 0) glDeleteProgram(baseline); if (patched != 0) glDeleteProgram(patched);
			if (overlap != 0) glDeleteProgram(overlap);
			glDeleteFramebuffers(framebuffer); glDeleteTextures(texture); glDeleteTextures(nativeTexture); glDeleteVertexArrays(vao);
			glDeleteBuffers(indices); glDeleteBuffers(ubo); glDeleteBuffers(ssbo);
		}
	}

	private static void put(java.nio.IntBuffer buffer, long pos) { buffer.put((int) pos).put((int) (pos >>> 32)); }
	private static void set(int capability, boolean enabled) { if (enabled) glEnable(capability); else glDisable(capability); }
	private static String[] sources(Method parse) throws ReflectiveOperationException {
		return new String[] {(String) parse.invoke(null,"voxy:chunkoutline/outline.vsh"), (String) parse.invoke(null,"voxy:chunkoutline/outline.fsh")};
	}
	private static float depth(Matrix4f matrix, Vector3f ray, float distance) {
		Vector4f clip = matrix.transform(new Vector4f(ray.x*distance,ray.y*distance,ray.z*distance,1));
		return clip.z/clip.w*0.5f+0.5f;
	}
	private static float draw(int program, int count) {
		glClearNamedFramebufferfv(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), GL_DEPTH, 0, new float[] {0});
		glUseProgram(program); glDrawElements(GL_TRIANGLES, count*36, GL_UNSIGNED_BYTE, 0);
		var result = BufferUtils.createFloatBuffer(1); glReadPixels(8,8,1,1,GL_DEPTH_COMPONENT,GL_FLOAT,result); return result.get(0);
	}
	private static int program(String[] source) {
		int program = glCreateProgram();
		for (int stage = 0; stage < 2; stage++) {
			int shader = glCreateShader(stage == 0 ? GL_VERTEX_SHADER : GL_FRAGMENT_SHADER);
			String text = source[stage];
			if (stage == 0) text = text.replace("#version 460 core", "#version 460 core\n#define TAA")
					+ "\nlayout(location=30) uniform vec2 microvoxelProbeJitter;\nvec2 getTAA(){return microvoxelProbeJitter;}\n";
			glShaderSource(shader,text); glCompileShader(shader);
			if (glGetShaderi(shader,GL_COMPILE_STATUS) != GL_TRUE) throw new AssertionError(glGetShaderInfoLog(shader));
			glAttachShader(program,shader); glDeleteShader(shader);
		}
		glLinkProgram(program); if (glGetProgrami(program,GL_LINK_STATUS) != GL_TRUE) throw new AssertionError(glGetProgramInfoLog(program));
		return program;
	}
}
