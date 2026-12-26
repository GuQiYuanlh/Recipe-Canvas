package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.client.preview.StructurePreviewSchema;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = StructurePreviewSchema.class, remap = false)
public interface StructurePreviewSchemaAccessor {
    @Mutable
    @Accessor("states")
    void workbenchStates(Map<BlockPos, BlockState> states);

    @Mutable
    @Accessor("highlights")
    void workbenchHighlights(Map<BlockPos, Integer> highlights);
}
