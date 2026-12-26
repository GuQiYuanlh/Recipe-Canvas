package dev.recipecanvas.recipe.runtime.importer;
import java.util.List;
import dev.recipecanvas.recipe.data.RecipeEntry;
import net.minecraft.network.chat.Component;
public record RecipeImportResult(List<RecipeEntry> entries, Component message) {
    public boolean successful() { return !entries.isEmpty(); }
    public RecipeEntry entry() { return successful() ? entries.getFirst() : null; }
    public static RecipeImportResult success(RecipeEntry single,Component info) { return new RecipeImportResult(List.of(single), info); }
    public static RecipeImportResult failure(Component reason) { return new RecipeImportResult(List.of(),reason); }
}
