package dev.microvoxel.client.compat;

/** The coarse shape and direct mesher kept per Sodium worker with its build buffers. */
public interface ShadowSplitBuffers {
	SodiumShadowSplit.Build microvoxel$build();
	SodiumDirectMesher microvoxel$directMesher();
}
