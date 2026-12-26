package dev.recipecanvas.recipe.gui.canvas;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import dev.vfyjxf.taffy.style.*;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import net.minecraft.network.chat.Component;

public final class StationLayout {
    private StationLayout() {}
    public static UIElement panel(String name,int w,int h) {
        return new UIElement().setId(name).layout(box->box.width(w).height(h).flexShrink(0));
    }
    public static UIElement centered(UIElement body) {
        return RecipeEditorUi.column().layout(shape->shape.alignItems(AlignItems.CENTER).justifyContent(AlignContent.CENTER)
            .flexShrink(0)).addChild(body);
    }
    public static UIElement at(UIElement content,int x,int y,int width,int height) {
        return content.layout(box->box.positionType(TaffyPosition.ABSOLUTE).top(y).left(x).height(height).width(width));
    }
    public static UIElement slot(UIElement content,String name,int x,int y) {
        return at(content.setId(name),x,y,18,18);
    }
    public static UIElement standardSlot(ItemSlot content,String name,int x,int y) { return slot(content,name,x,y); }
    public static UIElement arrow(int x,int y) { return label(Component.literal(" →"),x,y+2,23); }
    public static Label label(Component value,int x,int y,int width) {
        var name=RecipeEditorUi.label(value);
        at(name,x,y,width,14);
        return name;
    }
}
