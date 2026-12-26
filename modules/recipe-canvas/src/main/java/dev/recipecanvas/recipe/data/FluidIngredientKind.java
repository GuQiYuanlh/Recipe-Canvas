package dev.recipecanvas.recipe.data;
public enum FluidIngredientKind {
    FLUID,TAG;
    public net.minecraft.network.chat.Component displayName() {
        return net.minecraft.network.chat.Component.literal(this==FLUID?"流体":"流体标签");
    }
}
