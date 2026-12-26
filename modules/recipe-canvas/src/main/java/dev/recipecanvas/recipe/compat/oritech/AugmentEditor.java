package dev.recipecanvas.recipe.compat.oritech;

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
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.block.entity.augmenter.api.CustomAugmentsCollection;
import rearth.oritech.init.recipes.AugmentDataRecipe;
import rearth.oritech.util.SizedIngredient;

import java.util.List;
import java.util.function.Supplier;

@LDLRegister(registry = RecipeAdapter.ID, name = "oritech_augment", modID = "oritech")
public final class AugmentEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = id("augment_data");
    private static final List<ResourceLocation> STATIONS = List.of(id("simple_augment_station"), id("advanced_augment_station"), id("arcane_augment_station"));
    private static final List<String> COSTS = List.of("researchCost", "applyCost");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("oritech", path); }

    private static RegistryOps<JsonElement> ops() {
        return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "人体强化", TYPE.getNamespace(), TYPE, STATIONS.getFirst()));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "强化研究", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof AugmentDataRecipe
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var document = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(document)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public boolean supportsResearch(ResourceLocation type) { return true; }

        @Override public void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder model) {
            for (String cost : COSTS) model.field(cost, RecipeModel.Resource.ITEM, RecipeModel.Role.INPUT, RecipeModel.Slots.COMPACT, "", false);
            model.field("requirements", RecipeModel.Resource.REFERENCE, RecipeModel.Role.PREREQUISITE, RecipeModel.Slots.COMPACT, "", false)
                    .parameter("time", RecipeModel.Resource.TIME, "tick")
                    .parameter("rfCost", RecipeModel.Resource.ENERGY, "RF")
                    .research(ResearchGraph.Node.read(type.toString(), id.toString(), document(), "requirements", null, null));
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            document(parse("""
                    {"type":"oritech:augment_data","toggleable":false,"researchCost":[{"ingredient":{"item":"oritech:processing_unit"}}],
                    "applyCost":[],"requirements":[],"requiredStation":"oritech:simple_augment_station","uiX":0,"uiY":0,
                    "time":100,"rfCost":10000,"effect":{"entityAttributeId":"minecraft:generic.armor","attributeOperationType":0,"amount":1}}
                    """));
        }
    }

    private static JsonObject parse(String literal) { return JsonParser.parseString(literal).getAsJsonObject(); }

    private enum Effect {
        POTION("药水效果", "potionEffectId", "{\"potionEffectId\":\"minecraft:night_vision\",\"effectStrength\":0}"),
        ATTRIBUTE("属性加成", "entityAttributeId", "{\"entityAttributeId\":\"minecraft:generic.armor\",\"attributeOperationType\":0,\"amount\":1}"),
        CUSTOM("模组强化能力", "customAugmentId", "{\"customAugmentId\":\"oritech:augment/autofeeder\"}");

        private final String title;
        private final String idKey;
        private final String preset;

        Effect(String title, String idKey, String preset) {
            this.title = title;
            this.idKey = idKey;
            this.preset = preset;
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var document = getData().document();
            var research = document.getAsJsonArray("researchCost");
            var apply = document.getAsJsonArray("applyCost");
            return RecipeEditorUi.column().setId("oritech_augment_canvas")
                    .layout(layout -> layout.minWidth(0).widthPercent(100).maxWidth(280).paddingAll(5).gapAll(5))
                    .addChildren(materials("research", "研究材料", research, 0), materials("apply", "装配材料", apply, research.size()));
        }

        private UIElement materials(String key, String title, JsonArray costs, int offset) {
            var pane = RecipeEditorUi.column().layout(layout -> layout.gapAll(3)).addChild(sectionTitle(title));
            for (int index = 0; index < costs.size(); index++) {
                int position = index;
                pane.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(3)).addChildren(
                        createIngredientSlot(offset + index, SLOT_SIZE),
                        canvasAction(key + "_remove_" + position, "移除" + title, () -> changeRows(() -> costs.remove(position)))));
            }
            pane.addChild(canvasAction(key + "_add", "添加" + title, () -> changeRows(() -> costs.add(parse("{\"ingredient\":{\"item\":\"oritech:processing_unit\"}}")))));
            return pane;
        }

        private UIElement dependencies() {
            var list = getData().document().getAsJsonArray("requirements");
            var client = Minecraft.getInstance();
            var server = client.getSingleplayerServer();
            var manager = server != null ? server.getRecipeManager() : client.level == null ? null : client.level.getRecipeManager();
            var registered = manager == null ? List.<ResourceLocation>of() : manager.getRecipes().stream().filter(holder -> holder.value() instanceof AugmentDataRecipe)
                    .map(RecipeHolder::id).filter(value -> !entry.getRecipeId().equals(value)).sorted().toList();
            var pane = RecipeEditorUi.column().layout(layout -> layout.gapAll(3)).addChild(sectionTitle("前置研究"));
            for (int index = 0; index < list.size(); index++) {
                int row = index;
                var current = ResourceLocation.parse(list.get(index).getAsString());
                var candidates = java.util.stream.Stream.concat(java.util.stream.Stream.of(current), registered.stream()).distinct().toList();
                pane.addChild(RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(3)).addChildren(
                        RecipeEditorUi.selector(candidates, current, value -> Component.literal(value.toString()),
                                value -> list.set(row, new JsonPrimitive(value.toString()))).layout(layout -> layout.minWidth(0).flex(1)),
                        WorkbenchTheme.button("移除", () -> changeRows(() -> list.remove(row)))));
            }
            registered.stream().filter(candidate -> !list.contains(new JsonPrimitive(candidate.toString()))).findFirst().ifPresent(candidate ->
                    pane.addChild(WorkbenchTheme.button("添加前置研究", () -> changeRows(() -> list.add(candidate.toString())))));
            return pane;
        }

        private void changeRows(Runnable change) {
            save();
            change.run();
            returnToRecipeProperties();
            navigationView.loadCanvas();
        }

        @Override public boolean ingredientHasCount(int index) { return true; }

        @Override public void load() {
            int index = 0;
            for (var key : COSTS) for (var element : getData().document().getAsJsonArray(key)) {
                var input = SizedIngredient.CODEC.codec().parse(ops(), element).getOrThrow();
                try {
                    loadIngredientSlot(index++, RecipeImporter.importIngredient(input.ingredient()).setCount(input.count()));
                } catch (RecipeImportException exception) {
                    throw new IllegalArgumentException(exception);
                }
            }
        }

        @Override public void save() {
            int index = 0;
            for (var key : COSTS) {
                var costs = getData().document().getAsJsonArray(key);
                for (int position = 0; position < costs.size(); position++) {
                    var value = getVisualIngredient(index++);
                    costs.set(position, SizedIngredient.CODEC.codec().encodeStart(ops(), new SizedIngredient(value.getCount(), value.compile())).getOrThrow());
                }
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var document = getData().document();
            content.addChild(dependencies());
            var currentStation = ResourceLocation.parse(document.get("requiredStation").getAsString());
            var stations = java.util.stream.Stream.concat(STATIONS.stream(), java.util.stream.Stream.of(currentStation)).distinct().toList();
            content.addChildren(selector("强化工位", stations, currentStation, value -> BuiltInRegistries.BLOCK.get(value).getName(),
                            value -> document.addProperty("requiredStation", value.toString())),
                    switchField("允许切换状态", document.get("toggleable").getAsBoolean(), value -> document.addProperty("toggleable", value)),
                    intField("研究时间（刻）", document.get("time").getAsInt(), 0, Integer.MAX_VALUE, value -> document.addProperty("time", value)),
                    field("研究能量（RF）", RecipeEditorUi.longField(document.get("rfCost").getAsLong(), 0, Long.MAX_VALUE,
                            value -> document.addProperty("rfCost", value))),
                    intField("研究树 X", document.get("uiX").getAsInt(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> document.addProperty("uiX", value)),
                    intField("研究树 Y", document.get("uiY").getAsInt(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> document.addProperty("uiY", value)));
            var effect = document.getAsJsonObject("effect");
            var kind = List.of(Effect.values()).stream().filter(option -> effect.has(option.idKey)).findFirst().orElseThrow();
            content.addChild(selector("强化效果", List.of(Effect.values()), kind, option -> Component.literal(option.title), value -> {
                document.add("effect", parse(value.preset));
                reloadProperties();
            }));
            switch (kind) {
                case POTION -> {
                    effectId(content, kind, effect, () -> BuiltInRegistries.MOB_EFFECT.keySet().stream().sorted().toList());
                    content.addChild(intField("药水等级偏移", effect.get("effectStrength").getAsInt(), 0, Integer.MAX_VALUE,
                            value -> effect.addProperty("effectStrength", value)));
                }
                case ATTRIBUTE -> {
                    effectId(content, kind, effect, () -> BuiltInRegistries.ATTRIBUTE.keySet().stream().sorted().toList());
                    var modes = List.of("直接增加", "基础值乘数", "总属性乘数");
                    content.addChildren(selector("属性算法", List.of(0, 1, 2), effect.get("attributeOperationType").getAsInt(),
                                    value -> Component.literal(modes.get(value)), value -> effect.addProperty("attributeOperationType", value)),
                            floatField("加成数值", effect.get("amount").getAsFloat(), -Float.MAX_VALUE, Float.MAX_VALUE,
                                    value -> effect.addProperty("amount", value)));
                }
                case CUSTOM -> effectId(content, kind, effect, () -> CustomAugmentsCollection.CUSTOM_AUGMENTS.keySet().stream().sorted().toList());
            }
        }

        private void effectId(UIElement content, Effect kind, JsonObject effect, Supplier<List<ResourceLocation>> registered) {
            var current = ResourceLocation.parse(effect.get(kind.idKey).getAsString());
            var options = java.util.stream.Stream.concat(java.util.stream.Stream.of(current), registered.get().stream()).distinct().toList();
            content.addChild(selector(kind.title, options, current, value -> Component.literal(value.toString()),
                    value -> effect.addProperty(kind.idKey, value.toString())));
        }
    }
}
