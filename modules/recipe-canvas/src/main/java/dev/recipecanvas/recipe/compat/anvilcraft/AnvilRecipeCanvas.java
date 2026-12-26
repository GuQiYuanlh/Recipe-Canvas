package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.client.NativeJeiRecipeView;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Arrays;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;
import static dev.recipecanvas.recipe.gui.views.PropertiesView.*;

public final class AnvilRecipeCanvas extends RecipeCanvas<AnvilRecipeData> {
    private static final List<String> HEAT_TIERS = List.of("normal", "heated", "redhot", "glowing", "incandescent", "overheated");
    private UIElement body;

    public AnvilRecipeCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

    @Override public UIElement createCanvas() {
        body = column().setId("anvilcraft_canvas").layout(layout -> layout.widthPercent(100).minWidth(0).paddingRight(8).gapAll(6));
        return body;
    }

    @Override public void load() {
        if (body == null) return;
        body.clearAllChildren();
        Arrays.fill(visualIngredientSlots, null);
        java.util.Arrays.fill(visualOutputSlots, null);
        body.addChild(hasVanillaIngredientSlots() ? vanillaIngredientSlots() : items("物品原料", "ingredients", false));
        if (hasOneResult()) {
            body.addChild(row().layout(layout -> layout.gapAll(4)).addChildren(sectionTitle("加工产物"), createOutputSlot(0, SLOT_SIZE)));
            setVisualOutput(0, ItemStack.CODEC.parse(ops(), getData().document().get("result")).getOrThrow());
        } else body.addChild(items("物品产物", "results", true));
    }

    private boolean hasOneResult() {
        return switch (entry.getType().getPath()) {
            case "energy_weapon_make", "jewel_crafting" -> true;
            default -> false;
        };
    }

    private boolean hasVanillaIngredientSlots() {
        return switch (entry.getType().getPath()) {
            case "jewel_crafting", "stamping_unique_items" -> true;
            default -> false;
        };
    }

    private UIElement vanillaIngredientSlots() {
        var recipe = getData().document();
        var slots = row().layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        var ingredients = recipe.getAsJsonArray("ingredients");
        for (int index = 0; index < ingredients.size(); index++) {
            var value = Ingredient.CODEC_NONEMPTY.parse(ops(), ingredients.get(index)).getOrThrow();
            slots.addChild(createIngredientSlot(index, SLOT_SIZE));
            try {
                loadIngredientSlot(index, RecipeImporter.importIngredient(value));
            } catch (dev.recipecanvas.recipe.runtime.importer.RecipeImportException error) {
                throw new IllegalArgumentException(error);
            }
        }
        return column().layout(layout -> layout.gapAll(3)).addChildren(sectionTitle("物品原料"), slots,
                canvasAction("anvil_add_ingredient", "添加物品原料", () -> {
                    save();
                    var input = new JsonObject();
                    input.addProperty("item", "minecraft:iron_ingot");
                    recipe.getAsJsonArray("ingredients").add(input);
                    load();
                }));
    }

