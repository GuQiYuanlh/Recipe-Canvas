package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;

public final class RecipeCanvasViewport extends ScrollerView {
    private final UIElement content;
    private int viewportWidth, viewportHeight;
    public RecipeCanvasViewport(UIElement sheet) {
        content=sheet;
        setId("workbench_canvas_viewport");
        layout(shape->shape.flex(1).heightPercent(100).minWidth(0).minHeight(0));
        addScrollViewChild(sheet);
    }
    public void resetScroll() {
        verticalScroller.setValue(0f);
        horizontalScroller.setValue(0f);
    }

    @Override protected void onViewPortLayoutChanged(UIEvent event) {
        super.onViewPortLayoutChanged(event);
        int width = (int) viewPort.getSizeWidth();
        int height = (int) viewPort.getSizeHeight();
        if (width < 1 || height < 1 || width == viewportWidth && height == viewportHeight) return;
        viewportWidth = width;
        viewportHeight = height;
        content.layout(shape -> shape.minWidth(Math.max(0, width - 8)).minHeight(Math.max(0, height - 8)));
    }
}
