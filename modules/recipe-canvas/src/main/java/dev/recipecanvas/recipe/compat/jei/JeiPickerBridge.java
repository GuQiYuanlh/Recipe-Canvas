package dev.recipecanvas.recipe.compat.jei;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import mezz.jei.api.ingredients.rendering.IIngredientRenderContext;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Loaded by the JEI plugin or after the JEI presence check. */
public final class JeiPickerBridge {
    private JeiPickerBridge() {}

    private static IJeiRuntime runtime;

    public static void setRuntime(IJeiRuntime value) { runtime = value; }
    public static IJeiRuntime getRuntime() { return runtime; }

    public static boolean ready() { return runtime != null; }

    public static boolean hasSearchFocus() {
        return runtime != null && runtime.getGuiRuntime().getIngredientListOverlay().hasKeyboardFocus();
    }

    public static boolean isRecipeScreen(net.minecraft.client.gui.screens.Screen screen) {
        return screen != null && runtime != null && screen == runtime.getGuiRuntime().getRecipesGui();
    }

    public static void showRecipes(ItemStack stack) {
        if (runtime == null || stack.isEmpty()) return;
        runtime.getGuiRuntime().getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory().createFocus(
                mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT, mezz.jei.api.constants.VanillaTypes.ITEM_STACK, stack));
    }

    public static String searchText() {
        return runtime == null ? "" : runtime.getGuiRuntime().getIngredientFilter().getFilterText();
    }

    public static void setSearchText(String query) {
        if (runtime != null && !query.equals(searchText())) runtime.getGuiRuntime().getIngredientFilter().setFilterText(query);
    }

    public static List<ItemStack> items(Predicate<ItemStack> valid) {
        return matches(mezz.jei.api.constants.VanillaTypes.ITEM_STACK, valid);
    }

    public static List<FluidStack> fluids() {
        return matches(mezz.jei.api.neoforge.NeoForgeTypes.FLUID_STACK, stack -> !stack.isEmpty());
    }

    public static boolean showChemicals(ModularUI ui, Consumer<ResourceLocation> selected) {
        for (var type : runtime.getIngredientManager().getRegisteredIngredientTypes()) {
            if (type.getIngredientClass().getName().equals("mekanism.api.chemical.ChemicalStack")) {
                showChemicals(ui, type, selected);
                return true;
            }
        }
        return false;
    }

    private static <T> void showChemicals(ModularUI ui, mezz.jei.api.ingredients.IIngredientType<T> type, Consumer<ResourceLocation> selected) {
        var manager = runtime.getIngredientManager();
        var helper = manager.getIngredientHelper(type);
        var renderer = manager.getIngredientRenderer(type);
        MaterialPicker.showJei(ui, Component.translatable("recipe_canvas.machine.pool.select_chemical").getString(),
                query -> matches(type, helper::isValidIngredient), null,
                value -> Component.literal(helper.getDisplayName(value)), helper::getResourceLocation,
                value -> ingredientIcon(renderer, value), value -> selected.accept(helper.getResourceLocation(value)));
    }

    private static <T> IGuiTexture ingredientIcon(mezz.jei.api.ingredients.IIngredientRenderer<T> renderer, T value) {
        return (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(x, y, 0);
                graphics.pose().scale((float) width / renderer.getWidth(), (float) height / renderer.getHeight(), 1);
                renderer.render(graphics, value, 0, 0, IIngredientRenderContext.ICON);
            } finally {
                graphics.pose().popPose();
            }
        };
    }

    public static IGuiTexture chemicalIcon(ResourceLocation id) {
        if (runtime != null) for (var type : runtime.getIngredientManager().getRegisteredIngredientTypes())
            if (type.getIngredientClass().getName().equals("mekanism.api.chemical.ChemicalStack")) return chemicalIcon(type, id);
        return com.lowdragmc.lowdraglib2.gui.texture.Icons.RESOURCE;
    }

    private static <T> IGuiTexture chemicalIcon(mezz.jei.api.ingredients.IIngredientType<T> type, ResourceLocation id) {
        var manager = runtime.getIngredientManager();
        var helper = manager.getIngredientHelper(type);
        for (var value : manager.getAllIngredients(type)) if (helper.getResourceLocation(value).equals(id)) return ingredientIcon(manager.getIngredientRenderer(type), value);
        return com.lowdragmc.lowdraglib2.gui.texture.Icons.RESOURCE;
    }

    private static <T> List<T> matches(mezz.jei.api.ingredients.IIngredientType<T> type, Predicate<T> valid) {
        return runtime == null ? List.of() : runtime.getGuiRuntime().getIngredientFilter().getFilteredIngredients(type).stream().filter(valid).toList();
    }
}
