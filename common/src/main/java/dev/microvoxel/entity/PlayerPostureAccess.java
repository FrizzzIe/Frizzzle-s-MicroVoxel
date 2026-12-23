package dev.microvoxel.entity;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/** Player-owned state; vanilla entity data also delivers it to newly tracking clients. */
public interface PlayerPostureAccess {
	PlayerPosture microvoxel$posture();
	boolean microvoxel$crawlRequested();
	void microvoxel$setCrawlRequested(boolean requested);
	boolean microvoxel$bodyActive();
	boolean microvoxel$bodyDiving();
	Quaternionf microvoxel$bodyRotation();
	void microvoxel$syncBody(boolean active, boolean diving, Quaternionfc rotation);
}
