package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.client.preview.PreviewCamera;
import cn.howxu.mmcr.client.preview.StructurePreviewWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = StructurePreviewWidget.class, remap = false)
public interface StructurePreviewWidgetAccessor {
    @Accessor("camera") PreviewCamera workbenchCamera();
}
