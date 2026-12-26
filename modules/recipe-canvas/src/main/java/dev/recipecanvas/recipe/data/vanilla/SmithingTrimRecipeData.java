package dev.recipecanvas.recipe.data.vanilla;

import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;

@Getter
@Setter
@Accessors(chain = true)
public final class SmithingTrimRecipeData implements RecipeBody {
    @Override public void describe(ResourceLocation type, ResourceLocation id, dev.recipecanvas.project.RecipeModel.Builder model) {
        model.smithing();
    }

    @Persisted private RecipeIngredient template = RecipeIngredient.tag(ItemTags.TRIM_TEMPLATES.location());
    @Persisted private RecipeIngredient base = RecipeIngredient.tag(ItemTags.TRIMMABLE_ARMOR.location());
    @Persisted private RecipeIngredient addition = RecipeIngredient.tag(ItemTags.TRIM_MATERIALS.location());

    @Override public Recipe<?> compile(ResourceLocation typeId) {
        var inputs = java.util.List.of(template.compile(), base.compile(), addition.compile());
        if (inputs.stream().anyMatch(net.minecraft.world.item.crafting.Ingredient::isEmpty))
            throw new IllegalArgumentException("盔甲纹饰需要模板、护甲和纹饰材料");
        return new SmithingTrimRecipe(inputs.get(0), inputs.get(1), inputs.get(2));
    }
}
