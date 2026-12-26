package dev.recipecanvas.recipe.gui.canvas.vanilla;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.vanilla.SmithingTrimRecipeData;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import net.minecraft.network.chat.Component;

public final class SmithingTrimCanvas extends RecipeCanvas<SmithingTrimRecipeData> {
    public SmithingTrimCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

    @Override public void load() {
        var data = getData();
        loadIngredients(java.util.Arrays.asList(data.getTemplate(), data.getBase(), data.getAddition()));
    }

    @Override public void save() {
        var trim = getData();
        trim.setTemplate(getVisualIngredient(0));
        trim.setBase(getVisualIngredient(1));
        trim.setAddition(getVisualIngredient(2));
    }

    @Override public UIElement createCanvas() {
        var inputs = RecipeEditorUi.row().layout(layout -> layout.gapAll(12).justifyContent(AlignContent.CENTER));
        var slots = java.util.List.of("template", "base", "addition");
        for (int index = 0; index < slots.size(); index++) {
            String slot = slots.get(index);
            inputs.addChild(RecipeEditorUi.column().layout(layout -> layout.width(76).gapAll(4).alignItems(AlignItems.CENTER))
                    .addChildren(RecipeEditorUi.label(Component.translatable("recipe_canvas.editor.smithing." + slot)),
                            createIngredientSlot(index, SLOT_SIZE).setId("smithing_trim_" + slot)));
        }
        return RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).flex(1).gapAll(8)
                        .justifyContent(AlignContent.CENTER).alignItems(AlignItems.CENTER))
                .addChildren(inputs, RecipeEditorUi.label(Component.translatable("recipe_canvas.smithing_trim.result_hint")));
    }
}
