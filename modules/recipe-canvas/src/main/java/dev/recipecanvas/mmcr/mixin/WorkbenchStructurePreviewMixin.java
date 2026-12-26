package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.api.machine.Machine;
import cn.howxu.mmcr.client.preview.StructurePreviewCompilation;
import cn.howxu.mmcr.client.preview.StructurePreviewCompilationCache;
import cn.howxu.mmcr.client.preview.StructurePreviewPanel;
import cn.howxu.mmcr.client.preview.StructurePreviewSchema;
import dev.recipecanvas.mmcr.client.DraftStructurePreview.DraftMachine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StructurePreviewPanel.class, remap = false)
abstract class WorkbenchStructurePreviewMixin {
    @Shadow @Final private Machine machine;
    @Shadow private int stageIndex;

    @Inject(method = "acquireCompilation", at = @At("HEAD"), cancellable = true)
    private void workbenchCompileDraft(int index, CallbackInfoReturnable<StructurePreviewCompilation> callback) {
        if (machine instanceof DraftMachine draft) {
            // Drafts reuse machine IDs while editing, so each compilation must be private to its preview.
            int stage = draft.structureStages().get(index).number();
            callback.setReturnValue(new StructurePreviewCompilationCache().acquire(draft, stage));
        }
    }

    @Inject(method = "adoptCompletedSchema", at = @At("HEAD"))
    private void workbenchApplyDraftStates(StructurePreviewSchema schema, CallbackInfo callback) {
        if (machine instanceof DraftMachine draft) draft.applyBaseStates(schema, stageIndex);
    }
}
