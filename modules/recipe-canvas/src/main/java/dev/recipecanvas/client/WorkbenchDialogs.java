package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import dev.recipecanvas.client.WorkbenchSearch;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.*;
import com.google.gson.JsonArray;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Native workbench dialogs sized for their content and the current viewport. */
public final class WorkbenchDialogs {
    static final String SIZED_DIALOG_CLASS = "workbench-sized-dialog";

    private WorkbenchDialogs() {}

    public static Dialog form(String title) {
        var dialog = new Dialog().setTitle(title).darkenBackground().setClickOutsideClose(false);
        fitContent(dialog, 300);
        return dialog;
    }

    public static Dialog list(String title) {
        var dialog = form(title);
        fitContent(dialog, 440);
        return dialog;
    }

    public static void fitContent(Dialog dialog, int width) {
        dialog.addClass(SIZED_DIALOG_CLASS);
        dialog.overlay.layout(layout -> layout.widthPercent(88).maxWidth(width).heightAuto().maxHeightPercent(86).minHeight(0));
        dialog.titleBar.layout(layout -> layout.flexShrink(0));
        dialog.contentContainer.layout(layout -> layout.flexBasisAuto().flexGrow(0).flexShrink(1).minHeight(0));
        dialog.buttonContainer.layout(layout -> layout.flexShrink(0));
    }

    public static Dialog large(String title) {
        var dialog = form(title);
        fitLarge(dialog, 1200);
        return dialog;
    }

    public static void fitLarge(Dialog dialog, int width) {
        dialog.overlay.layout(layout -> layout.widthPercent(89).maxWidth(width).heightPercent(86));
        dialog.contentContainer.layout(layout -> layout.flex(1).minHeight(0));
    }

    public static boolean validId(String value) {
        return value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && !value.contains("..");
    }

    public static UIElement scrollForm(Dialog dialog) {
        var body = column().layout(layout -> layout.widthPercent(100).flexShrink(0).gapAll(5));
        var scroll = new ScrollerView();
        scroll.layout(layout -> layout.widthPercent(100).flexGrow(0).flexShrink(1).minHeight(0));
        scroll.horizontalScroller.setDisplay(false);
        scroll.addScrollViewChild(body);
        dialog.addContent(scroll);
        return body;
    }

    public static void compare(UIElement parent, String title, String before, String after, String action, Runnable confirm) {
        var dialog = large(title);
        dialog.setId("workbench_compare");
        dialog.addContent(row().layout(layout -> layout.widthPercent(100).flex(1).minHeight(0).gapAll(6))
                .addChildren(version("当前", before), version("更改后", after)));
        dialog.addButton(WorkbenchTheme.button(confirm == null ? "关闭" : "取消", dialog::close));
        if (confirm != null) dialog.addButton(WorkbenchTheme.button(action, () -> {
            dialog.close();
            confirm.run();
        }).addClass("primary").setId("workbench_compare_confirm"));
        dialog.show(parent.getModularUI());
    }

    private static UIElement version(String title, String source) {
        var input = new TextArea() { @Override public boolean isEditable() { return false; } };
        input.setLines((source == null ? "（文件不存在）" : source).split("\\R", -1), false);
        input.layout(layout -> layout.widthPercent(100).flex(1).minHeight(0));
        return column().layout(layout -> layout.flex(1).minWidth(0).minHeight(0).gapAll(4))
                .addChildren(label(Component.literal(title)), input);
    }

