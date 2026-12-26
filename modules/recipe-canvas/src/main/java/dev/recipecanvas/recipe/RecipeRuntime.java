package dev.recipecanvas.recipe;

import com.lowdragmc.lowdraglib2.registry.AutoRegistry;
import dev.recipecanvas.RecipeCanvasMod;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.runtime.ComponentStackIngredient;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

public final class RecipeRuntime {
    private RecipeRuntime() {}
    public static final String MOD_ID = RecipeCanvasMod.ID;
    public static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    public static boolean isModLoaded(String key) { return ModList.get().isLoaded(key); }
    public static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,name); }

    public static void register(IEventBus bus) {
        DraftFields.install();
        dev.recipecanvas.recipe.runtime.GridRecipe.SERIALIZERS.register(bus);
        ComponentStackIngredient.install(bus);
        dev.recipecanvas.recipe.runtime.ToolCondition.TYPES.register(bus);
        dev.recipecanvas.recipe.runtime.WorkstationRecipe.install(bus);
        if (isModLoaded("ars_nouveau")) dev.recipecanvas.recipe.compat.ars_nouveau.MobJarIngredient.register(bus);
        RecipeEditorTypes.initialize();
        var adapters = AutoRegistry.LDLibRegister.create(ResourceLocation.parse(RecipeAdapter.ID),
                RecipeAdapter.class, AutoRegistry::noArgsCreator);
        for (var factory : adapters) {
            var adapter = factory.value().get();
            adapter.registerEditorTypes();
            RecipeImporter.add(adapter.importHandler(), adapter.prefersSourceImport());
        }
        RecipeEditorTypes.complete();
    }
}
