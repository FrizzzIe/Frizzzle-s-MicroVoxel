//? if >=1.21.11 {
/*package dev.microvoxel.mixin;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(GameRules.class)
public interface GameRulesAccessor {
 @Invoker("registerBoolean")
 static GameRule<Boolean> microvoxel$register(String name, GameRuleCategory category, boolean value) { throw new AssertionError(); }
}
*///?} else {
package dev.microvoxel.mixin;

import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRules.class)
public interface GameRulesAccessor {
	@Invoker("register")
	static <T extends GameRules.Value<T>> GameRules.Key<T> microvoxel$register(String name, GameRules.Category category, GameRules.Type<T> type) {
		throw new AssertionError();
	}
}
//?}
