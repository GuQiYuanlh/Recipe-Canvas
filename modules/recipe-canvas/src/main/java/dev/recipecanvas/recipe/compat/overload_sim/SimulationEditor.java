package dev.recipecanvas.recipe.compat.overload_sim;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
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
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "overload_simulation_profiles", modID = "overload_sim")
public final class SimulationEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation BINDING = id("crystal_binding");
    private static final ResourceLocation MOB = id("mob_crystal_binding");
    private static final ResourceLocation CULTIVATION = id("crystal_cultivation");
    private static final ResourceLocation PRODUCTION = id("overload_simulation");
    private static final ResourceLocation CRYSTAL = id("blank_simulation_crystal");
    private static final List<ResourceLocation> TYPES = List.of(BINDING, MOB, CULTIVATION, PRODUCTION);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("overload_sim", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(BINDING, "晶体绑定 · 方块", CRYSTAL);
        register(MOB, "晶体绑定 · 生物", CRYSTAL);
        register(CULTIVATION, "模拟晶体培养", CRYSTAL);
        register(PRODUCTION, "过载模拟生产", id("overload_simulation_chamber"));
    }

    private void register(ResourceLocation type, String title, ResourceLocation icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, icon));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPES.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonObject object(String value) { return JsonParser.parseString(value).getAsJsonObject(); }

    private static List<JsonObject> definitions() {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return List.of();
        var server = minecraft.getSingleplayerServer();
        var manager = server == null ? level.getRecipeManager() : server.getRecipeManager();
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        return manager.getRecipes().stream().filter(holder -> TYPES.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())))
                .flatMap(holder -> Recipe.CODEC.encodeStart(ops, holder.value()).result().stream())
                .map(com.google.gson.JsonElement::getAsJsonObject).toList();
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = switch (type.getPath()) {
                case "crystal_binding" -> object("""
                        {"profile":"overload_sim:iron","world":{"mode":"mineral","material":{"id":"minecraft:raw_iron_block"}}}
                        """);
                case "mob_crystal_binding" -> object("{\"profile\":\"overload_sim:mob\"}");
                case "crystal_cultivation" -> object("{\"profile\":\"overload_sim:any\"}");
                case "overload_simulation" -> object("""
                        {"profile":"overload_sim:iron","production":{"outputs":[{"item":"minecraft:raw_iron"}]}}
                        """);
                default -> throw new IllegalArgumentException(type.toString());
            };
            json.addProperty("type", type.toString());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final List<Consumer<UIElement>> details = new ArrayList<>();

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            details.clear();
            var json = getData().document();
            var body = RecipeEditorUi.column().setId("overload_sim_" + entry.getType().getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(235).gapAll(6).paddingAll(5));
            if (entry.isType(BINDING)) {
                var world = json.has("world") ? json.getAsJsonObject("world") : new JsonObject();
                var panel = panel("overload_sim_binding_slots", 154, 55);
                panel.addChildren(label(Component.literal("样本方块"), 7, 6, 46), label(Component.literal("下方土壤"), 50, 6, 45),
                        at(blockSlot(json, world, "material", "样本方块"), 14, 23, 18, 18), at(blockSlot(json, world, "soil", "下方土壤"), 55, 23, 18, 18),
                        arrow(79, 24), at(icon(CRYSTAL), 119, 23, 18, 18));
                body.addChild(centered(panel));
            } else if (entry.isType(PRODUCTION)) {
                var production = child(json, "production");
                var items = production.has("outputs") ? production.getAsJsonArray("outputs") : new JsonArray();
                var inputs = RecipeEditorUi.row().layout(layout -> layout.gapAll(5));
                inputs.addChildren(icon(CRYSTAL), sectionTitle("晶体按配置生产"));
                body.addChild(inputs);
                if (production.has("input")) {
                    var input = production.getAsJsonObject("input");
                    body.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(5)).addChildren(
                            sectionTitle("每轮消耗"), outputSlot(input, "消耗物品"), canvasAction("remove_input", "移除消耗物品", () -> {
                                production.remove("input"); refresh();
                            })));
                } else body.addChild(canvasAction("add_input", "添加消耗物品", () -> {
                    production.add("input", object("{\"item\":\"minecraft:iron_ingot\"}")); json.add("production", production); refresh();
                }));
                var strip = RecipeEditorUi.row().layout(layout -> layout.gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
                for (int index = 0; index < items.size(); index++) {
                    int position = index;
                    strip.addChild(RecipeEditorUi.row().addChildren(outputSlot(items.get(index).getAsJsonObject(), "生产物品"),
                            canvasAction("remove_output_" + index, "移除产物", () -> { items.remove(position); refresh(); })));
                }
                body.addChildren(sectionTitle("每轮产物"), strip, canvasAction("add_output", "添加产物", () -> {
                    items.add(object("{\"item\":\"minecraft:raw_iron\"}")); production.add("outputs", items); json.add("production", production); refresh();
                }));
            } else {
                body.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(5)).addChildren(icon(CRYSTAL),
                        sectionTitle(entry.isType(MOB) ? "捕获生物样本" : "提升晶体培养进度")));
            }
            return body;
        }

        private UIElement icon(ResourceLocation id) { return createItemIcon(BuiltInRegistries.ITEM.get(id).getDefaultInstance(), JEI_SLOT_SIZE); }

        private UIElement recordSlot(ItemStack stack, Consumer<UIElement> properties) {
            int position = details.size();
            details.add(properties);
            var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(stack, false);
            bindSlotSelection(slot, SlotSelection.ingredient(position));
            return slot.setId("overload_sim_profile_slot_" + position);
        }

        private UIElement outputSlot(JsonObject output, String title) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(output.get("item").getAsString()));
            var stack = new ItemStack(item, number(output, "count", 1));
            Consumer<ItemStack> write = changed -> {
                if (changed.isEmpty()) return;
                output.addProperty("item", BuiltInRegistries.ITEM.getKey(changed.getItem()).toString());
                refresh();
            };
            return recordSlot(stack, content -> content.addChildren(sectionTitle(title),
                    PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(title, () -> stack, write)),
                    intField("数量", stack.getCount(), 1, Integer.MAX_VALUE, value -> { output.addProperty("count", value); refresh(); }),
                    probability("产出概率", output, "chance", 1)));
        }

        private UIElement blockSlot(JsonObject recipe, JsonObject world, String key, String title) {
            var value = world.getAsJsonObject(key);
            String id = value == null ? "" : value.get("id").getAsString();
            var blocks = id.isEmpty() ? List.<Block>of() : id.startsWith("#")
                    ? BuiltInRegistries.BLOCK.getTag(TagKey.create(Registries.BLOCK, ResourceLocation.parse(id.substring(1)))).stream()
                    .flatMap(net.minecraft.core.HolderSet.Named::stream).map(Holder::value).toList()
                    : List.of(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)));
            Consumer<String> write = changed -> {
                if (changed.isEmpty()) world.remove(key);
                else {
                    var selection = new JsonObject();
                    selection.addProperty("id", changed);
                    world.add(key, selection);
                }
                recipe.add("world", world);
                refresh();
            };
            var display = blocks.isEmpty() ? Blocks.AIR : blocks.getFirst();
            return recordSlot(display.asItem().getDefaultInstance(), content -> {
                content.addChild(selector(title, List.of("不限", "方块", "标签"), id.isEmpty() ? "不限" : id.startsWith("#") ? "标签" : "方块",
                        Component::literal, selected -> write.accept(switch (selected) {
                            case "方块" -> "minecraft:stone";
                            case "标签" -> "#minecraft:dirt";
                            default -> "";
                        })));
                if (id.isEmpty()) return;
                if (id.startsWith("#")) content.addChild(RecipeSearchComponents.blockTag(title, () -> ResourceLocation.parse(id.substring(1)),
                        next -> write.accept("#" + next), () -> {}));
                else content.addChild(RecipeSearchComponents.block(title, () -> ResourceLocation.parse(id), next -> write.accept(next.toString()),
                        () -> {}, Blocks.STONE));
                if (blocks.isEmpty()) return;
                var properties = child(value, "properties");
                for (var property : display.getStateDefinition().getProperties()) {
                    if (!blocks.stream().allMatch(block -> property.equals(block.getStateDefinition().getProperty(property.getName())))) continue;
                    var name = property.getName();
                    var options = new ArrayList<String>();
                    options.add("");
                    for (var possible : property.getPossibleValues()) options.add(possible.toString());
                    content.addChild(selector(name, options, properties.has(name) ? properties.get(name).getAsString() : "",
                            option -> Component.literal(option.isEmpty() ? "不限" : option), option -> {
                                if (option.isEmpty()) properties.remove(name);
                                else properties.addProperty(name, option);
                                value.add("properties", properties);
                            }));
                }
            });
        }

        @Override public void load() {}
        @Override public void save() {}

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0 || index >= details.size()) return false;
            details.get(index).accept(content);
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            var profiles = definitions();
            var current = ResourceLocation.parse(json.get("profile").getAsString());
            var keys = new TreeSet<ResourceLocation>();
            keys.add(current);
            keys.add(entry.getRecipeId());
            profiles.forEach(value -> keys.add(ResourceLocation.parse(value.get("profile").getAsString())));
            content.addChildren(RecipeSearchComponents.catalog("晶体配置", () -> current, value -> json.addProperty("profile", value.toString()),
                            this::reloadProperties, List.copyOf(keys), value -> Component.literal(value.toString()), current),
                    integer("匹配优先级", json, "priority", 0, Integer.MIN_VALUE));
            if (entry.isType(BINDING)) {
                var world = child(json, "world");
                var mode = world.has("mode") ? world.get("mode").getAsString() : "mineral";
                content.addChildren(selector("环境类型", List.of("mineral", "tree", "crop"), mode,
                                value -> Component.literal(switch (value) { case "tree" -> "树木"; case "crop" -> "作物"; default -> "矿物"; }),
                                value -> { world.addProperty("mode", value); json.add("world", world); }),
                        switchField("允许人造来源", json.has("allow_artificial") && json.get("allow_artificial").getAsBoolean(),
                                value -> json.addProperty("allow_artificial", value)));
                extension(content, profiles, json, "world", "condition", "环境扩展条件");
            } else if (entry.isType(MOB)) {
                var mob = child(json, "mob");
                var entity = mob.has("entity") ? mob.get("entity").getAsString() : "*";
                content.addChild(selector("生物限制", List.of("不限", "指定生物", "生物标签"), entity.equals("*") ? "不限" : entity.startsWith("#") ? "生物标签" : "指定生物",
                        Component::literal, value -> {
                            mob.addProperty("entity", switch (value) { case "指定生物" -> "minecraft:zombie"; case "生物标签" -> "#minecraft:undead"; default -> "*"; });
                            json.add("mob", mob); reloadProperties();
                        }));
                if (!entity.equals("*")) {
                    if (entity.startsWith("#")) content.addChild(RecipeSearchComponents.entityTag("生物标签", () -> ResourceLocation.parse(entity.substring(1)),
                            value -> { mob.addProperty("entity", "#" + value); json.add("mob", mob); }, () -> {}));
                    else content.addChild(RecipeSearchComponents.entityType("目标生物", () -> ResourceLocation.parse(entity), value -> {
                        mob.addProperty("entity", value.toString()); json.add("mob", mob);
                    }, () -> {}, EntityType.ZOMBIE));
                }
                content.addChildren(floatField("搜寻半径", mob.has("radius") ? mob.get("radius").getAsFloat() : 5, 0, Float.MAX_VALUE,
                                value -> { mob.addProperty("radius", value); json.add("mob", mob); }),
                        floatField("绑定概率 (%)", (mob.has("probability") ? mob.get("probability").getAsFloat() : 0.33f) * 100, 0, 100,
                                value -> { mob.addProperty("probability", value / 100); json.add("mob", mob); }),
                        switchField("停用生物绑定", mob.has("disabled") && mob.get("disabled").getAsBoolean(),
                                value -> { mob.addProperty("disabled", value); json.add("mob", mob); }));
                extension(content, profiles, json, "mob", "condition", "生物扩展条件");
            } else if (entry.isType(CULTIVATION)) {
                var cultivation = child(json, "cultivation");
                content.addChildren(intField("需要培养进度", number(cultivation, "required", 10), 1, Integer.MAX_VALUE,
                                value -> { cultivation.addProperty("required", value); json.add("cultivation", cultivation); }),
                        intField("每次增加", number(cultivation, "increment", 1), 1, Integer.MAX_VALUE,
                                value -> { cultivation.addProperty("increment", value); json.add("cultivation", cultivation); }));
            } else {
                var production = child(json, "production");
                content.addChildren(intField("每轮耗时（刻）", number(production, "ticks", 20), 1, Integer.MAX_VALUE,
                                value -> { production.addProperty("ticks", value); json.add("production", production); }),
                        longCost("每轮 FE", json, production, "fe"), longCost("每轮闪电", json, production, "lightning"),
                        switchField("使用绑定生物战利品", production.has("entity_loot") && production.get("entity_loot").getAsBoolean(),
                                value -> { production.addProperty("entity_loot", value); json.add("production", production); }));
                extension(content, profiles, json, "production", "provider", "扩展产物来源");
            }
        }

        private void extension(UIElement content, List<JsonObject> profiles, JsonObject json, String section, String key, String title) {
            var data = child(json, section);
            var choices = new TreeSet<String>();
            choices.add("");
            String current = data.has(key) ? data.get(key).getAsString() : "";
            choices.add(current);
            for (var value : profiles) if (child(value, section).has(key)) choices.add(child(value, section).get(key).getAsString());
            if (choices.size() == 1) return;
            content.addChild(selector(title, List.copyOf(choices), current, value -> Component.literal(value.isEmpty() ? "不使用" : value), value -> {
                if (value.isEmpty()) data.remove(key);
                else data.addProperty(key, value);
                json.add(section, data);
            }));
        }

        private static NumberConfigurator longCost(String title, JsonObject json, JsonObject production, String key) {
            return new NumberConfigurator(title, () -> production.has(key) ? production.get(key).getAsLong() : 0L,
                    value -> { production.addProperty(key, value.longValue()); json.add("production", production); }, 0L, true)
                    .setType(ConfigNumber.Type.LONG).setRange(0L, Long.MAX_VALUE);
        }

        private static UIElement probability(String title, JsonObject json, String key, float fallback) {
            var current = json.has(key) ? json.get(key).getAsFloat() : fallback;
            return floatField(title + " (%)", current * 100, 0, 100, value -> json.addProperty(key, value / 100));
        }

        private static UIElement integer(String title, JsonObject json, String key, int fallback, int min) {
            return intField(title, number(json, key, fallback), min, Integer.MAX_VALUE, value -> json.addProperty(key, value));
        }

        private static int number(JsonObject json, String key, int fallback) { return json.has(key) ? json.get(key).getAsInt() : fallback; }

        private static JsonObject child(JsonObject parent, String key) { return parent.has(key) ? parent.getAsJsonObject(key) : new JsonObject(); }

        private void refresh() { selectRecipe(); navigationView.loadCanvas(); }
    }
}
