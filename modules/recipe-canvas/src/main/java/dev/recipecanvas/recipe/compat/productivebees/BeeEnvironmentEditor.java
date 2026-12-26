package dev.recipecanvas.recipe.compat.productivebees;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredientFactory;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "productivebees_environment", modID = "productivebees")
public final class BeeEnvironmentEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String HONEY_BEE = "minecraft:bee";

    private enum Rule {
        BREEDING("bee_breeding", "蜂种繁育", id("breeding_chamber"), List.of()),
        CONVERSION("bee_conversion", "蜂种转换", id("bee_cage"), List.of("item")),
        SPAWNING("bee_spawning", "蜂巢刷出", id("coarse_dirt_nest"), List.of("ingredient", "spawn_item")),
        FISHING("bee_fishing", "钓鱼产蜂", ResourceLocation.withDefaultNamespace("fishing_rod"), List.of()),
        ATTRIBUTE("bee_nbt_changer", "蜜蜂物品属性修改", id("advanced_oak_beehive"), List.of("item")),
        ITEM("item_conversion", "蜜蜂物品转换", id("advanced_oak_beehive"), List.of("ingredients")),
        BLOCK("block_conversion", "蜜蜂方块转换", id("advanced_oak_beehive"), List.of("input"));

        private final ResourceLocation type;
        private final String title;
        private final ResourceLocation station;
        private final List<String> materials;

        Rule(String type, String title, ResourceLocation station, List<String> materials) {
            this.type = id(type);
            this.title = title;
            this.station = station;
            this.materials = materials;
        }

        private static Rule of(ResourceLocation type) {
            for (var rule : values()) if (rule.type.equals(type)) return rule;
            return null;
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("productivebees", path); }

    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var rule : Rule.values()) {
            registerCategory(RecipeEditorCategory.of(rule.type, rule.title, "productivebees", rule.type, rule.station));
            registerEditorType(RecipeEditorType.of(rule.type, rule.type, rule.title, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Rule.of(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonArray values(JsonElement source) {
        if (source != null && source.isJsonArray()) return source.getAsJsonArray();
        var values = new JsonArray();
        if (source != null) values.add(source);
        return values;
    }

    private static void writeItem(JsonObject json, String key, ItemStack stack) {
        if (stack.isEmpty()) json.remove(key);
        else json.add(key, ItemStack.CODEC.encodeStart(ops(), stack).getOrThrow());
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var rule = Rule.of(type);
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            for (var field : rule.materials) {
                var material = new JsonObject();
                material.addProperty("item", switch (field) {
                    case "spawn_item" -> "productivebees:honey_treat";
                    case "ingredient" -> "productivebees:coarse_dirt_nest";
                    default -> "minecraft:honeycomb";
                });
                json.add(field, material);
            }
            switch (rule) {
                case BREEDING -> {
                    json.addProperty("parent1", HONEY_BEE);
                    json.addProperty("parent2", HONEY_BEE);
                    json.addProperty("offspring", HONEY_BEE);
                    json.addProperty("parentDeathChance", 0);
                }
                case CONVERSION -> {
                    json.addProperty("source", HONEY_BEE);
                    json.addProperty("result", HONEY_BEE);
                }
                case SPAWNING, FISHING -> {
                    json.addProperty("biomes", "minecraft:river");
                    if (rule == Rule.SPAWNING) json.add("results", values(new JsonPrimitive(HONEY_BEE)));
                    else json.addProperty("bee", HONEY_BEE);
                }
                case ITEM, BLOCK -> {
                    json.add("bees", values(new JsonPrimitive(HONEY_BEE)));
                    if (rule == Rule.ITEM) writeItem(json, "result", new ItemStack(Items.HONEY_BOTTLE));
                    else {
                        json.add("from", BlockState.CODEC.encodeStart(ops(), Blocks.SAND.defaultBlockState()).getOrThrow());
                        json.add("to", BlockState.CODEC.encodeStart(ops(), Blocks.RED_SAND.defaultBlockState()).getOrThrow());
                    }
                }
                case ATTRIBUTE -> {
                    json.addProperty("bee", HONEY_BEE);
                    json.addProperty("attribute", "Damage");
                    json.addProperty("method", "decrement");
                    json.addProperty("value", 1);
                    json.addProperty("min", 0);
                    json.addProperty("max", 100);
                }
            }
            if (rule != Rule.BREEDING && rule != Rule.SPAWNING && rule != Rule.ATTRIBUTE) json.addProperty("chance", 1);
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final Rule rule;
        private final UIElement bees;

        public Canvas(NavigationView navigation, RecipeEntry entry) {
            super(navigation, entry);
            rule = Rule.of(entry.getType());
            bees = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
        }

        @Override public UIElement createCanvas() {
            var body = RecipeEditorUi.column().setId("productivebees_" + rule.type.getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(240).paddingAll(6).gapAll(4));
            body.addChild(bees);
            if (rule.materials.isEmpty()) return body;
            var panel = StationLayout.panel("bee_environment_slots", 139, 43);
            for (int index = 0; index < rule.materials.size(); index++) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "bee_material_" + index, 14 + index * 22, 12));
            }
            if (rule == Rule.ITEM || rule == Rule.BLOCK) panel.addChild(StationLayout.arrow(79, 12));
            if (rule == Rule.ITEM) panel.addChild(StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "bee_converted_item", 108, 12));
            if (rule == Rule.BLOCK) {
                for (int index = 0; index < 2; index++) {
                    var key = index == 0 ? "from" : "to";
                    var slot = createExtraItemSlotAt(index, JEI_SLOT_SIZE, Component.literal(index == 0 ? "作用方块" : "转换方块"));
                    panel.addChild(StationLayout.standardSlot(slot, "bee_block_" + key, index == 0 ? 53 : 108, 12));
                }
            }
            body.addChild(StationLayout.centered(panel));
            return body;
        }

        @Override public void load() {
            var json = getData().document();
            for (int index = 0; index < rule.materials.size(); index++) {
                var key = rule.materials.get(index);
                var encoded = json.get(key);
                if (encoded == null || encoded.isJsonArray() && encoded.getAsJsonArray().isEmpty()) continue;
                var nativeIngredient = Ingredient.CODEC_NONEMPTY.parse(ops(), encoded).getOrThrow();
                try { loadIngredientSlot(index, RecipeImporter.importIngredient(nativeIngredient)); }
                catch (RecipeImportException ignored) { loadIngredientSlot(index, RecipeIngredient.fromPredicate(nativeIngredient)); }
            }
            if (rule == Rule.ITEM) setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("result")).getOrThrow());
            if (rule == Rule.BLOCK) {
                refreshState("from", state("from"));
                refreshState("to", state("to"));
            }
            refreshBees();
        }

        @Override public void save() {
            var json = getData().document();
            for (int index = 0; index < rule.materials.size(); index++) {
                var key = rule.materials.get(index);
                var ingredient = getVisualIngredient(index);
                if (!ingredient.isEmpty()) json.add(key, Ingredient.CODEC_NONEMPTY.encodeStart(ops(), ingredient.compile()).getOrThrow());
                else if (rule == Rule.BLOCK) json.add(key, new JsonArray());
                else json.remove(key);
            }
            if (rule == Rule.ITEM) writeItem(json, "result", getVisualOutput(0).getItem());
        }

        private void refreshBees() {
            bees.clearAllChildren();
            switch (rule) {
                case BREEDING -> {
                    bee(bees, "亲代一", "parent1");
                    bee(bees, "亲代二", "parent2");
                    bee(bees, "后代", "offspring");
                }
                case CONVERSION -> {
                    bee(bees, "原蜂种", "source");
                    bee(bees, "目标蜂种", "result");
                }
                case SPAWNING -> choices(bees, "刷出蜂种", "添加蜂种", "results", beeChoices(), HONEY_BEE, this::refreshBees);
                case FISHING -> bee(bees, "钓到的蜂种", "bee");
                case ATTRIBUTE -> bee(bees, "执行修改的蜂种", "bee");
                case ITEM, BLOCK -> choices(bees, "执行转换的蜂种", "添加蜂种", "bees", beeChoices(), HONEY_BEE, this::refreshBees);
            }
        }

        private void bee(UIElement content, String title, String fieldName) {
            var json = getData().document();
            var current = json.get(fieldName).getAsString();
            content.addChild(selector(title, including(beeChoices(), current), current, Component::literal,
                    value -> json.addProperty(fieldName, value)));
        }

        private static List<String> beeChoices() {
            return BeeIngredientFactory.getOrCreateList().keySet().stream().sorted().toList();
        }

        private static List<String> including(List<String> options, String current) {
            var choices = new ArrayList<>(options);
            if (!choices.contains(current)) choices.addFirst(current);
            return choices;
        }

        private void choices(UIElement content, String title, String add, String fieldName, List<String> options, String initial, Runnable refresh) {
            var json = getData().document();
            var entries = values(json.get(fieldName));
            content.addChild(sectionTitle(title));
            for (int index = 0; index < entries.size(); index++) {
                int position = index;
                var value = entries.get(index).getAsString();
                var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(2));
                var pick = RecipeEditorUi.selector(including(options, value), value, Component::literal, selected -> {
                    entries.set(position, new JsonPrimitive(selected));
                    json.add(fieldName, entries);
                });
                row.addChild(pick.layout(layout -> layout.flex(1).minWidth(0)));
                if (entries.size() > 1) row.addChild(WorkbenchTheme.button("移除", () -> {
                    entries.remove(position);
                    json.add(fieldName, entries);
                    refresh.run();
                }));
                content.addChild(row);
            }
            content.addChild(WorkbenchTheme.button(add, () -> {
                entries.add(initial);
                json.add(fieldName, entries);
                refresh.run();
            }));
        }

        private BlockState state(String key) { return BlockState.CODEC.parse(ops(), getData().document().get(key)).getOrThrow(); }

        private void writeState(String key, BlockState state) {
            getData().document().add(key, BlockState.CODEC.encodeStart(ops(), state).getOrThrow());
            refreshState(key, state);
            reloadProperties();
        }

        private void refreshState(String key, BlockState state) {
            extraItemSlots[key.equals("from") ? 0 : 1].setItem(new ItemStack(state.getBlock()), false);
        }

        private static <T extends Comparable<T>> void addStateProperty(UIElement content, BlockState state, Property<T> property, Consumer<BlockState> update) {
            content.addChild(selector(property.getName(), List.copyOf(property.getPossibleValues()), state.getValue(property),
                    value -> Component.literal(property.getName(value)), value -> update.accept(state.setValue(property, value))));
        }

        @Override public void buildExtraItemProperties(UIElement content) {
            var key = selectedSlotIndex() == 0 ? "from" : "to";
            var state = state(key);
            content.addChild(PropertiesView.createBlockConfigurator(key.equals("from") ? "作用方块" : "转换方块", state::getBlock,
                    block -> writeState(key, block.defaultBlockState())));
            for (var property : state.getProperties()) addStateProperty(content, state, property, changed -> writeState(key, changed));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (rule == Rule.ATTRIBUTE) {
                var method = json.get("method").getAsString();
                content.addChildren(RecipeEditorUi.fieldGroup("目标数据属性", RecipeEditorUi.textField(json.get("attribute").getAsString(),
                                value -> json.addProperty("attribute", value))),
                        selector("每次作用", including(List.of("increment", "decrement"), method), method,
                                value -> Component.literal(switch (value) { case "increment" -> "增加"; case "decrement" -> "减少"; default -> value; }),
                                value -> json.addProperty("method", value)),
                        intField("变化量", json.get("value").getAsInt(), 0, Integer.MAX_VALUE, value -> json.addProperty("value", value)),
                        intField("允许最小值", json.get("min").getAsInt(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> json.addProperty("min", value)),
                        intField("允许最大值", json.get("max").getAsInt(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> json.addProperty("max", value)));
                return;
            }
            if (rule == Rule.SPAWNING || rule == Rule.FISHING) {
                var registry = Platform.getFrozenRegistry().lookupOrThrow(Registries.BIOME);
                var condition = json.get("biomes");
                boolean tag = condition != null && condition.isJsonPrimitive() && condition.getAsString().startsWith("#");
                content.addChild(switchField("按群系标签匹配", tag, useTag -> {
                    json.addProperty("biomes", useTag ? "#minecraft:is_overworld" : "minecraft:river");
                    reloadProperties();
                }));
                if (tag) {
                    var tags = registry.listTagIds().map(key -> "#" + key.location()).sorted().toList();
                    var current = condition.getAsString();
                    content.addChild(selector("群系标签", including(tags, current), current, Component::literal,
                            value -> json.addProperty("biomes", value)));
                } else {
                    var options = registry.listElementIds().map(key -> key.location().toString()).sorted().toList();
                    choices(content, "生效群系", "添加群系", "biomes", options, "minecraft:river", this::reloadProperties);
                }
            }
            if (rule != Rule.SPAWNING) {
                var key = rule == Rule.BREEDING ? "parentDeathChance" : "chance";
                var value = json.has(key) ? json.get(key).getAsFloat() : rule == Rule.BREEDING ? 0 : 1;
                content.addChild(floatField(rule == Rule.BREEDING ? "亲代死亡概率 (%)" : "成功概率 (%)", value * 100, 0, 100,
                        chance -> json.addProperty(key, chance / 100)));
            }
            if (rule == Rule.ITEM || rule == Rule.BLOCK) content.addChild(switchField("需要授粉", json.has("pollinates") && json.get("pollinates").getAsBoolean(),
                    value -> json.addProperty("pollinates", value)));
        }
    }
}
