package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_transformations", modID = "anvilcraft")
public final class AnvilTransformationEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation DEFORMATION = id("deformation");
    private static final ResourceLocation PERMUTATION = id("permutation");
    private static final ResourceLocation MOB = id("mob_transform");
    private static final ResourceLocation MOB_WITH_ITEM = id("mob_transform_with_item");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("anvilcraft", path); }
    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(DEFORMATION, "变形锻造", id("deformation_smithing_template"));
        register(PERMUTATION, "置换锻造", id("permutation_smithing_template"));
        register(MOB, "生物转换", ResourceLocation.withDefaultNamespace("lightning_rod"));
        register(MOB_WITH_ITEM, "材料催化生物转换", ResourceLocation.withDefaultNamespace("lightning_rod"));
    }

    private void register(ResourceLocation type, String title, ResourceLocation icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, icon));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && List.of(DEFORMATION, PERMUTATION, MOB, MOB_WITH_ITEM)
                .contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var document = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(document)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var document = json(switch (type.getPath()) {
                case "deformation" -> """
                        {"inputs":["minecraft:iron_sword","minecraft:iron_axe"],"material":{"type":"anvilcraft:repair_material","cost":1}}
                        """;
                case "permutation" -> """
                        {"input":{"items":"minecraft:iron_pickaxe"},"options":[{"material":{"type":"anvilcraft:empty"},"result":"minecraft:diamond_pickaxe"}]}
                        """;
                case "mob_transform" -> """
                        {"input":"minecraft:allay","results":[{"result_entity_type":"minecraft:vex","probability":1}]}
                        """;
                case "mob_transform_with_item" -> """
                        {"input":"minecraft:zombie","ingredients":[{"items":"minecraft:anvil"}],"chance_percent_per_item":5,
                         "special_result":{"result_entity_type":"minecraft:giant","probability":1},"item_result":{"id":"anvilcraft:giant_anvil"}}
                        """;
                default -> throw new IllegalArgumentException(type.toString());
            });
            document.addProperty("type", type.toString());
            document(document);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(270).gapAll(5).paddingAll(5));
        private final List<Consumer<UIElement>> details = new ArrayList<>();

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
        @Override public UIElement createCanvas() { return body.setId("anvilcraft_" + entry.getType().getPath() + "_canvas"); }
        @Override public void save() {}

        @Override public void load() {
            details.clear();
            body.clearAllChildren();
            var document = getData().document();
            if (entry.isType(DEFORMATION)) deformation(document);
            else if (entry.isType(PERMUTATION)) permutation(document);
            else transform(document);
        }

        private void deformation(JsonObject document) {
            var items = document.getAsJsonArray("inputs");
            var strip = row();
            for (int index = 0; index < items.size(); index++) {
                int position = index;
                strip.addChild(item("轮换装备 " + (index + 1), display(items.get(index)), stack -> {
                    items.set(position, new JsonPrimitive(itemId(stack))); refresh();
                }, content -> {
                    if (items.size() > 1) content.addChild(remove("移除此装备", items, position));
                }, false));
            }
            body.addChildren(sectionTitle("装备轮换顺序"), strip, canvasAction("add_item", "添加轮换装备", () -> {
                items.add("minecraft:iron_sword"); refresh();
            }));
        }

        private void permutation(JsonObject document) {
            body.addChildren(sectionTitle("原装备"), predicate("置换基底", document.getAsJsonObject("input"), content -> {}), sectionTitle("置换选项"));
            var options = document.getAsJsonArray("options");
            for (int index = 0; index < options.size(); index++) {
                int position = index;
                var option = options.get(index).getAsJsonObject();
                var result = option.get("result");
                var encoded = result.isJsonObject() ? result.getAsJsonObject().get("result") : result;
                var slot = item("置换产物 " + (index + 1), display(encoded), stack -> {
                    if (result.isJsonObject()) result.getAsJsonObject().addProperty("result", itemId(stack));
                    else option.addProperty("result", itemId(stack));
                    refresh();
                }, content -> {
                    material(content, option.getAsJsonObject("material"), value -> option.add("material", value));
                    if (result.isJsonObject()) resultModifiers(content, result.getAsJsonObject());
                    if (options.size() > 1) content.addChild(remove("移除此置换", options, position));
                }, false);
                body.addChild(row().addChildren(slot, sectionTitle(display(encoded).getHoverName().getString())));
            }
            body.addChild(canvasAction("add_option", "添加置换选项", () -> {
                options.add(json("{\"material\":{\"type\":\"anvilcraft:empty\"},\"result\":\"minecraft:iron_pickaxe\"}")); refresh();
            }));
        }

        private void material(UIElement content, JsonObject material, Consumer<JsonObject> replace) {
            var mode = ResourceLocation.parse(material.get("type").getAsString()).getPath();
            var choices = new ArrayList<>(List.of("empty", "repair_material", "custom", "and", "or"));
            if (!choices.contains(mode)) choices.add(mode);
            content.addChild(selector("置换耗材", choices, mode, value -> Component.literal(switch (value) {
                case "empty" -> "不消耗";
                case "repair_material" -> "装备修复材料";
                case "custom" -> "指定消耗";
                case "and" -> "同时满足";
                case "or" -> "满足其一";
                default -> value;
            }), value -> {
                var next = new JsonObject();
                next.addProperty("type", id(value).toString());
                if (value.equals("repair_material")) next.addProperty("cost", 1);
                if (value.equals("custom")) next.add("predicate", json("{\"items\":\"minecraft:iron_ingot\"}"));
                if (value.equals("and") || value.equals("or")) {
                    var rules = new JsonArray();
                    rules.add(material.deepCopy());
                    next.add("predicates", rules);
                }
                replace.accept(next); reloadProperties();
            }));
            switch (mode) {
                case "repair_material" -> content.addChild(number(material, "修复材料消耗量", "cost", 1, 1));
                case "custom" -> predicateProperties(content, material.getAsJsonObject("predicate"), this::refresh);
                case "and", "or" -> {
                    var predicates = material.getAsJsonArray("predicates");
                    for (int index = 0; index < predicates.size(); index++) {
                        int position = index;
                        material(content, predicates.get(index).getAsJsonObject(), value -> predicates.set(position, value));
                        if (predicates.size() > 1) content.addChild(WorkbenchTheme.button("移除耗材条件", () -> {
                            predicates.remove(position); reloadProperties();
                        }));
                    }
                    content.addChild(WorkbenchTheme.button("添加耗材条件", () -> {
                        predicates.add(json("{\"type\":\"anvilcraft:repair_material\",\"cost\":1}")); reloadProperties();
                    }));
                }
            }
        }

        private void resultModifiers(UIElement content, JsonObject result) {
            if (!result.has("modifiers")) return;
            var modifiers = result.getAsJsonArray("modifiers");
            for (int index = 0; index < modifiers.size(); index++) {
                int position = index;
                var modifier = modifiers.get(index).getAsJsonObject();
                var type = modifier.get("type").getAsString();
                content.addChild(sectionTitle(type.equals("anvilcraft:remove_data") ? "移除以下数据组件" : type));
                if (type.equals("anvilcraft:remove_data")) {
                    var types = modifier.getAsJsonArray("types");
                    for (int componentIndex = 0; componentIndex < types.size(); componentIndex++) {
                        int selected = componentIndex;
                        var current = ResourceLocation.parse(types.get(selected).getAsString());
                        content.addChild(RecipeSearchComponents.catalog("数据组件", () -> current, value -> types.set(selected, new JsonPrimitive(value.toString())),
                                this::reloadProperties, BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().sorted().toList(),
                                value -> Component.literal(value.toString()), current));
                    }
                }
                content.addChild(WorkbenchTheme.button("移除此产物规则", () -> { modifiers.remove(position); reloadProperties(); }));
            }
        }

        private void transform(JsonObject document) {
            body.addChildren(sectionTitle("原生物"), canvasForm("input_entity", "被转换生物",
                    content -> content.addChild(entity("被转换生物", document, "input"))));
            if (entry.isType(MOB_WITH_ITEM)) {
                var ingredients = document.getAsJsonArray("ingredients");
                var strip = row();
                for (int index = 0; index < ingredients.size(); index++) {
                    int position = index;
                    strip.addChild(predicate("催化物 " + (index + 1), ingredients.get(index).getAsJsonObject(), content -> {
                        if (ingredients.size() > 1) content.addChild(remove("移除此催化物", ingredients, position));
                    }));
                }
                body.addChildren(sectionTitle("催化材料"), strip, canvasAction("add_catalyst", "添加催化物", () -> {
                    ingredients.add(json("{\"items\":\"minecraft:anvil\"}")); refresh();
                }), sectionTitle("转换结果"), canvasForm("special_entity", "目标生物", content ->
                        content.addChild(entity("目标生物", document.getAsJsonObject("special_result"), "result_entity_type"))));
                var stack = ItemStack.CODEC.parse(ops(), document.get("item_result")).getOrThrow();
                body.addChild(item("转换后的物品", stack, value -> {
                    document.add("item_result", ItemStack.CODEC.encodeStart(ops(), value).getOrThrow()); refresh();
                }, content -> {}, true));
                return;
            }
            var results = document.getAsJsonArray("results");
            body.addChild(sectionTitle("生物转换结果"));
            for (int index = 0; index < results.size(); index++) {
                int position = index;
                var result = results.get(index).getAsJsonObject();
                var line = row().addChild(canvasForm("entity_" + index, "生成生物 " + (index + 1), content ->
                        content.addChildren(entity("生成生物", result, "result_entity_type"), probability(result))));
                if (results.size() > 1) line.addChild(canvasAction("remove_entity_" + index, "移除结果", () -> {
                    results.remove(position); refresh();
                }));
                body.addChild(line);
            }
            body.addChild(canvasAction("add_entity", "添加生物结果", () -> {
                results.add(json("{\"result_entity_type\":\"minecraft:vex\",\"probability\":1}")); refresh();
            }));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var document = getData().document();
            if (entry.isType(DEFORMATION)) material(content, document.getAsJsonObject("material"), next -> document.add("material", next));
            if (entry.isType(MOB_WITH_ITEM)) content.addChildren(number(document, "每件材料增加概率 (%)", "chance_percent_per_item", 5, 0),
                    probability(document.getAsJsonObject("special_result")));
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0 || index >= details.size()) return false;
            details.get(index).accept(content);
            return true;
        }

        private UIElement entity(String title, JsonObject owner, String key) {
            return RecipeSearchComponents.entityType(title, () -> ResourceLocation.parse(owner.get(key).getAsString()),
                    value -> owner.addProperty(key, value.toString()), () -> {}, EntityType.ZOMBIE);
        }

        private UIElement predicate(String title, JsonObject predicate, Consumer<UIElement> more) {
            var index = details.size();
            details.add(content -> { content.addChild(sectionTitle(title)); predicateProperties(content, predicate, this::refresh); more.accept(content); });
            var slot = createEditorSlot(SLOT_SIZE).setItem(display(predicate.get("items")), false);
            slot.style(style -> style.tooltips(Component.literal(title)));
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return slot;
        }

        static void predicateProperties(UIElement content, JsonObject predicate, Runnable refresh) {
            var encoded = predicate.get("items");
            var mode = encoded == null ? "不限" : encoded.isJsonArray() ? "物品清单" : encoded.getAsString().startsWith("#") ? "物品标签" : "单一物品";
            content.addChildren(selector("匹配方式", List.of("不限", "单一物品", "物品清单", "物品标签"), mode, Component::literal, value -> {
                switch (value) {
                    case "不限" -> predicate.remove("items");
                    case "物品标签" -> predicate.addProperty("items", "#c:ingots/iron");
                    case "物品清单" -> { var choices = new JsonArray(); choices.add("minecraft:iron_ingot"); predicate.add("items", choices); }
                    default -> predicate.addProperty("items", "minecraft:iron_ingot");
                }
                refresh.run();
            }));
            if (!predicate.has("count") || predicate.get("count").isJsonPrimitive()) content.addChild(number(predicate, "材料数量", "count", 1, 1));
            if (mode.equals("物品标签")) content.addChild(PropertiesView.createItemTagConfigurator(ResourceLocation.parse(encoded.getAsString().substring(1)), value -> {
                predicate.addProperty("items", "#" + value.location()); refresh.run();
            }));
            else if (mode.equals("单一物品")) content.addChild(picker("材料", display(encoded), value -> {
                predicate.addProperty("items", itemId(value)); refresh.run();
            }, false));
            else if (mode.equals("物品清单")) {
                var items = encoded.getAsJsonArray();
                for (int index = 0; index < items.size(); index++) {
                    int position = index;
                    content.addChild(picker("备选材料", display(items.get(index)), value -> {
                        items.set(position, new JsonPrimitive(itemId(value))); refresh.run();
                    }, false));
                    if (items.size() > 1) content.addChild(WorkbenchTheme.button("移除备选材料", () -> { items.remove(position); refresh.run(); }));
                }
                content.addChild(WorkbenchTheme.button("添加备选材料", () -> { items.add("minecraft:iron_ingot"); refresh.run(); }));
            }
            if (predicate.has("predicates")) content.addChild(sectionTitle("原生组件匹配条件随配方保留"));
        }

        private UIElement item(String title, ItemStack stack, Consumer<ItemStack> write, Consumer<UIElement> more, boolean count) {
            var index = details.size();
            details.add(content -> { content.addChild(picker(title, stack, write, count)); more.accept(content); });
            var slot = createEditorSlot(SLOT_SIZE).setItem(stack, false);
            slot.style(style -> style.tooltips(Component.literal(title)));
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return slot;
        }

        private static UIElement picker(String title, ItemStack stack, Consumer<ItemStack> write, boolean count) {
            var picker = PropertiesView.createItemStackConfigurator(title, () -> stack, value -> { if (!value.isEmpty()) write.accept(value); });
            return count ? picker : PropertiesView.removeCountConfig(picker);
        }

        private static UIElement probability(JsonObject result) {
            return floatField("转换概率 (%)", (result.has("probability") ? result.get("probability").getAsFloat() : 1) * 100, 0, 100,
                    value -> result.addProperty("probability", value / 100));
        }

        private static UIElement number(JsonObject owner, String title, String key, int fallback, int min) {
            return intField(title, owner.has(key) ? owner.get(key).getAsInt() : fallback, min, Integer.MAX_VALUE, value -> owner.addProperty(key, value));
        }

        private UIElement remove(String label, JsonArray array, int position) {
            return WorkbenchTheme.button(label, () -> { array.remove(position); selectRecipe(); refresh(); });
        }

        private static UIElement row() {
            return RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        }

        private static String itemId(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }

        static ItemStack display(JsonElement element) {
            if (element == null) return ItemStack.EMPTY;
            if (element.isJsonObject()) return display(element.getAsJsonObject().get("values"));
            if (element.isJsonArray()) return element.getAsJsonArray().asList().stream().map(Canvas::display)
                    .filter(stack -> !stack.isEmpty()).findFirst().orElse(ItemStack.EMPTY);
            var key = element.getAsString();
            if (!key.startsWith("#")) return BuiltInRegistries.ITEM.get(ResourceLocation.parse(key)).getDefaultInstance();
            var items = RecipeHelper.itemsFromTag(ResourceLocation.parse(key.substring(1)));
            return items.length == 0 ? ItemStack.EMPTY : items[0].copy();
        }

        private void refresh() { load(); reloadProperties(); }
    }
}