    private static net.minecraft.resources.RegistryOps<com.google.gson.JsonElement> ops() {
        return net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    static boolean hasCauldron(ResourceLocation type) {
        return switch (type.toString()) {
            case "anvilcraft:solid_liquid", "anvilcraft:fast_cooking", "anvilcraft:super_heating", "anvilcraft:time_warp",
                 "anvilcraft_pigsplus:precision_electromagnetic_processing" -> true;
            default -> false;
        };
    }

    @Override public void buildRecipeOverview(UIElement content) {
        if (dev.recipecanvas.RecipeCanvasMod.isJeiLoaded())
            content.addChild(NativeJeiRecipeView.referenceButton(entry, getData()::document));
    }

    @Override public boolean hasAdvancedProperties() {
        return hasCauldron(entry.getType()) || switch (entry.getType().getPath()) {
            case "item_inject", "jewel_crafting", "item_compress" -> true;
            default -> false;
        };
    }

    @Override public void buildRecipeProperties(UIElement content) {
        var recipe = getData().document();
        if (entry.getType().getPath().equals("item_inject")) {
            var input = recipe.getAsJsonObject("block_ingredient");
            if (input != null) content.addChild(blockField("承接方块", input, "blocks", true));
            var output = recipe.getAsJsonObject("block_result");
            if (output == null) content.addChild(WorkbenchTheme.button("添加生成方块", () -> {
                var block = new JsonObject();
                block.addProperty("block", "minecraft:gold_block");
                recipe.add("block_result", block);
                reloadProperties();
            }));
            else content.addChildren(blockField("生成方块", output, "block", false), WorkbenchTheme.button("移除生成方块", () -> {
                recipe.remove("block_result");
                reloadProperties();
            }));
        }
        if (hasCauldron(entry.getType())) buildCauldronProperties(content, recipe);
        switch (entry.getType().getPath()) {
            case "time_warp" -> buildHeatProperties(content, recipe);
            case "jewel_crafting" -> content.addChild(switchField("施加消失诅咒", !recipe.has("has_vanishing_curse")
                    || recipe.get("has_vanishing_curse").getAsBoolean(), value -> recipe.addProperty("has_vanishing_curse", value)));
            default -> { }
        }
        if (entry.getType().getPath().equals("item_compress")) content.addChild(intField("配方优先级",
                recipe.has("priority") ? recipe.get("priority").getAsInt() : 0,
                Integer.MIN_VALUE, Integer.MAX_VALUE, value -> recipe.addProperty("priority", value)));
    }

    private void buildCauldronProperties(UIElement content, JsonObject recipe) {
        var fluid = recipe.get("fluid");
        var condition = fluid != null && fluid.isJsonObject() ? fluid.getAsJsonObject() : null;
        var ids = condition == null ? fluid : condition.get("fluids");
        var inputs = asList(ids);
        content.addChild(sectionTitle("炼药锅流体输入"));
        for (int index = 0; index < inputs.size(); index++) {
            int position = index;
            var current = inputs.get(index).getAsString();
            content.addChildren(fluidConditionField("锅内流体", current, false, true, selected -> {
                inputs.set(position, new JsonPrimitive(selected));
                writeFluidInputs(recipe, condition, inputs);
                reloadProperties();
            }), WorkbenchTheme.button("移除此流体条件", () -> {
                inputs.remove(position);
                writeFluidInputs(recipe, condition, inputs);
                reloadProperties();
            }));
        }
        content.addChild(WorkbenchTheme.button("添加锅内流体", () -> {
            inputs.add("minecraft:water");
            writeFluidInputs(recipe, condition, inputs);
            reloadProperties();
        }));
        content.addChild(intField("消耗量（mB）", recipe.has("consume") ? recipe.get("consume").getAsInt() : 0,
                0, Integer.MAX_VALUE, amount -> {
                    if (amount == 0) recipe.remove("consume");
                    else recipe.addProperty("consume", amount);
                }));
        content.addChild(switchField("要求点燃", recipe.has("ignited") && recipe.get("ignited").getAsBoolean(), enabled -> {
            if (enabled) recipe.addProperty("ignited", true);
            else recipe.remove("ignited");
        }));
        var outputs = asList(recipe.get("transform"));
        content.addChild(sectionTitle("流体产物"));
        for (int index = 0; index < outputs.size(); index++) {
            int position = index;
            var stack = FluidStack.CODEC.parse(ops(), outputs.get(index)).getOrThrow();
            java.util.function.Consumer<FluidStack> write = changed -> {
                if (changed.isEmpty()) outputs.remove(position);
                else outputs.set(position, FluidStack.CODEC.encodeStart(ops(), changed).getOrThrow());
                writeFluidOutputs(recipe, outputs);
                reloadProperties();
            };
            content.addChildren(removeCountConfig(createFluidStackConfigurator("转换流体", () -> stack,
                            selected -> write.accept(selected.isEmpty() ? selected : selected.copyWithAmount(stack.getAmount())))),
                    intField("产出量（mB）", stack.getAmount(), 1, Integer.MAX_VALUE, amount -> write.accept(stack.copyWithAmount(amount))),
                    WorkbenchTheme.button("移除流体产物", () -> write.accept(FluidStack.EMPTY)));
        }
        content.addChildren(WorkbenchTheme.button("添加流体产物", () -> {
            outputs.add(FluidStack.CODEC.encodeStart(ops(), new FluidStack(Fluids.WATER, 250)).getOrThrow());
            writeFluidOutputs(recipe, outputs);
            reloadProperties();
        }), floatField("流体产出概率 (%)", recipe.has("chance") ? recipe.get("chance").getAsFloat() * 100 : 100, 0, 100,
                chance -> recipe.addProperty("chance", chance / 100)));
    }

    static UIElement fluidConditionField(String label, String current, boolean optional, boolean allowEmpty,
                                         Consumer<String> write) {
        String[] value = {current};
        Consumer<String> select = id -> {
            value[0] = id;
            write.accept(id);
        };
        java.util.function.Supplier<Component> display = () -> {
            if (value[0].isEmpty()) return Component.literal("不限 · 选择流体");
            if (value[0].equals("minecraft:empty")) return Component.literal("空流体");
            var id = ResourceLocation.tryParse(value[0]);
            return id == null ? Component.literal(value[0]) : BuiltInRegistries.FLUID.getOptional(id)
                    .map(fluid -> fluid.getFluidType().getDescription()).orElseGet(() -> Component.literal(value[0]));
        };
        var fluid = MaterialPicker.fieldButton(display, MaterialPicker::showFluids,
                stack -> select.accept(BuiltInRegistries.FLUID.getKey(stack.getFluid()).toString()));
        var actions = row().layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        actions.addChild(WorkbenchTheme.button("标签", () -> {
            var currentTag = value[0].startsWith("#") ? ResourceLocation.parse(value[0].substring(1))
                    : ResourceLocation.fromNamespaceAndPath("c", "water");
            ResourceLocation[] tag = {currentTag};
            var dialog = dev.recipecanvas.client.WorkbenchDialogs.form("选择流体标签");
            dialog.addContent(RecipeSearchComponents.fluidTag("流体标签", () -> tag[0], next -> tag[0] = next, () -> {}));
            dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
            dialog.addButton(WorkbenchTheme.button("使用标签", () -> {
                dialog.close();
                select.accept("#" + tag[0]);
                fluid.setText(display.get());
            }));
            dialog.show(fluid.getModularUI());
        }));
        if (allowEmpty) actions.addChild(WorkbenchTheme.button("空流体", () -> {
            select.accept("minecraft:empty");
            fluid.setText(display.get());
        }));
        if (optional) actions.addChild(WorkbenchTheme.button("清除筛选", () -> {
            select.accept("");
            fluid.setText(display.get());
        }));
        var input = column().layout(layout -> layout.widthPercent(100).gapAll(2)).addChildren(fluid, actions);
        return label == null ? input : field(label, input);
    }

    private static JsonArray asList(com.google.gson.JsonElement value) {
        if (value != null && value.isJsonArray()) return value.getAsJsonArray();
        var array = new JsonArray();
        if (value != null) array.add(value);
        return array;
    }

    private static void writeFluidInputs(JsonObject recipe, JsonObject condition, JsonArray inputs) {
        if (condition == null) recipe.add("fluid", inputs.size() == 1 ? inputs.get(0) : inputs);
        else if (inputs.isEmpty()) condition.remove("fluids");
        else condition.add("fluids", inputs.size() == 1 ? inputs.get(0) : inputs);
    }

    private static void writeFluidOutputs(JsonObject recipe, JsonArray outputs) {
        if (outputs.isEmpty()) recipe.remove("transform");
        else recipe.add("transform", outputs.size() == 1 ? outputs.get(0) : outputs);
    }

    private void buildHeatProperties(UIElement content, JsonObject recipe) {
        var conditions = recipe.has("heat") ? recipe.getAsJsonArray("heat") : new JsonArray();
        content.addChild(sectionTitle("热量条件"));
        for (int index = 0; index < conditions.size(); index++) {
            int position = index;
            var condition = conditions.get(index).getAsJsonObject();
            content.addChildren(selector("热量等级", HEAT_TIERS, condition.get("tier").getAsString(), Component::literal,
                            tier -> condition.addProperty("tier", tier)),
                    intField("持续刻数", condition.get("duration").getAsInt(), 1, Integer.MAX_VALUE,
                            ticks -> condition.addProperty("duration", ticks)),
                    WorkbenchTheme.button("移除热量条件", () -> {
                        conditions.remove(position);
                        if (conditions.isEmpty()) recipe.remove("heat");
                        reloadProperties();
                    }));
        }
        content.addChild(WorkbenchTheme.button("添加热量条件", () -> {
            var condition = new JsonObject();
            condition.addProperty("tier", "heated");
            condition.addProperty("duration", 20);
            conditions.add(condition);
            recipe.add("heat", conditions);
            reloadProperties();
        }));
    }

    @Override public void save() {
        var recipe = getData().document();
        if (hasVanillaIngredientSlots()) {
            var ingredients = new JsonArray();
            for (var value : getIngredients(recipe.getAsJsonArray("ingredients").size())) {
                ingredients.add(Ingredient.CODEC_NONEMPTY.encodeStart(ops(), value.compile()).getOrThrow());
            }
            recipe.add("ingredients", ingredients);
        }
        if (hasOneResult() && !getVisualOutput(0).getItem().isEmpty()) {
            recipe.add("result", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
        }
    }

    private UIElement items(String title, String key, boolean output) {
        var recipe = getData().document();
        var array = recipe.has(key) ? recipe.getAsJsonArray(key) : new JsonArray();
        var section = column().layout(layout -> layout.widthPercent(100).gapAll(3));
        section.addChild(sectionTitle(title));
        var slots = row().layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        for (int index = 0; index < array.size(); index++) {
            var item = array.get(index).getAsJsonObject();
            String field = output ? "id" : "items";
            var display = createEditorSlot(SLOT_SIZE);
            display.setId("anvilcraft_" + (output ? "output_" : "input_") + index);
            display.setItem(displayStack(item, field), false);
            bindSlotSelection(display, output ? SlotSelection.result(index) : SlotSelection.ingredient(index));
            if (output && index < visualOutputSlots.length) visualOutputSlots[index] = display;
            if (output && entry.getType().getPath().equals("mesh")) {
                slots.addChild(column().layout(layout -> layout.width(126).gapAll(3)).addChildren(display,
                        outputCount(item, this::load)));
            } else slots.addChild(display);
        }
        section.addChild(slots);
        section.addChild(canvasAction("anvil_add_" + key, "添加" + title, () -> {
            var item = new JsonObject();
            item.addProperty(output ? "id" : "items", output ? "minecraft:iron_nugget" : "minecraft:iron_ingot");
            array.add(item);
            recipe.add(key, array);
            load();
        }));
        return section;
    }

    @Override public boolean buildSelectedProperties(UIElement content) {
        int index = selectedSlotIndex();
        if (index < 0) return false;
        boolean output = navigationView.getSlotSelection().kind() == SlotSelection.Kind.RESULT;
        if (!output && hasVanillaIngredientSlots()) {
            super.buildIngredientProperties(content);
            content.addChild(WorkbenchTheme.button("移除此材料", () -> {
                var ingredients = getData().document().getAsJsonArray("ingredients");
                var next = new JsonArray();
                for (int position = 0; position < ingredients.size(); position++) {
                    if (position != index && !getVisualIngredient(position).isEmpty()) {
                        next.add(Ingredient.CODEC_NONEMPTY.encodeStart(ops(), getVisualIngredient(position).compile()).getOrThrow());
                    }
                }
                getData().document().add("ingredients", next);
                if (hasOneResult() && !getVisualOutput(0).getItem().isEmpty()) {
                    getData().document().add("result", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
                }
                load();
                selectRecipe();
            }));
            return true;
        }
        String key = output ? "results" : "ingredients";
        var recipe = getData().document();
        var items = recipe.getAsJsonArray(key);
        if (items == null || index >= items.size()) return false;
        var item = items.get(index).getAsJsonObject();
        content.addChild(sectionTitle(output ? "物品产物" : "物品原料"));
        content.addChild(output ? itemSlot(item, "id") : ingredient(item));
        if (output && !entry.getType().getPath().equals("mesh")) content.addChild(outputCount(item, this::reloadProperties));
        if (!output) content.addChild(intField("消耗数量", item.has("count") ? item.get("count").getAsInt() : 1,
                1, Integer.MAX_VALUE, value -> item.addProperty("count", value)));
        if (item.has("components") || item.has("predicates")) content.addChild(label(Component.literal("保留原有物品组件与匹配条件")));
        content.addChild(WorkbenchTheme.button("移除", () -> {
            items.remove(index);
            if (items.isEmpty() && output && recipe.has("block_result")) recipe.remove(key);
            load();
            selectRecipe();
        }));
        return true;
    }

    private static ItemStack displayStack(JsonObject item, String key) {
        var value = item.get(key);
        if (value == null || !value.isJsonPrimitive()) return ItemStack.EMPTY;
        String id = value.getAsString();
        if (id.startsWith("#")) {
            var choices = dev.recipecanvas.recipe.runtime.RecipeHelper.itemsFromTag(ResourceLocation.parse(id.substring(1)));
            return choices.length == 0 ? ItemStack.EMPTY : choices[0].copy();
        }
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    private UIElement ingredient(JsonObject item) {
        var items = item.get("items");
        if (items == null || !items.isJsonPrimitive() || !items.getAsJsonPrimitive().isString())
            return label(Component.literal("保留原有多物品或条件匹配"));
        String id = items.getAsString();
        boolean tag = id.startsWith("#");
        var mode = RecipeEditorUi.selector(List.of(false, true), tag, value -> Component.literal(value ? "物品标签" : "物品"), value -> {
            item.addProperty("items", value ? "#minecraft:planks" : "minecraft:iron_ingot");
            load();
            reloadProperties();
        });
        if (tag) return column().layout(layout -> layout.gapAll(3)).addChildren(mode,
                createItemTagConfigurator(ResourceLocation.parse(id.substring(1)), value -> {
                    item.addProperty("items", "#" + value.location());
                    load();
                }));
        return row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                itemSlot(item, "items").layout(layout -> layout.flexShrink(0)),
                mode.layout(layout -> layout.width(0).flex(1).minWidth(0)));
    }

    private UIElement itemSlot(JsonObject item, String key) {
        return createItemStackConfigurator("选择物品", () -> displayStack(item, key), stack -> {
            if (!stack.isEmpty()) item.addProperty(key, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            load();
            reloadProperties();
        });
    }

    static UIElement outputCount(JsonObject item, Runnable refresh) {
        var count = item.get("count");
        var distribution = count != null && count.isJsonObject() ? count.getAsJsonObject() : null;
        if (distribution != null && (!new JsonPrimitive("minecraft:binomial").equals(distribution.get("type"))
                || !distribution.has("n") || !distribution.has("p"))) return label(Component.literal("保留原有随机产量分布"));
        var mode = RecipeEditorUi.selector(List.of(false, true), distribution != null, value -> Component.literal(value ? "二项随机" : "固定产量"), value -> {
            if (value) {
                var next = new JsonObject();
                next.addProperty("type", "minecraft:binomial");
                next.addProperty("n", count == null ? 1 : count.getAsInt());
                next.addProperty("p", 1.0);
                item.add("count", next);
            } else item.addProperty("count", Math.max(1, distribution.get("n").getAsInt()));
            refresh.run();
        });
        var controls = column().layout(layout -> layout.widthPercent(100).gapAll(3)).addChild(mode);
        if (distribution == null) controls.addChild(intField("产出数量", count == null ? 1 : count.getAsInt(), 1, Integer.MAX_VALUE,
                value -> item.addProperty("count", value)));
        else controls.addChildren(intField("独立判定次数", distribution.get("n").getAsInt(), 0, Integer.MAX_VALUE, value -> distribution.addProperty("n", value)),
                fieldGroup("单次概率（0–1）", doubleField(distribution.get("p").getAsDouble(), 0, 1, value -> distribution.addProperty("p", value))));
        return controls;
    }

    private UIElement blockField(String title, JsonObject element, String key, boolean ingredient) {
        var value = element.get(key);
        ResourceLocation blockId = value != null && value.isJsonPrimitive() ? ResourceLocation.tryParse(value.getAsString()) : null;
        if (blockId == null) {
            if (ingredient && value != null && value.isJsonPrimitive() && value.getAsString().startsWith("#")) {
                var tag = ResourceLocation.parse(value.getAsString().substring(1));
                return fieldGroup(title + "标签", resourceLocationField(tag, next -> { if (next != null) element.addProperty(key, "#" + next); }));
            }
            return fieldGroup(title, label(Component.literal("保留原有方块匹配条件")));
        }
        return MaterialPicker.blockField(title, () -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(element.get(key).getAsString())),
                block -> !block.defaultBlockState().isAir(),
                block -> element.addProperty(key, BuiltInRegistries.BLOCK.getKey(block).toString()));
    }
}
