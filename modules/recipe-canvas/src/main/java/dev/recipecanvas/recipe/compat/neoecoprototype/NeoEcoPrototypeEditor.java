package dev.recipecanvas.recipe.compat.neoecoprototype;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.Arrays;

@LDLRegister(registry = RecipeAdapter.ID, name = "neoeco_prototype_recipes", modID = "neoecoprototype")
public final class NeoEcoPrototypeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation ASSEMBLER = id("processor_assembler");
    private static final ResourceLocation DISSOCIATION = id("dissociation");
    private static final int PRODUCTS = 12;
    private static final int ASSEMBLER_INPUTS = 4;

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(ASSEMBLER, "ec9_processor_assembler", AssemblerCanvas.class);
        register(DISSOCIATION, "meteorite_dissociator", DissociationCanvas.class);
    }

    private void register(ResourceLocation type, String block, Class<? extends FluidRecipeCanvas<?>> canvas) {
        var station = id(block);
        var title = station.toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(type, title, "neoecoprototype", type, station));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, canvas));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return ASSEMBLER.equals(type) || DISSOCIATION.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("neoecoprototype", path); }
    private static RegistryOps<com.google.gson.JsonElement> ops() {
        return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    }

    private static ItemStack item(JsonObject json, String field) {
        return json.has(field) ? ItemStack.CODEC.parse(ops(), json.get(field)).getOrThrow() : ItemStack.EMPTY;
    }

    private static FluidStack fluid(JsonObject json, String field) {
        return json.has(field) ? FluidStack.CODEC.parse(ops(), json.get(field)).getOrThrow() : FluidStack.EMPTY;
    }

    private static void writeItem(JsonObject json, String field, ItemStack stack) {
        if (stack.isEmpty()) json.remove(field);
        else json.add(field, ItemStack.CODEC.encodeStart(ops(), stack).getOrThrow());
    }

    private static void writeFluid(JsonObject json, String field, FluidStack stack) {
        if (stack.isEmpty()) json.remove(field);
        else json.add(field, FluidStack.CODEC.encodeStart(ops(), stack).getOrThrow());
    }

    public static final class Data extends NativeRecipeData {
        @Override public boolean usesSourceDocumentValidation(ResourceLocation type) { return DISSOCIATION.equals(type); }

        @Override public boolean canEditSource(JsonObject source) {
            if (!DISSOCIATION.toString().equals(source.get("type").getAsString())) return false;
            var products = source.getAsJsonObject("products");
            if (products == null || products.size() > PRODUCTS || products.size() == 0) return false;
            for (var product : products.entrySet()) {
                var id = ResourceLocation.parse(product.getKey());
                if (!id.toString().equals(product.getKey()) || !BuiltInRegistries.ITEM.containsKey(id)
                        || BuiltInRegistries.ITEM.get(id).getDefaultInstance().isEmpty()) return false;
                if (!product.getValue().isJsonPrimitive() || !product.getValue().getAsJsonPrimitive().isNumber()) return false;
                var probability = product.getValue().getAsBigDecimal();
                if (probability.signum() < 0 || probability.compareTo(java.math.BigDecimal.ONE) > 0 || probability.scale() > 340) return false;
            }
            return !item(source, "input").isEmpty() && !fluid(source, "coolant").isEmpty() && !fluid(source, "solution").isEmpty();
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (ASSEMBLER.equals(type)) {
                var inputs = new JsonArray();
                for (var name : java.util.List.of("redstone", "quartz", "iron_ingot")) {
                    var ingredient = new JsonObject();
                    ingredient.addProperty("item", "minecraft:" + name);
                    inputs.add(ingredient);
                }
                json.add("ingredients", inputs);
                writeItem(json, "result", new ItemStack(net.minecraft.world.item.Items.REDSTONE_TORCH));
            } else {
                writeItem(json, "input", new ItemStack(net.minecraft.world.item.Items.OBSIDIAN));
                writeFluid(json, "coolant", new FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000));
                writeFluid(json, "solution", new FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000));
                var products = new JsonObject();
                products.addProperty("minecraft:quartz", 1);
                json.add("products", products);
            }
            document(json);
        }
    }

    public static final class AssemblerCanvas extends FluidRecipeCanvas<Data> {
        public AssemblerCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("neoeco_processor_assembler_canvas", 151, 56);
            for (int index = 0; index < ASSEMBLER_INPUTS; index++) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "neoeco_assembler_input_" + index,
                        19 + index % 2 * 19, 9 + index / 2 * 19));
            }
            panel.addChildren(StationLayout.arrow(70, 20),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "neoeco_assembler_result", 106, 8),
                    StationLayout.at(createFluidOutputSlot(0, 20), 105, 29, 20, 20));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var json = getData().document();
            var inputs = json.getAsJsonArray("ingredients");
            for (int index = 0; index < inputs.size(); index++) {
                var input = Ingredient.CODEC_NONEMPTY.parse(ops(), inputs.get(index)).getOrThrow();
                try { loadIngredientSlot(index, RecipeImporter.importIngredient(input)); }
                catch (RecipeImportException unsupported) { loadIngredientSlot(index, RecipeIngredient.fromPredicate(input)); }
            }
            setVisualOutput(0, item(json, "result"));
            setVisualFluidOutput(0, fluid(json, "fluid_result"));
        }

        @Override public void save() {
            var json = getData().document();
            var inputs = new JsonArray();
            for (var ingredient : getIngredients(ASSEMBLER_INPUTS)) {
                inputs.add(Ingredient.CODEC_NONEMPTY.encodeStart(ops(), ingredient.compile()).getOrThrow());
            }
            json.add("ingredients", inputs);
            writeItem(json, "result", getVisualOutput(0).getItem());
            writeFluid(json, "fluid_result", getVisualFluidOutput(0));
        }
    }

    public static final class DissociationCanvas extends FluidRecipeCanvas<Data> {
        private final java.math.BigDecimal[] probabilities = new java.math.BigDecimal[PRODUCTS];
        private final com.lowdragmc.lowdraglib2.gui.ui.elements.Label total = RecipeEditorUi.label(Component.empty());

        public DissociationCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public boolean inlineRecipeProperties() { return true; }

        @Override protected boolean inlineSlotProperties(SlotSelection selection) {
            return switch (selection.kind()) {
                case INGREDIENT, RESULT, FLUID -> true;
                default -> false;
            };
        }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("neoeco_dissociation_canvas", 185, 84);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "neoeco_dissociation_core", 27, 13),
                    StationLayout.at(createFluidInputSlot(0), 12, 36, 24, 24),
                    StationLayout.at(createFluidInputSlot(1), 38, 36, 24, 24),
                    StationLayout.arrow(66, 27), StationLayout.at(total, 99, 66, 84, 15));
            for (int index = 0; index < PRODUCTS; index++) {
                panel.addChild(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "neoeco_dissociation_product_" + index,
                        98 + index % 4 * 19, 8 + index / 4 * 19));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var json = getData().document();
            setVisualIngredient(0, RecipeIngredient.item(item(json, "input")));
            setVisualFluidInput(0, FluidIngredientData.fluid(fluid(json, "coolant")));
            setVisualFluidInput(1, FluidIngredientData.fluid(fluid(json, "solution")));
            Arrays.fill(probabilities, java.math.BigDecimal.ZERO);
            for (int slot = 0; slot < PRODUCTS; slot++) super.setVisualOutput(slot, ItemStack.EMPTY);
            int index = 0;
            for (var product : json.getAsJsonObject("products").entrySet()) {
                var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(product.getKey()));
                setVisualOutput(index, item.getDefaultInstance());
                probabilities[index++] = product.getValue().getAsBigDecimal();
            }
            updateTotal();
        }

        @Override public void save() {
            var json = getData().document();
            var input = getVisualIngredient(0).toStack();
            if (!ItemStack.matches(input, item(json, "input"))) writeItem(json, "input", input);
            var coolant = getVisualFluidInput(0).getFluid();
            var solution = getVisualFluidInput(1).getFluid();
            if (!FluidStack.matches(coolant, fluid(json, "coolant"))) writeFluid(json, "coolant", coolant);
            if (!FluidStack.matches(solution, fluid(json, "solution"))) writeFluid(json, "solution", solution);
            var products = new JsonObject();
            for (int index = 0; index < PRODUCTS; index++) {
                var product = getVisualOutput(index).getItem();
                if (product.isEmpty()) continue;
                var key = BuiltInRegistries.ITEM.getKey(product.getItem()).toString();
                if (products.has(key)) throw new IllegalArgumentException("拆解产物重复：" + key);
                products.addProperty(key, probabilities[index]);
            }
            json.add("products", products);
        }

        @Override public void setVisualOutput(int index, ItemStack stack) {
            super.setVisualOutput(index, stack.copyWithCount(1));
            updateTotal();
        }

        private void updateTotal() {
            double sum = 0;
            for (int index = 0; index < PRODUCTS; index++) if (!getVisualOutput(index).getItem().isEmpty()) sum += probabilities[index].doubleValue();
            total.setText(Component.literal(String.format(java.util.Locale.ROOT, "总概率 %.2f%%", sum * 100)));
        }

        @Override public void buildIngredientProperties(UIElement content) {
            content.addChild(PropertiesView.createItemStackConfigurator("待拆解物品", () -> getVisualIngredient(0).toStack(),
                    stack -> setSelectedIngredient(RecipeIngredient.item(stack))));
        }

        @Override public void buildFluidProperties(UIElement content) {
            int index = selectedSlotIndex();
            content.addChildren(PropertiesView.createFluidStackConfigurator(index == 0 ? "冷却剂" : "溶剂",
                    () -> getVisualFluidInput(index).getFluid(), stack -> {
                        if (!stack.isEmpty()) setSelectedFluidInput(FluidIngredientData.fluid(stack.copyWithAmount(Math.max(1, getSelectedFluidInput().getAmount()))));
                    }, Runnable::run, false), intField("用量 (mB)", getSelectedFluidInput().getAmount(), 1, Integer.MAX_VALUE,
                    amount -> setSelectedFluidInput(getSelectedFluidInput().setAmount(amount))));
        }

        @Override public void buildResultProperties(UIElement content) {
            int index = selectedSlotIndex();
            var exact = probabilities[index].movePointRight(2).stripTrailingZeros();
            var rounded = exact.round(new java.math.MathContext(14, java.math.RoundingMode.HALF_UP)).stripTrailingZeros();
            var percentage = RecipeEditorUi.checkedDecimal(rounded.toPlainString(), false, "100", null, value -> {
                probabilities[index] = value.compareTo(rounded) == 0 ? exact.movePointLeft(2) : value.movePointLeft(2);
                updateTotal();
            });
            percentage.setId("neoeco_product_probability");
            if (rounded.compareTo(exact) != 0) percentage.style(style -> style.tooltips(Component.literal("原值 " + exact.toPlainString() + "%")));
            content.addChildren(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("拆解产物",
                    () -> getVisualOutput(index).getItem(), this::setSelectedOutput)),
                    field("产物概率 (%)", percentage));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            content.addChildren(intField("抽取次数", json.has("draws") ? json.get("draws").getAsInt() : 1, 1, Integer.MAX_VALUE,
                            count -> json.addProperty("draws", count)),
                    intField("每次产量", json.has("per_hit") ? json.get("per_hit").getAsInt() : 1, 1, Integer.MAX_VALUE,
                            count -> json.addProperty("per_hit", count)),
                    intField("加工刻数", json.has("ticks") ? json.get("ticks").getAsInt() : 72000, 1, Integer.MAX_VALUE,
                            ticks -> json.addProperty("ticks", ticks)),
                    field("加工能耗", RecipeEditorUi.doubleField(json.has("power") ? json.get("power").getAsDouble() : 100000,
                            0, Double.MAX_VALUE, power -> json.addProperty("power", power))));
        }
    }
}
