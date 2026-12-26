package dev.recipecanvas.recipe.compat.extendedae;

import com.glodblock.github.extendedae.recipe.CircuitCutterRecipe;
import com.glodblock.github.extendedae.recipe.CrystalAssemblerRecipe;
import com.glodblock.github.extendedae.recipe.CrystalFixerRecipe;
import com.glodblock.github.glodium.recipe.stack.IngredientStack;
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
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.DataComponentFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;
import net.neoforged.neoforge.fluids.crafting.SingleFluidIngredient;
import net.neoforged.neoforge.fluids.crafting.TagFluidIngredient;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@LDLRegister(registry = RecipeAdapter.ID, name = "extendedae_machines", modID = "extendedae")
public final class ExtendedAeMachineEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "extendedae";
    private static final ResourceLocation CUTTER = ResourceLocation.fromNamespaceAndPath(MOD_ID, "circuit_cutter");
    private static final ResourceLocation ASSEMBLER = ResourceLocation.fromNamespaceAndPath(MOD_ID, "crystal_assembler");
    private static final ResourceLocation FIXER = ResourceLocation.fromNamespaceAndPath(MOD_ID, "crystal_fixer");
    private static final int ASSEMBLER_SLOTS = 9;

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var type : List.of(CUTTER, ASSEMBLER, FIXER)) {
            String title = type.toLanguageKey("block");
            registerCategory(RecipeEditorCategory.of(type, title, MOD_ID, type, type));
            registerEditorType(RecipeEditorType.of(type, type, title, MachineData.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return CUTTER.equals(type) && holder.value() instanceof CircuitCutterRecipe
                || ASSEMBLER.equals(type) && holder.value() instanceof CrystalAssemblerRecipe
                || FIXER.equals(type) && holder.value() instanceof CrystalFixerRecipe;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var data = new MachineData();
        data.inputs.clear();
        switch (holder.value()) {
            case CircuitCutterRecipe recipe -> {
                data.inputs.add(importItem(recipe.getInput()));
                data.output = recipe.output.copy();
            }
            case CrystalAssemblerRecipe recipe -> {
                if (recipe.getInputs().size() > ASSEMBLER_SLOTS) throw new IllegalArgumentException("Crystal assembler exceeds nine input slots");
                for (var input : recipe.getInputs()) data.inputs.add(importItem(input));
                var fluid = recipe.getFluid();
                if (fluid != null) {
                    data.fluid = switch (fluid.getIngredient()) {
                        case TagFluidIngredient tag -> FluidIngredientData.tag(tag.tag().location()).setAmount(fluid.getAmount());
                        case SingleFluidIngredient single -> FluidIngredientData.fluid(new FluidStack(single.fluid(), fluid.getAmount()));
                        default -> throw new IllegalArgumentException("Unsupported crystal assembler fluid ingredient");
                    };
                }
                data.output = recipe.output.copy();
            }
            case CrystalFixerRecipe recipe -> {
                data.blockInput = new ItemStack(recipe.getInput());
                data.inputs.add(importItem(recipe.getFuel()));
                data.output = new ItemStack(recipe.getOutput());
                data.chance = (int) Math.round(recipe.getChance() * CrystalFixerRecipe.FULL_CHANCE);
            }
            default -> throw new IllegalArgumentException("Unsupported ExtendedAE recipe " + type);
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static RecipeIngredient importItem(IngredientStack.Item input) throws RecipeImportException {
        return RecipeImporter.importIngredient(input.getIngredient()).setCount(input.getAmount());
    }

    private static IngredientStack.Item nativeItem(RecipeIngredient value) {
        return IngredientStack.of(value.compile(), value.getCount());
    }

    public static final class MachineData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>(List.of(RecipeIngredient.item(Items.IRON_INGOT)));
        @Persisted private FluidIngredientData fluid = FluidIngredientData.empty();
        @Persisted private ItemStack output = new ItemStack(Items.GOLD_INGOT);
        @Persisted private ItemStack blockInput = new ItemStack(Items.IRON_BLOCK);
        @Persisted private int chance = CrystalFixerRecipe.FULL_CHANCE;

        @Override public void applyDefaultData(ResourceLocation type) {
            if (FIXER.equals(type)) output = new ItemStack(Items.GOLD_BLOCK);
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (output.isEmpty()) throw new IllegalArgumentException("Machine requires an output");
            if (ASSEMBLER.equals(type)) {
                if (inputs.isEmpty() && fluid.isEmpty()) throw new IllegalArgumentException("Crystal assembler requires an input");
                return new CrystalAssemblerRecipe(output.copy(), inputs.stream().map(ExtendedAeMachineEditor::nativeItem).toList(),
                        Optional.ofNullable(fluid.isEmpty() ? null : nativeFluid()));
            }
            if (inputs.isEmpty()) throw new IllegalArgumentException("Machine requires an item input");
            var input = nativeItem(inputs.getFirst());
            if (CUTTER.equals(type)) return new CircuitCutterRecipe(output.copy(), input);
            if (FIXER.equals(type) && blockInput.getItem() instanceof BlockItem from && output.getItem() instanceof BlockItem to) {
                return new CrystalFixerRecipe(from.getBlock(), to.getBlock(), input, chance);
            }
            throw new IllegalArgumentException("Crystal fixer requires a block input and output");
        }

        private IngredientStack.Fluid nativeFluid() {
            var stack = fluid.getFluid();
            var ingredient = fluid.getKind() == FluidIngredientKind.TAG
                    ? FluidIngredient.tag(TagKey.create(Registries.FLUID, fluid.getTag()))
                    : stack.getComponentsPatch().isEmpty() ? FluidIngredient.of(stack.getFluid()) : DataComponentFluidIngredient.of(false, stack);
            return IngredientStack.of(ingredient, fluid.getAmount());
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<MachineData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("extendedae_" + entry.getType().getPath() + "_canvas", 160, 72);
            if (ASSEMBLER.equals(entry.getType())) {
                for (int index = 0; index < ASSEMBLER_SLOTS; index++) {
                    panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "extendedae_input_" + index,
                            8 + index % 3 * 18, 9 + index / 3 * 18));
                }
                panel.addChild(StationLayout.at(createFluidInputSlot(0), 66, 21, 30, 30));
            } else {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "extendedae_input_0", 54, 27));
                if (FIXER.equals(entry.getType())) {
                    var block = createExtraItemSlot(JEI_SLOT_SIZE);
                    panel.addChild(StationLayout.standardSlot(block, "extendedae_repaired_block", 27, 27));
                }
            }
            panel.addChildren(StationLayout.arrow(100, 27),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "extendedae_output", 130, 27));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            loadIngredients(data.inputs);
            setVisualOutput(0, data.output);
            if (ASSEMBLER.equals(entry.getType())) setVisualFluidInput(0, data.fluid);
            if (FIXER.equals(entry.getType())) extraItemSlots[0].setItem(data.blockInput, false);
        }

        @Override public void save() {
            var data = getData();
            data.inputs = getIngredients(ASSEMBLER.equals(entry.getType()) ? ASSEMBLER_SLOTS : 1);
            data.output = getVisualOutput(0).getItem();
            if (ASSEMBLER.equals(entry.getType())) data.fluid = getVisualFluidInput(0);
        }

        @Override public boolean ingredientHasCount(int index) { return true; }

        @Override public void buildExtraItemProperties(UIElement content) {
            var data = getData();
            content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("recipe_canvas.extendedae.damaged_block",
                    () -> data.blockInput, stack -> {
                        if (stack.getItem() instanceof BlockItem) {
                            data.blockInput = stack.copyWithCount(1);
                            extraItemSlots[0].setItem(data.blockInput, false);
                        }
                    })));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            if (FIXER.equals(entry.getType())) {
                content.addChild(intField("recipe_canvas.extendedae.chance", data.chance, 0, CrystalFixerRecipe.FULL_CHANCE, value -> data.chance = value));
            }
        }
    }
}
