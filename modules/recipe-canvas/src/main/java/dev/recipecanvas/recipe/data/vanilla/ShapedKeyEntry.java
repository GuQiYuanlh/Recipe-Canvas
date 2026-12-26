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
public class ShapedKeyEntry implements com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
    @Persisted private String symbol="";
    @Persisted private RecipeIngredient ingredient=RecipeIngredient.empty();
    public static ShapedKeyEntry of(char c,RecipeIngredient item) { return new ShapedKeyEntry().setSymbol(String.valueOf(c)).setIngredient(item); }
    public Ingredient compileIngredient() { return ingredient.compile(); }
}
