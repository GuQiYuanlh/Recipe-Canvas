package dev.recipecanvas.recipe.runtime;
import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;
public final class RecipeAssetPaths {
    private RecipeAssetPaths() {}
    public static final String RECIPE_SUFFIX = ".js";
    public static final String RECIPE_ROOT = "kubejs/server_scripts";
    public static Path recipeDirectory() { return FMLPaths.GAMEDIR.get().resolve(RECIPE_ROOT); }
}
