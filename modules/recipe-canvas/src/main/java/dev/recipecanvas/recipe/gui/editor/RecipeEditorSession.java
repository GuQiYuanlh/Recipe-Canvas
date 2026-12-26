package dev.recipecanvas.recipe.gui.editor;

import dev.recipecanvas.RecipeCanvasMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import java.io.File;

/** The last script belongs to the connection. Page and pending navigation belong to one editor. */
final class RecipeEditorSession {
    private static ClientPacketListener recipeScriptConnection;
    private static File sessionRecipeScript;
    private String section = "配方";

    String section() { return section; }

    boolean select(String title, Runnable leave) {
        if (!switch (title) {
            case "配方" -> true;
            case "研究" -> RecipeCanvasMod.isResearchLoaded();
            case "机器" -> RecipeCanvasMod.isMmcrLoaded();
            default -> false;
        }) return false;
        if (!title.equals(section)) {
            leave.run();
            section = title;
        }
        return true;
    }

    static void bind(File file) {
        recipeScriptConnection = file == null ? null : Minecraft.getInstance().getConnection();
        sessionRecipeScript = file;
    }

    static File current() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection == recipeScriptConnection ? sessionRecipeScript : null;
    }

    static void remember(RecipeProject project) {
        if (project == null || project.sourcePath == null || project.isDataSource()) return;
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        var file = project.sourcePath.toFile();
        if (project.isSingleEntry()) {
            if (current() != null) return;
            try {
                RecipeProjectType.TYPE.loadProjectFromFile(file);
            } catch (java.io.IOException | RuntimeException unsupportedScript) {
                return;
            }
        }
        bind(file);
    }

}
