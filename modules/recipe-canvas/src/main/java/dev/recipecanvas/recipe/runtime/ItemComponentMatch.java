package dev.recipecanvas.recipe.runtime;

import dev.recipecanvas.recipe.RecipeRuntime;
import dev.recipecanvas.recipe.compat.ars_nouveau.MobJarIngredient;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;

/** Component constraints inferred from an item chosen in a recipe editor. */
public record ItemComponentMatch(ItemStack sample, DataComponentMap requiredComponents) {
    private static final ResourceLocation MODEL = ResourceLocation.parse("hostilenetworks:data_model");
    private static final ResourceLocation TRAINING = ResourceLocation.parse("hostilenetworks:data");
    private static final ResourceLocation ITERATIONS = ResourceLocation.parse("hostilenetworks:iterations");

    public static ItemComponentMatch fromStack(ItemStack stack) {
        var types = BuiltInRegistries.DATA_COMPONENT_TYPE;
        var model = types.get(MODEL);
        var training = types.get(TRAINING);
        boolean trainedModel = MODEL.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                && model != null && training != null && stack.has(model) && stack.has(training);
        var sample = stack.copyWithCount(1);
        var patch = stack.getComponentsPatch();
        if (trainedModel) {
            var iterations = types.get(ITERATIONS);
            patch = patch.forget(type -> type == iterations);
            sample = new ItemStack(stack.getItem());
            sample.applyComponents(patch);
        }
        var required = patch.split().added();
        if (trainedModel) {
            // Match model and training even when either value came from the item's defaults.
            required = DataComponentMap.builder().addAll(required)
                    .addAll(sample.getComponents().filter(type -> type == model || type == training)).build();
        }
        return new ItemComponentMatch(sample, required);
    }

    public boolean hasRemovedComponents() {
        return !sample.getComponentsPatch().split().removed().isEmpty();
    }

    public Ingredient ingredient() {
        var mobJar = mobJarIngredient(sample);
        if (mobJar != null) return mobJar;
        if (hasRemovedComponents()) return new ComponentStackIngredient(sample).toVanilla();
        return requiredComponents.isEmpty() ? Ingredient.of(sample.getItem())
                : DataComponentIngredient.of(false, requiredComponents, sample.getItem());
    }

    public static Ingredient mobJarIngredient(ItemStack stack) {
        if (!RecipeRuntime.isModLoaded("ars_nouveau")) return null;
        var jar = MobJarIngredient.fromStack(stack);
        return jar == null ? null : jar.toVanilla();
    }

    public Ingredient exactIngredient() {
        if (hasRemovedComponents()) return new ComponentStackIngredient(sample).toVanilla();
        return DataComponentIngredient.of(true, sample);
    }
}
