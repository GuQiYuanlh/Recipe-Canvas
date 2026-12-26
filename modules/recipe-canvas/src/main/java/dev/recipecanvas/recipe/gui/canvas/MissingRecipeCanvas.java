package dev.recipecanvas.recipe.gui.canvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.data.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
public final class MissingRecipeCanvas extends RecipeCanvas<RawRecipeData> {
    public MissingRecipeCanvas(NavigationView session,RecipeEntry row) { super(session,row); }
    public UIElement createCanvas() { return sectionTitle("此配方包含未适配字段，已保留源数据"); }
    public void load() {}
    public void save() {}
}
