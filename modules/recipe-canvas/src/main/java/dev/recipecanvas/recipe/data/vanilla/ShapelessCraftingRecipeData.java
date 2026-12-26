package dev.recipecanvas.recipe.data.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.project.RecipeModel;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import java.util.*;

@Getter @Setter @Accessors(chain=true)
public class ShapelessCraftingRecipeData implements RecipeBody {
    @Persisted private List<RecipeIngredient> ingredients = new ArrayList<>(List.of(RecipeIngredient.item(Items.BONE)));
    @Persisted private ItemStack result = new ItemStack(Items.BONE_MEAL, 3);
    @Persisted private String group = "";
    @Persisted private CraftingBookCategory category = CraftingBookCategory.MISC;
    @Persisted private Boolean showNotification = true;

    public void describe(ResourceLocation type,ResourceLocation id,RecipeModel.Builder fields) {
        fields.item("ingredients",RecipeModel.Role.INPUT,RecipeModel.Slots.COMPACT).result();
    }
    public Recipe<?> compile(ResourceLocation type) {
        var slots=net.minecraft.core.NonNullList.<Ingredient>create();
        for(var part:ingredients) if(!part.isEmpty()) slots.add(part.compile());
        if(slots.isEmpty() || slots.size()>9 || result.isEmpty()) throw new IllegalArgumentException("无序合成需要 1 至 9 份材料和产物");
        return new ShapelessRecipe(group,category,result.copy(),slots);
    }
}
