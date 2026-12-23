package dev.microvoxel.worldgen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Optional native C++/AVX2 worldgen kernels loaded on supported x86_64 Windows and Linux CPUs.
 * Controlled by {@code -Dmicrovoxel.native=on|off} (default {@code on}); falls back cleanly to Java if unavailable.
 */
public final class NativeWorldgen {
	public static final int SUBMERGED_STRIDE = 48;
	public static final int SQUEEZE_STRIDE = 32;
	private static final boolean AVAILABLE = load();

	private NativeWorldgen() {
	}

	public static boolean available() {
		return AVAILABLE;
	}

	public static native boolean hasAvx2();

	public static native void erosionSample(long seed, double[] nodes16, double x, double z, double[] out4);

	public static native void erosionSampleBatch(long seed, double[] nodes16, double[] xs, double[] zs, int count, double[] out4xCount);

	public static native boolean submergedFine(double[] segData, int segCount, long salt, int x, int y, int z, long[] outLayers);

	public static native int submergedFineBatch(double[] segData, int segCount, long salt,
			int[] coordsXYZ, int blockCount, long[] outLayers, int[] outIndices);

	public static native boolean squeezeFine(double[] segData, int segCount, long salt, int x, int y, int z, long[] outLayers);

	public static native int squeezeFineBatch(double[] segData, int segCount, long salt,
			int[] coordsXYZ, int blockCount, long[] outLayers, int[] outIndices);

	public static native double cliffGeologyRelief(long seed, int forcedKind, double x, double y, double z);

	public static native long cliffMask(
			long seed, int forcedKind,
			long coarseId, Object coarseEnv, int coarseW, int coarseH,
			long wallId, Object wallEnv, int wallW, int wallH,
			double[] samples, int offset,
			int blockX, int blockY, int blockZ,
			int west, int east, int north, int south,
			int[] missCoords, double[] missValues);

	public static native long cliffMask2D(
			long seed, int forcedKind,
			long worldId, Object coarseEnv, int coarseW, int coarseH, double coarseYOff,
			Object wallEnv, int wallW, int wallH, double wallYOff,
			double[] samples, int offset,
			int blockX, int blockY, int blockZ,
			int west, int east, int north, int south,
			int[] missCoords, double[] missValues);

	public static native long createBlendedNoise(
			byte[] mainPerms, double[] mainOrigins, double[] mainFreqs, int mainCount,
			byte[] minPerms, double[] minOrigins, double[] minFreqs, int minCount,
			byte[] maxPerms, double[] maxOrigins, double[] maxFreqs, int maxCount,
			double xzMultiplier, double yMultiplier, double xzFactor, double yFactor, double smearScaleMultiplier);

	public static native void freeBlendedNoise(long handle);

	public static native double blendedNoiseEval(long handle, int bx, int by, int bz);

	public static native void blendedNoiseEvalColumn(long handle, int bx, int bz, int[] ys, int count, double[] out);

	public static native long createNormalNoise(
			byte[] firstPerms, double[] firstOrigins, double[] firstFreqs, double[] firstAmps, double[] firstVals, int firstCount,
			byte[] secondPerms, double[] secondOrigins, double[] secondFreqs, double[] secondAmps, double[] secondVals, int secondCount,
			double valueFactor);

	public static native void freeNormalNoise(long handle);

	public static native double normalNoiseEval(long handle, double x, double y, double z);

	private static boolean load() {
		String prop = System.getProperty("microvoxel.native", "on").trim().toLowerCase(Locale.ROOT);
		if (prop.equals("off") || prop.equals("false") || prop.equals("0")) {
			return false;
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		boolean x86_64 = arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64");
		if (!x86_64) {
			return false;
		}
		String resource;
		String fileName;
		if (os.contains("win")) {
			resource = "/natives/windows-x86_64/microvoxel-worldgen.dll";
			fileName = "microvoxel-worldgen.dll";
		} else if (os.contains("nux") || os.contains("nix")) {
			resource = "/natives/linux-x86_64/libmicrovoxel-worldgen.so";
			fileName = "libmicrovoxel-worldgen.so";
		} else {
			return false;
		}
		String overridePath = System.getProperty("microvoxel.native.path");
		if (overridePath != null && !overridePath.isBlank()) {
			Path direct = Path.of(overridePath);
			if (Files.isRegularFile(direct)) {
				try {
					System.load(direct.toAbsolutePath().toString());
					return hasAvx2();
				} catch (Throwable ignored) {
					return false;
				}
			}
		}
		try (InputStream in = NativeWorldgen.class.getResourceAsStream(resource)) {
			if (in == null) {
				return false;
			}
			byte[] bytes = in.readAllBytes();
			Path extracted = extractCached(bytes, fileName);
			System.load(extracted.toAbsolutePath().toString());
			return hasAvx2();
		} catch (IOException | UnsatisfiedLinkError | SecurityException ignored) {
			return false;
		}
	}

	/**
	 * Extracts the native binary into a content-hashed cache path under {@code java.io.tmpdir} so repeated launches
	 * reuse the same file instead of leaking locked DLLs in the temp folder on Windows.
	 */
	private static Path extractCached(byte[] bytes, String fileName) throws IOException {
		String hash = sha256Prefix(bytes);
		Path cacheDir = Path.of(System.getProperty("java.io.tmpdir"), "microvoxel-native", hash);
		Files.createDirectories(cacheDir);
		Path target = cacheDir.resolve(fileName);
		if (Files.isRegularFile(target) && Files.size(target) == bytes.length) {
			return target;
		}
		Path staged = Files.createTempFile(cacheDir, ".stage-", ".tmp");
		try {
			Files.write(staged, bytes);
			try {
				Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException unsupported) {
				Files.move(staged, target);
			} catch (FileAlreadyExistsException raced) {
				// Another JVM process already staged the identical content-hashed binary.
			}
		} finally {
			Files.deleteIfExists(staged);
		}
		return target;
	}

	private static String sha256Prefix(byte[] bytes) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
			return HexFormat.of().formatHex(digest, 0, 8);
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}
}
