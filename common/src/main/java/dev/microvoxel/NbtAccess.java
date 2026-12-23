package dev.microvoxel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Preserve existing save defaults while Minecraft exposes optional NBT values. */
public final class NbtAccess {
 private NbtAccess() {}
 public static int getInt(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getInt(key).orElse(0);
*///?} else {
return tag.getInt(key);
//?}
 }
 public static long getLong(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getLong(key).orElse(0L);
*///?} else {
return tag.getLong(key);
//?}
 }
 public static boolean getBoolean(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getBoolean(key).orElse(false);
*///?} else {
return tag.getBoolean(key);
//?}
 }
 public static String getString(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getString(key).orElse("");
*///?} else {
return tag.getString(key);
//?}
 }
 public static byte[] getByteArray(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getByteArray(key).orElse(new byte[0]);
*///?} else {
return tag.getByteArray(key);
//?}
 }
 public static int[] getIntArray(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getIntArray(key).orElse(new int[0]);
*///?} else {
return tag.getIntArray(key);
//?}
 }
 public static CompoundTag getCompound(CompoundTag tag, String key) {
//? if >=1.21.5 {
/*return tag.getCompound(key).orElse(new CompoundTag());
*///?} else {
return tag.getCompound(key);
//?}
 }
 public static ListTag getList(CompoundTag tag, String key, int type) {
//? if >=1.21.5 {
/*ListTag list = tag.getListOrEmpty(key);
  for (Tag entry : list) if (entry.getId() != type) return new ListTag();
  return list;
*///?} else {
return tag.getList(key, type);
//?}
 }
 public static CompoundTag getCompound(ListTag list, int index) {
//? if >=1.21.5 {
/*return list.getCompound(index).orElse(new CompoundTag());
*///?} else {
return list.getCompound(index);
//?}
 }
 public static String getString(ListTag list, int index) {
//? if >=1.21.5 {
/*return list.getString(index).orElse("");
*///?} else {
return list.getString(index);
//?}
 }
 public static boolean contains(CompoundTag tag, String key, int type) {
  Tag entry = tag.get(key);
  return entry != null && entry.getId() == type;
 }
}
