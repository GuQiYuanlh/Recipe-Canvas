package dev.recipecanvas.recipe.gui.canvas.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.*;
import dev.recipecanvas.recipe.gui.editor.*;
import dev.recipecanvas.recipe.gui.canvas.*;
import dev.recipecanvas.recipe.gui.views.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.List;
import net.minecraft.network.chat.Component;
public class ShapelessCraftingCanvas extends RecipeCanvas<ShapelessCraftingRecipeData> {
    public ShapelessCraftingCanvas(NavigationView owner,RecipeEntry row) { super(owner,row); }
    public UIElement createCanvas() {
        var grid=RecipeGridFactory.borderedGrid(3,3,SLOT_SIZE+2,(i,y,x)->createIngredientSlot(i,SLOT_SIZE));
        return BasicRecipeCanvasFactory.createCraftingCanvas(grid,createOutputSlot(0,OUTPUT_SLOT_SIZE));
    }
    public void load() {
        var model=getData();
        loadIngredients(model.getIngredients());
        setVisualOutput(0,model.getResult());
    }
    public void save() {
        var model=getData();
        model.setIngredients(getIngredients(9));
        model.setResult(getVisualOutput(0).getItem().copy());
    }
    public void buildRecipeProperties(UIElement panel) {
        var model=getData();
        panel.addChildren(textField("配方组",model.getGroup(),model::setGroup),
            selector("配方书分类",List.of(net.minecraft.world.item.crafting.CraftingBookCategory.values()),
                    model.getCategory(),k->Component.literal(k.getSerializedName()),model::setCategory));

    }
}
