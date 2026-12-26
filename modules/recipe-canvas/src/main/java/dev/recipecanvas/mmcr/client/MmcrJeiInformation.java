package dev.recipecanvas.mmcr.client;

import cn.howxu.mmcr.compat.jei.MachineRecipeDisplay;
import com.google.gson.JsonObject;
import dev.recipecanvas.recipe.RecipeRuntime;
import dev.recipecanvas.mmcr.design.MmcrRecipeInformation;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.IButtonState;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory;
import mezz.jei.api.registration.IAdvancedRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** A recipe's side tooltip stays available when MMCR's inline text runs out of space. */
public final class MmcrJeiInformation {
    private MmcrJeiInformation() {}

    public static void register(IAdvancedRegistration registration) {
        var root = Minecraft.getInstance().gameDirectory.toPath();
        var notices = readRecipeInformation(root.resolve(MmcrRecipeInformation.PATH));
        if (notices.isEmpty()) return;
        var icon = registration.getJeiHelpers().getGuiHelper().createDrawableItemLike(Items.PAPER);
        registration.addRecipeButtonFactory(new IRecipeButtonControllerFactory() {
            @Override
            public <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout) {
                if (!(layout.getRecipe() instanceof MachineRecipeDisplay recipe)) return null;
                var information = new ArrayList<Component>();
                appendNotices(information, notices.getAsJsonObject("recipes"), recipe.recipeId().toString());
                appendNotices(information, notices.getAsJsonObject("pools"), recipe.recipePoolId().toString());
                if (information.isEmpty()) return null;
                return new IIconButtonController() {
                    @Override public void initState(IButtonState state) { state.setIcon(icon); }
                    @Override public boolean onPress(IJeiUserInput input) { return false; }
                    @Override public void getTooltips(ITooltipBuilder tooltip) {
                        tooltip.add(Component.translatable("recipe_canvas.machine.jei.recipe_information"));
                        tooltip.addAll(information);
                    }
                };
            }
        });
    }

    private static void appendNotices(List<Component> output, JsonObject notices, String id) {
        if (notices == null || !notices.has(id)) return;
        for (var line : notices.getAsJsonArray(id)) output.add(Component.literal(line.getAsString()));
    }

    private static JsonObject readRecipeInformation(Path source) {
        try {
            return Files.isRegularFile(source) ? MmcrRecipeInformation.read(read(source)) : new JsonObject();
        } catch (RuntimeException | IOException error) {
            RecipeRuntime.LOGGER.warn("Unable to read MMCR recipe information from {}", source, error);
            return new JsonObject();
        }
    }

    private static String read(Path source) throws IOException {
        try (var stream = Files.newInputStream(source)) {
            byte[] data = stream.readNBytes(1_000_001);
            if (data.length > 1_000_000) throw new IOException("MMCR presentation source exceeds size limit");
            return new String(data, java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
