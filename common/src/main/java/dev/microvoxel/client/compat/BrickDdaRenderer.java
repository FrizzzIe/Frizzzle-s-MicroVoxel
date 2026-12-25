package dev.microvoxel.client.compat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.model.BrickSectionData;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL43;
import org.lwjgl.opengl.GL45;
import org.lwjgl.system.MemoryUtil;

/**
 * OpenGL 4.3 Tight-AABB Brick DDA pass rendered immediately after Sodium's opaque terrain passes.
 *
 * <p>Uses {@code layout(depth_greater) out float gl_FragDepth} for all normal front-facing brick hulls so hardware
 * Early-Z culling rejects occluded bricks before running any DDA instructions. For the rare frame where the camera
 * eye sits inside a brick block, draws that single section's back faces with a non-conservative-depth shader variant.
 */
public final class BrickDdaRenderer {
	private static final int MAX_COMMANDS = 256 * BrickSectionData.SLICES;
	private static final String VERTEX_RESOURCE = "/assets/microvoxel/shaders/brick_dda.vsh";
	private static final String FRAGMENT_RESOURCE = "/assets/microvoxel/shaders/brick_dda.fsh";

	private static Program frontProgram;
	private static Program insideProgram;
	private static boolean compileAttempted;
	private static boolean compileFailed;
	private static boolean firstDrawChecked;

	private static int sharedEboId;
	private static int sharedEboQuadCapacity;

	private static IntBuffer cmdCounts;
	private static PointerBuffer cmdIndices;
	private static IntBuffer cmdBaseVertices;
	private static FloatBuffer matScratch;
	private static FloatBuffer fogColorScratch;
	private static float[] dirShadeScratch;

	private BrickDdaRenderer() {}

	/**
	 * Renders all visible Brick DDA regions right before Sodium unbinds its active terrain shader pass, preserving
	 * every OpenGL binding so Sodium's {@code GlStateTracker} and downstream mods (Voxy, Veil, Nano XeSS) see zero
	 * unexpected state mutations.
	 */
	public static void render(ChunkRenderMatrices matrices, ChunkRenderListIterable renderLists,
			CameraTransform camera, boolean useBlockFaceCulling) {
		if (!BrickDdaSupport.active() || BrickRegionStorage.globalActiveRegions() == 0) {
			return;
		}
		if (!ensureInitialized()) {
			return;
		}
		int paletteSsbo = BrickMaterialPalette.ensureUploaded();
		if (paletteSsbo == 0) {
			return;
		}

		// Snapshot full OpenGL state (including buffers cached by Sodium's GlStateTracker) before touching anything.
		int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
		int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
		int prevArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
		int prevCopyWriteBuffer = GL11.glGetInteger(GL31.GL_COPY_WRITE_BUFFER);
		int prevSsboGeneric = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);

