package dev.recipecanvas.recipe.compat.omnisequence;
import net.minecraft.resources.ResourceLocation;
public final class OmniSequenceRecipeEditorTypes {
    private OmniSequenceRecipeEditorTypes() {}
    public static final String MOD_ID="molecularmanipulator";
    public static ResourceLocation id(String key){ return ResourceLocation.fromNamespaceAndPath(MOD_ID,key); }
}
