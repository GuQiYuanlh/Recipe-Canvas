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
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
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
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_world_workstations", modID = "anvilcraft")
public final class AnvilWorldEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation LASER = id("laser_hit");
    private static final ResourceLocation SQUEEZE = id("squeezing");
    private static final ResourceLocation COLLISION = id("anvil_collision");
    private static final ResourceLocation PORTAL = id("portal_conversion");
    private static final ResourceLocation ACTIVE_FOUNTAIN = id("mineral_fountain_active");
    private static final ResourceLocation PASSIVE_FOUNTAIN = id("mineral_fountain_passive");
    private static final ResourceLocation REPLACEMENT_FOUNTAIN = id("mineral_fountain_replacement");
    private static final ResourceLocation WORLD = ResourceLocation.parse("anvillib_recipe:in_world_recipe");
    private static final List<ResourceLocation> TYPES = List.of(LASER, SQUEEZE, COLLISION, PORTAL, ACTIVE_FOUNTAIN,
            PASSIVE_FOUNTAIN, REPLACEMENT_FOUNTAIN);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("anvilcraft", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(LASER, "激光加工", id("laser_emitter"));
        register(SQUEEZE, "铁砧挤压", ResourceLocation.withDefaultNamespace("cauldron"));
        register(COLLISION, "铁砧碰撞", ResourceLocation.withDefaultNamespace("anvil"));
        register(PORTAL, "传送门方块转换", ResourceLocation.withDefaultNamespace("ender_eye"));
        register(ACTIVE_FOUNTAIN, "矿泉主动转化", id("mineral_fountain"));
        register(PASSIVE_FOUNTAIN, "矿泉被动生成", id("mineral_fountain"));
        register(REPLACEMENT_FOUNTAIN, "矿泉产物置换", id("mineral_fountain"));
    }

    private void register(ResourceLocation type, String name, ResourceLocation icon) {
        registerCategory(RecipeEditorCategory.of(type, name, type.getNamespace(), type, icon));
        registerEditorType(RecipeEditorType.of(type, type, name, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && TYPES.contains(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonObject parse(String literal) { return JsonParser.parseString(literal).getAsJsonObject(); }

    @LDLRegister(registry = RecipeAdapter.ID, name = "anvillib_world_recipe", modID = "anvillib_recipe")
    public static final class Anvillib implements RecipeAdapter, RecipeImportHandler {
        @Override public RecipeImportHandler importHandler() { return this; }

        @Override public void registerEditorTypes() {
            registerCategory(RecipeEditorCategory.of(WORLD, "世界交互配方", WORLD.getNamespace(), WORLD, ResourceLocation.withDefaultNamespace("anvil")));
            registerEditorType(RecipeEditorType.of(WORLD, WORLD, "世界交互配方", Data.class, Canvas.class));
        }

        @Override public boolean canImport(RecipeHolder<?> holder) {
            return holder != null && WORLD.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
        }

        @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
            var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
            return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), WORLD).setData(new Data().document(json)));
        }
    }

    private static JsonArray entries(JsonObject owner, String key) {
        if (!owner.has(key)) return new JsonArray();
        var value = owner.get(key);
        if (value.isJsonArray()) return value.getAsJsonArray();
        var list = new JsonArray();
        list.add(value);
        return list;
    }

    public static final class Data extends NativeRecipeData {
        @Override public JsonObject documentForWrite() {
            var recipe = super.documentForWrite();
            if (!new JsonPrimitive(COLLISION.toString()).equals(recipe.get("type"))) return recipe;
            for (var value : entries(recipe, "output_items")) {
                var output = value.getAsJsonObject();
                var count = output.get("count");
                if (count instanceof JsonObject provider && new JsonPrimitive("minecraft:constant").equals(provider.get("type"))) {
                    count = provider.get("value");
                }
                if (count == null || count instanceof JsonPrimitive number && number.isNumber()) {
                    // The native collision category indexes binomial drops, including guaranteed outputs.
                    var guaranteed = new JsonObject();
                    guaranteed.addProperty("type", "minecraft:binomial");
                    guaranteed.add("n", count == null ? new JsonPrimitive(1) : count);
                    guaranteed.addProperty("p", 1.0);
                    output.add("count", guaranteed);
                }
            }
            return recipe;
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            var json = switch (type.getPath()) {
                case "laser_hit" -> parse("""
                        {"input":{"blocks":"minecraft:stone"},"laser_strength":1,"hit_time":20,"result_block":{"Name":"minecraft:cobblestone"}}
                        """);
                case "squeezing" -> parse("""
                        {"ingredient":{"blocks":"minecraft:wet_sponge"},"result":{"block":"minecraft:sponge"},
                         "fluid":[],"transform":{"id":"minecraft:water","amount":250}}
                        """);
                case "anvil_collision" -> parse("""
                        {"anvil":{"blocks":"minecraft:anvil"},"hitBlock":{"blocks":"minecraft:stone"},"consume":false,
                         "speed":20,"transform_blocks":[],"output_items":[{"id":"minecraft:cobblestone"}]}
                        """);
                case "portal_conversion" -> parse("""
                        {"portal":"minecraft:end_portal","input":{"blocks":"minecraft:damaged_anvil"},
                         "result":{"block":"anvilcraft:spectral_anvil","chance":0.01}}
                        """);
                case "mineral_fountain_active" -> parse("""
                        {"from_block":{"blocks":"minecraft:deepslate"},"to_block":{"block":"anvilcraft:deepslate_tin_ore"},
                         "around":[{"block":{"blocks":"#c:storage_blocks/raw_tin"},"count":4}]}
                        """);
                case "mineral_fountain_passive" -> parse("""
                        {"to_block":{"block":"anvilcraft:cinerite"},"dimension":"minecraft:the_end"}
                        """);
                case "mineral_fountain_replacement" -> parse("""
                        {"from_block":{"blocks":"minecraft:deepslate"},"to_block":{"block":"anvilcraft:void_stone"},"chance":0.01}
                        """);
                case "in_world_recipe" -> parse("""
                        {"trigger":"anvillib_recipe:item_into_block","icon":{"id":"minecraft:cobblestone"},
                         "conflicting":[{"type":"anvillib_recipe:has_item_ingredient","item":{"items":"minecraft:stone"},"offset":[0,0,0],"range":[1,1,1]}],
                         "non_conflicting":[{"type":"anvillib_recipe:has_block","predicate":{"blocks":"minecraft:cauldron"},"offset":[0,0,0]}],
                         "outcomes":[{"type":"anvillib_recipe:spawn_item","item":"minecraft:cobblestone","offset":[0,0,0]}]}
                        """);
                default -> throw new IllegalArgumentException(type.toString());
            };
            json.addProperty("type", type.toString());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(280).gapAll(4).paddingAll(5));
        private final List<Consumer<UIElement>> details = new ArrayList<>();

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
        @Override public UIElement createCanvas() { return body.setId("anvilcraft_" + entry.getType().getPath() + "_canvas"); }
        @Override public void save() {}

        @Override public void load() {
            details.clear();
            body.clearAllChildren();
            var recipe = getData().document();
            if (entry.isType(WORLD)) {
                worldRecipe(recipe);
            } else if (entry.isType(LASER)) {
                body.addChild(line("激光照射", predicateSlot("照射方块", recipe.getAsJsonObject("input")),
                        stateSlot("替换方块", recipe, "result_block")));
                drops(recipe, "result_items", false);
            } else if (entry.isType(SQUEEZE)) {
                body.addChild(line("铁砧下方", predicateSlot("挤压方块", recipe.getAsJsonObject("ingredient")),
                        chanceBlockSlot("挤压后方块", recipe.getAsJsonObject("result"))));
                var anvil = recipe.getAsJsonObject("anvil");
                if (anvil != null) body.addChild(line("触发铁砧", predicateSlot("限定铁砧", anvil.getAsJsonObject("anvil"))));
                body.addChild(canvasForm("cauldron", "炼药锅流体", content -> content.addChildren(
                        field("锅内流体", fluidRule(recipe)), field("转换流体", fluidProducts(recipe)))));
            } else if (entry.isType(COLLISION)) {
                body.addChild(line("碰撞", predicateSlot("下落铁砧", recipe.getAsJsonObject("anvil")),
                        predicateSlot("命中方块", recipe.getAsJsonObject("hitBlock"))));
                transforms(recipe);
                drops(recipe, "output_items", true);
            } else if (entry.isType(PORTAL)) {
                body.addChild(line("通过传送门", predicateSlot("进入传送门的方块", recipe.getAsJsonObject("input")),
                        chanceBlockSlot("传送后的方块", recipe.getAsJsonObject("result"))));
            } else {
                fountain(recipe);
            }
        }

        private void worldRecipe(JsonObject recipe) {
            var icon = recipe.has("icon") ? ItemStack.CODEC.parse(ops(), recipe.get("icon")).getOrThrow() : new ItemStack(Items.ANVIL);
            body.addChild(line("工位图标", worldItem("配方图标", icon, value -> recipe.add("icon", ItemStack.CODEC.encodeStart(ops(), value).getOrThrow()), content -> {})));
            worldConditions(recipe, "conflicting", "独占条件（参与冲突判定）");
            worldConditions(recipe, "non_conflicting", "可共存条件");
            var outcomes = entries(recipe, "outcomes");
            body.addChild(sectionTitle("交互结果"));
            for (int index = 0; index < outcomes.size(); index++) {
                int position = index;
                worldOutcome(body, "outcome_" + position, outcomes.get(position).getAsJsonObject(), () -> { outcomes.remove(position); recipe.add("outcomes", outcomes); resetSelection(); });
            }
            body.addChildren(canvasAction("add_drop", "添加掉落结果", () -> {
                outcomes.add(spawnItem()); recipe.add("outcomes", outcomes); refresh();
            }), canvasAction("add_weighted", "添加加权结果组", () -> {
                var group = parse("{\"type\":\"anvillib_recipe:choose_one\",\"choices\":[]}");
                group.getAsJsonArray("choices").add(weightedOutcome(spawnItem()));
                outcomes.add(group); recipe.add("outcomes", outcomes); refresh();
            }));
        }

        private void worldConditions(JsonObject recipe, String field, String title) {
            var conditions = entries(recipe, field);
            body.addChild(sectionTitle(title));
            for (int index = 0; index < conditions.size(); index++) {
                int position = index;
                var condition = conditions.get(index).getAsJsonObject();
                var type = condition.get("type").getAsString();
                var key = field + "_" + index;
                var remove = canvasAction(key + "_remove", "移除此条件", () -> {
                    conditions.remove(position); recipe.add(field, conditions); resetSelection();
                });
                switch (type) {
                    case "anvillib_recipe:has_item_ingredient" -> {
                        var item = condition.getAsJsonObject("item");
                        body.addChild(line("范围内的物品", worldItem("所需物品", AnvilTransformationEditor.Canvas.display(item.get("items")),
                                value -> item.addProperty("items", BuiltInRegistries.ITEM.getKey(value.getItem()).toString()), content -> {
                                    AnvilTransformationEditor.Canvas.predicateProperties(content, item, this::refresh);
                                    content.addChildren(vector(condition, "偏移", "offset", 0, -1024), vector(condition, "搜寻范围", "range", 1, 0),
                                            worldToggle(condition, "消耗物品", "consume", true));
                                    worldFunctions(content, condition, false);
                                }), remove));
                    }
                    case "anvillib_recipe:has_block" -> body.addChildren(line("指定位置的方块",
                            predicateSlot("所需方块", condition.getAsJsonObject("predicate")), remove),
                            canvasForm(key, "方块位置", content -> content.addChild(vector(condition, "偏移", "offset", 0, -1024))));
                    case "anvilcraft:has_cauldron" -> {
                        var fluid = condition.has("fluid") ? condition.getAsJsonObject("fluid") : new JsonObject();
                        body.addChild(line("炼药锅", canvasForm(key, "编辑流体条件", content -> {
                            content.addChildren(vector(condition, "偏移", "offset", 0, -1024), cauldronFluid(condition, fluid),
                                    number(condition, "消耗流体 (mB)", "consume", 0, 0), worldToggle(condition, "要求点燃", "ignited", false), fluidProducts(condition));
                            chance(content, condition, "转换流体概率 (%)");
                        }), remove));
                    }
                    default -> body.addChildren(line(type, remove));
                }
            }
            body.addChild(line("添加条件", canvasAction(field + "_add_item", "物品", () -> {
                conditions.add(parse("{\"type\":\"anvillib_recipe:has_item_ingredient\",\"item\":{\"items\":\"minecraft:stone\"},\"offset\":[0,0,0],\"range\":[1,1,1]}"));
                recipe.add(field, conditions); refresh();
            }), canvasAction(field + "_add_block", "方块", () -> {
                conditions.add(parse("{\"type\":\"anvillib_recipe:has_block\",\"predicate\":{\"blocks\":\"minecraft:stone\"},\"offset\":[0,-1,0]}"));
                recipe.add(field, conditions); refresh();
            })));
            if (net.neoforged.fml.ModList.get().isLoaded("anvilcraft")) body.addChild(canvasAction(field + "_add_cauldron", "添加炼药锅条件", () -> {
                conditions.add(parse("{\"type\":\"anvilcraft:has_cauldron\",\"offset\":[0,-1,0],\"fluid\":{\"amount\":0}}"));
                recipe.add(field, conditions); refresh();
            }));
        }

        private UIElement cauldronFluid(JsonObject condition, JsonObject fluid) {
            var group = RecipeEditorUi.column().layout(layout -> layout.gapAll(3));
            var current = fluid.has("fluids") && fluid.get("fluids").isJsonPrimitive() ? fluid.get("fluids").getAsString() : "";
            group.addChild(AnvilRecipeCanvas.fluidConditionField("限定锅内流体", current, true, false, value -> {
                if (value.isEmpty()) fluid.remove("fluids"); else fluid.addProperty("fluids", value);
                condition.add("fluid", fluid);
            }));
            var amount = fluid.get("amount");
            if (amount == null || amount.isJsonPrimitive()) group.addChild(intField("匹配锅内用量 (mB)", amount == null ? 0 : amount.getAsInt(), 0,
                    Integer.MAX_VALUE, value -> { fluid.addProperty("amount", value); condition.add("fluid", fluid); }));
            else {
                var range = amount.getAsJsonObject();
                group.addChildren(number(range, "锅内最少用量 (mB)", "min", 0, 0), number(range, "锅内最多用量 (mB)", "max", Integer.MAX_VALUE, 0));
            }
            group.addChild(switchField("反转流体匹配", fluid.has("negate") && fluid.get("negate").getAsBoolean(), value -> {
                fluid.addProperty("negate", value); condition.add("fluid", fluid);
            }));
            return group;
        }

        private void worldOutcome(UIElement target, String key, JsonObject outcome, Runnable remove) {
            var type = outcome.get("type").getAsString();
            switch (type) {
                case "anvillib_recipe:spawn_item" -> {
                    var encoded = new JsonObject();
                    encoded.add("id", outcome.get("item"));
                    if (outcome.has("components")) encoded.add("components", outcome.get("components"));
                    var shown = ItemStack.CODEC.parse(ops(), encoded).getOrThrow();
                    target.addChild(line("生成物品", worldItem("生成物品", shown, value -> {
                        outcome.addProperty("item", BuiltInRegistries.ITEM.getKey(value.getItem()).toString());
                        if (value.getItem() != shown.getItem()) outcome.remove("components");
                    }, content -> {
                        content.addChildren(vector(outcome, "生成偏移", "offset", 0, -1024),
                                provider(outcome, "生成数量", "count", 1, 1, Integer.MAX_VALUE));
                        worldFunctions(content, outcome, true);
                    }), canvasAction(key + "_remove", "移除此结果", remove)));
                }
                case "anvillib_recipe:choose_one" -> {
                    var choices = outcome.getAsJsonArray("choices");
                    target.addChild(line("按权重选择一个结果", canvasAction(key + "_remove", "移除这一组", remove)));
                    for (int index = 0; index < choices.size(); index++) {
                        int position = index;
                        var choice = choices.get(index).getAsJsonObject();
                        var childKey = key + "_" + index;
                        target.addChild(canvasForm(childKey + "_weight", "分支权重", content ->
                                content.addChild(provider(choice, "分支权重", "weight", 1, 0, Float.MAX_VALUE))));
                        worldOutcome(target, childKey, choice.getAsJsonObject("outcome"), () -> {
                            if (choices.size() == 1) remove.run(); else { choices.remove(position); resetSelection(); }
                        });
                    }
                    target.addChildren(canvasAction(key + "_add_item", "添加物品分支", () -> { choices.add(weightedOutcome(spawnItem())); refresh(); }),
                            canvasAction(key + "_add_explosion", "添加游戏内爆炸分支", () -> { choices.add(weightedOutcome(parse("""
                                    {"type":"anvillib_recipe:produce_explosion","offset":[0,0,0],"power":3,"interact":"block","fire":false}
                                    """))); refresh(); }));
                }
                case "anvillib_recipe:produce_explosion" -> {
                    var interaction = outcome.has("interact") ? outcome.get("interact").getAsString() : "block";
                    var options = java.util.Arrays.stream(net.minecraft.world.level.Level.ExplosionInteraction.values())
                            .map(value -> value.name().toLowerCase(java.util.Locale.ROOT)).toList();
                    target.addChild(line("游戏内爆炸", canvasForm(key, "编辑爆炸结果", content -> content.addChildren(
                            vector(outcome, "爆炸偏移", "offset", 0, -1024), provider(outcome, "威力", "power", 3, 0, Float.MAX_VALUE),
                            provider(outcome, "触发概率", "chance", 1, 0, 1), worldToggle(outcome, "生成火焰", "fire", false),
                            selector("方块影响", options, interaction, Component::literal, value -> outcome.addProperty("interact", value)))),
                            canvasAction(key + "_remove", "移除此结果", remove)));
                }
                case "anvilcraft:resentment_amber" -> target.addChild(line("生成怨念琥珀", canvasForm(key, "编辑琥珀结果", content ->
                        content.addChildren(vector(outcome, "生成偏移", "offset", 0, -1024), resourceField("保存的生物引用",
                                ResourceLocation.parse(outcome.get("saved_entity_path").getAsString()), value -> outcome.addProperty("saved_entity_path", value.toString())))),
                        canvasAction(key + "_remove", "移除此结果", remove)));
                default -> target.addChild(line(type, canvasAction(key + "_remove", "移除此结果", remove)));
            }
        }

        private void worldFunctions(UIElement content, JsonObject owner, boolean result) {
            var key = result ? "anvillib_recipe:apply_tag_2_component" : "anvillib_recipe:save_component_2_tag";
            var functions = entries(owner, "functions");
            for (int index = 0; index < functions.size(); index++) {
                int position = index;
                var function = functions.get(index).getAsJsonObject();
                if (key.equals(function.get("type").getAsString())) {
                    var component = ResourceLocation.parse(function.get("component").getAsString());
                    content.addChildren(RecipeSearchComponents.catalog(result ? "写入的组件" : "暂存的组件", () -> component,
                            value -> function.addProperty("component", value.toString()), this::reloadProperties,
                            BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().sorted().toList(), value -> Component.literal(value.toString()), component),
                            resourceField("流程内数据引用", ResourceLocation.parse(function.get("path").getAsString()), value -> function.addProperty("path", value.toString())));
                } else content.addChild(sectionTitle(function.get("type").getAsString()));
                content.addChild(WorkbenchTheme.button("移除组件操作", () -> { functions.remove(position); owner.add("functions", functions); reloadProperties(); }));
            }
            content.addChild(WorkbenchTheme.button(result ? "写入暂存组件" : "暂存输入组件", () -> {
                var function = parse("{\"component\":\"minecraft:custom_data\",\"path\":\"minecraft:custom_data\"}");
                function.addProperty("type", key);
                functions.add(function); owner.add("functions", functions); reloadProperties();
            }));
        }

        private UIElement worldItem(String title, ItemStack stack, Consumer<ItemStack> write, Consumer<UIElement> properties) {
            int index = details.size();
            Consumer<ItemStack> select = value -> { if (!value.isEmpty()) { write.accept(value); refresh(); } };
            details.add(content -> {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(title, () -> stack, select)));
                properties.accept(content);
            });
            var slot = createEditorSlot(SLOT_SIZE).setItem(stack, false);
            slot.style(style -> style.tooltips(Component.literal(title)));
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return slot;
        }

        private static UIElement vector(JsonObject owner, String title, String key, float fallback, float min) {
            var current = owner.has(key) ? owner.getAsJsonArray(key) : new JsonArray();
            if (current.isEmpty()) for (int axis = 0; axis < 3; axis++) current.add(fallback);
            var coordinates = new UIElement[3];
            var names = List.of("X", "Y", "Z");
            for (int axis = 0; axis < 3; axis++) {
                int dimension = axis;
                coordinates[axis] = floatField(names.get(axis), current.get(axis).getAsFloat(), min, 1024, value -> {
                    current.set(dimension, new JsonPrimitive(value)); owner.add(key, current);
                });
            }
            return line(title, coordinates);
        }

        private static UIElement provider(JsonObject owner, String title, String key, float fallback, float min, float max) {
            var value = owner.get(key);
            if (value == null || value.isJsonPrimitive()) return floatField(title, value == null ? fallback : value.getAsFloat(), min, max,
                    choice -> owner.addProperty(key, choice));
            return sectionTitle(title + "：使用原生动态数值");
        }

        private static UIElement worldToggle(JsonObject owner, String title, String key, boolean fallback) {
            return switchField(title, owner.has(key) ? owner.get(key).getAsBoolean() : fallback, value -> owner.addProperty(key, value));
        }

        private static JsonObject spawnItem() { return parse("{\"type\":\"anvillib_recipe:spawn_item\",\"item\":\"minecraft:cobblestone\",\"offset\":[0,0,0]}"); }

        private static JsonObject weightedOutcome(JsonObject outcome) {
            var choice = new JsonObject();
            choice.addProperty("weight", 1);
            choice.add("outcome", outcome);
            return choice;
        }

        private void resetSelection() { selectRecipe(); refresh(); }

        private void fountain(JsonObject recipe) {
            var from = recipe.getAsJsonObject("from_block");
            var to = recipe.getAsJsonObject("to_block");
            var row = new ArrayList<UIElement>();
            if (from != null) row.add(predicateSlot("原方块", from));
            if (to != null) row.add(chanceBlockSlot("生成方块", to));
            body.addChild(line("矿泉方块变化", row.toArray(UIElement[]::new)));
            if (from == null) body.addChild(canvasAction("add_from_block", "限定原方块", () -> {
                recipe.add("from_block", parse("{\"blocks\":\"minecraft:deepslate\"}")); refresh();
            }));
            else body.addChild(canvasAction("remove_from_block", "不限定原方块", () -> { recipe.remove("from_block"); selectRecipe(); refresh(); }));
            if (entry.isType(ACTIVE_FOUNTAIN)) {
                var around = entries(recipe, "around");
                for (int index = 0; index < around.size(); index++) {
                    int position = index;
                    var rule = around.get(index).getAsJsonObject();
                    body.addChild(line("周围矿脉条件", predicateSlot("限定相邻方块", rule.getAsJsonObject("block")),
                            canvasForm("around_" + index, "最少相邻方块数", content ->
                                    content.addChild(number(rule, "最少相邻方块数", "count", 1, 1))),
                            canvasAction("remove_around_" + index, "移除相邻方块条件", () -> {
                                around.remove(position); selectRecipe(); refresh();
                            })));
                }
                body.addChild(canvasAction("add_around", "添加矿脉条件", () -> {
                    around.add(parse("{\"block\":{\"blocks\":\"minecraft:deepslate\"},\"count\":1}")); recipe.add("around", around); refresh();
                }));
            }
            var fluid = recipe.has("to_fluid") ? FluidStack.CODEC.parse(ops(), recipe.get("to_fluid")).getOrThrow() : FluidStack.EMPTY;
            body.addChild(canvasForm("to_fluid", "生成流体", content -> {
                content.addChild(PropertiesView.createFluidStackConfigurator("生成流体", () -> fluid, value -> {
                    if (value.isEmpty()) recipe.remove("to_fluid");
                    else recipe.add("to_fluid", FluidStack.CODEC.encodeStart(ops(), value).getOrThrow());
                    refresh();
                }));
                if (!fluid.isEmpty()) content.addChild(intField("生成流体量 (mB)", fluid.getAmount(), 1, Integer.MAX_VALUE, amount ->
                        recipe.add("to_fluid", FluidStack.CODEC.encodeStart(ops(), fluid.copyWithAmount(amount)).getOrThrow())));
            }));
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0 || index >= details.size()) return false;
            details.get(index).accept(content);
            return true;
        }

        private UIElement blockSlot(String title, Block display, Consumer<Block> write, Consumer<UIElement> properties) {
            int index = details.size();
            details.add(properties);
            var slot = createEditorSlot(SLOT_SIZE).setItem(new ItemStack(display), false);
            slot.setId("anvilcraft_world_block_" + index);
            slot.style(style -> style.tooltips(Component.literal(title)));
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return slot;
        }

        private UIElement predicateSlot(String title, JsonObject predicate) {
            var block = BlockProcessEditor.resolveBlocks(predicate).stream().findFirst().orElse(Blocks.AIR);
            return blockSlot(title, block, selected -> {
                BlockProcessEditor.Canvas.setCandidate(predicate, 0, selected);
                predicate.remove("properties");
            }, content -> {
                content.addChild(sectionTitle(title));
                BlockProcessEditor.Canvas.inputProperties(content, predicate, this::refresh);
            });
        }

        private UIElement stateSlot(String title, JsonObject owner, String key) {
            var before = owner.has(key) ? BlockState.CODEC.parse(ops(), owner.get(key)).getOrThrow() : Blocks.AIR.defaultBlockState();
            Consumer<BlockState> write = value -> owner.add(key, BlockState.CODEC.encodeStart(ops(), value).getOrThrow());
            return blockSlot(title, before.getBlock(), selected -> write.accept(selected.defaultBlockState()), content -> {
                content.addChild(PropertiesView.createBlockConfigurator(title, before::getBlock, block -> { write.accept(block.defaultBlockState()); refresh(); }));
                for (var property : before.getProperties()) stateProperty(content, before, property, changed -> { write.accept(changed); refresh(); });
            });
        }

        private static <T extends Comparable<T>> void stateProperty(UIElement content, BlockState state, Property<T> property, Consumer<BlockState> write) {
            content.addChild(selector(property.getName(), List.copyOf(property.getPossibleValues()), state.getValue(property),
                    value -> Component.literal(property.getName(value)), value -> write.accept(state.setValue(property, value))));
        }

        private UIElement chanceBlockSlot(String title, JsonObject result) {
            var before = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(result.get("block").getAsString()));
            Consumer<Block> write = selected -> {
                result.addProperty("block", BuiltInRegistries.BLOCK.getKey(selected).toString());
                result.remove("state");
            };
            return blockSlot(title, before, write, content -> {
                content.addChild(PropertiesView.createBlockConfigurator(title, () -> before, block -> { write.accept(block); refresh(); }));
                var state = result.has("state") ? result.getAsJsonObject("state") : new JsonObject();
                for (var property : before.getStateDefinition().getProperties()) {
                    var name = property.getName();
                    var choices = propertyNames(property);
                    content.addChild(selector(name, choices, state.has(name) ? state.get(name).getAsString() : choices.getFirst(),
                            Component::literal, value -> { state.addProperty(name, value); result.add("state", state); }));
                }
                chance(content, result, "方块转换概率 (%)");
            });
        }

        private static <T extends Comparable<T>> List<String> propertyNames(Property<T> property) {
            return property.getPossibleValues().stream().map(property::getName).toList();
        }

        private void transforms(JsonObject recipe) {
            var transforms = entries(recipe, "transform_blocks");
            for (int index = 0; index < transforms.size(); index++) {
                int position = index;
                var transform = transforms.get(index).getAsJsonObject();
                body.addChild(line("邻近方块转换", predicateSlot("受影响方块", transform.getAsJsonObject("input")),
                        chanceBlockSlot("替换方块", transform.getAsJsonObject("output")),
                        canvasForm("transform_" + index, "最多替换数", content -> content.addChild(intField("最多替换数",
                                integer(transform, "max_count", 1), 1, Integer.MAX_VALUE, amount -> transform.addProperty("max_count", amount)))),
                        canvasAction("remove_transform_" + index, "移除方块转换", () -> { transforms.remove(position); recipe.add("transform_blocks", transforms); resetSelection(); })));
            }
            body.addChild(canvasAction("add_transform", "添加邻近方块转换", () -> {
                transforms.add(parse("{\"input\":{\"blocks\":\"minecraft:stone\"},\"output\":{\"block\":\"minecraft:cobblestone\"},\"max_count\":1}"));
                recipe.add("transform_blocks", transforms);
                refresh();
            }));
        }

        private void drops(JsonObject recipe, String key, boolean random) {
            var items = entries(recipe, key);
            var strip = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
            for (int index = 0; index < items.size(); index++) {
                int position = index;
                int slotIndex = details.size();
                var encoded = items.get(index).getAsJsonObject().deepCopy();
                if (random) encoded.remove("count");
                var stack = ItemStack.CODEC.parse(ops(), encoded).getOrThrow();
                Consumer<ItemStack> write = changed -> {
                    if (changed.isEmpty()) return;
                    var update = ItemStack.CODEC.encodeStart(ops(), changed).getOrThrow().getAsJsonObject();
                    if (random) {
                        var item = items.get(position).getAsJsonObject();
                        item.add("id", update.get("id"));
                        item.remove("components");
                        if (update.has("components")) item.add("components", update.get("components"));
                    } else items.set(position, update);
                    recipe.add(key, items);
                    refresh();
                };
                var slot = createEditorSlot(SLOT_SIZE).setItem(stack, false);
                bindSlotSelection(slot, SlotSelection.ingredient(slotIndex));
                strip.addChild(slot);
                details.add(content -> {
                    content.addChild(PropertiesView.createItemStackConfigurator("掉落物", () -> stack, write));
                    if (random) content.addChild(AnvilRecipeCanvas.outputCount(items.get(position).getAsJsonObject(), this::reloadProperties));
                    else content.addChild(intField("掉落数量", stack.getCount(), 1, 99, amount -> write.accept(stack.copyWithCount(amount))));
                    content.addChild(WorkbenchTheme.button("移除掉落物", () -> { items.remove(position); recipe.add(key, items); resetSelection(); }));
                });
            }
            body.addChildren(sectionTitle("物品掉落"), strip, canvasAction("add_" + key, "添加掉落物", () -> {
                items.add(random ? parse("{\"id\":\"minecraft:cobblestone\"}") : ItemStack.CODEC.encodeStart(ops(), new ItemStack(Items.COBBLESTONE)).getOrThrow());
                recipe.add(key, items);
                refresh();
            }));
        }

        private UIElement fluidProducts(JsonObject recipe) {
            var values = entries(recipe, "transform");
            var strip = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
            for (int index = 0; index < values.size(); index++) {
                int position = index;
                var fluid = FluidStack.CODEC.parse(ops(), values.get(index)).getOrThrow();
                Consumer<FluidStack> write = changed -> {
                    if (changed.isEmpty()) values.remove(position);
                    else values.set(position, FluidStack.CODEC.encodeStart(ops(), changed).getOrThrow());
                    recipe.add("transform", values);
                    refresh();
                };
                strip.addChildren(PropertiesView.createFluidStackConfigurator("转换流体", () -> fluid, write),
                        intField("转换用量 (mB)", fluid.getAmount(), 1, Integer.MAX_VALUE, amount -> write.accept(fluid.copyWithAmount(amount))),
                        WorkbenchTheme.button("移除", () -> write.accept(FluidStack.EMPTY)));
            }
            strip.addChild(WorkbenchTheme.button("添加转换流体", () -> {
                values.add(FluidStack.CODEC.encodeStart(ops(), new FluidStack(Fluids.WATER, 250)).getOrThrow());
                recipe.add("transform", values);
                refresh();
            }));
            return strip;
        }

        private UIElement fluidRule(JsonObject recipe) {
            var fluid = recipe.get("fluid");
            var current = fluid != null && fluid.isJsonPrimitive() ? fluid.getAsString() : "";
            return AnvilRecipeCanvas.fluidConditionField(null, current, true, true, value -> {
                if (value.isEmpty()) recipe.add("fluid", new JsonArray());
                else recipe.addProperty("fluid", value);
            });
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var recipe = getData().document();
            if (entry.isType(WORLD)) {
                var trigger = recipe.get("trigger").getAsString();
                var triggers = new ArrayList<>(List.of("anvillib_recipe:item_into_block"));
                if (net.neoforged.fml.ModList.get().isLoaded("anvilcraft")) triggers.add("anvilcraft:on_anvil_fall_on");
                if (!triggers.contains(trigger)) triggers.add(trigger);
                content.addChildren(selector("触发方式", triggers, trigger, value -> Component.literal(switch (value) {
                            case "anvillib_recipe:item_into_block" -> "物品进入方块";
                            case "anvilcraft:on_anvil_fall_on" -> "铁砧落下";
                            default -> value;
                        }), value -> recipe.addProperty("trigger", value)), number(recipe, "优先级", "priority", 1, Integer.MIN_VALUE),
                        worldToggle(recipe, "可与其他规则共存", "compatible", true), number(recipe, "每次最大效率", "max_efficiency", Integer.MAX_VALUE, 1));
            } else if (entry.isType(LASER)) {
                content.addChildren(number(recipe, "激光强度", "laser_strength", 1, 1), number(recipe, "照射刻数", "hit_time", 20, 1),
                        number(recipe, "加热刻数", "heat_duration", 0, 0), number(recipe, "优先级", "priority", 0, Integer.MIN_VALUE),
                        toggle(recipe, "使用方块战利品表", "use_block_loot"), toggle(recipe, "必须安装透镜", "requires_lens"));
                var kind = recipe.has("laser_type") ? recipe.get("laser_type").getAsString() : "normal";
                content.addChild(selector("激光类型", List.of("normal", "gamma"), kind,
                        kindId -> Component.literal(kindId.equals("gamma") ? "伽马" : "普通"), value -> recipe.addProperty("laser_type", value)));
                var level = Minecraft.getInstance().getConnection();
                if (level != null) {
                    var options = new ArrayList<String>();
                    options.add("");
                    level.levels().stream().map(key -> key.location().toString()).sorted().forEach(options::add);
                    var dimension = recipe.has("dimension") ? recipe.get("dimension").getAsString() : "";
                    if (!options.contains(dimension)) options.add(dimension);
                    content.addChild(selector("维度限制", options, dimension, value -> Component.literal(value.isEmpty() ? "不限" : value), value -> {
                        if (value.isEmpty()) recipe.remove("dimension");
                        else recipe.addProperty("dimension", value);
                    }));
                }
            } else if (entry.isType(COLLISION)) {
                content.addChildren(number(recipe, "最低碰撞速度", "speed", 20, 0), toggle(recipe, "消耗下落铁砧", "consume"));
            } else if (entry.isType(SQUEEZE)) {
                chance(content, recipe, "流体转换概率 (%)");
                content.addChildren(number(recipe, "锅内消耗量 (mB)", "consume", 0, 0), toggle(recipe, "要求点燃", "ignited"));
                content.addChild(switchField("限定触发铁砧", recipe.has("anvil"), value -> {
                    if (value) recipe.add("anvil", parse("{\"anvil\":{\"blocks\":\"minecraft:anvil\"}}"));
                    else recipe.remove("anvil");
                    selectRecipe();
                    refresh();
                }));
                if (recipe.has("anvil")) content.addChild(toggle(recipe.getAsJsonObject("anvil"), "反转铁砧条件", "inverted"));
            } else if (entry.isType(PORTAL)) {
                content.addChild(MaterialPicker.blockField("触发传送门",
                        () -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(recipe.get("portal").getAsString())),
                        block -> block instanceof net.minecraft.world.level.block.Portal,
                        block -> recipe.addProperty("portal", BuiltInRegistries.BLOCK.getKey(block).toString())));
            } else {
                fountainProperties(content, recipe);
            }
        }

        private void fountainProperties(UIElement content, JsonObject recipe) {
            var choices = new java.util.TreeSet<String>();
            choices.add("");
            choices.add("anvilcraft:overworld_like");
            var connection = Minecraft.getInstance().getConnection();
            if (connection != null) connection.levels().forEach(key -> choices.add(key.location().toString()));
            String dimension = recipe.has("dimension") ? recipe.get("dimension").getAsString() : "";
            choices.add(dimension);
            content.addChildren(selector("生效维度", List.copyOf(choices), dimension, value -> Component.literal(value.isEmpty() ? "不限" : value), value -> {
                if (value.isEmpty()) recipe.remove("dimension");
                else recipe.addProperty("dimension", value);
            }), number(recipe, "规则优先级", "priority", 0, Integer.MIN_VALUE));
            if (entry.isType(REPLACEMENT_FOUNTAIN)) {
                chance(content, recipe, "置换概率 (%)");
                replacementSources(content, recipe);
            }
            else content.addChild(number(recipe, "同组产物权重", "weight", 1, 1));
            var height = recipe.has("height") ? recipe.getAsJsonObject("height") : new JsonObject();
            content.addChildren(intField("最低地层（距世界底部）", integer(height, "min", 0), Integer.MIN_VALUE, Integer.MAX_VALUE,
                            value -> { height.addProperty("min", value); recipe.add("height", height); }),
                    intField("最高地层（距世界底部）", integer(height, "max", 8), Integer.MIN_VALUE, Integer.MAX_VALUE,
                            value -> { height.addProperty("max", value); recipe.add("height", height); }),
                    switchField("需要热源", recipe.has("heat"), enabled -> {
                        if (enabled) recipe.add("heat", parse("{\"tier\":\"heated\",\"duration\":20,\"count\":1}"));
                        else recipe.remove("heat");
                        reloadProperties();
                    }));
            if (recipe.has("heat")) {
                var heat = recipe.getAsJsonObject("heat");
                var tier = heat.get("tier").getAsString();
                content.addChildren(selector("热源等级", List.of("normal", "heated", "redhot", "glowing", "incandescent", "overheated"), tier,
                                Component::literal, next -> heat.addProperty("tier", next)),
                        number(heat, "加热持续时间（刻）", "duration", 20, 1), number(heat, "热源数量", "count", 1, 1));
            }
        }

        private void replacementSources(UIElement content, JsonObject recipe) {
            var sources = entries(recipe, "replace");
            var fm = Minecraft.getInstance();
            var available = new java.util.TreeSet<ResourceLocation>();
            var manager = fm.getSingleplayerServer() != null ? fm.getSingleplayerServer().getRecipeManager()
                    : fm.level == null ? null : fm.level.getRecipeManager();
            if (manager != null) manager.getRecipes().stream().filter(holder -> {
                var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
                return ACTIVE_FOUNTAIN.equals(type) || PASSIVE_FOUNTAIN.equals(type);
            }).map(RecipeHolder::id).forEach(available::add);
            content.addChild(sectionTitle("允许置换的矿泉配方"));
            for (int index = 0; index < sources.size(); index++) {
                int position = index;
                var id = ResourceLocation.parse(sources.get(index).getAsString());
                var choices = new java.util.TreeSet<>(available);
                choices.add(id);
                content.addChildren(RecipeSearchComponents.catalog("被置换配方", () -> id, value -> {
                    sources.set(position, new JsonPrimitive(value.toString())); recipe.add("replace", sources);
                }, this::reloadProperties, List.copyOf(choices), value -> Component.literal(value.toString()), id),
                        WorkbenchTheme.button("移除此配方引用", () -> {
                            sources.remove(position); recipe.add("replace", sources); reloadProperties();
                        }));
            }
            if (!available.isEmpty()) content.addChild(WorkbenchTheme.button("添加矿泉配方引用", () -> {
                sources.add(available.first().toString()); recipe.add("replace", sources); reloadProperties();
            }));
        }

        private static int integer(JsonObject recipe, String key, int fallback) { return recipe.has(key) ? recipe.get(key).getAsInt() : fallback; }
        private static UIElement number(JsonObject recipe, String title, String key, int fallback, int min) {
            return intField(title, integer(recipe, key, fallback), min, Integer.MAX_VALUE, value -> recipe.addProperty(key, value));
        }
        private static UIElement toggle(JsonObject recipe, String title, String key) {
            return switchField(title, recipe.has(key) && recipe.get(key).getAsBoolean(), value -> recipe.addProperty(key, value));
        }
        private static void chance(UIElement content, JsonObject recipe, String title) {
            if (recipe.has("chance") && !recipe.get("chance").isJsonPrimitive()) return;
            var value = recipe.has("chance") ? recipe.get("chance").getAsFloat() : 1;
            content.addChild(floatField(title, value * 100, 0, 100, chance -> recipe.addProperty("chance", chance / 100)));
        }
        private static UIElement line(String title, UIElement... children) {
            var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
            return RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3)).addChildren(sectionTitle(title), row.addChildren(children));
        }
        private void refresh() { load(); reloadProperties(); }
    }
}
