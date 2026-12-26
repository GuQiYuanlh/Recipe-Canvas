package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.editor.keymap.ui.KeyChordField;
import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import net.minecraft.util.FastColor;
import java.util.*;

/** Workbench charcoal palette with restrained pixel bevels. */
public final class WorkbenchTheme {
    public static final int TEXT = 0xffe4e4e4, MUTED = 0xffb6b6b6, DARK_TEXT = 0xff27292b;
    public static final int FACE = 0xffc8cacc, SELECTED = 0xff426d32, HOVER = 0xffd3d5d6;
    public static final int DANGER = 0xff753f3e, DISABLED = 0xff97999a, INPUT = 0xff272727;
    public static final int CHANGE_BEFORE = 0xff433434, CHANGE_AFTER = 0xff304137, DIVIDER = 0xff989898;
    public static final int PANEL_COLOR = 0xff303030, EDITOR_COLOR = 0xff383838;
    public static final IGuiTexture PANEL = new ColorRectTexture(PANEL_COLOR);
    public static final IGuiTexture SELECTED_ROW = new ColorRectTexture(SELECTED);
    public static final IGuiTexture INPUT_SURFACE = surface(INPUT, true);
    public static final IGuiTexture MODAL_SHADE = new ColorRectTexture(0x99000000);
    public static final IGuiTexture DIALOG_SURFACE = (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
        int left = Math.round(x), top = Math.round(y), right = Math.round(x + width), bottom = Math.round(y + height);
        graphics.fill(left + 4, top + 4, right + 4, bottom + 4, 0x60000000);
        graphics.fill(left + 2, top + 2, right + 2, bottom + 2, 0x90000000);
        surface(EDITOR_COLOR, false).draw(graphics, mouseX, mouseY, x, y, width, height, partial);
    };
    private final Set<UIElement> styled = Collections.newSetFromMap(new WeakHashMap<>());
    private static IGuiTexture surface(int fill, boolean pressed) {
        int highlight = FastColor.ARGB32.lerp(pressed ? 0.14f : 0.45f, fill, 0xffffffff);
        int shadow = FastColor.ARGB32.lerp(0.40f, fill, 0xff000000);
        return (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
            int left = Math.round(x), top = Math.round(y), right = Math.round(x + width), bottom = Math.round(y + height);
            graphics.fill(left, top, right, bottom, 0xff171819);
            graphics.fill(left + 1, top + 1, right - 1, bottom - 1, pressed ? highlight : shadow);
            graphics.fill(left + 1, top + 1, right - 1, bottom - 2, pressed ? shadow : highlight);
            graphics.fill(left + 2, top + 2, right - 2, bottom - 3, fill);
        };
    }
    private static IGuiTexture switchTrack(boolean on, boolean active) {
        var track = surface(on && active ? SELECTED : INPUT, true);
        return (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
            track.draw(graphics, mouseX, mouseY, x, y, width, height, partial);
            int left = Math.round(on ? x + 4 : x + width - 10), top = Math.round(y + height / 2);
            if (on) {
                graphics.fill(left, top, left + 2, top + 2, TEXT);
                graphics.fill(left + 2, top + 2, left + 3, top + 3, TEXT);
                graphics.fill(left + 3, top, left + 4, top + 2, TEXT);
                graphics.fill(left + 4, top - 2, left + 5, top, TEXT);
            } else graphics.fill(left, top, left + 5, top + 1, MUTED);
        };
    }
    private static IGuiTexture buttonSurface(Button button, boolean hovered, boolean pressed) {
        return DynamicTexture.of(() -> {
            int fill = !button.isActive() ? DISABLED : button.hasClass("danger") ? DANGER
                    : button.hasClass("workbench-replace") ? 0xfff0f0f0
                    : button.hasClass("workbench-recipe-row") && button.hasClass("selected") ? 0xff53575a
                    : button.hasClass("primary") || button.hasClass("selected") ? SELECTED : FACE;
            if (pressed) fill = FastColor.ARGB32.lerp(0.10f, fill, 0xff000000);
            else if (hovered) fill = FastColor.ARGB32.lerp(0.10f, fill, 0xffffffff);
            var background = surface(fill, pressed);
            if (button instanceof IconButton icon) return icon.paint(background, pressed);
            if (!button.hasClass("workbench-choice-row") || !button.hasClass("selected")) return background;
            return (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
                background.draw(graphics, mouseX, mouseY, x, y, width, height, partial);
                int left = Math.round(x), top = Math.round(y);
                graphics.fill(left + 3, top + 4, left + 5, Math.round(y + height) - 4, TEXT);
            };
        });
    }
    public enum Glyph {
        LAYERS(0x20,0xd8,0x306,0x401,0x306,0xd8,0x421,0x306,0xd8,0x20,0),
        TARGET(0x20,0xf8,0x124,0x202,0x222,0x773,0x222,0x202,0x124,0xf8,0x20),
        LIST(0,0x6ff,0x6ff,0,0,0x6ff,0x6ff,0,0,0x6ff,0x6ff),
        REDO(0x10,0x18,0xc,0x3fe,0x3ff,0x60c,0x618,0x610,0x300,0x1f0,0),
        NEXT(0,0x10,0x18,0xc,0x7fe,0x7fe,0xc,0x18,0x10,0,0),
        COPY(0x7f0,0x410,0x410,0x4ff,0x481,0x481,0x481,0x781,0x081,0x081,0x0ff),
        DELETE(0x078,0x3ff,0,0x102,0x14a,0x14a,0x14a,0x14a,0x102,0x0fc,0),
        MINIMIZE(0,0,0,0,0,0,0,0,0x3fc,0x3fc),
        CLOSE(0,0x303,0x186,0xcc,0x78,0x30,0x78,0xcc,0x186,0x303,0),
        UNDO(0x40,0xc0,0x180,0x3fc,0x3fe,0x183,0xc3,0x43,0x06,0x7c,0),
        SAVE(0x7fe,0x606,0x616,0x616,0x606,0x7ff,0x603,0x6fb,0x603,0x6fb,0x7ff),
        FOLDER(0,0x780,0x4fe,0x402,0x7ff,0x401,0x401,0x401,0x401,0x7ff,0),
        SETTINGS(0x70,0x272,0x3fe,0x18c,0x707,0x707,0x707,0x18c,0x3fe,0x272,0x70),
        RELOAD(0x0f8,0x18d,0x307,0x20f,0x600,0x603,0x003,0x782,0x706,0x58c,0x0f8),
        LEFT(0x7ff,0x501,0x501,0x501,0x501,0x501,0x501,0x501,0x501,0x501,0x7ff),
        RIGHT(0x7ff,0x405,0x405,0x405,0x405,0x405,0x405,0x405,0x405,0x405,0x7ff),
        ADD(0,0x30,0x30,0x30,0x3ff,0x3ff,0x30,0x30,0x30,0,0),
        REMOVE(0,0,0,0,0x3ff,0x3ff,0,0,0,0,0),
        MORE(0,0,0,0,0x333,0x333,0,0,0,0,0),
        BACK(0,0x40,0xc0,0x180,0x3ff,0x3ff,0x180,0xc0,0x40,0,0),
        CHANGES(0x7fe,0x402,0x482,0x5c2,0x482,0x402,0x402,0x43a,0x402,0x7fe,0);

