package dev.recipecanvas.recipe.runtime;

import dev.recipecanvas.recipe.data.RecipeIngredient;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class RecipeHelper {
    private RecipeHelper() {}
    public static ItemStack[] itemsFromTag(ResourceLocation key) { return RecipeIngredient.tag(key).getDisplayStacks(); }
}
