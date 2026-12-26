package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Vector2f;

import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT;
import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_MIDDLE;

/** Moves the graph with a transform so dragging does not lay out the cards again. */
final class ResearchTreeViewport extends UIElement {
    final UIElement graph = new UIElement().setId("workbench_research_canvas");
    private float offsetX;
    private float offsetY;
    private float scale = 1;
    private int graphWidth;
    private int graphHeight;
    private int pressed = -1;
    private Vector2f dragStart;
    private float startX;
    private float startY;
    private Vector2f pendingFocus;

    ResearchTreeViewport(UIElement workspace) {
        setId("workbench_research_viewport");
        setAllowHitTest(true);
        setOverflowVisible(false);
        layout(layout -> layout.flex(1).minWidth(0).minHeight(0));
        style(style -> style.backgroundTexture(this::paintGrid));
        graph.layout(layout -> layout.positionType(TaffyPosition.ABSOLUTE).left(0).top(0));
        addChild(graph);
        addEventListener(UIEvents.MOUSE_DOWN, event -> {
            boolean background = event.target == this || event.target == graph;
            if (event.button != GLFW_MOUSE_BUTTON_MIDDLE && (event.button != GLFW_MOUSE_BUTTON_LEFT || !background)) return;
            pressed = event.button;
            dragStart = point(event.x, event.y);
            startX = offsetX;
            startY = offsetY;
            event.stopPropagation();
        }, true);
        workspace.addEventListener(UIEvents.MOUSE_MOVE, event -> {
            if (pressed < 0) return;
            if (!isMouseDown(pressed)) {
                pressed = -1;
                return;
            }
            var delta = point(event.x, event.y).sub(dragStart);
            offsetX = startX + delta.x;
            offsetY = startY + delta.y;
            updateTransform();
            event.stopPropagation();
        }, true);
        workspace.addEventListener(UIEvents.MOUSE_UP, event -> {
            if (event.button == pressed) {
                pressed = -1;
                event.stopPropagation();
            }
        }, true);
        addEventListener(UIEvents.CLICK, event -> {
            if (event.button == GLFW_MOUSE_BUTTON_MIDDLE) event.stopPropagation();
        }, true);
        addEventListener(UIEvents.MOUSE_WHEEL, event -> {
            if (pressed < 0) zoom(Math.clamp(event.deltaY, -3, 3), point(event.x, event.y));
            event.stopPropagation();
        }, true);
        addEventListener(UIEvents.LAYOUT_CHANGED, event -> {
            if (pendingFocus != null && getSizeWidth() > 0 && getSizeHeight() > 0) {
                var focus = pendingFocus;
                pendingFocus = null;
                center(focus.x, focus.y);
            } else updateTransform();
        });
    }

    void resizeGraph(int width, int height) {
        graphWidth = width;
        graphHeight = height;
        graph.layout(layout -> layout.width(width).height(height));
        updateTransform();
    }

    void reset() {
        pendingFocus = null;
        pressed = -1;
        scale = 1;
        offsetX = offsetY = 0;
        updateTransform();
    }

    void center(float x, float y) {
        pressed = -1;
        pendingFocus = null;
        if (getSizeWidth() <= 0 || getSizeHeight() <= 0) {
            pendingFocus = new Vector2f(x, y);
            return;
        }
        offsetX = getSizeWidth() / 2 - x * scale;
        offsetY = getSizeHeight() / 2 - y * scale;
        updateTransform();
    }

    private void zoom(float amount, Vector2f anchor) {
        float next = Math.clamp(scale * (float) Math.pow(1.14, amount), 0.6f, 2f);
        float ratio = next / scale;
        offsetX = anchor.x - (anchor.x - offsetX) * ratio;
        offsetY = anchor.y - (anchor.y - offsetY) * ratio;
        scale = next;
        updateTransform();
    }

    private void updateTransform() {
        offsetX = clampOffset(offsetX, getSizeWidth(), graphWidth);
        offsetY = clampOffset(offsetY, getSizeHeight(), graphHeight);
        graph.transform(transform -> transform.pivot(0, 0).scale(scale).translate(offsetX, offsetY));
    }

    private float clampOffset(float offset, float viewportSize, int contentSize) {
        if (viewportSize <= 0 || contentSize <= 0) return offset;
        float margin = Math.min(56, Math.min(viewportSize, contentSize * scale) / 2);
        return Math.clamp(offset, margin - contentSize * scale, viewportSize - margin);
    }

    private Vector2f point(float x, float y) {
        return getLocalMouse(x, y).sub(getPositionX(), getPositionY());
    }

    private void paintGrid(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float width, float height, float partial) {
        int left = Math.round(x), top = Math.round(y);
        graphics.fill(left, top, left + Math.round(width), top + Math.round(height), WorkbenchTheme.INPUT);
        float spacing = 28 * scale;
        for (float row = (offsetY % spacing + spacing) % spacing; row < height - 1; row += spacing) {
            int lineY = top + (int) row;
            graphics.fill(left, lineY, left + Math.round(width), lineY + 1, 0xff333634);
        }
        for (float column = (offsetX % spacing + spacing) % spacing; column < width - 1; column += spacing) {
            int lineX = left + (int) column;
            graphics.fill(lineX, top, lineX + 1, top + Math.round(height), 0xff333634);
        }
    }
}
