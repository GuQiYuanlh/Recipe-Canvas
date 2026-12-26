package dev.recipecanvas.recipe.compat.jdte;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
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
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "jdte_upgrade_and_resources", modID = "jdte")
public final class UpgradeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation PORTABLE = id("large_portable_container");
    private static final ResourceLocation GEL = id("gel_catalysis");
    private static final ResourceLocation MINERALS = id("mineral_extractor_resources");
    private static final ResourceLocation AE_UPGRADE = id("ae_extraction_smithing");
    private static final ResourceLocation ENTITY_UPGRADE = id("entity_acceleration_smithing");
    private static final List<String> FLUID_FIELDS = List.of("fortune_fluid", "acceleration_fluid");
    private static final List<String> FLUID_LABELS = List.of("时运流体", "加速流体");
    private static final List<String> SMITHING_LABELS = List.of("模板", "设备", "升级材料");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("jdte", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(PORTABLE, "便携设备扩容", "minecraft:crafting_table", ContainerCanvas.class);
        register(GEL, "凝胶催化", "jdte:mineral_mother_rock", GelCanvas.class);
        register(MINERALS, "矿物提取流体", "jdte:mineral_extractor", MineralCanvas.class);
        register(AE_UPGRADE, "ME 提取升级", "minecraft:smithing_table", UpgradeCanvas.class);
        register(ENTITY_UPGRADE, "实体加速升级", "minecraft:smithing_table", UpgradeCanvas.class);
    }

    private void register(ResourceLocation type, String title, String icon, Class<? extends RecipeCanvas<?>> canvas) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, ResourceLocation.parse(icon)));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, canvas));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && List.of(PORTABLE, GEL, MINERALS, AE_UPGRADE, ENTITY_UPGRADE)
                .contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (PORTABLE.equals(type)) {
                json.addProperty("source_item", "justdirethings:pocket_generator");
                json.addProperty("result", "jdte:large_pocket_generator");
            } else if (GEL.equals(type)) {
                json.addProperty("input", "minecraft:ancient_debris");
                json.addProperty("output", "jdte:mineral_mother_rock");
                json.addProperty("tier", 4);
                json.addProperty("ticks", 520);
                json.addProperty("growth_ticks", 900);
            } else if (MINERALS.equals(type)) {
                json.addProperty("fortune_fluid", "justdirethings:xp_fluid_source");
                json.addProperty("acceleration_fluid", "justdirethings:time_fluid_source");
            }
            document(json);
        }

        @Override public void describe(ResourceLocation type, ResourceLocation recipeId, RecipeModel.Builder model) {
            if (!GEL.equals(type)) return;
            model.field("input", RecipeModel.Resource.REFERENCE, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "", false)
                    .field("output", RecipeModel.Resource.REFERENCE, RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE, "", false)
                    .item("item_output", RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE)
                    .item("harvest", RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE)
                    .parameter("ticks", RecipeModel.Resource.TIME, "tick").parameter("growth_ticks", RecipeModel.Resource.TIME, "tick")
                    .parameter("tier", RecipeModel.Resource.VALUE, "").parameter("one_in", RecipeModel.Resource.CHANCE, "1/N");
        }

        private ItemStack item(String key) {
            return BuiltInRegistries.ITEM.get(ResourceLocation.parse(document().get(key).getAsString())).getDefaultInstance();
        }

        private void item(String key, ItemStack stack) {
            if (!stack.isEmpty()) document().addProperty(key, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }

        private ResourceLocation fluid(int index) {
            return ResourceLocation.parse(document().get(FLUID_FIELDS.get(index)).getAsString());
        }

        private void fluid(int index, ResourceLocation fluid) {
            document().addProperty(FLUID_FIELDS.get(index), fluid.toString());
        }
    }

    public static final class ContainerCanvas extends RecipeCanvas<Data> {
        public ContainerCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = panel("jdte_portable_upgrade_canvas", 140, 61);
            return centered(panel.addChildren(label(Component.literal("原设备"), 14, 9, 40),
                    standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "jdte_portable_source", 23, 26), arrow(58, 26),
                    label(Component.literal("扩容设备"), 96, 9, 40),
                    standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "jdte_portable_result", 104, 26)));
        }

        @Override public void load() {
            loadIngredientSlot(0, RecipeIngredient.item(getData().item("source_item")));
            setVisualOutput(0, getData().item("result"));
        }

        @Override public void save() {
            getData().item("source_item", getVisualIngredient(0).toStack());
            getData().item("result", getVisualOutput(0).getItem());
        }

        @Override public void buildRecipeProperties(UIElement content) {
            content.addChild(sectionTitle("使用原生设备扩容逻辑转移数据"));
        }
    }

    public static final class GelCanvas extends RecipeCanvas<Data> {
        private ItemStack savedHarvest = ItemStack.EMPTY;

        public GelCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void load() {
            var harvest = getData().document().get("harvest");
            var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
            savedHarvest = harvest == null ? ItemStack.EMPTY : ItemStack.STRICT_CODEC.parse(ops, harvest).getOrThrow();
            setVisualOutput(0, savedHarvest);
        }

        @Override public void save() {
            var stack = getVisualOutput(0).getItem();
            if (ItemStack.matches(savedHarvest, stack)) return;
            var json = getData().document();
            if (stack.isEmpty()) {
                json.remove("harvest");
            } else {
                var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
                json.add("harvest", ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
            }
            savedHarvest = stack.copy();
        }

        @Override public UIElement createCanvas() {
            return dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.column().setId("jdte_gel_catalysis_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(270).paddingAll(5).gapAll(4))
                    .addChildren(canvasForm("gel_input", "催化方块", content -> content.addChild(block("催化方块", "input"))),
                            canvasForm("gel_output", "催化结果", this::output),
                            dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.row().layout(layout -> layout.gapAll(4))
                                    .addChildren(createOutputSlot(0, JEI_SLOT_SIZE).setId("jdte_gel_harvest"),
                                            sectionTitle("收获物（可选）")));
        }

        private UIElement block(String title, String key) {
            var json = getData().document();
            return RecipeSearchComponents.block(title, () -> ResourceLocation.parse(json.get(key).getAsString()),
                    value -> json.addProperty(key, value.toString()), () -> {}, Blocks.STONE);
        }

        private void output(UIElement content) {
            var data = getData();
            var json = data.document();
            boolean item = json.has("item_output");
            content.addChild(switchField("产出物品", item, selected -> {
                if (selected == json.has("item_output")) return;
                if (selected) {
                    json.remove("output");
                    json.addProperty("item_output", "minecraft:stone");
                } else {
                    json.remove("item_output");
                    json.addProperty("output", "minecraft:stone");
                }
                reloadProperties();
            }));
            if (item) content.addChild(field("产物", PropertiesView.createItemStackConfigurator("产物", () -> data.item("item_output"),
                    stack -> !stack.isEmpty(), stack -> data.item("item_output", stack), Runnable::run, false)));
            else content.addChild(block("结果方块", "output"));
        }

        @Override public boolean inlineRecipeProperties() { return true; }

        @Override public void buildRecipeProperties(UIElement content) {
            content.addChildren(parameter("催化时间 (tick)", "ticks", 180, 1, Integer.MAX_VALUE),
                    parameter("生长时间 (tick)", "growth_ticks", 200, 20, 72000),
                    parameter("凝胶等级", "tier", 1, 0, 4), parameter("概率分母 (1/N)", "one_in", 1, 1, Integer.MAX_VALUE));
        }

        private UIElement parameter(String title, String key, int fallback, int min, int max) {
            var json = getData().document();
            int value = json.has(key) ? json.get(key).getAsInt() : fallback;
            return intField(title, value, min, max, next -> {
                if (next != value || json.has(key)) json.addProperty(key, next);
            });
        }
    }

    public static final class MineralCanvas extends FluidRecipeCanvas<Data> {
        public MineralCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override protected int fluidOutputOffset() { return 0; }

        @Override public UIElement createCanvas() {
            var panel = panel("jdte_mineral_resources_canvas", 144, 60);
            for (int index = 0; index < FLUID_FIELDS.size(); index++) {
                int left = 13 + index * 74;
                panel.addChildren(label(Component.literal(FLUID_LABELS.get(index)), left, 8, 58),
                        at(createFluidOutputSlot(index, 24).setId("jdte_" + FLUID_FIELDS.get(index)), left + 9, 23, 24, 24));
            }
            return centered(panel);
        }

        @Override public void load() {
            for (int index = 0; index < FLUID_FIELDS.size(); index++) {
                setVisualFluidOutput(index, new FluidStack(BuiltInRegistries.FLUID.get(getData().fluid(index)), 1000));
            }
        }

        @Override public void save() {
            for (int index = 0; index < FLUID_FIELDS.size(); index++) {
                var stack = getVisualFluidOutput(index);
                if (!stack.isEmpty()) getData().fluid(index, BuiltInRegistries.FLUID.getKey(stack.getFluid()));
            }
        }

        @Override public void buildFluidProperties(UIElement content) {
            int index = selectedSlotIndex();
            content.addChild(RecipeSearchComponents.fluid(FLUID_LABELS.get(index),
                    () -> BuiltInRegistries.FLUID.getKey(getVisualFluidOutput(index).getFluid()),
                    value -> setVisualFluidOutput(index, new FluidStack(BuiltInRegistries.FLUID.get(value), 1000)),
                    () -> {}, Fluids.WATER));
        }
    }

    public static final class UpgradeCanvas extends RecipeCanvas<Data> {
        private final ItemSlot preview = new ItemSlot();
        private SmithingRecipe recipe;
        private List<ItemStack> lastSample = List.of();

        public UpgradeCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = panel("jdte_smithing_upgrade_canvas", 168, 60);
            for (int index = 0; index < SMITHING_LABELS.size(); index++) {
                int left = 7 + index * 36;
                panel.addChildren(label(Component.literal(SMITHING_LABELS.get(index)), left, 8, 36),
                        standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "jdte_smithing_sample_" + index, left + 5, 23));
            }
            preview.slotStyle(style -> style.showItemTooltips(true));
            panel.addChildren(arrow(113, 23), standardSlot(preview, "jdte_smithing_preview", 143, 23));
            return centered(panel);
        }

        @Override public void load() {
            recipe = (SmithingRecipe) getData().compile(entry.getType());
            lastSample = List.of();
        }

        @Override public void save() {}

        @Override public void screenTick() {
            super.screenTick();
            var level = Minecraft.getInstance().level;
            if (level == null || recipe == null) return;
            var sample = List.of(getVisualIngredient(0).toStack(), getVisualIngredient(1).toStack(), getVisualIngredient(2).toStack());
            if (!lastSample.isEmpty() && ItemStack.matches(sample.get(0), lastSample.get(0))
                    && ItemStack.matches(sample.get(1), lastSample.get(1)) && ItemStack.matches(sample.get(2), lastSample.get(2))) return;
            lastSample = sample;
            var input = new SmithingRecipeInput(sample.get(0), sample.get(1), sample.get(2));
            preview.setItem(recipe.matches(input, level) ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY, false);
        }

        @Override public void copyPreviewState(RecipeCanvas<?> source) {
            for (int index = 0; index < SMITHING_LABELS.size(); index++)
                setVisualIngredient(index, source.getVisualIngredient(index).copy());
        }

        @Override public void buildRecipeOverview(UIElement content) {
            content.addChild(sectionTitle("放入样本预览原生锻造；配方由模组定义"));
        }
    }
}
