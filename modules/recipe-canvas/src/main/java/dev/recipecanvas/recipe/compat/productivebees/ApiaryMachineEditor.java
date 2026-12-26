package dev.recipecanvas.recipe.compat.productivebees;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.compat.enderio.data.EnderIoFluidData;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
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
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

@LDLRegister(registry = RecipeAdapter.ID, name = "productive_bees_workstations", modID = "productivebees")
public final class ApiaryMachineEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation CENTRIFUGE = id("centrifuge");
    private static final ResourceLocation BOTTLER = id("bottler");
    private static final ResourceLocation HIVE = id("advanced_beehive");
    private static final int OUTPUTS_PER_ROW = 6;

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(CENTRIFUGE, CENTRIFUGE, WeightedCanvas.class);
        register(BOTTLER, BOTTLER, BottlerCanvas.class);
        register(HIVE, id("advanced_oak_beehive"), WeightedCanvas.class);
    }

    private void register(ResourceLocation type, ResourceLocation station, Class<? extends FluidRecipeCanvas<?>> canvas) {
        String title = station.toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(type, title, "productivebees", type, station));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, canvas));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return CENTRIFUGE.equals(type) || BOTTLER.equals(type) || HIVE.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var document = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(document)));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("productivebees", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    private static RecipeIngredient input(JsonElement value) {
        var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops(), value).getOrThrow();
        try {
            var visual = RecipeImporter.importIngredient(ingredient);
            if (Ingredient.CODEC_NONEMPTY.encodeStart(ops(), visual.compile()).getOrThrow()
                    .equals(Ingredient.CODEC_NONEMPTY.encodeStart(ops(), ingredient).getOrThrow())) return visual;
        } catch (RecipeImportException unsupported) {
            return RecipeIngredient.fromPredicate(ingredient);
        }
        return RecipeIngredient.fromPredicate(ingredient);
    }

    private static JsonElement encodeIngredient(RecipeIngredient input) {
        return Ingredient.CODEC_NONEMPTY.encodeStart(ops(), input.compile()).getOrThrow();
    }

    private static List<ResourceLocation> beeIds(ResourceLocation current) {
        var candidates = new TreeSet<ResourceLocation>();
        candidates.add(current);
        candidates.add(ResourceLocation.withDefaultNamespace("bee"));
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return List.copyOf(candidates);
        var server = minecraft.getSingleplayerServer();
        var manager = server == null ? level.getRecipeManager() : server.getRecipeManager();
        for (var holder : manager.getRecipes()) {
            if (!HIVE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()))) continue;
            Recipe.CODEC.encodeStart(ops(), holder.value()).result().map(JsonElement::getAsJsonObject)
                    .map(json -> ResourceLocation.parse(json.get("ingredient").getAsString())).ifPresent(candidates::add);
        }
        return List.copyOf(candidates);
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (BOTTLER.equals(type)) {
                json.add("ingredient", encodeIngredient(RecipeIngredient.item(Items.GLASS_BOTTLE)));
                json.add("result", ItemStack.CODEC.encodeStart(ops(), new ItemStack(Items.HONEY_BOTTLE)).getOrThrow());
                var honey = BuiltInRegistries.FLUID.get(id("honey"));
                json.add("fluid", SizedFluidIngredient.FLAT_CODEC.encodeStart(ops(), SizedFluidIngredient.of(honey, 250)).getOrThrow());
            } else {
                if (HIVE.equals(type)) json.addProperty("ingredient", "minecraft:bee");
                else json.add("ingredient", encodeIngredient(RecipeIngredient.item(Items.HONEYCOMB)));
                var product = new JsonObject();
                product.add("item", encodeIngredient(RecipeIngredient.item(Items.HONEYCOMB)));
                product.addProperty("min", 1);
                product.addProperty("max", 1);
                product.addProperty("chance", 1);
                var list = new JsonArray();
                list.add(product);
                json.add(HIVE.equals(type) ? "results" : "outputs", list);
            }
            document(json);
        }
    }

    public static final class BottlerCanvas extends FluidRecipeCanvas<Data> {
        private EnderIoFluidData initialFluid;

        public BottlerCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("bee_bottler_canvas", 150, 56);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "bee_bottler_input", 37, 19),
                    StationLayout.at(createFluidInputSlot(0), 7, 16, 24, 24), StationLayout.arrow(65, 19),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "bee_bottler_output", 107, 19));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var json = getData().document();
            loadIngredientSlot(0, input(json.get("ingredient")));
            setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("result")).getOrThrow());
            initialFluid = EnderIoFluidData.from(SizedFluidIngredient.FLAT_CODEC.parse(ops(), json.get("fluid")).getOrThrow(), Platform.getFrozenRegistry());
            setVisualFluidInput(0, initialFluid.getValue());
        }

        @Override public void save() {
            var json = getData().document();
            json.add("ingredient", encodeIngredient(getVisualIngredient(0)));
            json.add("result", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
            var fluid = getVisualFluidInput(0);
            if (fluid.getKind() != initialFluid.getValue().getKind()
                    || !java.util.Objects.equals(fluid.getTag(), initialFluid.getValue().getTag())
                    || !FluidStack.matches(fluid.getFluid(), initialFluid.getValue().getFluid())
                    || fluid.getAmount() != initialFluid.getValue().getAmount()) {
                var edited = new EnderIoFluidData().setValue(fluid).compile();
                json.add("fluid", SizedFluidIngredient.FLAT_CODEC.encodeStart(ops(), edited).getOrThrow());
            }
        }
    }

    public static final class WeightedCanvas extends FluidRecipeCanvas<Data> {
        private int[] minimum;
        private int[] maximum;
        private double[] chance;
        private FluidStack originalFluid = FluidStack.EMPTY;

        public WeightedCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        private boolean hive() { return entry.isType(HIVE); }
        private String outputKey() { return hive() ? "results" : "outputs"; }

        @Override public UIElement createCanvas() {
            int products = getData().document().getAsJsonArray(outputKey()).size();
            int slots = Math.max(OUTPUTS_PER_ROW, (products / OUTPUTS_PER_ROW + 1) * OUTPUTS_PER_ROW);
            minimum = new int[slots];
            maximum = new int[slots];
            chance = new double[slots];
            int height = Math.max(64, 29 + slots / OUTPUTS_PER_ROW * 19);
            var panel = StationLayout.panel(hive() ? "bee_hive_canvas" : "bee_centrifuge_canvas", 198, height);
            if (hive()) {
                var bee = RecipeEditorUi.textButton(Component.literal(bee().toString()), null, event -> editRecipeProperties());
                bee.setId("productive_bees_hive_species");
                panel.addChild(StationLayout.at(bee, 5, 9, 60, 19));
            } else {
                panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "bee_centrifuge_input", 22, 12),
                        StationLayout.at(createFluidOutputSlot(0, 23), 21, 34, 23, 23));
            }
            panel.addChild(StationLayout.arrow(56, 24));
            for (int index = 0; index < slots; index++) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index + 1, JEI_SLOT_SIZE), "bee_weighted_output_" + index,
                        80 + index % OUTPUTS_PER_ROW * 19, 12 + index / OUTPUTS_PER_ROW * 19));
            }
            return StationLayout.centered(panel);
        }

        private ResourceLocation bee() { return ResourceLocation.parse(getData().document().get("ingredient").getAsString()); }

        @Override public void load() {
            var json = getData().document();
            if (!hive()) {
                loadIngredientSlot(0, input(json.get("ingredient")));
                if (json.has("fluid")) {
                    var stacks = SizedFluidIngredient.FLAT_CODEC.parse(ops(), json.get("fluid")).getOrThrow().getFluids();
                    originalFluid = stacks.length == 0 ? FluidStack.EMPTY : stacks[0];
                }
                setVisualFluidOutput(0, originalFluid);
            }
            Arrays.fill(minimum, 1);
            Arrays.fill(maximum, 1);
            Arrays.fill(chance, 1);
            int index = 0;
            for (var product : json.getAsJsonArray(outputKey())) {
                var row = product.getAsJsonObject();
                loadIngredientSlot(index + 1, input(row.get("item")));
                minimum[index] = row.get("min").getAsInt();
                maximum[index] = row.get("max").getAsInt();
                chance[index] = Double.parseDouble(row.get("chance").getAsString());
                index++;
            }
        }

        @Override public void save() {
            var json = getData().document();
            if (!hive()) {
                json.add("ingredient", encodeIngredient(getVisualIngredient(0)));
                var fluid = getVisualFluidOutput(0);
                if (!FluidStack.matches(fluid, originalFluid)) {
                    if (fluid.isEmpty()) json.remove("fluid");
                    else json.add("fluid", SizedFluidIngredient.FLAT_CODEC.encodeStart(ops(), SizedFluidIngredient.of(fluid)).getOrThrow());
                }
            }
            var products = new JsonArray();
            for (int index = 0; index < chance.length; index++) {
                var output = getVisualIngredient(index + 1);
                if (output.isEmpty()) continue;
                var row = new JsonObject();
                row.add("item", encodeIngredient(output));
                row.addProperty("min", minimum[index]);
                row.addProperty("max", maximum[index]);
                row.addProperty("chance", chance[index]);
                products.add(row);
            }
            json.add(outputKey(), products);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (hive()) {
                content.addChild(selector("蜜蜂品种", beeIds(bee()), bee(), value -> Component.literal(value.toString()), value -> {
                    json.addProperty("ingredient", value.toString());
                    reloadCanvas();
                }));
            } else {
                content.addChild(intField("加工刻数", json.has("processingTime") ? json.get("processingTime").getAsInt() : 0,
                        0, Integer.MAX_VALUE, value -> json.addProperty("processingTime", value)));
            }
        }

        @Override public void buildIngredientProperties(UIElement content) {
            super.buildIngredientProperties(content);
            int index = selectedSlotIndex() - 1;
            if (index < 0) return;
            content.addChildren(intField("最少产量", minimum[index], 1, maximum[index], value -> minimum[index] = value),
                    intField("最多产量", maximum[index], minimum[index], Integer.MAX_VALUE, value -> maximum[index] = value),
                    field("产出概率 (%)", RecipeEditorUi.doubleField(chance[index] * 100, 0, 100, value -> chance[index] = value / 100)));
        }
    }
}
