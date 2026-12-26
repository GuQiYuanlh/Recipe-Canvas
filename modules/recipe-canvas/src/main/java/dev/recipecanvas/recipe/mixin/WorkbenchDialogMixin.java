package dev.recipecanvas.recipe.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import dev.recipecanvas.client.WorkbenchTheme;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prepare existing native dialogs before attachment and their first layout/render. */
@Mixin(value = Dialog.class, remap = false)
public abstract class WorkbenchDialogMixin {
    @Shadow private boolean windowMode;
    @Unique private RecipeEditor workbench$owner;
    @Unique private UIElement workbench$priorFocus;
    @Unique private boolean workbench$tracksViewport;
    @Unique private int workbench$width, workbench$height;
    @Unique private float workbench$left, workbench$top;

    @Inject(method = "show(Lcom/lowdragmc/lowdraglib2/gui/ui/UIElement;)Lcom/lowdragmc/lowdraglib2/gui/ui/elements/Dialog;", at = @At("HEAD"), remap = false)
    private void workbench$prepareDialog(UIElement parent, CallbackInfoReturnable<Dialog> callback) {
        var dialog = (Dialog) (Object) this;
        workbench$owner = WorkbenchTheme.prepareDialog(dialog, parent);
        if (workbench$owner == null || workbench$owner.getModularUI() == null) return;
        workbench$priorFocus = workbench$owner.getModularUI().getFocusedElement();
        if (windowMode) return;
        workbench$fitViewport(dialog, parent);
        if (!workbench$tracksViewport) {
            workbench$tracksViewport = true;
            dialog.addEventListener(UIEvents.TICK, event -> workbench$fitViewport(dialog, dialog.getParent()));
        }
    }

    @Unique
    private void workbench$fitViewport(Dialog dialog, UIElement parent) {
        if (workbench$owner == null || windowMode || parent == null || parent.getModularUI() == null) return;
        var ui = parent.getModularUI();
        int width = workbench$owner.workAreaWidth(ui.getScreenWidth()), height = ui.getScreenHeight();
        if (width <= 1 || height <= 1) return;
        float left = workbench$owner.workAreaLeft(ui.getScreenWidth())
                - (parent == ui.ui.rootElement ? ui.getLeftPos() : parent.getPositionX());
        float top = -(parent == ui.ui.rootElement ? ui.getTopPos() : parent.getPositionY());
        if (width == workbench$width && height == workbench$height && left == workbench$left && top == workbench$top) return;
        workbench$width = width;
        workbench$height = height;
        workbench$left = left;
        workbench$top = top;
        dialog.layout(layout -> layout.width(width).height(height).left(left).top(top).rightAuto().bottomAuto());
        int minOverlayWidth = dialog.isAllowHitTest() ? 240 : 120;
        dialog.overlay.layout(layout -> layout.minWidth(Math.min(minOverlayWidth, width * 0.86f)));
    }

    @WrapOperation(method = "close", at = @At(value = "INVOKE", target = "Lcom/lowdragmc/lowdraglib2/gui/ui/UIElement;removeChild(Lcom/lowdragmc/lowdraglib2/gui/ui/UIElement;)Z"), remap = false)
    private boolean workbench$restoreFocus(UIElement parent, UIElement dialog, Operation<Boolean> remove) {
        var owner = workbench$owner;
        var previous = workbench$priorFocus;
        workbench$owner = null;
        workbench$priorFocus = null;
        var ui = dialog.getModularUI();
        boolean removed = remove.call(parent, dialog);
        if (removed && owner != null && ui != null && owner.getModularUI() == ui) {
            var focused = ui.getFocusedElement();
            if (focused == null || focused.getModularUI() != ui)
                ui.requestFocus(previous != null && previous.getModularUI() == ui ? previous : owner);
        }
        return removed;
    }
}
