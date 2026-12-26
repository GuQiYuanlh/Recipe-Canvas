package dev.recipecanvas.recipe.compat.omnisequence.canvas;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;

public final class OmniSequenceResearchReference extends RecipeCanvas<OmniSequenceRecipeData> {
    @Override public boolean usesSharedProperties() { return false; }

    public OmniSequenceResearchReference(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

    @Override public void load() {}
    @Override public void save() {}

    @Override public UIElement createCanvas() { return new UIElement(); }
}
