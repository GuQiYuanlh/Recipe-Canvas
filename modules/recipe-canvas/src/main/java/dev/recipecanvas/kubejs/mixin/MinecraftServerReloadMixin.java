package dev.recipecanvas.kubejs.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.recipecanvas.kubejs.WorkbenchReload;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerReloadMixin {
    @WrapMethod(method = "reloadResources")
    private CompletableFuture<Void> workbench$trackReload(Collection<String> packs,
                                                        Operation<CompletableFuture<Void>> original) {
        return WorkbenchReload.trackReload(() -> original.call(packs));
    }
}
