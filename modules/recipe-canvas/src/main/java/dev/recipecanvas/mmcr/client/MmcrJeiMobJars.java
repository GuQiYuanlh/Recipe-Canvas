package dev.recipecanvas.mmcr.client;

import cn.howxu.mmcr.client.RuntimeContentClientApplier;
import cn.howxu.mmcr.compat.jei.MachineRecipeDisplay;
import cn.howxu.mmcr.compat.jei.MachineRecipeDisplay.ItemInputDisplay;
import dev.recipecanvas.recipe.compat.ars_nouveau.MobJarIngredient;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Keeps the input jar's recipe sample in MMCR's native JEI category. */
public final class MmcrJeiMobJars {
    private final IRecipeManager recipes;
    private final Map<RecipeType<MachineRecipeDisplay>, List<MachineRecipeDisplay>> shown = new LinkedHashMap<>();
    private long contentVersion = Long.MIN_VALUE;

    public MmcrJeiMobJars(IRecipeManager recipes) {
        this.recipes = recipes;
    }

    @SubscribeEvent
    public void afterClientTick(ClientTickEvent.Post event) {
        long version = RuntimeContentClientApplier.appliedContentVersion();
        if (version == contentVersion) return;
        contentVersion = version;

        // MMCR refreshes its own entries when applying a snapshot. Retire the JEI entries we supplied for the previous one.
        shown.forEach(recipes::hideRecipes);
        shown.clear();
        recipes.createRecipeCategoryLookup().includeHidden().get().forEach(category -> {
            var type = category.getRecipeType();
            if (type.getRecipeClass() == MachineRecipeDisplay.class) {
                recipes.getRecipeType(type.getUid(), MachineRecipeDisplay.class).ifPresent(this::updatePool);
            }
        });
    }

    private void updatePool(RecipeType<MachineRecipeDisplay> type) {
        var originals = new ArrayList<MachineRecipeDisplay>();
        var replacements = new ArrayList<MachineRecipeDisplay>();
        recipes.createRecipeLookup(type).get().forEach(original -> {
            var replacement = withJarSamples(original);
            if (replacement != original) {
                originals.add(original);
                replacements.add(replacement);
            }
        });
        if (replacements.isEmpty()) return;
        recipes.addRecipes(type, replacements);
        recipes.hideRecipes(type, originals);
        shown.put(type, replacements);
    }

    private static MachineRecipeDisplay withJarSamples(MachineRecipeDisplay display) {
        List<ItemInputDisplay> inputs = null;
        for (int index = 0; index < display.itemInputs().size(); index++) {
            var input = display.itemInputs().get(index);
            if (input.ingredient() == null || !(input.ingredient().getCustomIngredient() instanceof MobJarIngredient jar)) continue;
            if (input.baseStacks().stream().anyMatch(stack -> MobJarIngredient.entityType(stack) != null)) continue;

            // MMCR rebuilds item inputs from the base item, dropping the ingredient's data components.
            var samples = jar.getItems().map(stack -> stack.copyWithCount(input.count())).toList();
            if (inputs == null) inputs = new ArrayList<>(display.itemInputs());
            inputs.set(index, new ItemInputDisplay(input.ingredient(), samples, input.count(), input.consumeChance(),
                    input.components(), input.componentOps()));
        }
        if (inputs == null) return display;
        return new MachineRecipeDisplay(display.recipe(), display.recipeId(), display.recipePoolId(), display.durationTicks(),
                inputs, display.itemOutputs(), display.fluidInputs(), display.chemicalInputs(), display.fluidOutputs(),
                display.energyInputs(), display.energyOutputs(), display.outputs(), display.smartInterfaceInputs(),
                display.smartInterfaceOutputs(), display.smartInterfaceModifiers(), display.requiredHostIds());
    }
}
