package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.internal.block.MachineControllerBlock;
import dev.recipecanvas.mmcr.design.MmcrSourceFiles;
import net.minecraft.locale.Language;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "cn.howxu.mmcr.internal.item.InterfaceBlockItem", remap = false)
abstract class MmcrControllerItemNameMixin extends BlockItem {
    protected MmcrControllerItemNameMixin(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public String getDescriptionId() {
        String blockKey = super.getDescriptionId();
        if (getBlock() instanceof MachineControllerBlock) {
            String itemKey = MmcrSourceFiles.controllerItemOverrideKey(blockKey);
            if (Language.getInstance().has(itemKey)) return itemKey;
        }
        return blockKey;
    }
}
