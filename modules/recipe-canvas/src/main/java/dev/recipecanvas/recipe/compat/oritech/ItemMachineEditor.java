package dev.recipecanvas.recipe.compat.oritech;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.init.recipes.OritechRecipeType;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.util.FluidIngredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "oritech_item_machines", modID = "oritech")
public final class ItemMachineEditor implements RecipeAdapter, RecipeImportHandler {
    private enum Machine {
        PULVERIZER("pulverizer", "pulverizer_block", 1, 2, RecipeContent.PULVERIZER),
        GRINDER("grinder", "fragment_forge_block", 1, 3, RecipeContent.GRINDER),
        ASSEMBLER("assembler", "assembler_block", 4, 1, RecipeContent.ASSEMBLER),
        FOUNDRY("foundry", "foundry_block", 2, 1, RecipeContent.FOUNDRY),
        CENTRIFUGE("centrifuge", "centrifuge_block", 1, 2, RecipeContent.CENTRIFUGE),
        ATOMIC_FORGE("atomic_forge", "atomic_forge_block", 3, 1, RecipeContent.ATOMIC_FORGE),
        DEEP_DRILL("deep_drill", "deep_drill_block", 1, 1, RecipeContent.DEEP_DRILL),
        LASER("laser", "laser_arm_block", 1, 1, RecipeContent.LASER),
        PARTICLE_COLLISION("particle_collision", "accelerator_controller", 2, 1, RecipeContent.PARTICLE_COLLISION),
        BIO_GENERATOR("bio_generator", "bio_generator_block", 1, 0, RecipeContent.BIO_GENERATOR),
        REACTOR("reactor", "reactor_controller", 1, 0, RecipeContent.REACTOR);

        private final ResourceLocation id;
        private final ResourceLocation station;
        private final int inputs;
        private final int outputs;
        private final OritechRecipeType serializer;

        Machine(String type, String station, int inputs, int outputs, OritechRecipeType serializer) {
            this.id = ResourceLocation.fromNamespaceAndPath("oritech", type);
            this.station = ResourceLocation.fromNamespaceAndPath("oritech", station);
            this.inputs = inputs;
            this.outputs = outputs;
            this.serializer = serializer;
        }

        static Machine forType(ResourceLocation id) {
            return Arrays.stream(values()).filter(machine -> machine.id.equals(id)).findFirst().orElse(null);
        }
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var machine : Machine.values()) {
            String title = machine.station.toLanguageKey("block");
            registerCategory(RecipeEditorCategory.of(machine.id, title, "oritech", machine.id, machine.station));
            registerEditorType(RecipeEditorType.of(machine.id, machine.id, title, MachineData.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof OritechRecipe
                && Machine.forType(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (OritechRecipe) holder.value();
        var machine = Machine.forType(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()));
        if (!FluidIngredient.EMPTY.equals(recipe.getFluidInput()) || !recipe.getFluidOutputs().isEmpty()
                || recipe.getInputs().size() > machine.inputs || recipe.getResults().size() > machine.outputs) {
            throw new IllegalArgumentException("Recipe exceeds the machine slots for " + machine.id);
        }
        var data = new MachineData();
        data.inputs.clear();
        for (var input : recipe.getInputs()) data.inputs.add(RecipeImporter.importIngredient(input));
        data.outputs = new ArrayList<>(recipe.getResults().stream().map(ItemStack::copy).toList());
        data.ticks = recipe.getTime();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), machine.id).setData(data));
    }

    public static final class MachineData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>(List.of(RecipeIngredient.item(Items.RAW_IRON)));
        @Persisted private List<ItemStack> outputs = new ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT)));
        @Persisted private int ticks = 100;

        @Override public void applyDefaultData(ResourceLocation type) {
            if (Machine.forType(type).outputs == 0) outputs.clear();
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            var machine = Machine.forType(type);
            if (inputs.isEmpty() || machine.outputs > 0 && outputs.isEmpty()) throw new IllegalArgumentException("Missing required machine inputs or outputs");
            return new OritechRecipe(ticks, inputs.stream().map(RecipeIngredient::compile).toList(),
                    outputs.stream().map(ItemStack::copy).toList(), machine.serializer, FluidIngredient.EMPTY, List.of());
        }
    }

    public static final class Canvas extends RecipeCanvas<MachineData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var machine = Machine.forType(entry.getType());
            var panel = StationLayout.panel("oritech_item_machine_canvas", 160, 66);
            int columns = Math.min(2, machine.inputs);
            for (int index = 0; index < machine.inputs; index++) {
                int x = (columns == 1 ? 38 : 29) + index % columns * JEI_SLOT_SIZE;
                int y = (machine.inputs <= columns ? 24 : 15) + index / columns * JEI_SLOT_SIZE;
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "oritech_input_" + index, x, y));
            }
            if (machine.outputs > 0) panel.addChild(StationLayout.arrow(74, 25));
            for (int index = 0; index < machine.outputs; index++) {
                panel.addChild(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "oritech_output_" + index,
                        123 - machine.outputs * JEI_SLOT_SIZE / 2 + index * JEI_SLOT_SIZE, 24));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            loadIngredients(data.inputs);
            for (int index = 0; index < data.outputs.size(); index++) setVisualOutput(index, data.outputs.get(index));
        }

        @Override public void save() {
            var machine = Machine.forType(entry.getType());
            var data = getData();
            data.inputs = getIngredients(machine.inputs);
            data.outputs.clear();
            for (int index = 0; index < machine.outputs; index++) {
                var stack = getVisualOutput(index).getItem();
                if (!stack.isEmpty()) data.outputs.add(stack);
            }
        }

        @Override public void buildRecipeOverview(UIElement content) {
            var data = getData();
            content.addChild(intField("recipe_canvas.oritech.ticks", data.ticks, 1, Integer.MAX_VALUE, value -> data.ticks = value));
        }
    }
}
