package dev.recipecanvas.mmcr.client;

import dev.recipecanvas.client.WorkbenchTheme;

import dev.recipecanvas.client.WorkbenchDialogs;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Cursor;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import dev.vfyjxf.taffy.style.FlexWrap;
import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class MmcrTooltipEditor {
    private static final List<ChatFormatting> DECORATIONS = List.of(ChatFormatting.BOLD, ChatFormatting.ITALIC,
            ChatFormatting.UNDERLINE, ChatFormatting.STRIKETHROUGH);
    private static final List<ChatFormatting> COLORS = Arrays.stream(ChatFormatting.values()).filter(ChatFormatting::isColor).toList();

    private MmcrTooltipEditor() {}

    static void show(UIElement owner, String value, Consumer<String> save) {
        var dialog = WorkbenchDialogs.list(text("title").getString());
        dialog.setId("mmcr_tooltip_editor");
        var input = addFields(dialog, WorkbenchDialogs.scrollForm(dialog), value.split("\n", -1), true, true);
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.confirm"), () -> {
            dialog.close();
            save.accept(String.join("\n", input.getLines()));
        }).addClass("primary"));
        dialog.show(owner.getModularUI());
    }

    static TextArea addFields(Dialog dialog, UIElement body, String[] lines, boolean translate, boolean editable) {
        var input = new TextArea() {
            // Toolbar clicks move focus outside the input before their click handler runs.
            @Override protected void onBlur(UIEvent event) {}
            @Override public boolean isEditable() { return editable && super.isEditable(); }
        };
        input.setLines(lines, false);
        input.getHistoryStack().clear();
        input.pushHistory();
        input.setId("mmcr_tooltip_input").layout(layout -> layout.widthPercent(100).height(70).flexShrink(0));
        var status = label(text("selection"));
        status.textStyle(style -> style.textWrap(TextWrap.WRAP));
        var preview = column().layout(layout -> layout.widthPercent(100).gapAll(2));
        preview.setId("mmcr_tooltip_preview");
        var previewScroll = new ScrollerView();
        previewScroll.layout(layout -> layout.widthPercent(100).minHeight(24).maxHeight(75).flexShrink(0));
        previewScroll.style(style -> style.backgroundTexture(WorkbenchTheme.INPUT_SURFACE));
        previewScroll.horizontalScroller.setDisplay(false);
        previewScroll.addScrollViewChild(preview);

        Runnable refresh = () -> {
            preview.clearAllChildren();
            for (String line : input.getLines()) {
                if (!translate && line.isBlank()) continue;
                var rendered = label(translate ? Component.translatable(line.isBlank() ? " " : line) : Component.literal(line.strip()));
                rendered.textStyle(style -> style.textWrap(TextWrap.WRAP));
                rendered.layout(layout -> layout.widthPercent(100).minHeight(10));
                preview.addChild(rendered);
            }
            status.setText(text("selection"));
        };
        input.setLinesResponder(ignored -> refresh.run());
        refresh.run();

        Consumer<ChatFormatting> format = formatting -> {
            if (!applyFormat(input, formatting, translate)) status.setText(text("translated_line"));
        };
        var toolbar = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP));
        for (var decoration : DECORATIONS) {
            toolbar.addChild(WorkbenchTheme.button(text(decoration.getName()).withStyle(decoration), () -> format.accept(decoration))
                    .setId("mmcr_tooltip_" + decoration.getName()));
        }
        toolbar.addChildren(WorkbenchTheme.button(text("color"), () -> chooseColor(dialog, format)).setId("mmcr_tooltip_color"),
                WorkbenchTheme.button(text("clear"), () -> format.accept(ChatFormatting.RESET)).setId("mmcr_tooltip_reset"));
        if (editable) body.addChildren(toolbar, status);
        body.addChildren(input, label(text("preview")), previewScroll);
        return input;
    }

    static void undoTextEdit(TextArea input) {
        var history = input.getHistoryStack();
        var lines = input.getValue();
        if (history.getCurrent() == null || !Arrays.equals(history.getCurrent().lines(), lines)) input.pushHistory();
        while (history.undo()) {
            var prior = history.getCurrent();
            if (Arrays.equals(prior.lines(), lines)) continue;
            input.setLines(prior.lines(), true);
            input.setCursor(prior.cursor().line(), prior.cursor().col());
            return;
        }
    }

    private static void chooseColor(Dialog owner, Consumer<ChatFormatting> selected) {
        var palette = WorkbenchDialogs.form(text("color").getString());
        palette.setId("mmcr_tooltip_palette");
        for (int i = 0; i < COLORS.size(); i += 8) {
            var colors = row().layout(layout -> layout.widthPercent(100).gapAll(4));
            for (var color : COLORS.subList(i, Math.min(i + 8, COLORS.size()))) {
                var button = WorkbenchTheme.button(Component.empty(), () -> {
                    palette.close();
                    selected.accept(color);
                });
                button.setId("mmcr_tooltip_color_" + color.getName());
                button.layout(layout -> layout.flex(1).minWidth(16).height(20));
                button.addChild(new com.lowdragmc.lowdraglib2.gui.ui.UIElement().setAllowHitTest(false)
                        .layout(layout -> layout.width(11).height(11).flexShrink(0))
                        .style(style -> style.backgroundTexture(new ColorRectTexture(0xff000000 | color.getColor()))));
                button.style(style -> style.tooltips(Component.literal("#%06X".formatted(color.getColor()))));
                colors.addChild(button);
            }
            palette.addContent(colors);
        }
        palette.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), palette::close));
        palette.show(owner.getModularUI());
    }

    private static boolean applyFormat(TextArea input, ChatFormatting formatting, boolean translate) {
        var lines = input.getLines().toArray(String[]::new);
        boolean selected = input.hasSelection();
        var start = selected ? new Cursor(input.getSelStartLine(), input.getSelStartCol()) : new Cursor(input.getCursorLine(), 0);
        var end = selected ? new Cursor(input.getSelEndLine(), input.getSelEndCol()) : new Cursor(start.line(), lines[start.line()].length());
        if (start.line() > end.line() || start.line() == end.line() && start.col() > end.col()) {
            var previous = start;
            start = end;
            end = previous;
        }
        var selectionStart = start;
        var selectionEnd = end;
        boolean changed = false;
        for (int row = start.line(); row <= end.line(); row++) {
            var line = lines[row];
            int from = row == start.line() ? start.col() : 0;
            int to = row == end.line() ? end.col() : line.length();
            if (from == to) continue;
            if (translate && Language.getInstance().has(line)) return false;
            // A caret can sit between the section sign and its formatting code.
            if (from > 0 && line.charAt(from - 1) == ChatFormatting.PREFIX_CODE) from--;
            if (to < line.length() && line.charAt(to - 1) == ChatFormatting.PREFIX_CODE) to++;
            var initial = styleAt(line, from);
            var replacement = formatRange(line.substring(from, to), initial, formatting);
            if (replacement == null) continue;
            int suffixStart = to;
            while (suffixStart + 1 < line.length() && line.charAt(suffixStart) == ChatFormatting.PREFIX_CODE
                    && ChatFormatting.getByCode(line.charAt(suffixStart + 1)) != null) {
                suffixStart += 2;
            }
            var suffix = suffixStart == line.length() ? ""
                    : ChatFormatting.RESET + codes(styleAt(line, suffixStart)) + line.substring(suffixStart);
            lines[row] = line.substring(0, from) + replacement + suffix;
            if (row == start.line()) selectionStart = new Cursor(row, from);
            if (row == end.line()) selectionEnd = new Cursor(row, from + replacement.length());
            changed = true;
        }
        if (changed) {
            input.pushHistory();
            input.setLines(lines, true);
            input.setCursor(selectionEnd.line(), selectionEnd.col());
            // Keep the formatted range selected so the next action can add another style.
            input.setSelection(selectionStart, selectionEnd);
            input.pushHistory();
        }
        input.focus();
        return true;
    }

    private static Style styleAt(String line, int offset) {
        var style = Style.EMPTY;
        for (int i = 0; i + 1 < offset; i++) {
            if (line.charAt(i) != ChatFormatting.PREFIX_CODE) continue;
            var code = ChatFormatting.getByCode(line.charAt(++i));
            if (code != null) style = style.applyLegacyFormat(code);
        }
        return style;
    }

    private static String formatRange(String text, Style initial, ChatFormatting formatting) {
        var result = new StringBuilder();
        Style[] previous = {initial};
        boolean[] changed = {false};
        StringDecomposer.iterateFormatted(text, 0, initial, Style.EMPTY, (index, style, character) -> {
            var next = formatting == ChatFormatting.RESET ? Style.EMPTY : style.applyFormat(formatting);
            if (!next.equals(style)) changed[0] = true;
            if (!next.equals(previous[0])) {
                if (!previous[0].isEmpty()) result.append(ChatFormatting.RESET);
                result.append(codes(next));
                previous[0] = next;
            }
            result.appendCodePoint(character);
            return true;
        });
        return changed[0] ? result.toString() : null;
    }

    private static String codes(Style style) {
        var result = new StringBuilder();
        if (style.getColor() != null) {
            for (var color : COLORS) {
                if (color.getColor() == style.getColor().getValue()) {
                    result.append(color);
                    break;
                }
            }
        }
        if (style.isBold()) result.append(ChatFormatting.BOLD);
        if (style.isItalic()) result.append(ChatFormatting.ITALIC);
        if (style.isUnderlined()) result.append(ChatFormatting.UNDERLINE);
        if (style.isStrikethrough()) result.append(ChatFormatting.STRIKETHROUGH);
        if (style.isObfuscated()) result.append(ChatFormatting.OBFUSCATED);
        return result.toString();
    }

    private static MutableComponent text(String key) {
        return Component.translatable("recipe_canvas.machine.tooltip_format." + key);
    }
}