        private final int[] rows;
        Glyph(int... rows) { this.rows = rows; }
    }

    private static final class IconButton extends Button {
        private final Glyph glyph;
        IconButton(Glyph glyph) { this.glyph = glyph; }

        private IGuiTexture paint(IGuiTexture background, boolean pressed) {
            return (graphics, mouseX, mouseY, left, top, width, height, partial) -> {
                background.draw(graphics, mouseX, mouseY, left, top, width, height, partial);
                int originX = Math.round(left + (width - 11) / 2);
                int originY = Math.round(top + (height - 11) / 2) + (pressed ? 1 : 0);
                int color = !isActive() ? 0xff666666 : hasClass("primary") || hasClass("selected") || hasClass("danger") ? TEXT : DARK_TEXT;
                for (int row = 0; row < glyph.rows.length; row++) {
                    int bits = glyph.rows[row];
                    while (bits != 0) {
                        int start = Integer.numberOfTrailingZeros(bits);
                        int end = start + Integer.numberOfTrailingZeros(~(bits >>> start));
                        graphics.fill(originX + 11 - end, originY + row, originX + 11 - start, originY + row + 1, color);
                        bits &= -1 << end;
                    }
                }
            };
        }
    }

    public static Button icon(Glyph glyph, String hint, Runnable action) {
        return icon(glyph, net.minecraft.network.chat.Component.literal(hint), action);
    }
    public static Button icon(Glyph glyph, net.minecraft.network.chat.Component hint, Runnable action) {
        var button = new IconButton(glyph).noText().setOnClick(event -> action.run());
        button.layout(layout -> layout.width(22).height(22).flexShrink(0).paddingAll(0));
        button.style(style -> style.tooltips(hint));
        return button;
    }
    public static Button button(String title, Runnable action) {
        return button(net.minecraft.network.chat.Component.literal(title), action);
    }
    public static Button button(net.minecraft.network.chat.Component title, Runnable action) {
        var button = new Button().setText(title).setOnClick(event -> action.run());
        button.layout(layout -> layout.minHeight(19).flexShrink(0).paddingHorizontal(5));
        return button;
    }
    /** All native dialogs route through show(UIElement); prepare only workbench dialogs. */
    public static RecipeEditor prepareDialog(Dialog dialog, UIElement parent) {
        if (parent == null) return null;
        var root = parent.getModularUI() == null ? parent : parent.getModularUI().ui.rootElement;
        var editor = findEditor(root);
        if (editor != null) editor.prepareDialog(dialog);
        return editor;
    }
    private static RecipeEditor findEditor(UIElement element) {
        if (element instanceof RecipeEditor editor) return editor;
        for (var child : element.getChildren()) {
            var editor = findEditor(child);
            if (editor != null) return editor;
        }
        return null;
    }
    public void apply(UIElement element) {
        if (styled.add(element)) {
            if (element instanceof Dialog dialog) {
                boolean notification = dialog.overlay.getChildren().stream().anyMatch(child -> child.hasClass("__dialog_progress-bg__"));
                // LDLib file pickers keep outside clicks disabled; Esc can use their close path.
                if (dialog.buttonContainer.getChildren().stream().anyMatch(child -> child.hasClass("__cancel-button__"))
                        && dialog.contentContainer.selfAndAllChildren().anyMatch(TreeList.class::isInstance)) dialog.setAutoClose(true);
                // Native timed notifications sit over the toolbar; their complete subtree must pass clicks through.
                if (notification) dialog.selfAndAllChildren().forEach(child -> child.setAllowHitTest(false));
                dialog.style(style -> style.backgroundTexture(notification ? IGuiTexture.EMPTY : MODAL_SHADE));
                dialog.overlay.style(style -> style.backgroundTexture(DIALOG_SURFACE));
                dialog.overlay.setOverflowVisible(true);
                dialog.overlay.layout(layout -> {
                    layout.minWidth(notification ? 120 : 240).paddingAll(4);
                    if (!dialog.hasClass(WorkbenchDialogs.SIZED_DIALOG_CLASS)) layout.maxWidthPercent(92);
                });
                if (notification) dialog.buttonContainer.setDisplay(false);
                dialog.titleBar.style(style -> style.backgroundTexture(surface(0xff424242, false)));
                dialog.titleBar.layout(layout -> layout.minHeight(22).paddingHorizontal(7).paddingVertical(4));
                dialog.contentContainer.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                dialog.contentContainer.layout(layout -> layout.paddingAll(8).gapAll(6).minHeight(0));
                dialog.buttonContainer.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                dialog.buttonContainer.layout(layout -> layout.paddingHorizontal(8).paddingVertical(7).gapAll(5)
                        .flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
                for (var child : dialog.contentContainer.getChildren()) if (child instanceof Label label) {
                    label.layout(layout -> layout.widthPercent(100).minHeight(12).flexShrink(0));
                    label.textStyle(style -> style.textWrap(TextWrap.WRAP));
                }
                for (var child : dialog.buttonContainer.getChildren()) if (child instanceof Button button && !(button instanceof IconButton)) {
                    button.layout(layout -> layout.minWidth(48).minHeight(20).flexShrink(0).paddingHorizontal(6));
                }
            }
            if (element instanceof TextElement text) {
                String translated = switch (text.getText().getString()) {
                    case "Save project" -> "保存项目";
                    case "Current project hasn't been saved, Do you want to save it?" -> "当前项目尚未保存，是否保存后继续？";
                    case "Save" -> "保存";
                    case "Item" -> "物品";
                    case "Count" -> "数量";
                    case "Data Component" -> "附加数据";
                    case "reset prototype" -> "重置";
                    case "Reject" -> "放弃修改";
                    case "Cancel" -> "取消";
                    case "Confirm" -> "确认";
                    default -> null;
                };
                if (translated != null) text.setText(net.minecraft.network.chat.Component.literal(translated));
                int color = text.getTextStyle().textColor() == MUTED ? MUTED : TEXT;
                text.textStyle(style -> style.textColor(color).textShadow(false));
                // Native configurator labels and buttons carry a second tint in their style.
                text.style(style -> style.color(0xffffffff));
            }
            if (element instanceof TextArea text) text.textAreaStyle(style -> style.textColor(TEXT).textShadow(false));
            if (element instanceof TextArea text) text.contentView.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
            if (element instanceof TextField || element instanceof TextArea) element.style(style -> style.backgroundTexture(INPUT_SURFACE));
            if (element instanceof KeyChordField field) field.style(style -> style.backgroundTexture(DynamicTexture.of(() ->
                    surface(field.hasClass(KeyChordField.CONFLICT_CLASS) ? DANGER : field.isCapturing() ? SELECTED : INPUT, !field.isCapturing()))));
            if (element instanceof SearchComponent<?> search) {
                search.preview.style(style -> style.backgroundTexture(surface(FACE, false)));
                search.dialog.style(style -> style.backgroundTexture(PANEL));
            }
            if (element instanceof Menu<?, ?> menu) {
                menu.style(style -> style.backgroundTexture(PANEL));
                var hover = surface(0xff484a4b, false);
                menu.menuStyle(style -> style.nodeTexture(IGuiTexture.EMPTY).leafTexture(IGuiTexture.EMPTY)
                        .nodeHoverTexture(hover).leafHoverTexture(hover));
            }
            if (element instanceof Selector<?> selector) {
                selector.preview.setOverflowVisible(false);
                for (var child : selector.preview.getChildren()) if (child instanceof TextElement text) {
                    text.textStyle(style -> style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
                    text.setOverflowVisible(false);
                }
                selector.style(style -> style.backgroundTexture(DynamicTexture.of(() -> surface(selector.isActive() ? FACE : DISABLED, false))));
                selector.preview.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                selector.display.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                selector.buttonIcon.style(style -> style.color(DARK_TEXT));
                selector.selectorStyle(style -> style.focusOverlay(IGuiTexture.EMPTY));
                selector.dialog.style(style -> style.backgroundTexture(PANEL));
                // Selector popups are rendered outside the normal child tree.
                apply(selector.dialog);
            }
            if (element instanceof ScrollerView scroller) {
                scroller.scrollerStyle(style -> style.horizontalScrollDisplay(com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay.NEVER));
                scroller.horizontalScroller.setDisplay(false);
                scroller.viewPort.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
            }
            if (element instanceof ItemSlot || element instanceof FluidSlot) element.style(style -> style.backgroundTexture(surface(0xff505050, false)));
            if (element instanceof com.lowdragmc.lowdraglib2.configurator.ui.Configurator configurator) {
                configurator.lineContainer.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                configurator.lineContainer.layout(layout -> layout.minWidth(0));
                configurator.label.textStyle(style -> style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
                configurator.label.setOverflowVisible(false);
                configurator.label.layout(layout -> layout.flexBasisAuto().flexGrow(1).flexShrink(1).minWidth(0).widthAuto().maxWidthPercent(100));
                configurator.inlineContainer.layout(layout -> layout.flex(1).widthAuto().minWidth(0));
                configurator.inlineContainer.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                if (configurator instanceof com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
                    group.configuratorContainer.style(style -> style.backgroundTexture(IGuiTexture.EMPTY));
                } else {
                    configurator.lineContainer.layout(layout -> layout.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN).alignItems(dev.vfyjxf.taffy.style.AlignItems.STRETCH).gapAll(3));
                    configurator.label.layout(layout -> layout.widthPercent(100).flexGrow(0).minHeight(12));
                    configurator.inlineContainer.layout(layout -> layout.widthPercent(100).flexGrow(0).minHeight(16));
                }
            }
            if (element instanceof Toggle toggle) {
                toggle.layout(layout -> layout.height(18).minHeight(18).paddingAll(0));
                toggle.toggleButton.layout(layout -> layout.width(14).height(14).paddingAll(2).flexShrink(0));
                toggle.toggleStyle(style -> style.baseTexture(DynamicTexture.of(() -> surface(!toggle.isActiveInHierarchy() ? DISABLED : toggle.isOn() ? SELECTED : FACE, false)))
                        .hoverTexture(DynamicTexture.of(() -> surface(!toggle.isActiveInHierarchy() ? DISABLED : toggle.isOn() ? SELECTED : HOVER, false)))
                        .markTexture(Icons.CHECK.copy().setColor(TEXT)).unmarkTexture(IGuiTexture.EMPTY));
            }
            if (element instanceof Switch control) {
                control.layout(layout -> layout.width(32).height(16).paddingAll(0).flexShrink(0));
                var thumb = DynamicTexture.of(() -> surface(control.isActiveInHierarchy() ? FACE : DISABLED, false));
                control.switchStyle(style -> style.baseTexture(DynamicTexture.of(() -> switchTrack(false, control.isActiveInHierarchy())))
                        .pressedTexture(DynamicTexture.of(() -> switchTrack(true, control.isActiveInHierarchy())))
                        .markTexture(thumb).unmarkTexture(thumb));
            }
            if (element instanceof Tab tab) tab.tabStyle(style -> style
                    .baseTexture(surface(FACE, false))
                    .hoverTexture(surface(HOVER, false))
                    .selectedTexture(surface(SELECTED, false)));
            // SearchComponent draws candidate text first and its transparent click target second.
            // Keep that native overlay transparent so the candidate remains readable.
            if (element instanceof Button button && "selector#overlayButton".equals(button.getId())) {
                button.buttonStyle(style -> style.baseTexture(IGuiTexture.EMPTY)
                        .hoverTexture(IGuiTexture.EMPTY).pressedTexture(IGuiTexture.EMPTY));
                // VirtualScrollerView creates candidates after SearchComponent.refreshDialog returns.
                var row = button.getParent();
                if (row != null) row.style(style -> style.backgroundTexture(DynamicTexture.of(() ->
                        button.isHover() ? new ColorRectTexture(0xff484a4b) : IGuiTexture.EMPTY)));
            }
            if (element instanceof Button button && !"selector#overlayButton".equals(button.getId())) {
                // The native bevel reserves extra bottom padding; our bevel is symmetric.
                button.layout(layout -> layout.paddingVertical(2));
                if (button.text.isDisplayed() && !button.text.getText().getString().isBlank()) {
                    var minimum = button.getLayout().getMinHeight();
                    if (minimum.isAuto() || minimum.isLength() && minimum.getValue() < 16)
                        button.layout(layout -> layout.minHeight(16));
                }
                if (!button.hasClass("__toggle_button__")) button.buttonStyle(style -> style.baseTexture(buttonSurface(button, false, false))
                        .hoverTexture(buttonSurface(button, true, false)).pressedTexture(buttonSurface(button, false, true)));
                button.addEventListener(UIEvents.MOUSE_DOWN, event -> button.getChildren().forEach(child -> child.layout(layout -> layout.top(1))));
                button.addEventListener(UIEvents.MOUSE_UP, event -> button.getChildren().forEach(child -> child.layout(layout -> layout.top(0))));
                button.addEventListener(UIEvents.MOUSE_LEAVE, event -> button.getChildren().forEach(child -> child.layout(layout -> layout.top(0))));
                if (button.hasClass("__confirm-button__")) button.addClass("primary");
                if (button.hasClass("primary") && !button.text.getText().getString().isBlank())
                    button.text.setText(button.text.getText().copy().withStyle(net.minecraft.ChatFormatting.BOLD));
            }
        }
        for (var child : List.copyOf(element.getChildren())) apply(child);
        if (element instanceof Button button) {
            button.layout(layout -> layout.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
            int foreground = !button.isActive() ? 0xff666666
                    : button.hasClass("selected") || button.hasClass("primary") || button.hasClass("danger") ? TEXT : DARK_TEXT;
            button.text.textStyle(style -> style.textColor(foreground));
            for (var child : button.getChildren())
                if (child instanceof Label label && "workbench_recipe_row_workstation".equals(label.getId()))
                    label.textStyle(style -> style.textColor(foreground));
            if (button.hasClass("workbench-action-icon") || button.hasClass("__white_icon__"))
                for (var child : button.getChildren()) if (child.hasClass("__button_pre-icon__") || child.hasClass("__button_post-icon__"))
                    child.style(style -> style.color(foreground));
        }
        if (element instanceof Selector<?> selector) tintPreview(selector.preview);
        if (element instanceof SearchComponent<?> search) tintPreview(search.preview);
        if (element instanceof Tab tab) tab.text.textStyle(style -> style.textColor(tab.hasClass("__tab_selected__") ? TEXT : DARK_TEXT));
    }
    private static void tintPreview(UIElement element) {
        if (element instanceof TextElement text) text.textStyle(style -> style.textColor(DARK_TEXT));
        for (var child : element.getChildren()) tintPreview(child);
    }
}
