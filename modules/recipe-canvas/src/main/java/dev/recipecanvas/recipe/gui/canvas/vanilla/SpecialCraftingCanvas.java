package dev.recipecanvas.recipe.gui.canvas.vanilla;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeGridFactory;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;

import java.util.ArrayList;
import java.util.List;

public class SpecialCraftingCanvas extends RecipeCanvas<NativeRecipeData> {
    private static final int GRID_SIZE = 3;
    private final ItemSlot preview = new ItemSlot();
    private final Label status = RecipeEditorUi.label(Component.literal("放入样本材料"));
    private List<ItemStack> lastSample = List.of();
    private CraftingRecipe recipe;

    public SpecialCraftingCanvas(NavigationView navigation, RecipeEntry entry) {
        super(navigation, entry);
    }

    @Override public void load() {
        recipe = (CraftingRecipe) getData().compile(entry.getType());
        lastSample = List.of();
    }

    @Override public void save() {}

    @Override public boolean inlineRecipeProperties() { return true; }

    @Override protected boolean inlineSlotProperties(dev.recipecanvas.recipe.gui.editor.SlotSelection selection) {
        return selection.kind() == dev.recipecanvas.recipe.gui.editor.SlotSelection.Kind.INGREDIENT;
    }

    @Override public void copyPreviewState(RecipeCanvas<?> source) {
        var previous = (SpecialCraftingCanvas) source;
        for (int index = 0; index < GRID_SIZE * GRID_SIZE; index++)
            setVisualIngredient(index, previous.getVisualIngredient(index).copy());
    }

    @Override public UIElement createCanvas() {
        setId("special_crafting_canvas");
        var grid = RecipeGridFactory.borderedGrid(GRID_SIZE, GRID_SIZE, SLOT_SIZE, (index, row, column) -> {
            var slot = createIngredientSlot(index, SLOT_SIZE);
            slot.setId("special_crafting_sample_" + index);
            return slot;
        });
        preview.setId("special_crafting_preview");
        preview.slotStyle(style -> style.showItemTooltips(true));
        preview.layout(layout -> layout.width(OUTPUT_SLOT_SIZE).height(OUTPUT_SLOT_SIZE));
        return RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).flex(1)).addChildren(
                BasicRecipeCanvasFactory.createCraftingCanvas(grid, preview), status);
    }

    @Override public void screenTick() {
        super.screenTick();
        var level = Minecraft.getInstance().level;
        if (level == null || recipe == null) return;
        var sample = new ArrayList<ItemStack>(GRID_SIZE * GRID_SIZE);
        boolean changed = lastSample.isEmpty();
        for (int index = 0; index < GRID_SIZE * GRID_SIZE; index++) {
            var stack = getVisualIngredient(index).toStack();
            sample.add(stack);
            if (!changed && !ItemStack.matches(stack, lastSample.get(index))) changed = true;
        }
        if (!changed) return;
        lastSample = sample;
        var input = CraftingInput.ofPositioned(GRID_SIZE, GRID_SIZE, sample).input();
        boolean matches = recipe.matches(input, level);
        var result = matches ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY;
        preview.setItem(result, false);
        status.setText(Component.literal(input.size() == 0 ? "放入样本材料 · 仅用于预览"
                : result.isEmpty() ? "样本不符合合成条件" : "原生合成结果"));
    }

    @Override public boolean hasAdvancedProperties() { return recipe != null && getData().document().has("category"); }

    @Override public void buildRecipeProperties(UIElement content) {
        if (recipe == null || !getData().document().has("category")) return;
        content.addChild(selector("recipe_canvas.config.recipe.category",
                List.of(CraftingBookCategory.values()), recipe.category(), category -> Component.literal(category.getSerializedName()),
                category -> {
                    getData().document().addProperty("category", category.getSerializedName());
                    load();
                }));
    }

    @Override public void buildIngredientProperties(UIElement content) {
        content.addChildren(sectionTitle("样本材料"), PropertiesView.createItemStackConfigurator("recipe_canvas.editor.ingredient.item_slot",
                () -> getSelectedIngredient().toStack(), stack -> setSelectedIngredient(RecipeIngredient.item(stack))));
    }
}
