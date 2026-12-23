package dev.microvoxel.mixin;

@org.spongepowered.asm.mixin.Mixin(net.minecraft.world.level.LevelSettings.class)
public class ImpactRulesMigrationMixin {
 //? if >=1.21.11 {
 /*@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "parse", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true)
 private static com.mojang.serialization.Dynamic<?> microvoxel$migrateRules(com.mojang.serialization.Dynamic<?> data) {
  return dev.microvoxel.sim.impact.TerrainImpacts.migrateRules(data);
 }
 *///?}
}
