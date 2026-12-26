package dev.recipecanvas.client;

import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import java.util.*;

/** Index actual registered recipes, never synthesize a recipe from JEI's display ingredients. */
public final class NativeRecipeCatalog {
    private record Display(IRecipeCategory<?> category, boolean holder) {}
    private static final Map<ResourceLocation, Display> BY_ID = new HashMap<>();
    private static final Map<ResourceLocation, List<Display>> BY_SERIALIZER = new HashMap<>();
    private NativeRecipeCatalog() {}

    public static void refresh() {
        BY_ID.clear(); BY_SERIALIZER.clear();
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var runtime = dev.recipecanvas.recipe.compat.jei.JeiPickerBridge.getRuntime();
        var ids = new IdentityHashMap<Recipe<?>, ResourceLocation>();
        for (var holder : level.getRecipeManager().getRecipes()) ids.put(holder.value(), holder.id());
        if (runtime != null) {
            var manager = runtime.getRecipeManager();
            for (var category : manager.createRecipeCategoryLookup().includeHidden().get().toList()) {
                for (Object value : manager.createRecipeLookup(category.getRecipeType()).includeHidden().get().toList()) {
                    Recipe<?> recipe = value instanceof RecipeHolder<?> holder ? holder.value() : value instanceof Recipe<?> nativeRecipe ? nativeRecipe : null;
                    if (recipe == null) continue;
                    var serializer = serializer(recipe);
                    if (serializer == null) continue;
                    var display = new Display(category, value instanceof RecipeHolder<?>);
                    var displays = BY_SERIALIZER.computeIfAbsent(serializer, ignored -> new ArrayList<>());
                    if (!displays.contains(display)) displays.add(display);
                    var id = value instanceof RecipeHolder<?> holder ? holder.id() : ids.get(recipe);
                    if (id != null) BY_ID.putIfAbsent(id, display);
                }
            }
        }
    }

    private static ResourceLocation serializer(Recipe<?> recipe) {
        try { return BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()); }
        catch (RuntimeException dynamicDisplay) { return null; }
    }

    public static IRecipeLayoutDrawable<?> layout(ResourceLocation id, ResourceLocation serializer, Recipe<?> recipe) {
        var runtime = dev.recipecanvas.recipe.compat.jei.JeiPickerBridge.getRuntime();
        if (runtime == null) return null;
        refresh();
        var candidates = new ArrayList<Display>();
        if (BY_ID.containsKey(id)) candidates.add(BY_ID.get(id));
        for (var display : BY_SERIALIZER.getOrDefault(serializer, List.of())) if (!candidates.contains(display)) candidates.add(display);
        for (var display : candidates) {
            try {
                @SuppressWarnings("unchecked") var category = (IRecipeCategory<Object>) display.category();
                Object value = display.holder() ? new RecipeHolder<>(id, recipe) : recipe;
                var drawable = runtime.getRecipeManager().createRecipeLayoutDrawable(category, value,
                        runtime.getJeiHelpers().getFocusFactory().getEmptyFocusGroup()).orElse(null);
                if (drawable != null) { drawable.setPosition(0, 0); return drawable; }
            } catch (RuntimeException ignored) { /* A wrapper-only/dynamic JEI display is not an editable native recipe. */ }
        }
        return null;
    }
}
