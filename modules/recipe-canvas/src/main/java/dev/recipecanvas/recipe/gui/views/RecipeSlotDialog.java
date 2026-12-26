package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.network.chat.Component;

/** Edits the recipe type's form against an isolated copy of its canvas and data. */
final class RecipeSlotDialog {
    private final NavigationView live;
    private final NavigationView editing;
    private final WorkBenchView workbench;
    private final RecipeEntry original;
    private final RecipeEntry draft;
    private final RecipeCanvas<?> originalCanvas;
    private final net.minecraft.nbt.CompoundTag originalState;
    private final net.minecraft.nbt.CompoundTag openingDraft;
    private final Dialog dialog;
    private final UIElement form;
    private final boolean advanced;
    private final UIElement back;
    private final UIElement backingCanvas = new UIElement().setDisplay(false);
    private final com.lowdragmc.lowdraglib2.gui.ui.elements.Label error = RecipeEditorUi.label(Component.empty());
    private RecipeCanvas<?> canvas;

    static void open(WorkBenchView workbench, NavigationView live, SlotSelection selection) {
        var editor = live.getProject().getEditor();
        if (editor.activeDialog() != null) return;
        try {
            var slot = new RecipeSlotDialog(workbench, live, selection);
            if (!slot.form.getChildren().isEmpty()) slot.dialog.show(workbench.getModularUI());
        } catch (RuntimeException invalid) {
            editor.notifyStatus("无法编辑槽位：" + invalid.getMessage(), true);
        }
    }

    private RecipeSlotDialog(WorkBenchView workbench, NavigationView live, SlotSelection selection) {
        this.workbench = workbench;
        this.live = live;
        original = live.getSelectedEntry();
        originalCanvas = workbench.getCanvas();
        advanced = selection.kind() == SlotSelection.Kind.ADVANCED;
        live.getProject().captureUndo();
        originalState = snapshot(original);
        draft = original.copy();
        editing = NavigationView.slotDraft(draft, selection);
        editing.addListener(NavigationView.LOAD_CANVAS, this::loadCanvas);
        editing.addListener(NavigationView.SAVE_CANVAS, () -> canvas.save());
        editing.addListener(NavigationView.SLOT_SELECTION_CHANGED, this::refreshForm);

        dialog = WorkbenchDialogs.form(advanced ? "高级属性" : title(selection));
        dialog.setId(advanced ? "workbench_recipe_advanced_dialog" : "workbench_recipe_slot_dialog");
        WorkbenchDialogs.fitContent(dialog, 360);
        form = WorkbenchDialogs.scrollForm(dialog);
        form.setId("workbench_recipe_slot_form");
        back = WorkbenchTheme.button("返回高级属性", () -> editing.setSlotSelection(SlotSelection.ADVANCED));
        dialog.addButton(back.setDisplay(false));
        dialog.addChild(backingCanvas);
        dialog.addContent(error);
        error.setId("workbench_recipe_slot_error").setDisplay(false);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close).setId("workbench_recipe_slot_cancel"));
        dialog.addButton(WorkbenchTheme.button("确认", this::confirm).addClass("primary").setId("workbench_recipe_slot_confirm"));
        replaceCanvas(originalCanvas);
        refreshForm();
        canvas.save();
        openingDraft = snapshot(draft);
    }

    private static String title(SlotSelection selection) {
        if (!selection.key().isEmpty()) return "编辑槽位";
        return switch (selection.kind()) {
            case INGREDIENT -> "编辑材料";
            case FLUID -> "编辑流体";
            case RESULT -> "编辑产物";
            default -> "编辑槽位";
        };
    }

    private void loadCanvas() {
        replaceCanvas(canvas);
        refreshForm();
    }

    private void replaceCanvas(RecipeCanvas<?> source) {
        backingCanvas.clearAllChildren();
        canvas = WorkBenchView.createCanvas(editing, draft, source);
        backingCanvas.addChild(canvas);
    }

    private void refreshForm() {
        form.clearAllChildren();
        var selection = editing.getSlotSelection();
        canvas.buildSlotProperties(form, selection);
        back.setDisplay(advanced && selection.kind() != SlotSelection.Kind.ADVANCED);
        if (selection.kind() == SlotSelection.Kind.ADVANCED) {
            if (form.getChildren().isEmpty()) form.addChild(RecipeEditorUi.label(Component.literal("此配方没有额外属性")));
            var type = dev.recipecanvas.recipe.data.RecipeEditorTypes.displayName(draft.getType());
            form.addChildAt(RecipeEditorUi.label(type.copy().append(" · " + draft.getType())), 0);
        } else if (selection.kind() == SlotSelection.Kind.RECIPE) {
            form.addChild(RecipeEditorUi.label(Component.literal("确认后应用本次修改")));
        }
        if (dialog.getModularUI() != null) live.getProject().getEditor().applyWorkbenchTheme(form);
    }

    private void confirm() {
        try {
            var ui = dialog.getModularUI();
            if (ui.getFocusedElement() instanceof TextField) ui.requestFocus(dialog);
            if (live.getSelectedEntry() != original || workbench.getCanvas() != originalCanvas) {
                throw new IllegalStateException("配方或槽位已变化，请重新打开编辑");
            }
            originalCanvas.save();
            if (!originalState.equals(snapshot(original))) {
                throw new IllegalStateException("配方或槽位已变化，请重新打开编辑");
            }
            RecipeEditorUi.validateSlotNumbers(form);
            canvas.commitSlotEdit(editing.getSlotSelection());
            canvas.save();
            if (!openingDraft.equals(snapshot(draft))) {
                var previous = original.getData();
                original.setData(draft.getData());
                try {
                    live.loadCanvas();
                    live.getProject().commitSlot();
                } catch (RuntimeException failure) {
                    original.setData(previous);
                    live.loadCanvas();
                    throw failure;
                }
            }
            workbench.getCanvas().copyPreviewState(canvas);
            dialog.close();
        } catch (RuntimeException invalid) {
            error.setText(Component.literal(String.valueOf(invalid.getMessage())));
            error.setDisplay(true);
        }
    }

    private static net.minecraft.nbt.CompoundTag snapshot(RecipeEntry entry) {
        return entry.serializeNBT(Platform.getFrozenRegistry());
    }
}
