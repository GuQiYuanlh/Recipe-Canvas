package dev.recipecanvas.recipe.compat.oritech;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.FluidIngredientKind;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.init.recipes.OritechRecipeType;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.util.FluidIngredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "oritech_centrifuge_fluid", modID = "oritech")
public final class FluidCentrifugeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "oritech";
    private enum Machine {
        CENTRIFUGE("centrifuge_fluid", "centrifuge_block", true, 2, 1, RecipeContent.CENTRIFUGE_FLUID),
        REFINERY("refinery", "refinery_block", true, 1, 3, RecipeContent.REFINERY),
        COOLER("cooler", "cooler_block", false, 1, 0, RecipeContent.COOLER),
        FUEL_GENERATOR("fuel_generator", "fuel_generator_block", false, 0, 0, RecipeContent.FUEL_GENERATOR),
        LAVA_GENERATOR("lava_generator", "lava_generator_block", false, 0, 0, RecipeContent.LAVA_GENERATOR),
        STEAM_ENGINE("steam_engine", "steam_engine_block", false, 0, 0, RecipeContent.STEAM_ENGINE);

        private final ResourceLocation type;
        private final ResourceLocation station;
        private final boolean itemInput;
        private final int itemOutputs;
        private final int fluidOutputs;
        private final OritechRecipeType serializer;

        Machine(String type, String station, boolean itemInput, int itemOutputs, int fluidOutputs, OritechRecipeType serializer) {
            this.type = ResourceLocation.fromNamespaceAndPath(MOD_ID, type);
            this.station = ResourceLocation.fromNamespaceAndPath(MOD_ID, station);
            this.itemInput = itemInput;
            this.itemOutputs = itemOutputs;
            this.fluidOutputs = fluidOutputs;
            this.serializer = serializer;
        }

        static Machine forType(ResourceLocation type) {
            return Arrays.stream(values()).filter(machine -> machine.type.equals(type)).findFirst().orElse(null);
        }
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var machine : Machine.values()) {
            String title = machine == Machine.CENTRIFUGE ? "recipe_canvas.oritech.centrifuge_fluid" : machine.station.toLanguageKey("block");
            registerCategory(RecipeEditorCategory.of(machine.type, title, MOD_ID, machine.type, machine.station));
            registerEditorType(RecipeEditorType.of(machine.type, machine.type, title, CentrifugeData.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof OritechRecipe
                && Machine.forType(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (OritechRecipe) holder.value();
        var machine = Machine.forType(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()));
        if (recipe.getInputs().size() > (machine.itemInput ? 1 : 0)
                || recipe.getResults().size() > machine.itemOutputs || recipe.getFluidOutputs().size() > machine.fluidOutputs) {
            throw new IllegalArgumentException("Recipe exceeds the machine slots for " + machine.type);
        }
        var data = new CentrifugeData();
        data.input = recipe.getInputs().isEmpty() ? RecipeIngredient.empty() : RecipeImporter.importIngredient(recipe.getInputs().getFirst());
        data.results = new ArrayList<>(recipe.getResults().stream().map(ItemStack::copy).toList());
        var fluid = recipe.getFluidInput();
        if (FluidIngredient.EMPTY.equals(fluid)) {
            data.fluidInput = FluidIngredientData.empty();
        } else if (fluid.hasTag()) {
            data.fluidInput = FluidIngredientData.tag(fluid.getTag().location()).setAmount(Math.toIntExact(fluid.amount()));
        } else {
            data.fluidInput = FluidIngredientData.fluid(new FluidStack(fluid.getFluid(), Math.toIntExact(fluid.amount())));
        }
        for (var output : recipe.getFluidOutputs()) {
            data.fluidOutputs.add(new FluidStack(output.getFluid().builtInRegistryHolder(), Math.toIntExact(output.getAmount()), output.getPatch()));
        }
        data.ticks = recipe.getTime();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), machine.type).setData(data));
    }

    public static final class CentrifugeData implements RecipeBody {
        @Persisted private RecipeIngredient input = RecipeIngredient.item(Items.RAW_IRON);
        @Persisted private List<ItemStack> results = new ArrayList<>(List.of(new ItemStack(Items.IRON_NUGGET)));
        @Persisted private FluidIngredientData fluidInput = FluidIngredientData.of();
        @Persisted private FluidStack fluidOutput = FluidStack.EMPTY;
        @Persisted private List<FluidStack> fluidOutputs = new ArrayList<>();
        @Persisted private int ticks = 100;

        @Override public void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder model) {
            var machine = Machine.forType(type);
            model.field("fluidInput", RecipeModel.Resource.FLUID, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "mB", false)
                    .parameter("ticks", RecipeModel.Resource.TIME, "tick");
            if (machine.itemInput) model.field("input", RecipeModel.Resource.ITEM, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "", false);
            if (machine.itemOutputs > 0) model.field("results", RecipeModel.Resource.ITEM, RecipeModel.Role.OUTPUT, RecipeModel.Slots.COMPACT, "", false);
            if (machine.fluidOutputs > 0) model.field("fluidOutputs", RecipeModel.Resource.FLUID, RecipeModel.Role.OUTPUT, RecipeModel.Slots.COMPACT, "mB", false);
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            var machine = Machine.forType(type);
            if (!machine.itemInput) input = RecipeIngredient.empty();
            if (machine.itemOutputs == 0) results.clear();
            fluidInput = FluidIngredientData.fluid(new FluidStack(Fluids.WATER, 1000));
        }

        private List<FluidStack> outputs() {
            return fluidOutputs.isEmpty() && !fluidOutput.isEmpty() ? List.of(fluidOutput) : fluidOutputs;
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            var machine = Machine.forType(type);
            var outputs = outputs();
            if (fluidInput.isEmpty() && (machine != Machine.CENTRIFUGE || outputs.isEmpty())) throw new IllegalArgumentException("Fluid machine requires a fluid channel");
            if (machine.itemOutputs > 0 && results.isEmpty() && outputs.isEmpty()) throw new IllegalArgumentException("Fluid machine requires an output");
            var fluid = FluidIngredient.EMPTY;
            if (!fluidInput.isEmpty()) {
                fluid = fluidInput.getKind() == FluidIngredientKind.TAG
                        ? fluid.withContent(TagKey.create(Registries.FLUID, fluidInput.getTag()))
                        : fluid.withContent(fluidInput.getFluid().getFluid());
                fluid = fluid.withSpecificAmount(fluidInput.getAmount());
            }
            var fluids = outputs.stream().map(stack -> dev.architectury.fluid.FluidStack.create(
                    stack.getFluid(), stack.getAmount(), stack.getComponentsPatch())).toList();
            return new OritechRecipe(ticks, input.isEmpty() ? List.of() : List.of(input.compile()),
                    results.stream().map(ItemStack::copy).toList(), machine.serializer, fluid, fluids);
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<CentrifugeData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var machine = Machine.forType(entry.getType());
            var panel = StationLayout.panel("oritech_" + machine.type.getPath() + "_canvas", 194, 65);
            if (machine.itemInput) panel.addChild(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "oritech_centrifuge_input", 21, 10));
            panel.addChild(StationLayout.at(createFluidInputSlot(0), machine.itemOutputs == 0 ? 82 : 15, machine.itemInput ? 32 : 17, 30, 30));
            if (machine.itemOutputs > 0) panel.addChild(StationLayout.arrow(67, 23));
            for (int index = 0; index < machine.itemOutputs; index++) {
                panel.addChild(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "oritech_centrifuge_output_" + index,
                        105 + index * 21, machine.fluidOutputs == 0 ? 23 : 10));
            }
            for (int index = 0; index < machine.fluidOutputs; index++) {
                panel.addChild(StationLayout.at(createFluidOutputSlot(index, 24), 104 + index * 28, 34, 24, 24));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            loadIngredientSlot(0, data.input);
            for (int index = 0; index < data.results.size(); index++) setVisualOutput(index, data.results.get(index));
            setVisualFluidInput(0, data.fluidInput);
            var outputs = data.outputs();
            for (int index = 0; index < outputs.size(); index++) setVisualFluidOutput(index, outputs.get(index));
        }

        @Override public void save() {
            var data = getData();
            var machine = Machine.forType(entry.getType());
            data.input = getVisualIngredient(0);
            data.results.clear();
            for (int index = 0; index < machine.itemOutputs; index++) {
                var output = getVisualOutput(index).getItem();
                if (!output.isEmpty()) data.results.add(output);
            }
            data.fluidInput = getVisualFluidInput(0);
            data.fluidOutput = FluidStack.EMPTY;
            data.fluidOutputs.clear();
            for (int index = 0; index < machine.fluidOutputs; index++) {
                var output = getVisualFluidOutput(index);
                if (!output.isEmpty()) data.fluidOutputs.add(output);
            }
        }

        @Override public void buildRecipeOverview(UIElement content) {
            var data = getData();
            content.addChild(intField("recipe_canvas.oritech.ticks", data.ticks, 1, Integer.MAX_VALUE, value -> data.ticks = value));
        }
    }
}
