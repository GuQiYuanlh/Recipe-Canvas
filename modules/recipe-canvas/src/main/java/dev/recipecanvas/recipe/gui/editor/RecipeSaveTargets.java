package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.Platform;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeScriptDocument;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;

final class RecipeSaveTargets {
    private RecipeSaveTargets() {}

    static boolean needsData(ResourceLocation type) {
        var scripts = RecipeScriptDocument.recipeEvent(Minecraft.getInstance().getSingleplayerServer());
        return scripts == null || scripts.getRecipeFunction(RecipeEditorTypes.serializerId(type).toString()) == null;
    }

    static void validateScript(RecipeProject project) throws IOException {
        if (!RecipeProjectType.mayWriteScripts()) throw new IOException("文件写入仅限有权限的本地单人世界");
        if (project.isSingleEntry()) throw new IOException("来源配方应保存回原定义");
        var server = Minecraft.getInstance().getSingleplayerServer();
        var registry = Platform.getFrozenRegistry();
        var draft = RecipeProjectType.draft(project);
        var script = RecipeDocuments.prepareNew(draft, project.implicitIds(), registry);
        RecipeDocuments.validateScriptChanges(script, server, registry);
    }
}
