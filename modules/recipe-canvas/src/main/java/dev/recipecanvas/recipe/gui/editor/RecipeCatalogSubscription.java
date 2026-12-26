package dev.recipecanvas.recipe.gui.editor;

import net.minecraft.client.Minecraft;

import java.util.concurrent.CompletableFuture;

/** One editor session can await one navigation action while sharing the connection's file index. */
final class RecipeCatalogSubscription {
    private final RecipeCatalogService service;
    private final RecipeEditor editor;
    private CompletableFuture<RecipeCatalogService.Result> subscribed;
    private Runnable onReady;

    RecipeCatalogSubscription(RecipeCatalogService service, RecipeEditor editor) {
        this.service = service;
        this.editor = editor;
    }

    void afterScan(RecipeProject draft, Runnable action) {
        draft.finishInput();
        long revision = draft.revision();
        var path = draft.sourcePath;
        var hash = draft.sourceHash;
        int index = draft.sourceEntryIndex;
        onReady = () -> {
            if (editor.activeDialog() != null || !editor.ownsNavigation(draft)
                    || index != draft.sourceEntryIndex || !java.util.Objects.equals(path, draft.sourcePath)
                    || !java.util.Objects.equals(hash, draft.sourceHash)) return;
            draft.finishInput();
            if (draft.revision() == revision) action.run();
        };
    }

    void cancelNavigation() {
        onReady = null;
    }

    void scan(boolean reuse) {
        var client = Minecraft.getInstance();
        var connection = client.getConnection();
        if (connection == null) return;
        var scan = service.scan(client, reuse);
        if (scan == subscribed) return;
        editor.recipeCatalogReady = false;
        subscribed = scan;
        scan.whenComplete((result, error) -> client.execute(() -> {
            if (scan != subscribed) return;
            subscribed = null;
            if (connection != client.getConnection() || !service.current(scan)) {
                cancelNavigation();
                return;
            }
            if (service.outdated()) {
                scan(true);
                return;
            }
            var action = onReady;
            onReady = null;
            editor.acceptRecipeScan(result, error);
            if (action == null || RecipeEditor.current(client.screen) != editor) return;
            if (error != null) editor.notifyStatus(editor.recipeScanError, true);
            else action.run();
        }));
    }
}
