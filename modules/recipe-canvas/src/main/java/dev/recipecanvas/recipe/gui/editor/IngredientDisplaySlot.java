package dev.recipecanvas.recipe.gui.editor;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import net.minecraft.world.item.ItemStack;
public class IngredientDisplaySlot extends com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot {
    private RecipeIngredient value=RecipeIngredient.empty();
    private ItemStack[] examples={};
    private int age;
    public RecipeIngredient getIngredient() { return value; }
    public void setIngredient(RecipeIngredient next) {
        value=next.copy();
        setTagDisplayStacks(next.getDisplayStacks());
    }
    public void setTagDisplayStacks(ItemStack[] variants) {
        age=0;
        examples=variants;
        setItem(variants.length==0 ? ItemStack.EMPTY : variants[0].copy(),false);
    }
    public void clearTagDisplayStacks() { examples=new ItemStack[0]; }
    @Override public void screenTick() {
        super.screenTick();
        if (examples.length>1 && ++age%20==0) setItem(examples[(age/20)%examples.length].copy(),false);
    }
}
