package dev.recipecanvas.recipe.data.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.project.RecipeModel;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import java.util.*;

@Getter @Setter @Accessors(chain=true)
public class ShapedCraftingRecipeData implements RecipeBody {
    @Persisted private List<String> pattern = new ArrayList<>(List.of("P", "P"));
    @Persisted private List<ShapedKeyEntry> key = new ArrayList<>(List.of(
            ShapedKeyEntry.of('P', RecipeIngredient.tag(ItemTags.PLANKS.location()))));
    @Persisted private ItemStack result = new ItemStack(Items.STICK, 4);
    @Persisted private String group = "";
    @Persisted private CraftingBookCategory category = CraftingBookCategory.MISC;
    @Persisted private Boolean showNotification = true;

    public void describe(ResourceLocation type,ResourceLocation id,RecipeModel.Builder fields) {
        fields.item("key",RecipeModel.Role.INPUT,RecipeModel.Slots.FIXED).result();
    }
    public Recipe<?> compile(ResourceLocation type) {
        if(pattern.isEmpty() || result.isEmpty()) throw new IllegalArgumentException("请填写合成材料和产物");
        var mapping=new LinkedHashMap<Character,Ingredient>();
        for(var slot:key) mapping.put(slot.getSymbol().charAt(0),slot.compileIngredient());
        var grid=ShapedRecipePattern.of(mapping,pattern);
        return new ShapedRecipe(group,category,grid,result.copy(),showNotification);
    }
}
