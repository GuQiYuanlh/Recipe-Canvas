package dev.recipecanvas.recipe.compat.jdte;

import com.jdte.common.recipes.InfusionRecipe;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

@LDLRegister(registry = RecipeAdapter.ID, name = "jdte_infusion", modID = "jdte")
public final class JdteInfusionEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("jdte", "infusion");
    private static final ResourceLocation WORKSTATION = ResourceLocation.fromNamespaceAndPath("jdte", "advanced_infusion_machine");
    private static final String TITLE = "block.jdte.advanced_infusion_machine";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, TITLE, "jdte", TYPE, WORKSTATION));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, TITLE, InfusionData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof InfusionRecipe
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (InfusionRecipe) holder.value();
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var encoded = Recipe.CODEC.encodeStart(ops, recipe).getOrThrow().getAsJsonObject();
        var data = new InfusionData();
        data.machineId = ResourceLocation.parse(encoded.get("id").getAsString());
        data.input = RecipeImporter.importIngredient(recipe.getIngredient()).setCount(recipe.getInputCount());
        data.fluid = recipe.getFluidInput().copy();
        data.output = recipe.getOutput().copy();
        data.energy = recipe.getEnergyCost();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class InfusionData implements RecipeBody {
        @Persisted private ResourceLocation machineId = ResourceLocation.fromNamespaceAndPath("jdte", "workbench_infusion");
        @Persisted private RecipeIngredient input = RecipeIngredient.item(Items.IRON_INGOT);
        @Persisted private FluidStack fluid = new FluidStack(Fluids.WATER, 1000);
        @Persisted private ItemStack output = new ItemStack(Items.GOLD_INGOT);
        @Persisted private int energy = 5000;

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (input.isEmpty() || fluid.isEmpty() || output.isEmpty()) {
                throw new IllegalArgumentException("Infusion requires an item input, fluid and output");
            }
            return new InfusionRecipe(machineId, input.compile(), input.getCount(), fluid.copy(), output.copy(), energy);
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<InfusionData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("jdte_infusion_canvas", 150, 56);
            panel.addChildren(StationLayout.slot(createIngredientSlot(0, JEI_SLOT_SIZE), "jdte_infusion_input", 20, 19),
                    StationLayout.at(createFluidInputSlot(0), 43, 13, 30, 30),
                    StationLayout.arrow(79, 19),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "jdte_infusion_output", 113, 19));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            loadIngredientSlot(0, data.input);
            setVisualFluidInput(0, FluidIngredientData.fluid(data.fluid));
            setVisualOutput(0, data.output);
        }

        @Override public void save() {
            var data = getData();
            data.input = getVisualIngredient(0);
            data.fluid = getVisualFluidInput(0).getFluid();
            data.output = getVisualOutput(0).getItem();
        }

        @Override public boolean ingredientHasCount(int index) { return true; }

        @Override public void buildFluidProperties(UIElement content) {
            var input = getVisualFluidInput(0);
            content.addChildren(PropertiesView.removeCountConfig(PropertiesView.createFluidStackConfigurator(
                            selectedFluidConfigNameKey(), input::getFluid,
                            value -> setVisualFluidInput(0, FluidIngredientData.fluid(value.copyWithAmount(Math.max(1, input.getAmount())))))),
                    intField("recipe_canvas.config.create.fluid_ingredient.amount", input.getAmount(), 1, Integer.MAX_VALUE,
                            value -> setVisualFluidInput(0, input.setAmount(value))));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            content.addChildren(RecipeEditorUi.fieldGroup("recipe_canvas.jdte.machine_id",
                            RecipeEditorUi.resourceLocationField(data.machineId, value -> data.machineId = value)),
                    intField("recipe_canvas.jdte.energy", data.energy, 0, Integer.MAX_VALUE, value -> data.energy = value));
        }
    }
}
