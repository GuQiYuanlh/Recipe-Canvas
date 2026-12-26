package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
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
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.TreeSet;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_procedural_workshop", modID = "anvilcraft")
public final class ProceduralEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = id("procedural_process");
    private static final ResourceLocation ITEM_INJECT = id("item_inject");
    private static final ResourceLocation BLOCK_COMPRESS = id("block_compress");
    private static final ResourceLocation BLOCK_PROCESSING = id("block_processing");
    private static final ResourceLocation BLOCK_SMEAR = id("block_smear");
    private static final ResourceLocation BLOCK_CRUSH = id("block_crush");
    private static final List<ResourceLocation> STEP_TYPES = List.of(ITEM_INJECT, BLOCK_COMPRESS, BLOCK_PROCESSING, BLOCK_SMEAR, BLOCK_CRUSH);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("anvilcraft", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "铁砧程序加工", TYPE.getNamespace(), TYPE, id("wip_block")));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "铁砧程序加工", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    private static String stepName(ResourceLocation type) {
        if (ITEM_INJECT.equals(type)) return "物品注入";
        if (BLOCK_COMPRESS.equals(type)) return "方块压缩";
        if (BLOCK_PROCESSING.equals(type)) return "方块加工";
        if (BLOCK_SMEAR.equals(type)) return "方块涂覆";
        if (BLOCK_CRUSH.equals(type)) return "方块粉碎";
        return type.toString();
    }

    private static JsonObject step(ResourceLocation type, int index) {
        NativeRecipeData data = ITEM_INJECT.equals(type) ? new AnvilRecipeData() : new BlockProcessEditor.ProcessData();
        data.applyDefaultData(type);
        var row = new JsonObject();
        row.addProperty("index", index);
        row.add("content", data.document());
        return row;
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = JsonParser.parseString("""
                    {"type":"anvilcraft:procedural_process","loop":1,"initial_block":{"blocks":"minecraft:iron_block"},
                    "result_block":{"block":"anvilcraft:heavy_iron_block"},"icon":{"id":"anvilcraft:heavy_iron_block"}}
                    """).getAsJsonObject();
            var steps = new JsonArray();
            var first = step(ITEM_INJECT, 0);
            first.getAsJsonObject("content").add("block_result", JsonParser.parseString("{\"block\":\"anvilcraft:wip_block\"}"));
            steps.add(first);
            json.add("steps", steps);
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private static final String FIRST = "multiple_loop_first_step";
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(273).gapAll(5).paddingAll(4));
        private JsonObject selectedStep;
        private NativeRecipeData stepData;
        private RecipeCanvas<?> stepCanvas;
        private JsonObject bakedStep;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void copyViewState(RecipeCanvas<?> source) {
            var previous = (Canvas) source;
            if (previous.selectedStep == null) return;
            var from = previous.getData().document();
            var to = getData().document();
            if (previous.selectedStep == from.get(FIRST)) {
                selectedStep = to.getAsJsonObject(FIRST);
                return;
            }
            var steps = from.getAsJsonArray("steps");
            var copies = to.getAsJsonArray("steps");
            for (int index = 0; index < Math.min(steps.size(), copies.size()); index++) {
                if (steps.get(index) == previous.selectedStep) {
                    selectedStep = copies.get(index).getAsJsonObject();
                    return;
                }
            }
        }

        @Override public UIElement createCanvas() { return body.setId("anvilcraft_procedural_canvas"); }

        @Override public void load() {
            body.clearAllChildren();
            var json = getData().document();
            var from = json.getAsJsonObject("initial_block");
            var to = json.getAsJsonObject("result_block");
            var setup = panel("anvilcraft_procedural_setup", 151, 55);
            setup.addChildren(label(Component.literal("初始方块"), 7, 7, 46), label(Component.literal("结束方块"), 98, 7, 46),
                    headerSlot(BlockProcessEditor.resolveBlocks(from).stream().findFirst().orElse(Blocks.AIR), SlotSelection.ingredient(0), 19), arrow(65, 24),
                    headerSlot(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(to.get("block").getAsString())), SlotSelection.result(0), 111));
            if (selectedStep == null) body.addChild(centered(setup));
            var timeline = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
            var steps = json.getAsJsonArray("steps");
            for (int index = 0; index < steps.size(); index++) {
                int position = index;
                var row = steps.get(index).getAsJsonObject();
                var type = ResourceLocation.parse(row.getAsJsonObject("content").get("type").getAsString());
                var line = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(3));
                line.addChild(WorkbenchTheme.button((index + 1) + " · " + stepName(type), () -> open(row)).layout(layout -> layout.flex(1).minWidth(0)));
                if (index > 0) line.addChild(canvasAction("move_up_" + index, "↑", () -> move(position, position - 1)));
                if (index + 1 < steps.size()) line.addChild(canvasAction("move_down_" + index, "↓", () -> move(position, position + 1)));
                if (steps.size() > 1) line.addChild(canvasAction("remove_step_" + index, "移除步骤", () -> {
                    save(); steps.remove(position); renumber(steps); open(null);
                }));
                timeline.addChild(line);
            }
            timeline.addChild(canvasAction("add_step", "添加步骤", () -> {
                save(); var next = step(ITEM_INJECT, steps.size()); steps.add(next); open(next);
            }));
            if (json.has(FIRST)) timeline.addChild(WorkbenchTheme.button("后续循环首步骤", () -> open(json.getAsJsonObject(FIRST))));
            if (selectedStep != null) {
                var root = selectedStep.getAsJsonObject("content");
                var type = ResourceLocation.parse(root.get("type").getAsString());
                var options = new java.util.ArrayList<>(STEP_TYPES);
                if (!options.contains(type)) options.add(type);
                var top = RecipeEditorUi.row().layout(layout -> layout.gapAll(3));
                top.addChildren(WorkbenchTheme.button("返回工序", () -> open(null)), WorkbenchTheme.button("步骤配置", this::editRecipeProperties));
                timeline.addChildren(top, canvasForm("step_type", "步骤类型", content ->
                        content.addChild(selector("步骤类型", options, type, value -> Component.literal(stepName(value)), value -> {
                    if (value.equals(type)) return;
                    selectedStep.add("content", step(value, selectedStep.get("index").getAsInt()).get("content"));
                    stepCanvas = null;
                    load();
                }))));
                if (ITEM_INJECT.equals(type)) stepData = new AnvilRecipeData().document(root);
                else if (STEP_TYPES.contains(type)) stepData = new BlockProcessEditor.ProcessData().document(root);
                else stepData = null;
                if (stepData != null) {
                    var recipe = new RecipeEntry().setType(type).setRecipeId(entry.getRecipeId()).setData(stepData);
                    stepCanvas = ITEM_INJECT.equals(type) ? new AnvilRecipeCanvas(navigationView, recipe) : new BlockProcessEditor.Canvas(navigationView, recipe);
                    stepCanvas.initVisualState();
                    stepCanvas.load();
                    timeline.addChild(stepCanvas);
                }
                bakedStep = selectedStep;
            }
            body.addChild(timeline);
        }

        private UIElement headerSlot(Block block, SlotSelection selection, int left) {
            var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(block.asItem().getDefaultInstance(), false);
            bindSlotSelection(slot, selection);
            return standardSlot(slot, "anvilcraft_procedural_block_" + selection.kind(), left, 23);
        }

        @Override public void save() {
            if (stepCanvas != null && bakedStep != null) {
                stepCanvas.save();
                bakedStep.add("content", stepData.document().deepCopy());
            }
        }

        private void open(JsonObject step) {
            save();
            selectedStep = step;
            stepCanvas = null;
            stepData = null;
            bakedStep = null;
            load();
            selectRecipe();
        }

        private void move(int from, int to) {
            save();
            var steps = getData().document().getAsJsonArray("steps");
            steps.set(from, steps.set(to, steps.get(from)));
            renumber(steps);
            open(selectedStep);
        }

        private static void renumber(JsonArray steps) {
            for (int index = 0; index < steps.size(); index++) steps.get(index).getAsJsonObject().addProperty("index", index);
        }

        @Override public void buildSlotProperties(UIElement content, SlotSelection selection) {
            if (isStepForm(selection)) {
                stepCanvas.buildSlotProperties(content, selection);
            } else super.buildSlotProperties(content, selection);
        }

        @Override public void commitSlotEdit(SlotSelection selection) {
            if (isStepForm(selection)) {
                stepCanvas.commitSlotEdit(selection);
            } else super.commitSlotEdit(selection);
        }

        private boolean isStepForm(SlotSelection selection) {
            return stepCanvas != null && selection.kind() == SlotSelection.Kind.CANVAS_FORM && selection.key().startsWith("anvil_add_");
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0) return false;
            if (stepCanvas != null) {
                stepCanvas.buildSlotProperties(content, navigationView.getSlotSelection());
                return true;
            }
            var json = getData().document();
            if (navigationView.getSlotSelection().kind() == SlotSelection.Kind.RESULT) {
                var result = json.getAsJsonObject("result_block");
                content.addChild(PropertiesView.createBlockConfigurator("结束方块",
                        () -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(result.get("block").getAsString())), value -> {
                            result.addProperty("block", BuiltInRegistries.BLOCK.getKey(value).toString()); result.remove("state"); load();
                        }));
            } else BlockProcessEditor.Canvas.inputProperties(content, json.getAsJsonObject("initial_block"), () -> {
                load(); reloadProperties();
            });
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            if (stepCanvas != null) { stepCanvas.buildRecipeProperties(content); return; }
            var json = getData().document();
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            content.addChildren(intField("工序循环次数", json.has("loop") ? json.get("loop").getAsInt() : 1, 1, Integer.MAX_VALUE,
                            next -> json.addProperty("loop", next)),
                    PropertiesView.createItemStackConfigurator("配方图标", () -> json.has("icon")
                            ? ItemStack.CODEC.parse(ops, json.get("icon")).getOrThrow() : ItemStack.EMPTY, stack -> {
                        if (stack.isEmpty()) json.remove("icon");
                        else json.add("icon", ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
                    }), switchField("为后续循环设置不同的第一步", json.has(FIRST), enabled -> {
                        if (enabled) json.add(FIRST, json.getAsJsonArray("steps").get(0).deepCopy());
                        else json.remove(FIRST);
                        load(); reloadProperties();
                    }));
            modelProperties(content, json);
        }

        private void modelProperties(UIElement content, JsonObject json) {
            var models = json.has("displayed_models") ? json.getAsJsonArray("displayed_models") : new JsonArray();
            var choices = new TreeSet<ResourceLocation>();
            Minecraft.getInstance().getResourceManager().listResources("models/block", path -> path.getPath().endsWith(".json"))
                    .keySet().forEach(path -> choices.add(path.withPath(value -> value.substring(7, value.length() - 5))));
            for (int index = 0; index < models.size(); index++) {
                int position = index;
                var current = ResourceLocation.parse(models.get(index).getAsString());
                content.addChildren(RecipeSearchComponents.catalog("第 " + (index + 1) + " 阶段模型", () -> current,
                                value -> models.set(position, new JsonPrimitive(value.toString())), () -> {}, List.copyOf(choices),
                                value -> Component.literal(value.toString()), current),
                        WorkbenchTheme.button("移除阶段模型", () -> { models.remove(position); reloadProperties(); }));
            }
            if (!choices.isEmpty()) content.addChild(WorkbenchTheme.button("添加阶段模型", () -> {
                models.add(choices.first().toString()); json.add("displayed_models", models); reloadProperties();
            }));
        }
    }
}
