package dev.recipecanvas.recipe.data;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;

public final class RawRecipeData extends NativeRecipeData {
    @Override
    public Recipe<?> compile(ResourceLocation type) {
        if (!type.toString().equals(document().get("type").getAsString()))
            throw new IllegalArgumentException("JSON 类型必须和配方类型一致");
        if (!BuiltInRegistries.RECIPE_SERIALIZER.containsKey(type)) return null;
        return super.compile(type);
    }
}
