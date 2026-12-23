package dev.microvoxel.client.model;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;

/** Quad attributes across the transition to record based model parts. */
public final class QuadAccess {
 private QuadAccess() {}
 public static int[] vertices(BakedQuad quad) {
//? if >=1.21.11 {
 /*int[] vertices = new int[32];
  for (int i = 0; i < 4; i++) {
   var pos = quad.position(i); int at = i * 8;
   vertices[at] = Float.floatToRawIntBits(pos.x());
   vertices[at + 1] = Float.floatToRawIntBits(pos.y());
   vertices[at + 2] = Float.floatToRawIntBits(pos.z());
   vertices[at + 3] = -1;
   vertices[at + 4] = (int) (quad.packedUV(i) >>> 32);
   vertices[at + 5] = (int) quad.packedUV(i);
  }
  return vertices;
 *///?} else if >=1.21.5 {
/*return quad.vertices();
*///?} else {
return quad.getVertices();
//?}
 }
 public static int tintIndex(BakedQuad quad) {
//? if >=1.21.5 {
/*return quad.tintIndex();
*///?} else {
return quad.getTintIndex();
//?}
 }
 public static Direction direction(BakedQuad quad) {
//? if >=1.21.5 {
/*return quad.direction();
*///?} else {
return quad.getDirection();
//?}
 }
 public static TextureAtlasSprite sprite(BakedQuad quad) {
//? if >=1.21.5 {
/*return quad.sprite();
*///?} else {
return quad.getSprite();
//?}
 }
 public static boolean shade(BakedQuad quad) {
//? if >=1.21.5 {
/*return quad.shade();
*///?} else {
return quad.isShade();
//?}
 }
 public static int lightEmission(BakedQuad quad) {
//? if >=1.21.5 {
/*return quad.lightEmission();
*///?} else {
//? if >=1.21.2 {
/*return quad.getLightEmission();
*///?} else {
return 0;
//?}
//?}
 }
 public static BakedQuad create(int[] vertices, int tint, Direction direction, TextureAtlasSprite sprite, boolean shade, int light) {
  //? if >=1.21.11 {
  /*org.joml.Vector3fc[] positions = new org.joml.Vector3fc[4];
  long[] uv = new long[4];
  for (int i = 0; i < 4; i++) {
   int at = i * 8;
   positions[i] = new org.joml.Vector3f(Float.intBitsToFloat(vertices[at]), Float.intBitsToFloat(vertices[at + 1]), Float.intBitsToFloat(vertices[at + 2]));
   uv[i] = (long) vertices[at + 4] << 32 | vertices[at + 5] & 0xFFFFFFFFL;
  }
  return new BakedQuad(positions[0], positions[1], positions[2], positions[3], uv[0], uv[1], uv[2], uv[3], tint, direction, sprite, shade, light);
  *///?} else if >=1.21.2 {
  /*return new BakedQuad(vertices, tint, direction, sprite, shade, light);
  *///?} else {
  return new BakedQuad(vertices, tint, direction, sprite, shade);
  //?}
 }

}
