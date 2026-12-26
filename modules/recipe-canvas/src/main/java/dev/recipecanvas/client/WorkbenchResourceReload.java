package dev.recipecanvas.client;

import dev.recipecanvas.files.WorkbenchRuntimeStatus;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class WorkbenchResourceReload implements PreparableReloadListener {
    public static void register(IEventBus bus) {
        bus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(new WorkbenchResourceReload()));
    }

    @Override public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager resources,
                                                     ProfilerFiller preparation, ProfilerFiller application,
                                                     Executor background, Executor game) {
        return barrier.wait(WorkbenchRuntimeStatus.current()).thenAcceptAsync(WorkbenchRuntimeStatus::resourcesApplied, game);
    }
}
