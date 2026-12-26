package dev.recipecanvas.recipe.gui.canvas.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.*;
import dev.recipecanvas.recipe.gui.editor.*;
import dev.recipecanvas.recipe.gui.canvas.*;
import dev.recipecanvas.recipe.gui.views.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.List;
import net.minecraft.network.chat.Component;
public final class BasicRecipeCanvasFactory {
    private BasicRecipeCanvasFactory() {}
    public static UIElement createCraftingCanvas(UIElement inputs,UIElement product) {
        return RecipeEditorUi.row().layout(box->box.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).gapAll(10).paddingAll(6))
                .addChildren(inputs,RecipeEditorUi.label(Component.literal("→")).layout(size->size.width(12).flexShrink(0)),product);
    }
    public static UIElement createSmithingCanvas(UIElement template,UIElement base,UIElement addition,UIElement product) {
        return createCraftingCanvas(RecipeEditorUi.row().layout(box->box.gapAll(6)).addChildren(template,base,addition),product);
    }
}
