package dev.recipecanvas.recipe.runtime;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import net.neoforged.neoforge.common.crafting.IngredientType;
import net.neoforged.neoforge.registries.*;
import dev.recipecanvas.RecipeCanvasMod;

public record ComponentStackIngredient(ItemStack stack) implements ICustomIngredient {
    private static final DeferredRegister<IngredientType<?>> REGISTRY =
            DeferredRegister.create(NeoForgeRegistries.Keys.INGREDIENT_TYPES,RecipeCanvasMod.ID);
    private static final java.util.function.Supplier<IngredientType<ComponentStackIngredient>> MATCH =
            REGISTRY.register("component_stack",()->new IngredientType<>(ItemStack.SINGLE_ITEM_CODEC
                    .xmap(ComponentStackIngredient::new,ComponentStackIngredient::stack).fieldOf("stack")));
    public static void install(net.neoforged.bus.api.IEventBus target) { REGISTRY.register(target); }
    public ComponentStackIngredient { stack=stack.copyWithCount(1); }
    @Override public boolean isSimple() { return false; }
    @Override public boolean test(ItemStack input) { return ItemStack.isSameItemSameComponents(stack,input); }
    @Override public IngredientType<?> getType() { return MATCH.get(); }
    @Override public java.util.stream.Stream<ItemStack> getItems() { return java.util.stream.Stream.of(stack.copy()); }
}
