package dev.recipecanvas.recipe.data;

import dev.recipecanvas.project.RecipeModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;

public interface RecipeBody extends com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
    default java.util.List<RecipeIngredient> getIngredients() { return java.util.List.of(); }
    default RecipeIngredient ingredient(int index) {
        return index<getIngredients().size()?getIngredients().get(index):RecipeIngredient.empty();
    }
    Recipe<?> compile(ResourceLocation type);
    default void applyDefaultData(ResourceLocation type) {}
    default void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder fields) {}
    default boolean supportsResearch(ResourceLocation type) { return false; }
}
