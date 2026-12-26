package dev.recipecanvas.recipe.compat.kenergyengineering;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.NativeIngredientSlots;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "kenergyengineering_machines", modID = "kenergyengineering")
public final class KenergyRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD = "kenergyengineering";
    private static final ResourceLocation FUEL = id("engine_fuel");
    private static final List<String> MACHINES = List.of("compressor", "induction_furnace", "psionicant", "pulverizer", "refiner");
    private static final List<String> ENGINES = List.of("biomass", "extractor", "metalizer");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD, path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (String machine : MACHINES) {
            var icon = id("machine_" + machine);
            register(id(machine), icon, icon.toLanguageKey("block"));
        }
        register(FUEL, id("engine_biomass"), "引擎燃料");
    }

    private void register(ResourceLocation type, ResourceLocation icon, String title) {
        registerCategory(RecipeEditorCategory.of(type, title, MOD, type, icon));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && MOD.equals(type.getNamespace()) && (FUEL.equals(type) || MACHINES.contains(type.getPath()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value());
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json).sourceRegistry(provider)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = JsonParser.parseString(FUEL.equals(type) ? """
                    {"ingredient":{"item":"minecraft:azalea"},"duration":67,"engines":["extractor"],"rate_multiplier":1}
                    """ : """
                    {"inputs":[{"form":"item","type":"static","key":"minecraft:stone"}],
                     "outputs":[{"form":"item","type":"static","key":"minecraft:cobblestone"}],"time":100}
                    """).getAsJsonObject();
            json.addProperty("type", type.toString());
            document(json);
        }

        @Override public void describe(ResourceLocation type, ResourceLocation recipeId, RecipeModel.Builder model) {
            if (FUEL.equals(type)) {
                model.input("ingredient").parameter("duration", RecipeModel.Resource.TIME, "")
                        .field("engines", RecipeModel.Resource.REFERENCE, RecipeModel.Role.PARAMETER, RecipeModel.Slots.COMPACT, "", false)
                        .parameter("rate_multiplier", RecipeModel.Resource.VALUE, "");
                return;
            }
            model.field("inputs", RecipeModel.Resource.VALUE, RecipeModel.Role.INPUT, RecipeModel.Slots.COMPACT, "", false)
                    .field("outputs", RecipeModel.Resource.VALUE, RecipeModel.Role.OUTPUT, RecipeModel.Slots.COMPACT, "", false)
                    .parameter("time", RecipeModel.Resource.TIME, "tick");
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(270).gapAll(4).paddingAll(5));
        private final NativeIngredientSlots fuel = new NativeIngredientSlots(this, 1);

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            body.setId("kenergyengineering_" + entry.getType().getPath() + "_canvas");
            return body;
        }

        @Override public boolean inlineRecipeProperties() { return true; }

        @Override public void load() {
            refreshBody();
            if (entry.isType(FUEL)) fuel.load(0, getData().document().get("ingredient"));
        }

        private void refreshBody() {
            body.clearAllChildren();
            var json = getData().document();
            if (entry.isType(FUEL)) {
                body.addChildren(sectionTitle("燃料材料"), createIngredientSlot(0, JEI_SLOT_SIZE),
                        canvasForm("kenergy_engines", "适用引擎", content -> editEngines(content, json.getAsJsonArray("engines"))));
                return;
            }
            materials(json.getAsJsonArray("inputs"), "input", "输入");
            materials(json.getAsJsonArray("outputs"), "output", "产物");
        }

        @Override public void save() {
            if (!entry.isType(FUEL)) return;
            var ingredient = fuel.read(0);
            if (ingredient == null) getData().document().remove("ingredient");
            else getData().document().add("ingredient", ingredient);
        }

        private void materials(JsonArray rows, String key, String title) {
            body.addChild(sectionTitle(title));
            for (int i = 0; i < rows.size(); i++) {
                int index = i;
                var resource = rows.get(i).getAsJsonObject();
                String caption = (i + 1) + " · " + ("tag".equals(resource.get("type").getAsString()) ? "#" : "") + resource.get("key").getAsString();
                body.addChild(canvasForm("kenergy_" + key + "_" + i, caption, content -> editMaterial(content, rows, index, key.equals("input"))));
            }
            body.addChild(canvasAction("kenergy_add_" + key + "_item", "添加物品", () -> addMaterial(rows, "item", "minecraft:stone")));
            if (entry.getType().equals(id("refiner")))
                body.addChild(canvasAction("kenergy_add_" + key + "_fluid", "添加流体", () -> addMaterial(rows, "fluid", "minecraft:water")));
        }

        private void addMaterial(JsonArray rows, String form, String key) {
            var resource = new JsonObject();
            resource.addProperty("form", form);
            resource.addProperty("type", "static");
            resource.addProperty("key", key);
            if (form.equals("fluid")) resource.addProperty("amount", 100);
            rows.add(resource);
            refreshBody();
        }

        private void editMaterial(UIElement content, JsonArray rows, int index, boolean input) {
            var resource = rows.get(index).getAsJsonObject();
            boolean fluid = resource.get("form").getAsString().equals("fluid");
            var kind = resource.get("type").getAsString();
            boolean tag = kind.equals("tag");
            if (input && (tag || kind.equals("static"))) {
                content.addChild(selector("匹配方式", List.of("static", "tag"), kind,
                        value -> Component.literal(value.equals("tag") ? "标签" : "指定材料"), value -> {
                            resource.addProperty("type", value);
                            resource.addProperty("key", value.equals("tag") ? (fluid ? "minecraft:water" : "minecraft:planks")
                                    : (fluid ? "minecraft:water" : "minecraft:stone"));
                            refreshBody();
                            reloadProperties();
                        }));
            }
            content.addChild(materialPicker(resource, fluid, tag));
            content.addChild(count(resource, fluid ? "流体量 (mB)" : "数量", fluid ? "amount" : "count", 1));
            content.addChild(decimal(resource, input ? "消耗概率 (%)" : "产出概率 (%)", "chance", true));
            if (!input || resource.has("rolls")) content.addChild(count(resource, "判定次数", "rolls", 1));
            content.addChild(WorkbenchTheme.button("移除这一项", () -> {
                rows.remove(index);
                selectRecipe();
                refreshBody();
            }));
        }

        private UIElement materialPicker(JsonObject resource, boolean fluid, boolean tag) {
            java.util.function.Supplier<ResourceLocation> current = () -> ResourceLocation.parse(resource.get("key").getAsString());
            Consumer<ResourceLocation> change = value -> {
                if (value.equals(current.get())) return;
                resource.addProperty("key", value.toString());
                refreshBody();
            };
            if (fluid && tag) return RecipeSearchComponents.fluidTag("流体标签", current, change, () -> {});
            if (fluid) return RecipeSearchComponents.fluid("流体", current, change, () -> {}, Fluids.WATER);
            if (tag) return field("物品标签", PropertiesView.createItemTagConfigurator(current.get(), value -> change.accept(value.location())));
            return field("物品", PropertiesView.createItemStackConfigurator("物品", () -> BuiltInRegistries.ITEM.get(current.get()).getDefaultInstance(),
                    stack -> !stack.isEmpty(), stack -> change.accept(BuiltInRegistries.ITEM.getKey(stack.getItem())), Runnable::run, false));
        }

        private void editEngines(UIElement content, JsonArray engines) {
            for (String engine : ENGINES) {
                var value = new com.google.gson.JsonPrimitive(engine);
                boolean present = engines.contains(value);
                if (present && engines.size() == 1) {
                    content.addChild(RecipeEditorUi.label(Component.literal(engine + " · 至少保留一种引擎")));
                    continue;
                }
                content.addChild(switchField(engine, present, enabled -> {
                    if (enabled && !engines.contains(value)) engines.add(value);
                    else if (!enabled && engines.size() > 1) engines.remove(value);
                    reloadProperties();
                }));
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (entry.isType(FUEL)) content.addChildren(count(json, "燃烧时长", "duration", 1),
                    decimal(json, "产能倍率", "rate_multiplier", false));
            else content.addChild(count(json, "加工时间 (tick)", "time", 1));
        }

        private static UIElement count(JsonObject resource, String title, String key, int fallback) {
            int value = resource.has(key) ? resource.get(key).getAsInt() : fallback;
            return intField(title, value, 1, Integer.MAX_VALUE, next -> {
                if (next != value || resource.has(key)) resource.addProperty(key, next);
            });
        }

        private static UIElement decimal(JsonObject resource, String title, String key, boolean percent) {
            String max = percent ? "100" : Double.toString(Double.MAX_VALUE);
            var original = resource.has(key) ? resource.get(key).getAsBigDecimal() : BigDecimal.ONE;
            var displayed = percent ? original.movePointRight(2) : original;
            var input = RecipeEditorUi.checkedDecimal(displayed.stripTrailingZeros().toPlainString(), false, max, null, next -> {
                if (next.compareTo(displayed) != 0 || resource.has(key)) resource.addProperty(key, percent ? next.movePointLeft(2) : next);
            });
            input.setId("kenergy_" + key);
            return field(title, input);
        }
    }
}
