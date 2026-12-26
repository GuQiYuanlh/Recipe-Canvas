package dev.recipecanvas.network;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import dev.recipecanvas.RecipeCanvasMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;

/** Stable terminal/command entry into the unified recipe and MMCR editor. */
public final class WorkbenchMenu {
    private WorkbenchMenu() {}

    private static final ResourceLocation MACHINES = RecipeCanvasMod.UI_ID.withPath("machines");
    public static boolean openMachines(ServerPlayer player) {
        return RecipeCanvasMod.isMmcrLoaded() && open(player, MACHINES);
    }
    public static void register(Dist dist) {
        if (dist == Dist.CLIENT) RecipeEditor.registerClientEvents();
        registerEditor(RecipeCanvasMod.UI_ID, false);
        if (RecipeCanvasMod.isMmcrLoaded()) registerEditor(MACHINES, true);
    }

    private static void registerEditor(ResourceLocation id, boolean openMachines) {
        PlayerUIMenuType.register(id, ignored -> player ->
                player.level().isClientSide ? RecipeEditor.createUI(openMachines) : new ModularUI(UI.empty()));
    }

    public static boolean open(ServerPlayer player) {
        return open(player, RecipeCanvasMod.UI_ID);
    }

    private static boolean open(ServerPlayer player, ResourceLocation id) {
        return player.hasPermissions(2) && PlayerUIMenuType.openUI(player, id);
    }
}
