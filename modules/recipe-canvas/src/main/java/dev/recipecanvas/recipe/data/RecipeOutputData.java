package dev.recipecanvas.recipe.data;

import net.minecraft.world.item.ItemStack;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;

public final class RecipeOutputData implements com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
    @Persisted private ItemStack product=ItemStack.EMPTY;
    @Persisted private float probability=1;
    public static RecipeOutputData of() { return new RecipeOutputData(); }
    public static RecipeOutputData empty() { return of(); }
    public static RecipeOutputData of(ItemStack stack) { return of().setItem(stack); }
    public static RecipeOutputData of(ItemStack stack,float factor) { return of(stack).setChance(factor); }
    public boolean isEmpty() { return product.isEmpty(); }
    public ItemStack getItem() { return product; }
    public RecipeOutputData setItem(ItemStack item) { product=item.copy(); return this; }
    public float getChance() { return probability; }
    public RecipeOutputData setChance(float value) { probability=value; return this; }
    public RecipeOutputData copy() { return of(product,probability); }
}
