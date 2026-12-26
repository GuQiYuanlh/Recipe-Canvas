package dev.recipecanvas.recipe.gui.editor;

import com.atir.molecularmanipulator.research.MachineResearchGate;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeSource;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletionException;
import com.lowdragmc.lowdraglib2.Platform;

final class RecipeResearchChecks {
    static List<String> inspect(RecipeProject project, RecipeDocuments.Prepared prepared, MinecraftServer server,
                                List<Path> roots, List<RecipeSource> snapshots) throws IOException {
        var warnings = new ArrayList<String>();
        var nodes = new ArrayList<ResearchGraph.Node>();
        var previous = prepared.previous().getAsJsonArray("entries");
        var written = prepared.written().getAsJsonArray("entries");
        var removed = new HashSet<String>();
        var originals = new HashMap<String, com.google.gson.JsonObject>();
        if (previous != null) for (var row : previous) {
            var before = row.getAsJsonObject();
            if (before.has("recipe") && before.has("id")) originals.put(before.get("id").getAsString(), before);
        }
        removed.addAll(originals.keySet());
        var local = new HashSet<String>();
        var unchanged = new HashSet<String>();
        for (var row : written) {
            var after = row.getAsJsonObject();
            if (after.has("recipe") && after.has("id")) {
                String id = after.get("id").getAsString();
                local.add(id);
                if (after.equals(originals.get(id))) unchanged.add(id);
            }
        }
        removed.removeAll(local);
        for (var entry : project.getRecipeFile().getEntries()) {
            if (entry.isImplicitId() || entry.getOperation() == RecipeOperation.REMOVE || entry.isRaw()) continue;
            String id = entry.getRecipeId().toString();
            if (unchanged.contains(id)) continue;
            try {
                var node = entry.model().research();
                if (node != null) nodes.add(node);
            } catch (RuntimeException failure) {
                warnings.add(id + " 字段描述不可用，未完成依赖核对：" + failure.getMessage());
            }
        }
        if (nodes.isEmpty() && removed.isEmpty()) return List.copyOf(warnings);
        var editor = project.getEditor();
        RecipeDocuments.SourceCatalog catalog;
        if (editor != null && editor.recipeCatalogReady && editor.recipeScanError == null) {
            var indexed = new HashMap<Path, RecipeSource>();
            editor.recipeSources.forEach(source -> indexed.put(source.path(), source));
            var sources = snapshots != null ? snapshots : RecipeSource.scan(FMLPaths.GAMEDIR.get(), roots, indexed);
            boolean sameSources = sources.size() == indexed.size()
                    && sources.stream().allMatch(source -> source.equals(indexed.get(source.path())));
            catalog = sameSources ? editor.recipeCatalog : RecipeDocuments.catalogSources(sources, Platform.getFrozenRegistry());
        } else {
            var sources = snapshots != null ? snapshots : RecipeSource.scan(FMLPaths.GAMEDIR.get(), roots);
            catalog = RecipeDocuments.catalogSources(sources, Platform.getFrozenRegistry());
        }
        var nativeNodes = new ArrayList<ResearchGraph.Node>();
        includeNativeResearch(server, nodes, removed, nativeNodes);
        var fabrication = OmniSequenceGeneratedResearch.fabrication(server).keySet();
        var issues = catalog.inspectResearch(nodes, removed, target -> {
            var id = ResourceLocation.tryParse(target);
            return local.contains(target) || id != null && (fabrication.contains(id) || server.getRecipeManager().byKey(id).isPresent());
        }, nativeNodes);
        for (var issue : issues) {
            if (issue.problem() == ResearchGraph.Problem.CYCLE) throw new IOException(issue.message());
            warnings.add(issue.message());
        }
        return List.copyOf(warnings);
    }

    private static void includeNativeResearch(MinecraftServer server, List<ResearchGraph.Node> drafts, HashSet<String> removed,
                                              List<ResearchGraph.Node> runtime) throws IOException {
        runtime.addAll(RecipeResearchCatalog.runtimeGraph(server.overworld()));
        boolean needsGenerated = drafts.stream().anyMatch(node -> node.key().family().equals(RecipeResearchCatalog.MATTER_FAMILY)
                && (node.key().id().startsWith("<import:") || node.unlocks().stream().anyMatch(target ->
                        target.startsWith(RecipeResearchCatalog.MATTER_FAMILY + ":fabrication/import/machine/"))
                    || node.prerequisites().keySet().stream().anyMatch(target -> {
                    var id = ResourceLocation.tryParse(target);
                    return id != null && MachineResearchGate.isMachineResearch(id);
                })));
        if (!needsGenerated) needsGenerated = removed.stream().anyMatch(target -> {
            var id = ResourceLocation.tryParse(target);
            return id != null && server.getRecipeManager().byKey(id).map(holder ->
                    holder.value() instanceof com.atir.molecularmanipulator.crafting.MatterMachineImportRecipe).orElse(false);
        });
        var generated = OmniSequenceGeneratedResearch.available(server);
        if (needsGenerated && generated.isEmpty()) {
            var read = OmniSequenceGeneratedResearch.request(server);
            if (!read.isDone()) throw new IOException("正在读取联动研究，请稍后重新预览");
            try {
                generated = read.join();
            } catch (CompletionException failure) {
                throw new IOException("无法核对联动研究：" + failure.getCause().getMessage(), failure);
            }
        }
        for (var node : generated) {
            String generatedId = node.id().toString();
            var effective = node.graph();
            runtime.removeIf(value -> value.key().equals(effective.key()));
            runtime.add(effective);
            if (node.ambiguous() || node.declarationId() == null) continue;
            if (removed.contains(node.declarationId().toString())) removed.add(generatedId);
            var declaration = node.declaredLinks().key();
            for (int index = 0; index < drafts.size(); index++) {
                var draft = drafts.get(index);
                if (draft.key().equals(declaration)) drafts.set(index, node.project(draft));
            }
        }
    }
}
