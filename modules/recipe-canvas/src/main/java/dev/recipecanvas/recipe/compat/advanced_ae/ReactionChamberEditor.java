package dev.recipecanvas.recipe.compat.advanced_ae;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.FluidIngredientKind;
import dev.recipecanvas.recipe.data.RecipeBody;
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
import net.neoforged.neoforge.fluids.crafting.DataComponentFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;
import net.neoforged.neoforge.fluids.crafting.SingleFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.TagFluidIngredient;
import net.pedroksl.advanced_ae.recipes.ReactionChamberRecipe;
import net.pedroksl.ae2addonlib.recipes.IngredientStack;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "advanced_ae_reaction", modID = "advanced_ae")
public final class ReactionChamberEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "advanced_ae";
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "reaction");
    private static final ResourceLocation WORKSTATION = ResourceLocation.fromNamespaceAndPath(MOD_ID, "reaction_chamber");
    private static final String TITLE = "block.advanced_ae.reaction_chamber";
    private static final int INPUT_SLOTS = 9;

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, TITLE, MOD_ID, TYPE, WORKSTATION));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, TITLE, ReactionData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof ReactionChamberRecipe
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (ReactionChamberRecipe) holder.value();
        if (recipe.getInputs().size() > INPUT_SLOTS) throw new IllegalArgumentException("Too many reaction chamber inputs");
        var data = new ReactionData();
        data.inputs.clear();
        for (var input : recipe.getInputs()) {
            data.inputs.add(RecipeImporter.importIngredient(input.getIngredient()).setCount(input.getAmount()));
        }
        var fluid = recipe.getFluid();
        data.fluidInput = switch (fluid.getIngredient()) {
            case TagFluidIngredient tag -> FluidIngredientData.tag(tag.tag().location()).setAmount(fluid.getAmount());
            case SingleFluidIngredient single -> FluidIngredientData.fluid(new FluidStack(single.fluid(), fluid.getAmount()));
            default -> throw new IllegalArgumentException("Unsupported reaction chamber fluid ingredient");
        };
        var output = recipe.output;
        switch (output.what()) {
            case AEItemKey item -> data.itemOutput = item.toStack(Math.toIntExact(output.amount()));
            case AEFluidKey fluidKey -> {
                data.fluidOutput = fluidKey.toStack(Math.toIntExact(output.amount()));
                data.fluidResult = true;
            }
            default -> throw new IllegalArgumentException("Unsupported reaction chamber output key");
        }
        data.energy = recipe.getEnergy();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class ReactionData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>(List.of(RecipeIngredient.item(Items.IRON_INGOT)));
        @Persisted private FluidIngredientData fluidInput = FluidIngredientData.of();
        @Persisted private ItemStack itemOutput = new ItemStack(Items.GOLD_INGOT);
        @Persisted private FluidStack fluidOutput = new FluidStack(Fluids.WATER, 1000);
        @Persisted private boolean fluidResult;
        @Persisted private int energy = 20000;

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (fluidInput.isEmpty()) throw new IllegalArgumentException("Reaction chamber requires a fluid input");
            var fluid = fluidInput.getFluid();
            var ingredient = fluidInput.getKind() == FluidIngredientKind.TAG
                    ? FluidIngredient.tag(TagKey.create(Registries.FLUID, fluidInput.getTag()))
                    : fluid.getComponentsPatch().isEmpty() ? FluidIngredient.of(fluid.getFluid()) : DataComponentFluidIngredient.of(false, fluid);
            var output = fluidResult ? AEFluidKey.of(fluidOutput) : AEItemKey.of(itemOutput);
            if (output == null) throw new IllegalArgumentException("Reaction chamber requires an output");
            return new ReactionChamberRecipe(new GenericStack(output, fluidResult ? fluidOutput.getAmount() : itemOutput.getCount()),
                    inputs.stream().map(input -> IngredientStack.of(input.compile(), input.getCount())).toList(),
                    IngredientStack.of(ingredient, fluidInput.getAmount()), energy);
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<ReactionData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("advanced_ae_reaction_canvas", 160, 72);
            for (int index = 0; index < INPUT_SLOTS; index++) {
                panel.addChild(StationLayout.slot(createIngredientSlot(index, JEI_SLOT_SIZE),
                        "advanced_ae_reaction_input_" + index, 8 + index % 3 * 18, 9 + index / 3 * 18));
            }
            var item = StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "advanced_ae_reaction_item", 130, 27);
            var fluid = StationLayout.at(createFluidOutputSlot(0), 124, 21, 30, 30).setId("advanced_ae_reaction_fluid");
            item.setDisplay(!getData().fluidResult);
            fluid.setDisplay(getData().fluidResult);
            panel.addChildren(StationLayout.at(createFluidInputSlot(0), 66, 21, 30, 30),
                    StationLayout.arrow(100, 27), item, fluid);
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            loadIngredients(getData().inputs, 0);
            setVisualFluidInput(0, getData().fluidInput);
            setVisualOutput(0, getData().itemOutput);
            setVisualFluidOutput(0, getData().fluidOutput);
        }

        @Override public void save() {
            var data = getData();
            data.inputs = getIngredients(INPUT_SLOTS);
            data.fluidInput = getVisualFluidInput(0);
            data.itemOutput = getVisualOutput(0).getItem();
            data.fluidOutput = getVisualFluidOutput(0);
        }

        @Override public boolean ingredientHasCount(int index) { return true; }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            content.addChildren(intField("recipe_canvas.advanced_ae.energy", data.energy, 0, Integer.MAX_VALUE, value -> data.energy = value),
                    switchField("recipe_canvas.advanced_ae.fluid_result", data.fluidResult, value -> {
                        data.fluidResult = value;
                        visualOutputSlots[0].setDisplay(!value);
                        fluidOutputSlots[0].setDisplay(value);
                    }));
        }
    }
}
