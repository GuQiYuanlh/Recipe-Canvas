package dev.recipecanvas.recipe.data;
import net.minecraft.network.chat.Component;
public enum IngredientValueKind {
    ITEM("物品"), TAG("标签"), PREDICATE("组合条件");
    private final String name;
    IngredientValueKind(String label) { name=label; }
    public Component displayName() { return Component.literal(name); }
}
