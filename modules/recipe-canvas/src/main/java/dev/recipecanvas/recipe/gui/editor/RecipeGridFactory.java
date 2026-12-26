package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.AlignContent;

public final class RecipeGridFactory {
    private RecipeGridFactory() {}
    public interface GridCellFactory { UIElement cell(int slot,int row,int column); }
    public static UIElement borderedGrid(int w,int h,int scale, GridCellFactory widgets) {
        return borderedGrid(w,h,scale,true,null,widgets);
    }
    public static UIElement borderedGrid(int w,int h,int scale,boolean centered,UIElement[] rows,GridCellFactory widgets) {
        var matrix=RecipeEditorUi.column().layout(size->size.flexShrink(0));
        if (centered) matrix.layout(size->size.alignItems(AlignItems.CENTER));
        for(int y=0;y<h;y++) {
            int row=y;
            var strip=borderedRow(w,scale,x->widgets.cell(row*w+x,row,x));
            if(rows!=null) rows[y]=strip;
            matrix.addChild(strip);
        }
        return matrix;
    }
    public static UIElement borderedRow(int width,int scale,java.util.function.IntFunction<UIElement> widgets) {
        var strip=RecipeEditorUi.row().layout(box->box.flexShrink(0));
        for(int x=0;x<width;x++) strip.addChild(slotCell(widgets.apply(x),scale));
        return strip;
    }
    public static UIElement slotCell(UIElement widget,int scale) {
        var square=new UIElement().layout(box->box.width(scale).height(scale).flexShrink(0)
                .alignItems(AlignItems.CENTER).justifyContent(AlignContent.CENTER));
        if(widget!=null) square.addChild(widget);
        return square;
    }
}
