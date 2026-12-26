package dev.recipecanvas.recipe.compat.ae2;

import appeng.recipes.game.CraftingUnitTransformRecipe;
import appeng.recipes.game.StorageCellDisassemblyRecipe;
import appeng.recipes.game.StorageCellUpgradeRecipe;
import appeng.recipes.mattercannon.MatterCannonAmmo;
import appeng.recipes.quartzcutting.QuartzCuttingRecipe;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;


import static dev.recipecanvas.recipe.gui.canvas.StationLayout.arrow;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.centered;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.label;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.panel;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.standardSlot;

@LDLRegister(registry = RecipeAdapter.ID, name = "ae2_component_recipes", modID = "ae2")
public final class Ae2ComponentRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("ae2",path); }
    private static final ResourceLocation UPGRADE = id("storage_cell_upgrade");
    private static final ResourceLocation DISASSEMBLY = id("storage_cell_disassembly");
    private static final ResourceLocation CRAFTING_UNIT = id("crafting_unit_transform");
    private static final ResourceLocation QUARTZ_CUTTING = id("quartz_cutting");
    private static final ResourceLocation AMMO = id("matter_cannon");
    private static final String PREFIX = "recipe_canvas.ae2.components.";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(UPGRADE, "item_storage_cell_1k");
        register(DISASSEMBLY, "cell_component_1k");
        register(CRAFTING_UNIT, "crafting_unit");
        register(QUARTZ_CUTTING, "certus_quartz_cutting_knife");
        register(AMMO, "matter_cannon");
    }

    private void register(ResourceLocation type, String icon) {
        String key = PREFIX + type.getPath();
        registerCategory(RecipeEditorCategory.of(type, key, "ae2", type, id(icon)));
        registerEditorType(RecipeEditorType.of(type, type, key, ComponentData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return UPGRADE.equals(type) && holder.value() instanceof StorageCellUpgradeRecipe
                || DISASSEMBLY.equals(type) && holder.value() instanceof StorageCellDisassemblyRecipe
                || CRAFTING_UNIT.equals(type) && holder.value() instanceof CraftingUnitTransformRecipe
                || QUARTZ_CUTTING.equals(type) && holder.value() instanceof QuartzCuttingRecipe
                || AMMO.equals(type) && holder.value() instanceof MatterCannonAmmo;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var data = new ComponentData();
        switch (holder.value()) {
            case StorageCellUpgradeRecipe recipe -> {
                data.inputs.add(RecipeIngredient.item(recipe.getInputCell()));
                data.inputs.add(RecipeIngredient.item(recipe.getInputComponent()));
                data.outputs.add(new ItemStack(recipe.getResultCell()));
                data.outputs.add(new ItemStack(recipe.getResultComponent()));
            }
            case StorageCellDisassemblyRecipe recipe -> {
                data.inputs.add(RecipeIngredient.item(recipe.getStorageCell()));
                recipe.getCellDisassemblyItems().forEach(stack -> data.outputs.add(stack.copy()));
            }
            case CraftingUnitTransformRecipe recipe -> {
                data.inputs.add(RecipeIngredient.item(recipe.getUpgradeItem()));
                data.outputs.add(new ItemStack(recipe.getUpgradedBlock()));
            }
            case QuartzCuttingRecipe recipe -> {
                for (var ingredient : recipe.getIngredients()) data.inputs.add(RecipeImporter.importIngredient(ingredient));
                data.outputs.add(recipe.getResultItem(provider).copy());
            }
            case MatterCannonAmmo recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.getAmmo()));
                data.weight = recipe.getWeight();
            }
            default -> throw new IllegalArgumentException("Unsupported AE2 component recipe");
        }
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static ItemStack item(String path) { return BuiltInRegistries.ITEM.get(id(path)).getDefaultInstance(); }

    public static final class ComponentData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>();
        @Persisted private List<ItemStack> outputs = new ArrayList<>();
        @Persisted private float weight = 55.845f;

        @Override public void applyDefaultData(ResourceLocation type) {
            if (UPGRADE.equals(type)) {
                inputs = new ArrayList<>(List.of(RecipeIngredient.item(item("item_storage_cell_1k")), RecipeIngredient.item(item("cell_component_4k"))));
                outputs = new ArrayList<>(List.of(item("item_storage_cell_4k"), item("cell_component_1k")));
            } else if (DISASSEMBLY.equals(type)) {
                inputs = new ArrayList<>(List.of(RecipeIngredient.item(item("item_storage_cell_1k"))));
                outputs = new ArrayList<>(List.of(item("item_cell_housing"), item("cell_component_1k")));
            } else if (CRAFTING_UNIT.equals(type)) {
                inputs = new ArrayList<>(List.of(RecipeIngredient.item(item("cell_component_1k"))));
                outputs = new ArrayList<>(List.of(item("1k_crafting_storage")));
            } else if (QUARTZ_CUTTING.equals(type)) {
                inputs = new ArrayList<>(List.of(RecipeIngredient.tag(id("knife")), RecipeIngredient.tag(id("metal_ingots"))));
                outputs = new ArrayList<>(List.of(item("cable_anchor").copyWithCount(4)));
            } else if (AMMO.equals(type)) {
                inputs = new ArrayList<>(List.of(RecipeIngredient.item(Items.IRON_NUGGET)));
            }
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (inputs.isEmpty()) throw new IllegalArgumentException("Missing AE2 recipe input");
            if (AMMO.equals(type)) return new MatterCannonAmmo(inputs.getFirst().compile(), weight);
            if (outputs.isEmpty()) throw new IllegalArgumentException("Missing AE2 recipe output");
            if (UPGRADE.equals(type) && inputs.size() == 2 && outputs.size() == 2) {
                return new StorageCellUpgradeRecipe(inputItem(0).getItem(), inputItem(1).getItem(), outputs.get(0).getItem(), outputs.get(1).getItem());
            }
            if (DISASSEMBLY.equals(type)) return new StorageCellDisassemblyRecipe(inputItem(0).getItem(), outputs.stream().map(ItemStack::copy).toList());
            if (CRAFTING_UNIT.equals(type) && outputs.getFirst().getItem() instanceof BlockItem block) {
                return new CraftingUnitTransformRecipe(block.getBlock(), inputItem(0).getItem());
            }
            if (QUARTZ_CUTTING.equals(type) && inputs.size() >= 2) {
                var ingredients = NonNullList.withSize(inputs.size(), net.minecraft.world.item.crafting.Ingredient.EMPTY);
                for (int index = 0; index < inputs.size(); index++) ingredients.set(index, inputs.get(index).compile());
                return new QuartzCuttingRecipe(outputs.getFirst().copy(), ingredients);
            }
            throw new IllegalArgumentException("Incomplete AE2 recipe " + type);
        }

        private ItemStack inputItem(int index) {
            var input = inputs.get(index).toStack();
            if (input.isEmpty()) throw new IllegalArgumentException("An item is required in this AE2 slot");
            return input;
        }
    }

    public static final class Canvas extends RecipeCanvas<ComponentData> {
        private static final int OUTPUTS_PER_PAGE = 6;
        private static final int CUTTING_SLOTS = 9;
        private int page;

        @Override public void copyViewState(RecipeCanvas<?> source) {
            page = ((Canvas) source).page;
        }
        private int inputSlots;
        private int outputSlots;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var type = entry.getType();
            inputSlots = QUARTZ_CUTTING.equals(type) ? CUTTING_SLOTS : UPGRADE.equals(type) ? 2 : 1;
            outputSlots = DISASSEMBLY.equals(type) ? OUTPUTS_PER_PAGE : UPGRADE.equals(type) ? 2 : AMMO.equals(type) ? 0 : 1;
            var canvas = panel("ae2_" + type.getPath() + "_canvas", 153, 72);
            for (int index = 0; index < inputSlots; index++) {
                var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
                if (UPGRADE.equals(type)) tooltip(slot, PREFIX + (index == 0 ? "input_cell" : "input_component"));
                if (CRAFTING_UNIT.equals(type)) tooltip(slot, PREFIX + "upgrade_item");
                int x = QUARTZ_CUTTING.equals(type) ? 8 + index % 3 * 18 : 23 + index * 20;
                int y = QUARTZ_CUTTING.equals(type) ? 9 + index / 3 * 18 : 27;
                canvas.addChild(standardSlot(slot, "ae2_component_input_" + index, x, y));
            }
            canvas.addChild(arrow(67, 28));
            for (int index = 0; index < outputSlots; index++) {
                var slot = createOutputSlot(index, JEI_SLOT_SIZE);
                if (UPGRADE.equals(type)) tooltip(slot, PREFIX + (index == 0 ? "result_cell" : "result_component"));
                canvas.addChild(standardSlot(slot, "ae2_component_output_" + index, 95 + index % 3 * 18,
                        DISASSEMBLY.equals(type) ? 18 + index / 3 * 18 : 27));
            }
            if (AMMO.equals(type)) canvas.addChild(label(Component.translatable(PREFIX + "weight_value", getData().weight), 94, 30, 59));
            return centered(canvas);
        }

        @Override public void load() {
            var data = getData();
            for (int index = 0; index < inputSlots && index < data.inputs.size(); index++) loadIngredientSlot(index, data.inputs.get(index));
            for (int index = 0; index < outputSlots; index++) {
                int outputIndex = page * OUTPUTS_PER_PAGE + index;
                setVisualOutput(index, outputIndex < data.outputs.size() ? data.outputs.get(outputIndex) : ItemStack.EMPTY);
            }
        }

        @Override public void save() {
            var data = getData();
            data.inputs = getIngredients(inputSlots);
            int offset = page * OUTPUTS_PER_PAGE;
            for (int index = 0; index < outputSlots; index++) {
                while (data.outputs.size() <= offset + index) data.outputs.add(ItemStack.EMPTY);
                data.outputs.set(offset + index, getVisualOutput(index).getItem());
            }
            data.outputs.removeIf(ItemStack::isEmpty);
        }

        @Override public void buildIngredientProperties(UIElement content) {
            if (AMMO.equals(entry.getType()) || QUARTZ_CUTTING.equals(entry.getType())) {
                super.buildIngredientProperties(content);
                return;
            }
            content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(
                    "recipe_canvas.editor.ingredient.item_slot", () -> getSelectedIngredient().toStack(),
                    stack -> setSelectedIngredient(RecipeIngredient.item(stack)))));
        }

        @Override public void buildResultProperties(UIElement content) {
            if (DISASSEMBLY.equals(entry.getType()) || QUARTZ_CUTTING.equals(entry.getType())) {
                super.buildResultProperties(content);
                return;
            }
            int index = selectedSlotIndex();
            if (CRAFTING_UNIT.equals(entry.getType())) {
                content.addChild(PropertiesView.createBlockConfigurator(PREFIX + "upgraded_block",
                        () -> net.minecraft.world.level.block.Block.byItem(getVisualOutput(index).getItem().getItem()),
                        block -> setVisualOutput(index, block.asItem().getDefaultInstance())));
            } else {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(
                        "recipe_canvas.config.recipe.result", () -> getVisualOutput(index).getItem(),
                        stack -> setVisualOutput(index, stack.copyWithCount(1)))));
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            if (AMMO.equals(entry.getType())) {
                content.addChild(floatField(PREFIX + "weight", data.weight, 0, Float.MAX_VALUE, weight -> {
                    data.weight = weight;
                    clearAllChildren();
                    initVisualState();
                    load();
                }, this::save));
            }
        }

        @Override public boolean hasAdvancedProperties() { return AMMO.equals(entry.getType()); }

        @Override public void buildRecipeOverview(UIElement content) {
            var data = getData();
            if (DISASSEMBLY.equals(entry.getType())) {
                content.addChild(intField(PREFIX + "output_page", page + 1, 1, Math.max(page + 1, data.outputs.size() / OUTPUTS_PER_PAGE + 1), value -> {
                    save();
                    page = value - 1;
                    load();
                    reloadProperties();
                }));
            }
        }
    }
}
