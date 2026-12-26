package dev.recipecanvas.recipe.gui.canvas.vanilla;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

public final class SpecialSmithingCanvas extends RecipeCanvas<NativeRecipeData> {
    private final ItemSlot preview = new ItemSlot();
    private final ItemSlot[] samples = new ItemSlot[3];
    private SmithingRecipe recipe;

    public SpecialSmithingCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

    @Override public UIElement createCanvas() {
        String[] slots = {"template", "base", "addition"};
        for (int index = 0; index < samples.length; index++) {
            var sample = createEditorSlot(JEI_SLOT_SIZE);
            String tooltip = "recipe_canvas.editor.smithing." + slots[index];
            sample.style(style -> style.tooltips(Component.translatable(tooltip)));
            bindSlotSelection(sample, SlotSelection.ingredient(index));
            samples[index] = sample;
        }
        preview.slotStyle(style -> style.showItemTooltips(true));
        preview.layout(layout -> layout.width(JEI_SLOT_SIZE).height(JEI_SLOT_SIZE));
        var layout = BasicRecipeCanvasFactory.createSmithingCanvas(samples[0], samples[1], samples[2], preview);
        return RecipeEditorUi.column().setId("special_smithing_canvas").layout(style -> style.widthPercent(100).flex(1))
                .addChildren(layout, RecipeEditorUi.label(Component.literal("原生固定锻造规则 · 槽位仅用于预览样本")));
    }

    @Override public void load() {
        recipe = (SmithingRecipe) getData().compile(entry.getType());
        refreshPreview();
    }

    private void refreshPreview() {
        var level = Minecraft.getInstance().level;
        if (recipe == null || level == null || samples[2] == null) return;
        var input = new SmithingRecipeInput(samples[0].getValue().copy(), samples[1].getValue().copy(), samples[2].getValue().copy());
        preview.setItem(recipe.matches(input, level) ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY, false);
    }

    @Override public void save() {}

    @Override public void copyPreviewState(RecipeCanvas<?> source) {
        var previous = (SpecialSmithingCanvas) source;
        for (int index = 0; index < samples.length; index++)
            samples[index].setItem(previous.samples[index].getValue().copy(), false);
        refreshPreview();
    }

    @Override public void buildIngredientProperties(UIElement content) {
        var sample = samples[selectedSlotIndex()];
        content.addChild(PropertiesView.createItemStackConfigurator("样本材料", () -> sample.getValue().copy(),
                stack -> sample.setItem(stack.copy(), false)));
    }
}
