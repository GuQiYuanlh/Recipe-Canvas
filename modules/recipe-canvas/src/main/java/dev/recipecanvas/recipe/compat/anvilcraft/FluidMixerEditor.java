package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.FluidIngredientKind;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.DataComponentFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;
import net.neoforged.neoforge.fluids.crafting.SingleFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.TagFluidIngredient;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_fluid_mixer", modID = "anvilcraft")
public final class FluidMixerEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("anvilcraft:fluid_mixing");
    private static final int INPUTS = 4;
    private static final int OUTPUTS = 3;

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "铁砧流体混合", TYPE.getNamespace(), TYPE, ResourceLocation.withDefaultNamespace("cauldron")));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "铁砧流体混合", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var data = new Data();
        data.inputs.clear();
        for (var value : json.getAsJsonArray("ingredients")) {
            var ingredient = SizedFluidIngredient.FLAT_CODEC.parse(ops, value).getOrThrow();
            var size = ingredient.amount();
            if (ingredient.ingredient() instanceof TagFluidIngredient tag) data.inputs.add(FluidIngredientData.tag(tag.tag().location()).setAmount(size));
            else if (ingredient.ingredient() instanceof SingleFluidIngredient fluid) data.inputs.add(FluidIngredientData.fluid(new FluidStack(fluid.fluid(), size)));
            else return null;
        }
        data.items = new ArrayList<>(json.has("results") ? ItemStack.CODEC.listOf().parse(ops, json.get("results")).getOrThrow() : List.of());
        data.fluids = new ArrayList<>(json.has("fluid_results") ? FluidStack.CODEC.listOf().parse(ops, json.get("fluid_results")).getOrThrow() : List.of());
        data.consumeMaximum = json.has("consume_maximum") && json.get("consume_maximum").getAsBoolean();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private List<FluidIngredientData> inputs = new ArrayList<>(List.of(
                FluidIngredientData.fluid(new FluidStack(Fluids.WATER, 1000)), FluidIngredientData.fluid(new FluidStack(Fluids.LAVA, 1000))));
        @Persisted private List<ItemStack> items = new ArrayList<>(List.of(new ItemStack(Items.OBSIDIAN)));
        @Persisted private List<FluidStack> fluids = new ArrayList<>();
        @Persisted private boolean consumeMaximum;

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("ingredients", SizedFluidIngredient.FLAT_CODEC.listOf().encodeStart(ops, inputs.stream().map(Data::nativeInput).toList()).getOrThrow());
            if (!items.isEmpty()) json.add("results", ItemStack.CODEC.listOf().encodeStart(ops, items).getOrThrow());
            if (!fluids.isEmpty()) json.add("fluid_results", FluidStack.CODEC.listOf().encodeStart(ops, fluids).getOrThrow());
            if (consumeMaximum) json.addProperty("consume_maximum", true);
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }

        private static SizedFluidIngredient nativeInput(FluidIngredientData value) {
            var stack = value.getFluid();
            var ingredient = value.getKind() == FluidIngredientKind.TAG
                    ? FluidIngredient.tag(TagKey.create(Registries.FLUID, value.getTag()))
                    : stack.getComponentsPatch().isEmpty() ? FluidIngredient.of(stack.getFluid()) : DataComponentFluidIngredient.of(false, stack);
            return new SizedFluidIngredient(ingredient, value.getAmount());
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override protected int fluidOutputOffset() { return INPUTS; }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("anvilcraft_fluid_mixer_canvas", 182, 91);
            for (int index = 0; index < INPUTS; index++) {
                panel.addChild(StationLayout.at(createFluidInputSlot(index), 8 + index % 2 * 32, 10 + index / 2 * 32, 30, 30));
            }
            panel.addChild(StationLayout.arrow(76, 36));
            for (int index = 0; index < OUTPUTS; index++) {
                panel.addChildren(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "anvilcraft_mixer_item_" + index, 95 + index * 25, 19),
                        StationLayout.at(createFluidOutputSlot(index, 24), 94 + index * 25, 49, 24, 24));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            for (int index = 0; index < data.inputs.size(); index++) setVisualFluidInput(index, data.inputs.get(index));
            for (int index = 0; index < data.items.size(); index++) setVisualOutput(index, data.items.get(index));
            for (int index = 0; index < data.fluids.size(); index++) setVisualFluidOutput(index, data.fluids.get(index));
        }

        @Override public void save() {
            var data = getData();
            data.inputs.clear();
            data.items.clear();
            data.fluids.clear();
            for (int index = 0; index < INPUTS; index++) {
                var input = getVisualFluidInput(index);
                if (!input.isEmpty()) data.inputs.add(input);
            }
            for (int index = 0; index < OUTPUTS; index++) {
                var item = getVisualOutput(index).getItem();
                if (!item.isEmpty()) data.items.add(item);
                var fluid = getVisualFluidOutput(index);
                if (!fluid.isEmpty()) data.fluids.add(fluid);
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            content.addChild(switchField("批量消耗可用流体（仅流体产物）", getData().consumeMaximum, value -> getData().consumeMaximum = value));
        }
    }
}
