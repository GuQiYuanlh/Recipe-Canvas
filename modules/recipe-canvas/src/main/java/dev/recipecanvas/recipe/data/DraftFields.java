package dev.recipecanvas.recipe.data;

import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import java.util.function.Supplier;

public final class DraftFields {
    private DraftFields() {}
    public static void install() {
        field(RecipeIngredient.class, RecipeIngredient::empty);
        field(RecipeOutputData.class, RecipeOutputData::empty);
        field(FluidIngredientData.class, FluidIngredientData::empty);
        field(dev.recipecanvas.recipe.data.vanilla.ShapedKeyEntry.class, dev.recipecanvas.recipe.data.vanilla.ShapedKeyEntry::new);
        field(dev.recipecanvas.recipe.data.vanilla.CraftingRemainderRule.class, dev.recipecanvas.recipe.data.vanilla.CraftingRemainderRule::new);
    }
    private static <T> void field(Class<T> model, Supplier<T> empty) {
        var coding = CustomDirectAccessor.builder(model);
        coding.streamCodec(PersistedParser.createStreamCodec(empty));
        coding.codec(PersistedParser.createCodec(empty));
        AccessorRegistries.registerAccessor(coding.codecMark().build(), 0);
    }
}
