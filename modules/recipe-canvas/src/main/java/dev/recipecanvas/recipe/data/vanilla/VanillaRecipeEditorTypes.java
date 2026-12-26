package dev.recipecanvas.recipe.data.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.gui.canvas.vanilla.*;
import net.minecraft.resources.ResourceLocation;
public final class VanillaRecipeEditorTypes {
    private VanillaRecipeEditorTypes() {}
    public static final ResourceLocation CRAFTING_TABLE=RecipeEditorTypes.CRAFTING_TABLE,
        SMITHING_TABLE=RecipeEditorTypes.SMITHING_TABLE, CRAFTING_SHAPED=RecipeEditorTypes.CRAFTING_SHAPED,
        CRAFTING_SHAPELESS=RecipeEditorTypes.CRAFTING_SHAPELESS, SMITHING_TRANSFORM=ResourceLocation.withDefaultNamespace("smithing_transform");
    public static final ResourceLocation SMITHING_TRIM=ResourceLocation.withDefaultNamespace("smithing_trim");
    public static void install() {
        RecipeEditorTypes.station(RecipeEditorCategory.of(CRAFTING_TABLE,"工作台","minecraft",CRAFTING_SHAPED));
        RecipeEditorTypes.station(RecipeEditorCategory.of(SMITHING_TABLE,"锻造台","minecraft",SMITHING_TRANSFORM));
        RecipeEditorTypes.bind(RecipeEditorType.of(CRAFTING_SHAPED,CRAFTING_TABLE,"有序合成",ShapedCraftingRecipeData.class,ShapedCraftingCanvas.class));
        RecipeEditorTypes.bind(RecipeEditorType.of(CRAFTING_SHAPELESS,CRAFTING_TABLE,"无序合成",ShapelessCraftingRecipeData.class,ShapelessCraftingCanvas.class));
        RecipeEditorTypes.bind(RecipeEditorType.of(SMITHING_TRANSFORM,SMITHING_TABLE,"锻造升级",SmithingTransformRecipeData.class,SmithingTransformCanvas.class));
        RecipeEditorTypes.bind(RecipeEditorType.of(ResourceLocation.withDefaultNamespace("smithing_trim"),SMITHING_TABLE,"盔甲纹饰",SmithingTrimRecipeData.class,SmithingTrimCanvas.class));
    }
}
