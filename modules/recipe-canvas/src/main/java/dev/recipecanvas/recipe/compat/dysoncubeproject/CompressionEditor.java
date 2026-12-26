package dev.recipecanvas.recipe.compat.dysoncubeproject;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeGridFactory;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Collections;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "dyson_compression", modID = "dysoncubeproject_addon")
public final class CompressionEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("dysoncubeproject:compression");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "层级物品压缩", TYPE.getNamespace(), TYPE,
                ResourceLocation.withDefaultNamespace("crafting_table")));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "层级物品压缩", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.addProperty("item", "dysoncubeproject:compressed_gold_block");
            json.addProperty("base_item", "minecraft:gold_block");
            json.addProperty("base_only", true);
            document(json);
        }

        private ItemStack stack(String field) {
            if (!document().has(field)) return ItemStack.EMPTY;
            return BuiltInRegistries.ITEM.get(ResourceLocation.parse(document().get(field).getAsString())).getDefaultInstance();
        }

        private void stack(String field, ItemStack stack) {
            if (stack.isEmpty() && field.equals("base_item")) document().remove(field);
            else if (!stack.isEmpty()) document().addProperty(field, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }

        private boolean baseOnly() {
            return document().has("base_only") && document().get("base_only").getAsBoolean();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private ItemSlot base;
        private ItemSlot target;
        private ItemSlot preview;
        private ItemStack sample = ItemStack.EMPTY;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = panel("dyson_compression_canvas", 166, 115);
            base = createEditorSlot(JEI_SLOT_SIZE);
            target = createEditorSlot(JEI_SLOT_SIZE);
            preview = new ItemSlot();
            bindSlotSelection(base, SlotSelection.ingredient(0));
            bindSlotSelection(target, SlotSelection.result(0));
            var grid = RecipeGridFactory.borderedGrid(3, 3, JEI_SLOT_SIZE,
                    (index, row, column) -> createItemIcon(sample, JEI_SLOT_SIZE));
            preview.slotStyle(style -> style.showItemTooltips(true));
            return centered(panel.addChildren(label(Component.literal("基础物品"), 8, 2, 58),
                    standardSlot(base, "dyson_compression_base", 16, 16),
                    label(Component.literal("压缩物品"), 99, 2, 58), standardSlot(target, "dyson_compression_target", 113, 16),
                    at(grid, 9, 44, 66, 66), arrow(80, 62), standardSlot(preview, "dyson_compression_preview", 113, 61)));
        }

        @Override public void load() {
            base.setItem(getData().stack("base_item"), false);
            target.setItem(getData().stack("item"), false);
            updatePreview();
        }

        @Override public void save() {}

        private void change(String field, ItemStack stack) {
            getData().stack(field, stack);
            sample = ItemStack.EMPTY;
            if (stack.isEmpty() && field.equals("base_item") && getData().baseOnly()) {
                getData().document().addProperty("base_only", false);
            }
            reloadCanvas();
        }

        private void updatePreview() {
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            var recipe = (CraftingRecipe) getData().compile(entry.getType());
            var input = CraftingInput.of(3, 3, Collections.nCopies(9, sample));
            preview.setItem(recipe.matches(input, level) ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY, false);
        }

        @Override public void initVisualState() {
            var basic = getData().stack("base_item");
            var compressed = getData().stack("item");
            sample = basic.isEmpty() ? compressed : basic;
            if (!getData().baseOnly()) sample = compressed;
            super.initVisualState();
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            var selection = navigationView.getSlotSelection();
            if (selection.kind() == SlotSelection.Kind.INGREDIENT) {
                content.addChildren(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("基础物品",
                                () -> getData().stack("base_item"), stack -> change("base_item", stack))),
                        RecipeEditorUi.textButton(Component.literal("移除基础物品"), null, event -> change("base_item", ItemStack.EMPTY)));
            } else if (selection.kind() == SlotSelection.Kind.RESULT) {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("压缩物品",
                        () -> getData().stack("item"), stack -> change("item", stack))));
            } else return false;
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            if (!getData().stack("base_item").isEmpty()) {
                content.addChild(switchField("只接受基础物品", getData().baseOnly(), value -> {
                    getData().document().addProperty("base_only", value);
                    reloadCanvas();
                }));
            }
            content.addChild(sectionTitle("9 份材料；产物等级由原生压缩算法计算"));
        }
    }
}
