package dev.recipecanvas.kubejs;

import dev.latvian.mods.kubejs.script.ConsoleJS;
import dev.recipecanvas.files.FileTransactions;
import dev.recipecanvas.files.WorkbenchRuntimeStatus;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;

/** Shared by the integrated server and the local recipe editor. */
public final class WorkbenchReload {
    public record Snapshot(String state, String message) {}

    private static volatile Snapshot snapshot = new Snapshot("idle", "");
    private static volatile long revision;
    private static long session;
    private static int activeReloads;
    private static String reloadFailure = "";

    private WorkbenchReload() {}

    public static Snapshot current() { return snapshot; }
    public static long version() { return revision; }

    public static void requireIdle() {
        if (current().state().equals("reloading")) {
            throw new IllegalStateException("请等待 KubeJS 与数据包重载结束后再保存");
        }
    }

    public static CompletableFuture<Void> reload(MinecraftServer server) {
        synchronized (FileTransactions.class) {
            if (current().state().equals("reloading")) {
                return CompletableFuture.failedFuture(new IllegalStateException("KubeJS 与数据包正在重载"));
            }
        }
        try {
            return server.reloadResources(List.copyOf(server.getPackRepository().getSelectedIds())).thenRun(() -> {
                String error = scriptError();
                if (!error.isEmpty()) throw new IllegalStateException(error);
            });
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    public static CompletableFuture<Void> trackReload(Supplier<CompletableFuture<Void>> reload) {
        long currentSession;
        synchronized (FileTransactions.class) {
            currentSession = session;
            if (activeReloads++ == 0) {
                reloadFailure = "";
                WorkbenchRuntimeStatus.reloading();
            }
            update("reloading", "");
        }
        try {
            return reload.get().whenComplete((unused, error) -> finishReload(currentSession, error));
        } catch (RuntimeException | Error error) {
            finishReload(currentSession, error);
            throw error;
        }
    }

    private static void finishReload(long currentSession, Throwable error) {
        synchronized (FileTransactions.class) {
            if (session != currentSession) return;
            if (error != null) reloadFailure = error.getMessage() == null || error.getMessage().isBlank() ? error.toString() : error.getMessage();
            if (--activeReloads != 0) return;
            if (reloadFailure.isEmpty()) reloadFailure = scriptError();
            update(reloadFailure.isEmpty() ? "ready" : "failed", reloadFailure);
            WorkbenchRuntimeStatus.finished(reloadFailure);
        }
    }

    static void scriptsStarting() {
        synchronized (FileTransactions.class) {
            if (!current().state().equals("reloading")) update("reloading", "");
        }
    }

    static void resourcesSynced() {
        synchronized (FileTransactions.class) {
            if (activeReloads == 0) {
                String error = scriptError();
                update(error.isEmpty() ? "ready" : "failed", error);
            }
        }
    }

    static void serverStopped() {
        synchronized (FileTransactions.class) {
            session++;
            activeReloads = 0;
            reloadFailure = "";
            WorkbenchRuntimeStatus.serverStopped();
            update("idle", "");
        }
    }

    private static String scriptError() {
        int errors = ConsoleJS.SERVER.errors.size();
        return errors == 0 ? "" : "KubeJS 服务端脚本错误（" + errors + "），请查看 KubeJS 日志";
    }

    private static void update(String state, String message) {
        snapshot = new Snapshot(state, message == null ? "" : message);
        revision++;
    }
}