		int prevSsbo0 = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, 0);
		long prevSsbo0Start = prevSsbo0 != 0 ? GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_START, 0) : 0L;
		long prevSsbo0Size = prevSsbo0 != 0 ? GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, 0) : 0L;
		int prevSsbo1 = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, 1);
		long prevSsbo1Start = prevSsbo1 != 0 ? GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_START, 1) : 0L;
		long prevSsbo1Size = prevSsbo1 != 0 ? GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, 1) : 0L;

		int prevActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		int prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		int prevSampler0 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
		GL13.glActiveTexture(GL13.GL_TEXTURE1);
		int prevTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		int prevSampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);

		boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
		boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
		boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
		boolean prevStencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
		boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
		int prevCullMode = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
		int prevFrontFace = GL11.glGetInteger(GL11.GL_FRONT_FACE);

		int blockTexId = prevTex0;
		int lightTexId = prevTex1;
		//? if >=1.21.5 {
		/*// Sodium's DefaultShaderInterface.setupState() bound block atlas & lightmap to units 0 and 1.
		*///?} else {
		int rsBlock = RenderSystem.getShaderTexture(0);
		int rsLight = RenderSystem.getShaderTexture(2);
		if (rsBlock != 0) blockTexId = rsBlock;
		if (rsLight != 0) lightTexId = rsLight;
		//?}

		boolean fogEnabled = false;
		int fogShape = 0;
		float fogStart = 0.0f;
		float fogEnd = 10000.0f;
		fogColorScratch.clear();
		fogColorScratch.put(0.0f).put(0.0f).put(0.0f).put(0.0f).flip();
		//? if >=1.21.2 {
		/*// Fog uniforms moved to FogParameters / UBO in 1.21.2+.
		*///?} else {
		float[] fogCol = RenderSystem.getShaderFogColor();
		float fStart = RenderSystem.getShaderFogStart();
		float fEnd = RenderSystem.getShaderFogEnd();
		if (fogCol != null && fogCol.length >= 4 && Float.isFinite(fStart) && Float.isFinite(fEnd)
				&& fEnd > fStart && fEnd < 1.0e20f && fogCol[3] > 0.0f) {
			fogColorScratch.clear();
			fogColorScratch.put(fogCol[0]).put(fogCol[1]).put(fogCol[2]).put(fogCol[3]).flip();
			fogStart = fStart;
			fogEnd = fEnd;
			fogShape = RenderSystem.getShaderFogShape().getIndex();
			fogEnabled = true;
		}
		//?}

		int zeroToOneDepth = (GL.getCapabilities().OpenGL45
				&& GL11.glGetInteger(GL45.GL_CLIP_DEPTH_MODE) == GL45.GL_ZERO_TO_ONE) ? 1 : 0;

		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) {
			for (Direction d : Direction.values()) {
				dirShadeScratch[d.get3DDataValue()] = level.getShade(d, true);
			}
		} else {
			dirShadeScratch[0] = 0.5f;
			dirShadeScratch[1] = 1.0f;
			dirShadeScratch[2] = 0.8f;
			dirShadeScratch[3] = 0.8f;
			dirShadeScratch[4] = 0.6f;
			dirShadeScratch[5] = 0.6f;
		}

		int camChunkX = camera.intX >> 4;
		int camChunkY = camera.intY >> 4;
		int camChunkZ = camera.intZ >> 4;
		int camLocalBx = camera.intX & 15;
		int camLocalBy = camera.intY & 15;
		int camLocalBz = camera.intZ & 15;

		BrickRegionStorage insideStorage = null;
		RenderRegion insideRegion = null;
		int insideSection = -1;
		boolean drewAny = false;

		if (!firstDrawChecked) {
			while (GL11.glGetError() != GL11.GL_NO_ERROR) {
				// Drain any pre-existing GL error from earlier render stages before validating our own draw pass.
			}
		}

		try {
			if (blockTexId == 0 || lightTexId == 0) {
				return;
			}

			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, blockTexId);
			GL33.glBindSampler(0, 0);
			GL13.glActiveTexture(GL13.GL_TEXTURE1);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, lightTexId);
			GL33.glBindSampler(1, 0);

			GL11.glEnable(GL11.GL_DEPTH_TEST);
			GL11.glDepthFunc(GL11.GL_LEQUAL);
			GL11.glDepthMask(true);
			GL11.glDisable(GL11.GL_BLEND);
			GL11.glDisable(GL11.GL_STENCIL_TEST);
			GL11.glEnable(GL11.GL_CULL_FACE);
			GL11.glCullFace(GL11.GL_BACK);
			GL11.glFrontFace(GL11.GL_CCW);

			GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, paletteSsbo);
			bindProgram(frontProgram, matrices, zeroToOneDepth, fogEnabled, fogShape, fogStart, fogEnd);

			Iterator<ChunkRenderList> it = renderLists.iterator(false);
			while (it.hasNext()) {
				ChunkRenderList list = it.next();
				RenderRegion region = list.getRegion();
				BrickRegionStorage storage = ((BrickRenderRegion) region).microvoxel$brickStorage();
				if (storage == null || storage.isEmpty()) {
					continue;
				}
				ByteIterator sections = list.sectionsWithGeometryIterator(false);
				if (sections == null) {
					continue;
				}

				if (!storage.ensureUploaded(sharedEboId)) {
					continue;
				}

				cmdCounts.clear();
				cmdIndices.clear();
				cmdBaseVertices.clear();
				int cmdCount = 0;
				int maxCmdQuads = 0;
				int regionChunkX = region.getChunkX();
				int regionChunkY = region.getChunkY();
				int regionChunkZ = region.getChunkZ();

				while (sections.hasNext()) {
					int section = sections.nextByteAsInt();
					int sliceMask = storage.sliceMask(section);
					if (sliceMask == 0) {
						continue;
					}
					int chunkX = regionChunkX + LocalSectionIndex.unpackX(section);
					int chunkY = regionChunkY + LocalSectionIndex.unpackY(section);
					int chunkZ = regionChunkZ + LocalSectionIndex.unpackZ(section);

					if (chunkX == camChunkX && chunkY == camChunkY && chunkZ == camChunkZ
							&& storage.hasBrickAt(section, camLocalBx, camLocalBy, camLocalBz)) {
						insideStorage = storage;
						insideRegion = region;
						insideSection = section;
					}

					int visibleFaces = useBlockFaceCulling
							? DefaultChunkRenderer.getVisibleFaces(camera.intX, camera.intY, camera.intZ, chunkX, chunkY, chunkZ)
							: ModelQuadFacing.ALL;
					int activeSlices = sliceMask & visibleFaces;
					if (activeSlices == 0) {
						continue;
					}

					// Coalesce contiguous active slices into minimal MultiDraw commands
					int runStart = 0;
					int runVerts = 0;
					for (int slice = 0; slice < BrickSectionData.SLICES; slice++) {
						if ((activeSlices & (1 << slice)) == 0) {
							continue;
						}
						int sStart = storage.sliceStart(section, slice);
						int sCount = storage.sliceCount(section, slice);
						if (sCount == 0) {
							continue;
						}
						if (runVerts > 0 && runStart + runVerts == sStart) {
							runVerts += sCount;
						} else {
							if (runVerts > 0 && cmdCount < MAX_COMMANDS) {
								int runQuads = runVerts >>> 2;
								if (runQuads > maxCmdQuads) maxCmdQuads = runQuads;
								cmdCounts.put(cmdCount, runQuads * 6);
								cmdIndices.put(cmdCount, 0L);
								cmdBaseVertices.put(cmdCount, runStart);
								cmdCount++;
							}
							runStart = sStart;
							runVerts = sCount;
						}
					}
					if (runVerts > 0 && cmdCount < MAX_COMMANDS) {
						int runQuads = runVerts >>> 2;
						if (runQuads > maxCmdQuads) maxCmdQuads = runQuads;
						cmdCounts.put(cmdCount, runQuads * 6);
						cmdIndices.put(cmdCount, 0L);
						cmdBaseVertices.put(cmdCount, runStart);
						cmdCount++;
					}
				}

				if (cmdCount == 0) {
					continue;
				}
				// Ensure shared quad index buffer covers the full coalesced run across all sections in the region!
				int requiredQuads = Math.max(storage.totalQuads(), maxCmdQuads);
				if (requiredQuads > sharedEboQuadCapacity) {
					ensureSharedEboCapacity(requiredQuads);
					if (!storage.ensureUploaded(sharedEboId)) {
						continue;
					}
				}

				setRegionOffset(frontProgram, region, camera);
				GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, storage.ssboId());
				GL30.glBindVertexArray(storage.vaoId());
				cmdCounts.position(0).limit(cmdCount);
				cmdIndices.position(0).limit(cmdCount);
				cmdBaseVertices.position(0).limit(cmdCount);
				GL32.glMultiDrawElementsBaseVertex(GL11.GL_TRIANGLES, cmdCounts, GL11.GL_UNSIGNED_INT, cmdIndices, cmdBaseVertices);
				drewAny = true;
			}

			// Rare camera-inside-brick pass: draw back faces of the single camera section without depth_greater
			if (insideStorage != null && insideRegion != null && insideSection >= 0) {
				int secVerts = insideStorage.sectionCount(insideSection);
				int insideQuads = secVerts >>> 2;
				if (insideQuads > 0) {
					if (insideQuads > sharedEboQuadCapacity) {
						ensureSharedEboCapacity(insideQuads);
						insideStorage.ensureUploaded(sharedEboId);
					}
					bindProgram(insideProgram, matrices, zeroToOneDepth, fogEnabled, fogShape, fogStart, fogEnd);
					setRegionOffset(insideProgram, insideRegion, camera);
					GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, insideStorage.ssboId());
					GL30.glBindVertexArray(insideStorage.vaoId());
					GL11.glCullFace(GL11.GL_FRONT);
					GL32.glDrawElementsBaseVertex(GL11.GL_TRIANGLES, insideQuads * 6,
							GL11.GL_UNSIGNED_INT, 0L, insideStorage.sectionStart(insideSection));
					GL11.glCullFace(GL11.GL_BACK);
					drewAny = true;
				}
			}

			if (drewAny && !firstDrawChecked) {
				int err = GL11.glGetError();
				firstDrawChecked = true;
				if (err != GL11.GL_NO_ERROR) {
					BrickDdaSupport.disableOnError("OpenGL error 0x" + Integer.toHexString(err) + " on first draw");
				} else {
					Microvoxel.LOGGER.info("Microvoxel Brick DDA first draw succeeded cleanly (zeroToOneDepth={}, sharedEboQuads={})",
							zeroToOneDepth, sharedEboQuadCapacity);
				}
			}
		} finally {
			// Restore VAO before generic buffer bindings so neither prevVao's EBO nor Sodium's GlStateTracker is disturbed.
			GL30.glBindVertexArray(prevVao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArrayBuffer);
			GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, prevCopyWriteBuffer);

			restoreIndexedSsbo(0, prevSsbo0, prevSsbo0Start, prevSsbo0Size);
			restoreIndexedSsbo(1, prevSsbo1, prevSsbo1Start, prevSsbo1Size);
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, prevSsboGeneric);

			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0);
			GL33.glBindSampler(0, prevSampler0);
			GL13.glActiveTexture(GL13.GL_TEXTURE1);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex1);
			GL33.glBindSampler(1, prevSampler1);
			GL13.glActiveTexture(prevActiveTex);

			GL11.glFrontFace(prevFrontFace);
			GL11.glCullFace(prevCullMode);
			setCap(GL11.GL_CULL_FACE, prevCull);
			setCap(GL11.GL_STENCIL_TEST, prevStencil);
			setCap(GL11.GL_BLEND, prevBlend);
			GL11.glDepthMask(prevDepthMask);
			GL11.glDepthFunc(prevDepthFunc);
			setCap(GL11.GL_DEPTH_TEST, prevDepthTest);

			GL20.glUseProgram(prevProgram);
		}
	}

	private static void restoreIndexedSsbo(int index, int buffer, long start, long size) {
		if (buffer != 0 && size > 0L) {
			GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, index, buffer, start, size);
		} else {
			GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, buffer);
		}
	}

	private static void setCap(int cap, boolean enabled) {
		if (enabled) {
			GL11.glEnable(cap);
		} else {
			GL11.glDisable(cap);
		}
	}

	private static void bindProgram(Program prog, ChunkRenderMatrices matrices, int zeroToOneDepth,
			boolean fogEnabled, int fogShape, float fogStart, float fogEnd) {
		GL20.glUseProgram(prog.id);
		matScratch.clear();
		matrices.projection().get(matScratch);
		GL20.glUniformMatrix4fv(prog.uProjection, false, matScratch);
		matScratch.clear();
		matrices.modelView().get(matScratch);
		GL20.glUniformMatrix4fv(prog.uModelView, false, matScratch);
		GL20.glUniform1i(prog.uBlockTex, 0);
		GL20.glUniform1i(prog.uLightTex, 1);
		GL20.glUniform1fv(prog.uDirShade, dirShadeScratch);
		GL20.glUniform1i(prog.uZeroToOneDepth, zeroToOneDepth);
		GL20.glUniform1i(prog.uFogEnabled, fogEnabled ? 1 : 0);
		GL20.glUniform1i(prog.uFogShape, fogShape);
		GL20.glUniform4fv(prog.uFogColor, fogColorScratch);
		GL20.glUniform1f(prog.uFogStart, fogStart);
		GL20.glUniform1f(prog.uFogEnd, fogEnd);
	}

	private static void setRegionOffset(Program prog, RenderRegion region, CameraTransform camera) {
		float ox = (float) (region.getOriginX() - camera.intX) - camera.fracX;
		float oy = (float) (region.getOriginY() - camera.intY) - camera.fracY;
		float oz = (float) (region.getOriginZ() - camera.intZ) - camera.fracZ;
		GL20.glUniform3f(prog.uRegionOffset, ox, oy, oz);
	}

	private static boolean ensureInitialized() {
		if (compileFailed) {
			return false;
		}
		if (frontProgram != null && insideProgram != null) {
			return true;
		}
		if (compileAttempted) {
			return false;
		}
		compileAttempted = true;
		try {
			String vsh = readResource(VERTEX_RESOURCE);
			String fshBase = readResource(FRAGMENT_RESOURCE);
			String fshFront = fshBase.replaceFirst("#version 430 core", "#version 430 core\n#define MICROVOXEL_CONSERVATIVE_DEPTH 1");

			frontProgram = compileProgram(vsh, fshFront, "brick_dda_front");
			insideProgram = compileProgram(vsh, fshBase, "brick_dda_inside");

			cmdCounts = MemoryUtil.memAllocInt(MAX_COMMANDS);
			cmdIndices = MemoryUtil.memAllocPointer(MAX_COMMANDS);
			cmdBaseVertices = MemoryUtil.memAllocInt(MAX_COMMANDS);
			matScratch = MemoryUtil.memAllocFloat(16);
			fogColorScratch = MemoryUtil.memAllocFloat(4);
			dirShadeScratch = new float[6];
			ensureSharedEboCapacity(4096);
			return true;
		} catch (Throwable error) {
			compileFailed = true;
			BrickDdaSupport.disableOnError(error.getMessage());
			Microvoxel.LOGGER.error("Failed to initialize Brick DDA OpenGL 4.3 shaders; Brick DDA disabled", error);
			delete();
			return false;
		}
	}

	private static void ensureSharedEboCapacity(int minQuads) {
		if (sharedEboId != 0 && sharedEboQuadCapacity >= minQuads) {
			return;
		}
		int cap = Math.max(4096, sharedEboQuadCapacity);
		while (cap < minQuads) {
			cap <<= 1;
		}
		if (sharedEboId == 0) {
			sharedEboId = GL15.glGenBuffers();
		}
		int prevCopyWrite = GL11.glGetInteger(GL31.GL_COPY_WRITE_BUFFER);
		ByteBuffer bytes = MemoryUtil.memAlloc(cap * 6 * Integer.BYTES);
		try {
			IntBuffer ib = bytes.asIntBuffer();
			for (int q = 0; q < cap; q++) {
				int v = q << 2;
				ib.put(v).put(v + 1).put(v + 2).put(v).put(v + 2).put(v + 3);
			}
			// Upload via GL_COPY_WRITE_BUFFER and restore previous binding so neither VAOs nor GlStateTracker are disturbed.
			GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, sharedEboId);
			GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, bytes, GL15.GL_STATIC_DRAW);
		} finally {
			GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, prevCopyWrite);
			MemoryUtil.memFree(bytes);
		}
		sharedEboQuadCapacity = cap;
	}

	/** Frees all renderer-owned OpenGL resources (called when Sodium destroys {@code DefaultChunkRenderer}). */
	public static void delete() {
		if (frontProgram != null) {
			GL20.glDeleteProgram(frontProgram.id);
			frontProgram = null;
		}
		if (insideProgram != null) {
			GL20.glDeleteProgram(insideProgram.id);
			insideProgram = null;
		}
		if (sharedEboId != 0) {
			GL15.glDeleteBuffers(sharedEboId);
			sharedEboId = 0;
			sharedEboQuadCapacity = 0;
		}
		if (cmdCounts != null) { MemoryUtil.memFree(cmdCounts); cmdCounts = null; }
		if (cmdIndices != null) { MemoryUtil.memFree(cmdIndices); cmdIndices = null; }
		if (cmdBaseVertices != null) { MemoryUtil.memFree(cmdBaseVertices); cmdBaseVertices = null; }
		if (matScratch != null) { MemoryUtil.memFree(matScratch); matScratch = null; }
		if (fogColorScratch != null) { MemoryUtil.memFree(fogColorScratch); fogColorScratch = null; }
		compileAttempted = false;
		compileFailed = false;
		firstDrawChecked = false;
		BrickMaterialPalette.destroy();
	}

	private static Program compileProgram(String vshSrc, String fshSrc, String label) {
		int vs = compileShader(GL20.GL_VERTEX_SHADER, vshSrc, label + ".vsh");
		int fs = 0;
		int prog = 0;
		try {
			fs = compileShader(GL20.GL_FRAGMENT_SHADER, fshSrc, label + ".fsh");
			prog = GL20.glCreateProgram();
			GL20.glAttachShader(prog, vs);
			GL20.glAttachShader(prog, fs);
			GL20.glLinkProgram(prog);
			if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
				String log = GL20.glGetProgramInfoLog(prog);
				throw new IllegalStateException("Brick DDA link failed (" + label + "): " + log);
			}
			Program result = new Program(prog);
			prog = 0;
			return result;
		} finally {
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			if (prog != 0) GL20.glDeleteProgram(prog);
		}
	}

	private static int compileShader(int type, String src, String label) {
		int shader = GL20.glCreateShader(type);
		GL20.glShaderSource(shader, src);
		GL20.glCompileShader(shader);
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
			String log = GL20.glGetShaderInfoLog(shader);
			GL20.glDeleteShader(shader);
			throw new IllegalStateException("Brick DDA compile failed (" + label + "): " + log);
		}
		return shader;
	}

	private static String readResource(String path) throws IOException {
		try (InputStream in = BrickDdaRenderer.class.getResourceAsStream(path)) {
			if (in == null) {
				throw new IOException("Missing shader resource: " + path);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static final class Program {
		final int id;
		final int uProjection;
		final int uModelView;
		final int uRegionOffset;
		final int uBlockTex;
		final int uLightTex;
		final int uDirShade;
		final int uZeroToOneDepth;
		final int uFogEnabled;
		final int uFogShape;
		final int uFogColor;
		final int uFogStart;
		final int uFogEnd;

		Program(int id) {
			this.id = id;
			this.uProjection = GL20.glGetUniformLocation(id, "u_ProjectionMatrix");
			this.uModelView = GL20.glGetUniformLocation(id, "u_ModelViewMatrix");
			this.uRegionOffset = GL20.glGetUniformLocation(id, "u_RegionOffset");
			this.uBlockTex = GL20.glGetUniformLocation(id, "u_BlockTex");
			this.uLightTex = GL20.glGetUniformLocation(id, "u_LightTex");
			this.uDirShade = GL20.glGetUniformLocation(id, "u_DirShade");
			this.uZeroToOneDepth = GL20.glGetUniformLocation(id, "u_ZeroToOneDepth");
			this.uFogEnabled = GL20.glGetUniformLocation(id, "u_FogEnabled");
			this.uFogShape = GL20.glGetUniformLocation(id, "u_FogShape");
			this.uFogColor = GL20.glGetUniformLocation(id, "u_FogColor");
			this.uFogStart = GL20.glGetUniformLocation(id, "u_FogStart");
			this.uFogEnd = GL20.glGetUniformLocation(id, "u_FogEnd");
		}
	}
}
