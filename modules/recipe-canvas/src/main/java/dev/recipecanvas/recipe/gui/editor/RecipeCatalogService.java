package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.Platform;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeSource;
import dev.recipecanvas.kubejs.WorkbenchReload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

final class RecipeCatalogService {
    record Result(List<RecipeSource> sources, RecipeDocuments.SourceCatalog catalog, String warning) {}
    private record FileIndex(RecipeSource source, RecipeDocuments.SourceCatalog catalog) {}
    private ClientPacketListener connection;
    private long version = -1;
    private volatile long generation;
    private Map<Path, FileIndex> files = Map.of();
    private CompletableFuture<Result> pending;

    void clear() {
        generation++;
        connection = null;
        files = Map.of();
        version = -1;
        pending = null;
    }

    boolean current(CompletableFuture<Result> request) { return pending == request; }
    boolean outdated() { return version != WorkbenchReload.version(); }

    CompletableFuture<Result> scan(Minecraft client, boolean reuse) {
        if (connection != client.getConnection() || outdated()) {
            clear();
            connection = client.getConnection();
            version = WorkbenchReload.version();
        }
        if (reuse && pending != null && !pending.isDone()) return pending;
        var cached = reuse && pending != null && !pending.isCompletedExceptionally() ? pending.getNow(null) : null;
        long request = ++generation;
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var roots = RecipeProjectType.worldDataRoots(game, client.getSingleplayerServer());
        var previous = new LinkedHashMap<Path, RecipeSource>();
        files.forEach((path, file) -> previous.put(path, file.source()));
        var earlier = pending == null ? CompletableFuture.completedFuture(null) : pending;
        pending = earlier.handleAsync((ignored, error) -> {
            if (request != generation || outdated()) throw new CancellationException();
            try {
                return RecipeSource.scan(game, roots, previous);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }, Thread::startVirtualThread).thenApplyAsync(sources -> {
            if (request != generation || connection != client.getConnection() || outdated()) throw new CancellationException();
            if (cached != null && cached.warning() == null && cached.sources().equals(sources)) return cached;
            return index(sources);
        }, client).thenApplyAsync(result -> {
            if (request != generation || outdated()) throw new CancellationException();
            if (result == cached) return result;
            try {
                result.catalog().writeDiagnostics(game);
                return result;
            } catch (IOException | RuntimeException failure) {
                return new Result(result.sources(), result.catalog(), "无法保存配方诊断 · " + failure.getMessage());
            }
        }, Thread::startVirtualThread);
        return pending;
    }

    private Result index(List<RecipeSource> sources) {
        var registry = Platform.getFrozenRegistry();
        var next = new LinkedHashMap<Path, FileIndex>();
        var entries = new LinkedHashMap<Path, List<RecipeDocuments.CatalogEntry>>();
        var problems = new ArrayList<String>();
        for (var source : sources) {
            var file = files.get(source.path());
            if (file == null || file.source() != source)
                file = new FileIndex(source, RecipeDocuments.catalogSources(List.of(source), registry));
            next.put(source.path(), file);
            entries.putAll(file.catalog().entries());
            problems.addAll(file.catalog().problems());
        }
        files = next;
        return new Result(sources, new RecipeDocuments.SourceCatalog(entries, problems, sources), null);
    }
}
