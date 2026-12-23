//? if >=1.21.11 {
/*package dev.microvoxel.mixin;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
@Mixin(GameRules.class)
public interface GameRulesBooleanAccessor { }
*///?} else {
package dev.microvoxel.mixin;

import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRules.BooleanValue.class)
public interface GameRulesBooleanAccessor {
	@Invoker("create")
	static GameRules.Type<GameRules.BooleanValue> microvoxel$create(boolean value) {
		throw new AssertionError();
	}
}
//?}
