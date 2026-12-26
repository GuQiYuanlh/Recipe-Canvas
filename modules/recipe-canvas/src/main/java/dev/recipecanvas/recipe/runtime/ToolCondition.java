package dev.recipecanvas.recipe.runtime;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.crafting.*;
import net.neoforged.neoforge.registries.*;
import dev.recipecanvas.RecipeCanvasMod;

public record ToolCondition(String ability) implements ICustomIngredient {
    public static final DeferredRegister<IngredientType<?>> TYPES=DeferredRegister.create(NeoForgeRegistries.Keys.INGREDIENT_TYPES,RecipeCanvasMod.ID);
    private static final java.util.function.Supplier<IngredientType<ToolCondition>> ABILITY=TYPES.register("tool_ability",
        ()->new IngredientType<>(com.mojang.serialization.Codec.STRING.xmap(ToolCondition::new,ToolCondition::ability).fieldOf("ability")));
    public IngredientType<?> getType() { return ABILITY.get(); }
    public boolean isSimple() { return false; }
    public boolean test(ItemStack stack) { return !stack.isEmpty() && stack.canPerformAction(ItemAbility.get(ability)); }
    public java.util.stream.Stream<ItemStack> getItems() {
        return BuiltInRegistries.ITEM.stream().map(net.minecraft.world.item.Item::getDefaultInstance).filter(this::test);
    }
}
