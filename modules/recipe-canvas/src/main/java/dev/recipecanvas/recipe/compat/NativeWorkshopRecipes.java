package dev.recipecanvas.recipe.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.NativeIngredientSlots;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "native_workshop_sources")
public final class NativeWorkshopRecipes implements RecipeAdapter, RecipeImportHandler {
    private enum Layout {
        ANVIL("ae2mm:anvil", "铁砧加工", "minecraft:anvil"),
        DRYING("twilightforest:drying", "干燥", "twilightforest:drying_rack"),
        UNCRAFT("twilightforest:uncrafting", "拆解", "twilightforest:uncrafting_table"),
        REPAIR("twilightforest:scepter_repair", "权杖维修", "minecraft:crafting_table"),
        SMITH("twilightforest:no_template_smithing", "无模板锻造", "minecraft:smithing_table"),
        SHAPED("twilightforest:travellers_gear_modifier_shaped_recipe", "旅行装备 · 有序改造", "minecraft:crafting_table"),
        SHAPELESS("twilightforest:travellers_gear_modifier_shapeless_recipe", "旅行装备 · 无序改造", "minecraft:crafting_table");

        final ResourceLocation type;
        final String title;
        final ResourceLocation station;

        Layout(String type, String title, String station) {
            this.type = ResourceLocation.parse(type);
            this.title = title;
            this.station = ResourceLocation.parse(station);
        }

        static Layout find(ResourceLocation type) {
            for (var layout : values()) if (layout.type.equals(type)) return layout;
            return null;
        }

        int slots() {
            return switch (this) {
                case DRYING -> 1;
                case ANVIL, SMITH -> 2;
                case REPAIR -> 8;
                default -> 9;
            };
        }

        String list() {
            return switch (this) {
                case ANVIL -> "input";
                case REPAIR -> "repair_ingredients";
                case SHAPELESS -> "ingredients";
                default -> null;
            };
        }
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var layout : Layout.values()) {
            if (!ModList.get().isLoaded(layout.type.getNamespace())) continue;
            var category = layout.station;
            if (!category.equals(RecipeEditorTypes.CRAFTING_TABLE) && !category.equals(RecipeEditorTypes.SMITHING_TABLE)) {
                category = layout.type;
                registerCategory(RecipeEditorCategory.of(category, layout.title, layout.type.getNamespace(), layout.type, layout.station));
            }
            registerEditorType(RecipeEditorType.fromSource(layout.type, category, layout.title, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Layout.find(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value());
        var type = ResourceLocation.parse(json.get("type").getAsString());
        var layout = Layout.find(type);
        if (layout.list() != null && json.getAsJsonArray(layout.list()).size() > layout.slots())
            throw new IllegalArgumentException("材料超出可编辑范围");
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder model) {
            var layout = Layout.find(type);
            if (layout.list() != null) model.item(layout.list(), RecipeModel.Role.INPUT, RecipeModel.Slots.COMPACT);
            switch (layout) {
                case ANVIL -> model.item("output", RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE);
                case SMITH -> model.input("base").input("addition");
                case REPAIR -> model.input("scepter").parameter("durability", RecipeModel.Resource.VALUE, "");
                case DRYING -> model.input("input").result().parameter("filter_time", RecipeModel.Resource.TIME, "tick");
                case UNCRAFT -> model.input("input").parameter("input_count", RecipeModel.Resource.VALUE, "")
                        .parameter("cost", RecipeModel.Resource.VALUE, "").item("pattern", RecipeModel.Role.OUTPUT, RecipeModel.Slots.FIXED)
                        .item("key", RecipeModel.Role.OUTPUT, RecipeModel.Slots.FIXED);
                case SHAPED -> model.item("pattern", RecipeModel.Role.INPUT, RecipeModel.Slots.FIXED)
                        .parameter("is_rotated", RecipeModel.Resource.VALUE, "");
                case SHAPELESS -> { }
            }
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final Layout layout;
        private final NativeIngredientSlots materials = new NativeIngredientSlots(this, 10);
        private final RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());

        public Canvas(NavigationView navigation, RecipeEntry entry) {
            super(navigation, entry);
            layout = Layout.find(entry.getType());
        }

        @Override public boolean inlineRecipeProperties() { return true; }

        private UIElement material(int index, int left, int top) {
            return standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "native_material_" + index, left, top);
        }

        @Override public UIElement createCanvas() {
            var panel = panel("native_" + layout.name().toLowerCase(java.util.Locale.ROOT), 150, 74);
            if (layout == Layout.UNCRAFT) panel.addChildren(material(9, 12, 28), arrow(48, 29));
            if (layout == Layout.DRYING || layout == Layout.ANVIL) {
                panel.addChildren(arrow(66, 29), standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "native_result", 103, 28));
            }
            int left = switch (layout) {
                case UNCRAFT -> 82;
                case DRYING -> 32;
                case ANVIL -> 11;
                case SMITH -> 49;
                default -> 46;
            };
            for (int index = 0; index < layout.slots(); index++) {
                int column = index % 3;
                int top = layout.slots() <= 2 ? 28 : 8 + index / 3 * 20;
                panel.addChild(material(index, left + column * 20, top));
            }
            return centered(panel);
        }

