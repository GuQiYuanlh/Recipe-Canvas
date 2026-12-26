package dev.recipecanvas.recipe.gui.canvas.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.*;
import dev.recipecanvas.recipe.gui.editor.*;
import dev.recipecanvas.recipe.gui.canvas.*;
import dev.recipecanvas.recipe.gui.views.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.List;
import net.minecraft.network.chat.Component;
public class SmithingTransformCanvas extends RecipeCanvas<SmithingTransformRecipeData> {
    public SmithingTransformCanvas(NavigationView owner,RecipeEntry row){ super(owner,row); }
    public UIElement createCanvas() {
        return BasicRecipeCanvasFactory.createSmithingCanvas(createIngredientSlot(0,SLOT_SIZE),createIngredientSlot(1,SLOT_SIZE),
                createIngredientSlot(2,SLOT_SIZE),createOutputSlot(0,OUTPUT_SLOT_SIZE));
    }
    public void load() {
        var model=getData();
        loadIngredients(List.of(model.getTemplate(),model.getBase(),model.getAddition()));
        setVisualOutput(0,model.getResult());
    }
    public void save() {
        getData().setTemplate(getVisualIngredient(0)).setBase(getVisualIngredient(1)).setAddition(getVisualIngredient(2)).setResult(getVisualOutput(0).getItem().copy());
    }
}
