package dev.recipecanvas.recipe.compat.apothic_spawners;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.shadowsoffire.apothic_spawners.modifiers.SpawnerModifier;
import dev.shadowsoffire.apothic_spawners.modifiers.StatModifier;
import dev.shadowsoffire.apothic_spawners.stats.SpawnerStats;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "apothic_spawner_modifiers", modID = "apothic_spawners")
public final class SpawnerModifierEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("apothic_spawners:spawner_modifier");
    private static final String TITLE = "刷怪笼改造";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, TITLE, TYPE.getNamespace(), TYPE, ResourceLocation.withDefaultNamespace("spawner")));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, TITLE, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof SpawnerModifier
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (SpawnerModifier) holder.value();
        var data = new Data();
        data.mainhand = RecipeImporter.importIngredient(recipe.getMainhandInput());
        data.offhand = recipe.getOffhandInput().isEmpty() ? RecipeIngredient.empty() : RecipeImporter.importIngredient(recipe.getOffhandInput());
        data.consume = recipe.consumesOffhand();
        recipe.getStatModifiers().forEach(change -> data.changes.add(encode(change, provider).toString()));
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    private static JsonObject encode(StatModifier<?> change, HolderLookup.Provider provider) {
        return StatModifier.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), change).getOrThrow().getAsJsonObject();
    }

    private static StatModifier<?> decode(JsonObject change) {
        return StatModifier.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()), change).getOrThrow();
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient mainhand = RecipeIngredient.item(Items.SUGAR);
        @Persisted private RecipeIngredient offhand = RecipeIngredient.empty();
        @Persisted private boolean consume;
        @Persisted private List<String> changes = new ArrayList<>();

        @Override public void applyDefaultData(ResourceLocation type) {
            changes.clear();
            changes.add(encode(new StatModifier<>(SpawnerStats.SPAWN_COUNT, 1), Platform.getFrozenRegistry()).toString());
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (mainhand.isEmpty() || changes.isEmpty()) throw new IllegalArgumentException("需要主手材料和至少一项刷怪笼改造");
            var modifiers = new ArrayList<StatModifier<?>>();
            for (var encoded : changes) modifiers.add(decode(com.google.gson.JsonParser.parseString(encoded).getAsJsonObject()));
            return new SpawnerModifier(mainhand.compile(), offhand.isEmpty() ? Ingredient.EMPTY : offhand.compile(), consume, modifiers);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("apothic_spawner_inputs", 144, 49);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "spawner_mainhand", 14, 15),
                    StationLayout.standardSlot(createIngredientSlot(1, JEI_SLOT_SIZE), "spawner_offhand", 36, 15),
                    StationLayout.arrow(65, 15), StationLayout.at(createItemIcon(new ItemStack(Items.SPAWNER), JEI_SLOT_SIZE), 101, 15, 18, 18));
            return RecipeEditorUi.column().setId("apothic_spawner_modifier_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(260).minWidth(0).paddingAll(5).gapAll(4))
                    .addChild(StationLayout.centered(panel));
        }

        @Override public void load() {
            loadIngredientSlot(0, getData().mainhand);
            if (!getData().offhand.isEmpty()) loadIngredientSlot(1, getData().offhand);
        }

        @Override public void save() {
            getData().mainhand = getVisualIngredient(0);
            getData().offhand = getVisualIngredient(1);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            content.addChild(switchField("消耗副手材料", getData().consume, use -> getData().consume = use));
            buildChanges(content);
        }

        private void buildChanges(UIElement content) {
            var ids = SpawnerStats.REGISTRY.keySet().stream().sorted().toList();
            for (int index = 0; index < getData().changes.size(); index++) {
                int position = index;
                var json = com.google.gson.JsonParser.parseString(getData().changes.get(index)).getAsJsonObject();
                var stat = ResourceLocation.parse(json.get("type").getAsString());
                var panel = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
                panel.addChild(selector("改造属性", ids, stat, id -> SpawnerStats.REGISTRY.get(id).name(), value -> {
                    var current = SpawnerStats.REGISTRY.get(value);
                    var codec = current.getValueCodec();
                    var booleanValue = codec.parse(JsonOps.INSTANCE, new com.google.gson.JsonPrimitive(true)).result().isPresent();
                    json.addProperty("type", value.toString());
                    if (booleanValue) json.addProperty("value", true);
                    else json.addProperty("value", 1);
                    json.addProperty("mode", booleanValue ? "set" : "add");
                    json.remove("min");
                    json.remove("max");
                    store(position, json);
                    reloadProperties();
                }));
                boolean bool = json.get("value").getAsJsonPrimitive().isBoolean();
                if (bool) panel.addChild(switchField("启用属性", json.get("value").getAsBoolean(), value -> {
                    json.addProperty("value", value);
                    store(position, json);
                }));
                else {
                    panel.addChild(selector("改造方式", List.of("add", "set"), json.has("mode") ? json.get("mode").getAsString() : "add",
                            value -> Component.literal(value.equals("set") ? "设定" : "增减"), value -> {
                                json.addProperty("mode", value);
                                store(position, json);
                            }));
                    numeric(panel, position, json, "value", "改造数值");
                    bound(panel, position, json, "min", "最小值");
                    bound(panel, position, json, "max", "最大值");
                }
                panel.addChild(WorkbenchTheme.button("移除属性改造", () -> { getData().changes.remove(position); reloadProperties(); }));
                content.addChild(panel);
            }
            content.addChild(WorkbenchTheme.button("添加属性改造", () -> {
                getData().changes.add(encode(new StatModifier<>(SpawnerStats.SPAWN_COUNT, 1), Platform.getFrozenRegistry()).toString());
                reloadProperties();
            }));
        }

        private void bound(UIElement panel, int index, JsonObject change, String key, String title) {
            panel.addChild(switchField("限制" + title, change.has(key), value -> {
                if (value) change.addProperty(key, 0);
                else change.remove(key);
                store(index, change);
                reloadProperties();
            }));
            if (change.has(key)) numeric(panel, index, change, key, title);
        }

        private void numeric(UIElement panel, int index, JsonObject change, String key, String title) {
            boolean fractional = ResourceLocation.parse(change.get("type").getAsString()).equals(SpawnerStats.INITIAL_HEALTH.getId());
            if (fractional) panel.addChild(floatField(title, change.get(key).getAsFloat(), -Float.MAX_VALUE, Float.MAX_VALUE, value -> {
                change.addProperty(key, value);
                store(index, change);
            }));
            else panel.addChild(intField(title, change.get(key).getAsInt(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> {
                change.addProperty(key, value);
                store(index, change);
            }));
        }

        private void store(int index, JsonObject change) { getData().changes.set(index, change.toString()); }
    }
}