        private String resultKey() { return layout == Layout.ANVIL ? "output" : "result"; }

        @Override public void load() {
            var json = getData().document();
            if (layout.list() != null) materials.loadList(json.getAsJsonArray(layout.list()), layout.slots());
            switch (layout) {
                case SMITH -> { materials.load(0, json.get("base")); materials.load(1, json.get("addition")); }
                case DRYING -> materials.load(0, json.get("input"));
                case SHAPED -> materials.loadGrid(json.getAsJsonObject("pattern"), 3);
                case UNCRAFT -> { materials.loadGrid(json, 3); materials.load(9, json.get("input")); }
                default -> { }
            }
            if (layout == Layout.DRYING || layout == Layout.ANVIL)
                setVisualOutput(0, ItemStack.CODEC.parse(ops, json.get(resultKey())).getOrThrow());
        }

        @Override public void save() {
            var json = getData().document();
            if (layout.list() != null) json.add(layout.list(), materials.compact(layout.slots()));
            switch (layout) {
                case SMITH -> { json.add("base", materials.read(0)); json.add("addition", materials.read(1)); }
                case DRYING -> json.add("input", materials.read(0));
                case SHAPED -> materials.saveGrid(json.getAsJsonObject("pattern"), 3);
                case UNCRAFT -> { materials.saveGrid(json, 3); json.add("input", materials.read(9)); }
                default -> { }
            }
            if (layout == Layout.DRYING || layout == Layout.ANVIL) {
                var stack = getVisualOutput(0).getItem();
                if (stack.isEmpty()) json.remove(resultKey());
                else if (!json.has(resultKey()) || !ItemStack.matches(stack, ItemStack.CODEC.parse(ops, json.get(resultKey())).getOrThrow()))
                    json.add(resultKey(), ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            switch (layout) {
                case DRYING -> content.addChild(intField("干燥时间 (tick)", json.get("filter_time").getAsInt(), 1, Integer.MAX_VALUE,
                        value -> json.addProperty("filter_time", value)));
                case UNCRAFT -> content.addChildren(intField("输入数量", json.has("input_count") ? json.get("input_count").getAsInt() : 1, 1, 99,
                                value -> json.addProperty("input_count", value)),
                        intField("拆解消耗", json.has("cost") ? json.get("cost").getAsInt() : 0, 0, Integer.MAX_VALUE,
                                value -> json.addProperty("cost", value)));
                case REPAIR -> content.addChildren(field("权杖", PropertiesView.createItemStackConfigurator("权杖",
                                () -> BuiltInRegistries.ITEM.get(ResourceLocation.parse(json.get("scepter").getAsString())).getDefaultInstance(),
                                stack -> !stack.isEmpty(), stack -> json.addProperty("scepter", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()), Runnable::run, false)),
                        intField("修复耐久", json.get("durability").getAsInt(), 1, Integer.MAX_VALUE, value -> json.addProperty("durability", value)));
                case SHAPED, SHAPELESS -> {
                    content.addChildren(sectionTitle("装备改造"), RecipeEditorUi.label(Component.literal(json.get("modifier_key").getAsString())));
                    if (layout == Layout.SHAPED) content.addChild(switchField("旋转图案", json.has("is_rotated") && json.get("is_rotated").getAsBoolean(),
                            value -> json.addProperty("is_rotated", value)));
                }
                case SMITH -> {
                    content.addChild(sectionTitle("继承基础装备并追加组件"));
                    if (json.has("additional_data")) json.getAsJsonObject("additional_data").keySet().forEach(key ->
                            content.addChild(RecipeEditorUi.label(Component.literal(key))));
                }
                default -> { }
            }
        }
    }
}
