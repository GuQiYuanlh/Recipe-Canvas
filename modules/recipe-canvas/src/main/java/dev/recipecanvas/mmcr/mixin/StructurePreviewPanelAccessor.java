package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.client.preview.StructurePreviewPanel;
import cn.howxu.mmcr.client.preview.StructurePreviewWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = StructurePreviewPanel.class, remap = false)
public interface StructurePreviewPanelAccessor {
    @Accessor("widget") StructurePreviewWidget workbenchWidget();
}
