package dev.recipecanvas.recipe;

import com.lowdragmc.lowdraglib2.registry.ILDLRegister;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import java.util.function.Supplier;

public interface RecipeAdapter extends ILDLRegister<RecipeAdapter, Supplier<RecipeAdapter>> {
    String ID = "recipe_canvas:adapter";
    void registerEditorTypes();
    RecipeImportHandler importHandler();
    default boolean prefersSourceImport() { return false; }
    default void registerCategory(RecipeEditorCategory value) { RecipeEditorTypes.station(value); }
    default void registerEditorType(RecipeEditorType value) { RecipeEditorTypes.bind(value); }
}
