package dev.recipecanvas.recipe.compat.ifeu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.NativeIngredientSlots;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "ifeu_machines", modID = "ifeu")
public final class IfeuRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private record Layout(String name, String machine, String title, RecipeModel.Slots slots, List<String> fluids) {
        boolean grid() { return slots != RecipeModel.Slots.SINGLE; }
        boolean precision() { return fluids.isEmpty(); }
    }

    private static final List<Layout> LAYOUTS = List.of(
            new Layout("infuser", "infuser", "灌注器", RecipeModel.Slots.SINGLE, List.of("inputFluid")),
            new Layout("arcane_dragon_egg_forging", "arcane_dragon_egg_forging", "龙蛋锻造炉", RecipeModel.Slots.SINGLE, List.of("inputFluid1", "inputFluid2")),
            new Layout("shaped", "big_dissolution_chamber", "大型溶解成形 · 有序", RecipeModel.Slots.FIXED, List.of("inputFluid")),
            new Layout("shapeless", "big_dissolution_chamber", "大型溶解成形 · 无序", RecipeModel.Slots.COMPACT, List.of("inputFluid")),
            new Layout("precision_shaped", "precision_crafting_table", "精密工作台 · 有序", RecipeModel.Slots.FIXED, List.of()),
            new Layout("precision_shapeless", "precision_crafting_table", "精密工作台 · 无序", RecipeModel.Slots.COMPACT, List.of()));

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("ifeu", path); }

    private static Layout layoutFor(ResourceLocation type) {
        return LAYOUTS.stream().filter(layout -> id(layout.name()).equals(type)).findFirst().orElseThrow();
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var layout : LAYOUTS) {
            var machine = id(layout.machine());
            var type = id(layout.name());
            if (layout.slots() != RecipeModel.Slots.COMPACT)
                registerCategory(RecipeEditorCategory.of(machine, machine.toLanguageKey("block"), "ifeu", type, machine));
            registerEditorType(RecipeEditorType.of(type, machine, layout.title(), Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return LAYOUTS.stream().anyMatch(layout -> id(layout.name()).equals(type));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var document = RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value());
        var type = ResourceLocation.parse(document.get("type").getAsString());
        var layout = layoutFor(type);
        if (layout.grid()) {
            int count = document.getAsJsonArray("inputs").size();
            if (count > 9 || layout.slots() == RecipeModel.Slots.FIXED && count != 9)
                throw new IllegalArgumentException("原生材料数量不符合 3×3 工作区");
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(document)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void describe(ResourceLocation type, ResourceLocation recipeId, RecipeModel.Builder model) {
            var layout = layoutFor(type);
            model.item(layout.grid() ? "inputs" : "input", RecipeModel.Role.INPUT, layout.slots())
                    .item("output", RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE);
            for (String fluid : layout.fluids()) model.field(fluid, RecipeModel.Resource.FLUID, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "mB", false);
            if (layout.precision()) model.parameter("chance", RecipeModel.Resource.CHANCE, "%");
            if (!layout.grid()) model.parameter("processingTime", RecipeModel.Resource.TIME, "tick");
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            var layout = layoutFor(type);
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (layout.grid()) {
                var inputs = new JsonArray();
                inputs.add(JsonParser.parseString("{\"item\":\"minecraft:stone\"}"));
                if (layout.slots() == RecipeModel.Slots.FIXED) while (inputs.size() < 9) inputs.add(blank());
                json.add("inputs", inputs);
            } else {
                json.add("input", JsonParser.parseString("{\"id\":\"minecraft:stone\",\"count\":1}"));
                json.addProperty("processingTime", 200);
            }
            for (String fluid : layout.fluids()) json.add(fluid, JsonParser.parseString("{\"id\":\"minecraft:water\",\"amount\":1000}"));
            if (layout.precision()) json.addProperty("chance", 1);
            json.add("output", JsonParser.parseString("{\"id\":\"minecraft:cobblestone\",\"count\":1}"));
            document(json);
        }
    }

    private static JsonObject blank() {
        var json = new JsonObject();
        json.addProperty("item", "ifeu:air");
        return json;
    }

    public static final class Canvas extends FluidRecipeCanvas<Data> {
        private final Layout layout;
        private final NativeIngredientSlots materials = new NativeIngredientSlots(this, 9);

        public Canvas(NavigationView navigation, RecipeEntry entry) {
            super(navigation, entry);
            layout = layoutFor(entry.getType());
        }

        private RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

        @Override public boolean inlineRecipeProperties() { return true; }
        @Override protected boolean inlineSlotProperties(SlotSelection selection) {
            return switch (selection.kind()) {
                case INGREDIENT, RESULT, FLUID -> true;
                default -> false;
            };
        }

        @Override public UIElement createCanvas() {
            int offset = layout.fluids().isEmpty() ? 0 : 32;
            var panel = panel("ifeu_" + layout.name(), 129 + offset, 70);
            for (int index = 0; index < layout.fluids().size(); index++) {
                var tank = createFluidInputSlot(index);
                tank.setId("ifeu_fluid_" + index);
                panel.addChild(at(tank, 3, layout.fluids().size() == 1 ? 23 : 7 + index * 30, 24, 24));
            }
            for (int index = 0; index < (layout.grid() ? 9 : 1); index++) {
                int left = layout.grid() ? 4 + index % 3 * 20 : 24;
                int top = layout.grid() ? 6 + index / 3 * 20 : 26;
                panel.addChild(standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "ifeu_input_" + index, offset + left, top));
            }
            panel.addChildren(arrow(offset + 69, 27), standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "ifeu_output", offset + 103, 26));
            return centered(panel);
        }

        @Override public void load() {
            var json = getData().document();
            if (layout.grid()) {
                var inputs = json.getAsJsonArray("inputs");
                for (int index = 0; index < 9; index++) {
                    var node = index < inputs.size() ? inputs.get(index) : null;
                    materials.load(index, layout.slots() == RecipeModel.Slots.FIXED && blank().equals(node) ? null : node);
                }
            } else setVisualIngredient(0, RecipeIngredient.item(ItemStack.CODEC.parse(ops(), json.get("input")).getOrThrow()));
            for (int index = 0; index < layout.fluids().size(); index++)
                setVisualFluidInput(index, FluidIngredientData.fluid(FluidStack.CODEC.parse(ops(), json.get(layout.fluids().get(index))).getOrThrow()));
            setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("output")).getOrThrow());
        }

        private void writeStack(JsonObject json, String key, ItemStack stack) {
            if (stack.isEmpty()) json.remove(key);
            else if (!json.has(key) || !ItemStack.matches(stack, ItemStack.CODEC.parse(ops(), json.get(key)).getOrThrow()))
                json.add(key, ItemStack.CODEC.encodeStart(ops(), stack).getOrThrow());
        }

        @Override public void save() {
            var json = getData().document();
            if (layout.grid()) {
                var inputs = new JsonArray();
                for (int index = 0; index < 9; index++) {
                    var next = materials.read(index);
                    if (next != null) inputs.add(next);
                    else if (layout.slots() == RecipeModel.Slots.FIXED) inputs.add(blank());
                }
                json.add("inputs", inputs);
            } else writeStack(json, "input", getVisualIngredient(0).toStack());
            for (int index = 0; index < layout.fluids().size(); index++) {
                String key = layout.fluids().get(index);
                var fluid = getVisualFluidInput(index).getFluid();
                if (fluid.isEmpty()) json.remove(key);
                else if (!json.has(key) || !FluidStack.matches(fluid, FluidStack.CODEC.parse(ops(), json.get(key)).getOrThrow()))
                    json.add(key, FluidStack.CODEC.encodeStart(ops(), fluid).getOrThrow());
            }
            writeStack(json, "output", getVisualOutput(0).getItem());
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (!layout.grid()) content.addChild(intField("加工时间 (tick)", json.has("processingTime") ? json.get("processingTime").getAsInt() : 200,
                    1, Integer.MAX_VALUE, value -> json.addProperty("processingTime", value)));
            if (layout.precision()) {
                var chance = json.has("chance") ? json.get("chance").getAsBigDecimal() : java.math.BigDecimal.ONE;
                var percent = RecipeEditorUi.checkedDecimal(chance.movePointRight(2).stripTrailingZeros().toPlainString(), false, "100", null,
                        value -> json.addProperty("chance", value.movePointLeft(2)));
                percent.setId("ifeu_chance");
                content.addChild(field("概率 (%)", percent));
            }
        }

        @Override public void buildIngredientProperties(UIElement content) {
            if (layout.grid()) { super.buildIngredientProperties(content); return; }
            content.addChildren(PropertiesView.createItemStackConfigurator("输入物品", () -> getSelectedIngredient().toStack(),
                    stack -> setSelectedIngredient(RecipeIngredient.item(stack).setCount(getSelectedIngredient().getCount()))),
                    intField("数量", getSelectedIngredient().getCount(), 1, 99, count -> setVisualIngredient(0, getSelectedIngredient().setCount(count))));
        }

        @Override public void buildFluidProperties(UIElement content) {
            content.addChildren(PropertiesView.createFluidStackConfigurator("输入流体", () -> getSelectedFluidInput().getFluid(),
                    stack -> setSelectedFluidInput(FluidIngredientData.fluid(stack.copyWithAmount(Math.max(1, getSelectedFluidInput().getAmount())))), Runnable::run, false),
                    intField("用量 (mB)", getSelectedFluidInput().getAmount(), 1, Integer.MAX_VALUE,
                            amount -> setSelectedFluidInput(getSelectedFluidInput().setAmount(amount))));
        }
    }
}
