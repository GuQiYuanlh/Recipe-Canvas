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
public class SmithingTransformRecipeData implements RecipeBody {
    @Persisted private RecipeIngredient template=RecipeIngredient.item(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
    @Persisted private RecipeIngredient base=RecipeIngredient.item(Items.DIAMOND_PICKAXE);
    @Persisted private RecipeIngredient addition=RecipeIngredient.item(Items.NETHERITE_INGOT);
    @Persisted private ItemStack result=new ItemStack(Items.NETHERITE_PICKAXE);
    public void describe(ResourceLocation type,ResourceLocation id,RecipeModel.Builder fields) { fields.smithing().result(); }
    public Recipe<?> compile(ResourceLocation type) {
        if(template.isEmpty() || base.isEmpty() || addition.isEmpty() || result.isEmpty()) throw new IllegalArgumentException("请完整填写锻造材料和产物");
        return new SmithingTransformRecipe(template.compile(),base.compile(),addition.compile(),result.copy());
    }
}
