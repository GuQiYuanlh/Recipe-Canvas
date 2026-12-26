package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.Platform;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeScriptDocument;
import dev.recipecanvas.files.RecipeSource;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

record RecipeSaveTargets(ResourceLocation dataId, List<Path> worldRoots, String dataRestriction, String scriptRestriction) {
    static boolean needsData(ResourceLocation type) {
        var scripts = RecipeScriptDocument.recipeEvent(Minecraft.getInstance().getSingleplayerServer());
        return scripts == null || scripts.getRecipeFunction(RecipeEditorTypes.serializerId(type).toString()) == null;
    }

    static RecipeSaveTargets inspect(RecipeProject project) throws IOException {
        if (!RecipeProjectType.mayWriteScripts()) throw new IOException("文件写入仅限有权限的本地单人世界");
        if (project.isSingleEntry()) throw new IOException("来源配方应保存回原定义");
        var server = Minecraft.getInstance().getSingleplayerServer();
        var registry = Platform.getFrozenRegistry();
        var draft = RecipeProjectType.draft(project);
        var entries = project.getRecipeFile().getEntries();
        ResourceLocation dataId = null;
        String dataRestriction = "仅支持单条显式 ID 的配方定义";
        if (entries.size() == 1 && !entries.getFirst().isImplicitId() && entries.getFirst().getRecipeId() != null) {
            var id = entries.getFirst().getRecipeId();
            try {
                RecipeDocuments.prepareNewData(RecipeSource.dataTarget(RecipeSource.DATA, id), draft, registry);
                dataId = id;
                dataRestriction = "";
            } catch (IOException | RuntimeException invalid) {
                dataRestriction = Objects.toString(invalid.getMessage(), "原生 JSON 无法等值回读");
            }
        }
        String scriptRestriction = "";
        try {
            var script = RecipeDocuments.prepareNew(draft, project.implicitIds(), registry);
            RecipeDocuments.validateScriptChanges(script, server, registry);
        } catch (IOException | RuntimeException invalid) {
            scriptRestriction = Objects.toString(invalid.getMessage(), "脚本无法等值回读");
        }
        var roots = RecipeProjectType.worldDataRoots(FMLPaths.GAMEDIR.get().toAbsolutePath().normalize(), server);
        return new RecipeSaveTargets(dataId, roots, dataRestriction, scriptRestriction);
    }

}
