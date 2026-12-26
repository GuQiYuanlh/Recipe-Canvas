package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;

public final class WorkbenchWorkspace {
    private WorkbenchWorkspace() {}

    public static void inspectorSurface(UIElement panel) {
        panel.layout(layout -> layout.minWidth(0).paddingAll(8).gapAll(8));
        panel.style(style -> style.backgroundTexture(new ColorRectTexture(WorkbenchTheme.EDITOR_COLOR)));
    }

    public static UIElement tabs(Button... buttons) {
        var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(3));
        for (var button : buttons) row.addChild(button.layout(layout -> layout.flex(1).minWidth(0).height(20)));
        return row;
    }

    public static ScrollerView list(UIElement content) {
        var scroller = new ScrollerView();
        scroller.layout(layout -> layout.widthPercent(100).flex(1).minHeight(0).minWidth(0));
        scroller.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
        scroller.viewPort.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
        scroller.viewPort.layout(layout -> layout.paddingAll(0));
        scroller.verticalScroller.headButton.setDisplay(false);
        scroller.verticalScroller.tailButton.setDisplay(false);
        scroller.horizontalScroller.setDisplay(false);
        scroller.addScrollViewChild(content);
        return scroller;
    }

    public static Button undo(Runnable action) {
        return WorkbenchTheme.icon(WorkbenchTheme.Glyph.UNDO, "撤销上次编辑 · Ctrl+Z", action);
    }

    public static Button review(Runnable action) {
        return WorkbenchTheme.icon(WorkbenchTheme.Glyph.CHANGES, "查看改动", action);
    }

    public static Button save(Runnable action) {
        var button = WorkbenchTheme.icon(WorkbenchTheme.Glyph.SAVE, "保存 · Ctrl+S", action);
        button.addClass("primary");
        return button;
    }
}
