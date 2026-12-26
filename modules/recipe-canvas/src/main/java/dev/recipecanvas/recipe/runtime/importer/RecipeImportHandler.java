package dev.recipecanvas.recipe.runtime.importer;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.RecipeHolder;
public interface RecipeImportHandler {
    boolean canImport(RecipeHolder<?> candidate);
    RecipeImportResult tryImport(RecipeHolder<?> candidate, HolderLookup.Provider lookups) throws RecipeImportException;
}
