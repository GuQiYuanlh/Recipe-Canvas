package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.RecipeHelper;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_multiple_smithing", modID = "anvilcraft")
public final class MultipleSmithingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TWO = id("two_to_one_smithing");
    private static final ResourceLocation FOUR = id("four_to_one_smithing");
    private static final ResourceLocation EIGHT = id("eight_to_one_smithing");
    private static final Map<ResourceLocation, Integer> INPUTS = Map.of(TWO, 2, FOUR, 4, EIGHT, 8);
    private static final String MERGE = "anvilcraft:merge_data";
    private static final String ENCHANTMENTS = "anvilcraft:item_enchantments";
    private static final String COMPONENT = "anvilcraft:normal_data_component";

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("anvilcraft", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var type : List.of(TWO, FOUR, EIGHT)) {
            String title = INPUTS.get(type) + " 合一锻造";
            registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, ResourceLocation.withDefaultNamespace("smithing_table")));
            registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && INPUTS.containsKey(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonObject itemPredicate(String item) {
        var object = new JsonObject();
        object.addProperty("items", item);
        return object;
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("template", itemPredicate(type + "_template"));
            json.add("material", itemPredicate("minecraft:iron_ingot"));
            var inputs = new JsonArray();
            for (int index = 0; index < INPUTS.get(type); index++) inputs.add(itemPredicate("minecraft:iron_ingot"));
            json.add("inputs", inputs);
            json.addProperty("result", "minecraft:iron_block");
            document(json);
        }

        private JsonObject input(int index) {
            return switch (index) {
                case 0 -> document().getAsJsonObject("template");
                case 1 -> document().getAsJsonObject("material");
                default -> document().getAsJsonArray("inputs").get(index - 2).getAsJsonObject();
            };
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = panel("anvilcraft_multiple_smithing_canvas", 174, 96);
            panel.addChildren(label(Component.literal("模板"), 7, 7, 31), label(Component.literal("材料"), 32, 7, 31),
                    inputSlot(0, 8, 20), inputSlot(1, 34, 20), arrow(108, 43),
                    label(Component.literal("锻造产物"), 132, 21, 42), standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "anvilcraft_smithing_result", 140, 42));
            for (int index = 0; index < INPUTS.get(entry.getType()); index++) {
                panel.addChild(inputSlot(index + 2, 8 + index % 4 * 22, 44 + index / 4 * 22));
            }
            return centered(panel);
        }

        private UIElement inputSlot(int index, int left, int top) {
            var ingredient = getData().input(index);
            var shown = display(ingredient.get("items"));
            if (ingredient.has("count") && !shown.isEmpty()) shown.setCount(ingredient.get("count").getAsInt());
            var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(shown, false);
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return standardSlot(slot, "anvilcraft_smithing_input_" + index, left, top);
        }

        @Override public void load() {
            setVisualOutput(0, display(getData().document().get("result")));
        }

        @Override public void save() {
            var stack = getVisualOutput(0).getItem();
            if (!stack.isEmpty()) getData().document().addProperty("result", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }

        private static ItemStack display(JsonElement encoded) {
            if (encoded == null) return ItemStack.EMPTY;
            if (encoded.isJsonArray()) return encoded.getAsJsonArray().asList().stream().map(Canvas::display)
                    .filter(stack -> !stack.isEmpty()).findFirst().orElse(ItemStack.EMPTY);
            var item = encoded.getAsString();
            if (!item.startsWith("#")) return BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)).getDefaultInstance();
            var candidates = RecipeHelper.itemsFromTag(ResourceLocation.parse(item.substring(1)));
            return candidates.length == 0 ? ItemStack.EMPTY : candidates[0].copy();
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0) return false;
            if (navigationView.getSlotSelection().kind() == SlotSelection.Kind.RESULT) {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("锻造产物",
                        () -> getVisualOutput(0).getItem(), stack -> setVisualOutput(0, stack))));
                return true;
            }
            var predicate = getData().input(index);
            var encoded = predicate.get("items");
            var mode = encoded.isJsonArray() ? "物品清单" : encoded.getAsString().startsWith("#") ? "物品标签" : "单一物品";
            content.addChildren(sectionTitle(index == 0 ? "模板" : index == 1 ? "催化材料" : "输入 " + (index - 1)),
                    selector("匹配方式", List.of("单一物品", "物品清单", "物品标签"), mode, Component::literal, value -> {
                        if (value.equals("物品清单")) {
                            var list = new JsonArray();
                            list.add("minecraft:iron_ingot");
                            predicate.add("items", list);
                        } else predicate.addProperty("items", value.equals("物品标签") ? "#c:ingots/iron" : "minecraft:iron_ingot");
                        refresh();
                    }), intField("消耗数量", predicate.has("count") ? predicate.get("count").getAsInt() : 1,
                            1, Integer.MAX_VALUE, count -> { predicate.addProperty("count", count); refresh(); }));
            if (mode.equals("物品标签")) {
                content.addChild(PropertiesView.createItemTagConfigurator(ResourceLocation.parse(encoded.getAsString().substring(1)), value -> {
                    predicate.addProperty("items", "#" + value.location()); refresh();
                }));
            } else if (mode.equals("物品清单")) {
                var items = encoded.getAsJsonArray();
                for (int position = 0; position < items.size(); position++) {
                    int choice = position;
                    content.addChild(itemPicker("备选物品 " + (choice + 1), items.get(choice), value -> {
                        items.set(choice, new JsonPrimitive(value)); refresh();
                    }));
                    if (items.size() > 1) content.addChild(WorkbenchTheme.button("移除备选", () -> { items.remove(choice); refresh(); }));
                }
                content.addChild(WorkbenchTheme.button("添加备选", () -> { items.add("minecraft:iron_ingot"); refresh(); }));
            } else content.addChild(itemPicker("物品", encoded, next -> { predicate.addProperty("items", next); refresh(); }));
            return true;
        }

        private static UIElement itemPicker(String title, JsonElement initial, Consumer<String> set) {
            return PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(title, () -> display(initial), stack -> {
                if (!stack.isEmpty()) set.accept(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            var modifiers = json.has("modifiers") ? json.getAsJsonArray("modifiers") : new JsonArray();
            content.addChild(sectionTitle("产物组件继承"));
            for (int index = 0; index < modifiers.size(); index++) {
                int position = index;
                var modifier = modifiers.get(position).getAsJsonObject();
                if (MERGE.equals(modifier.get("type").getAsString())) buildMerge(content, modifier);
                else content.addChild(sectionTitle(modifier.get("type").getAsString()));
                content.addChild(WorkbenchTheme.button("移除该产物规则", () -> {
                    modifiers.remove(position); if (modifiers.isEmpty()) json.remove("modifiers"); reloadProperties();
                }));
            }
            content.addChild(WorkbenchTheme.button("添加组件继承", () -> {
                var merge = new JsonObject();
                merge.addProperty("type", MERGE);
                merge.add("types", new JsonArray());
                modifiers.add(merge);
                json.add("modifiers", modifiers);
                reloadProperties();
            }));
        }

        private void buildMerge(UIElement content, JsonObject merge) {
            var transfers = merge.getAsJsonArray("types");
            var choices = new ArrayList<String>();
            for (int index = 0; index < INPUTS.get(entry.getType()); index++) choices.add("input." + index);
            for (int index = 0; index < transfers.size(); index++) {
                int position = index;
                var transfer = transfers.get(index).getAsJsonObject();
                var type = transfer.get("type").getAsString();
                if (type.equals(COMPONENT) || type.equals(ENCHANTMENTS)) {
                    var input = transfer.get("input").getAsString();
                    var component = ResourceLocation.parse(transfer.get("component").getAsString());
                    var options = new ArrayList<>(choices);
                    if (!options.contains(input)) options.add(input);
                    content.addChildren(selector("读取来源", options, input,
                                    value -> Component.literal(value.startsWith("input.") ? "输入 " + (Integer.parseInt(value.substring(6)) + 1) : value),
                                    value -> transfer.addProperty("input", value)),
                            selector("继承方式", List.of(COMPONENT, ENCHANTMENTS), type,
                                    value -> Component.literal(value.equals(ENCHANTMENTS) ? "合并附魔" : "复制组件"),
                                    value -> {
                                        transfer.addProperty("type", value);
                                        transfer.addProperty("component", value.equals(ENCHANTMENTS) ? "minecraft:enchantments" : "minecraft:custom_name");
                                        reloadProperties();
                                    }), RecipeSearchComponents.catalog("数据组件", () -> component, value -> transfer.addProperty("component", value.toString()),
                                    () -> {}, BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().sorted().toList(),
                                    value -> Component.literal(value.toString()), component));
                } else content.addChild(sectionTitle(type));
                content.addChild(WorkbenchTheme.button("移除此来源", () -> { transfers.remove(position); reloadProperties(); }));
            }
            content.addChild(WorkbenchTheme.button("选择组件来源", () -> {
                var row = new JsonObject();
                row.addProperty("type", COMPONENT);
                row.addProperty("input", choices.getFirst());
                row.addProperty("component", "minecraft:custom_name");
                transfers.add(row);
                reloadProperties();
            }));
        }

        private void refresh() { save(); navigationView.loadCanvas(); }
    }
}