    public static void text(UIElement parent, String title, String value, Consumer<String> save) {
        var dialog = large(title);
        dialog.setId("workbench_text_dialog");
        var input = new TextArea() { @Override public boolean isEditable() { return save != null && super.isEditable(); } };
        input.setLines(value.split("\n", -1), false);
        input.setId("workbench_text_input").layout(layout -> layout.widthPercent(100).flex(1).minHeight(0));
        var error = label(Component.empty());
        error.layout(layout -> layout.widthPercent(100).minHeight(12).flexShrink(0));
        input.setLinesResponder(ignored -> error.setText(Component.empty()));
        dialog.addContent(input); dialog.addContent(error);
        dialog.addButton(WorkbenchTheme.button(Component.translatable(save == null ? "recipe_canvas.machine.action.close" : "recipe_canvas.machine.action.cancel"), dialog::close));
        if (save != null) dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.confirm"), () -> {
            try { save.accept(String.join("\n", input.getLines())); dialog.close(); }
            catch (RuntimeException failure) { error.setText(Component.literal(String.valueOf(failure.getMessage()))); }
        }).addClass("primary"));
        dialog.show(parent.getModularUI());
    }

    public static Button textButton(String key, Supplier<String> value, Consumer<String> save) {
        var button = WorkbenchTheme.button(Component.translatable(key), () -> {});
        button.setOnClick(event -> text(button, Component.translatable(key).getString(), value.get(), save));
        return button;
    }

    /** Keep list rows on one line and expose the full identifier on hover. */
    public static Button entry(String name, String id, Runnable action) {
        var button = WorkbenchTheme.button(name, action);
        button.addClass("workbench-choice-row");
        button.layout(layout -> layout.widthPercent(100).minWidth(0).height(19).minHeight(19).paddingHorizontal(7));
        button.text.layout(layout -> layout.widthPercent(100).minWidth(0));
        button.text.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT).adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        button.text.setOverflowVisible(false);
        button.style(style -> style.tooltips(Component.literal(id)));
        return button;
    }

    /** The caller owns the draft selection, including when a search hides selected entries. */
    public static UIElement choices(Map<String, String> names, Set<String> selected, Consumer<String> select, String rowId, boolean searchable) {
        return choices(names, selected, select, rowId, searchable, true);
    }

    public static UIElement formChoices(Map<String, String> names, Set<String> selected, Consumer<String> select, String rowId, boolean searchable) {
        return choices(names, selected, select, rowId, searchable, false);
    }

    private static UIElement choices(Map<String, String> names, Set<String> selected, Consumer<String> select, String rowId,
                                     boolean searchable, boolean scrollChoices) {
        var body = column().layout(layout -> layout.widthPercent(100).flexShrink(scrollChoices ? 1 : 0).minHeight(0).gapAll(4));
        var list = column().layout(layout -> layout.widthPercent(100).gapAll(2));
        Consumer<String> filter = query -> {
            list.clearAllChildren();
            var visible = new LinkedHashMap<String, Button>();
            names.forEach((id, name) -> {
                if (!WorkbenchSearch.matchesQuery(name + " " + id, query)) return;
                var option = entry(name, id, () -> {
                    select.accept(id);
                    visible.forEach((key, button) -> {
                        if (selected.contains(key)) button.addClass("selected");
                        else button.removeClass("selected");
                    });
                });
                option.setId(rowId);
                if (selected.contains(id)) option.addClass("selected");
                visible.put(id, option);
                list.addChild(option);
            });
            if (visible.isEmpty()) list.addChild(label(Component.translatable(names.isEmpty() ? "recipe_canvas.machine.action.empty_choices" : "recipe_canvas.machine.action.no_choice_matches")));
        };
        if (searchable) {
            var search = textField("", filter);
            search.setId("workbench_choice_search");
            search.textFieldStyle(style -> style.placeholder(Component.translatable("recipe_canvas.machine.action.search_choices")));
            body.addChild(search);
        }
        if (scrollChoices) {
            var scroll = new ScrollerView();
            scroll.layout(layout -> layout.widthPercent(100).maxHeight(164).flexShrink(1).minHeight(0));
            scroll.horizontalScroller.setDisplay(false);
            scroll.addScrollViewChild(list);
            body.addChild(scroll);
        } else body.addChild(list);
        filter.accept("");
        return body;
    }

    public static void choose(UIElement parent, String dialogId, String title, String action, String hint,
                              Map<String, String> names, String current, Consumer<String> accept) {
        var dialog = form(title);
        dialog.setId(dialogId);
        var draft = new LinkedHashSet<String>();
        if (current != null && names.containsKey(current)) draft.add(current);
        var confirm = WorkbenchTheme.button(Component.translatable(action), () -> {
            String id = draft.iterator().next();
            dialog.close();
            accept.accept(id);
        }).addClass("primary").setActive(!draft.isEmpty());
        if (!hint.isBlank()) dialog.addContent(label(Component.literal(hint)));
        dialog.addContent(choices(names, draft, id -> {
            draft.clear();
            draft.add(id);
            confirm.setActive(true);
        }, "workbench_single_choice", names.size() > 5));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close)).addButton(confirm);
        dialog.show(parent.getModularUI());
    }

    public static UIElement machines(String key, JsonArray selected, Map<String, String> machines, String excludedMachine, Consumer<JsonArray> save) {
        var button = WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.bind_machines", selected.size()), () -> {});
        button.setId("mmcr_machine_bindings");
        button.setOnClick(event -> {
            var dialog = form(Component.translatable(key).getString());
            dialog.setId("mmcr_machine_picker");
            var draft = new LinkedHashSet<String>(); selected.forEach(value -> {
                if (!value.getAsString().equals(excludedMachine)) draft.add(value.getAsString());
            });
            var names = new TreeMap<>(machines); draft.forEach(id -> names.putIfAbsent(id, id));
            names.remove(excludedMachine);
            dialog.addContent(choices(names, draft, id -> {
                if (!draft.remove(id)) draft.add(id);
            }, "mmcr_machine_choice", !names.isEmpty()));
            dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close));
            dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.confirm"), () -> {
                var next = new JsonArray(); draft.forEach(next::add); dialog.close(); save.accept(next);
            }).addClass("primary"));
            dialog.show(button.getModularUI());
        });
        return fieldGroup(key, button);
    }
}
