package dev.recipecanvas.kubejs;

import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.ScriptManager;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

public final class WorkbenchKubePlugin implements KubeJSPlugin {
    private static volatile java.util.Map<net.minecraft.resources.ResourceLocation, String> originalProducts = java.util.Map.of();

    public static String originalProduct(net.minecraft.resources.ResourceLocation id) {
        return originalProducts.getOrDefault(id, "");
    }

    @Override
    public void beforeRecipeLoading(dev.latvian.mods.kubejs.recipe.RecipesKubeEvent event,
            dev.latvian.mods.kubejs.core.RecipeManagerKJS manager,
            java.util.Map<net.minecraft.resources.ResourceLocation, com.google.gson.JsonElement> recipes) {
        var products = new java.util.HashMap<net.minecraft.resources.ResourceLocation, String>();
        recipes.forEach((id, recipe) -> {
            String product = dev.recipecanvas.files.RecipeSource.productFromJson(recipe);
            if (!product.isEmpty()) products.put(id, product);
        });
        originalProducts = java.util.Map.copyOf(products);
    }
    @Override
    public void init() {
        NeoForge.EVENT_BUS.addListener(WorkbenchKubePlugin::onDataPackSync);
        NeoForge.EVENT_BUS.addListener(WorkbenchKubePlugin::onServerStarted);
        NeoForge.EVENT_BUS.addListener(WorkbenchKubePlugin::onServerStopped);
    }

    @Override
    public void beforeScriptsLoaded(ScriptManager manager) {
        if (manager.scriptType.isServer()) WorkbenchReload.scriptsStarting();
    }

    private static void onDataPackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) WorkbenchReload.resourcesSynced();
    }

    private static void onServerStarted(ServerStartedEvent event) {
        WorkbenchReload.resourcesSynced();
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        originalProducts = java.util.Map.of();
        WorkbenchReload.serverStopped();
    }
}
