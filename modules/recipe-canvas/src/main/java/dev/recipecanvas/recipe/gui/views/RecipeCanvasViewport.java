package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;

public final class RecipeCanvasViewport extends ScrollerView {
    private final UIElement content;
    private boolean reset;
    private int w,h;
    public RecipeCanvasViewport(UIElement sheet) {
        content=sheet;
        setId("workbench_canvas_viewport");
        layout(shape->shape.flex(1).heightPercent(100).minWidth(0).minHeight(0));
        addScrollViewChild(sheet);
        requestReflow();
    }
    public void requestReflow() { reset=true; }
    @Override public void screenTick() {
        super.screenTick();
        int width=(int)viewPort.getSizeWidth(), height=(int)viewPort.getSizeHeight();
        if(width<1 || height<1 || !reset && w==width && h==height) return;
        w=width; h=height;
        content.layout(shape->shape.minWidth(Math.max(0,width-8)).minHeight(Math.max(0,height-8)));
        if (reset) {
            verticalScroller.setValue(0f);
            horizontalScroller.setValue(0f);
            reset=false;
        }
    }
}
