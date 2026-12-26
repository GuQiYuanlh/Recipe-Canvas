package dev.recipecanvas.recipe.runtime.importer;
import net.minecraft.network.chat.Component;
public final class RecipeImportException extends Exception {
    private final Component issue;
    public RecipeImportException(String message,Object... values) {
        this(Component.translatableWithFallback(message,"材料无法在工作台中表示",values));
    }
    public RecipeImportException(Component text) { super(text.getString()); issue=text; }
    public Component component() { return issue; }
}
