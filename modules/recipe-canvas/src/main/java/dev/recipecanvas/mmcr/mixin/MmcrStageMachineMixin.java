package dev.recipecanvas.mmcr.mixin;

import cn.howxu.mmcr.api.machine.FactoryThreadSpec;
import cn.howxu.mmcr.api.machine.Machine;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "cn.howxu.mmcr.api.machine.MachinePatternCompiler$StageMachine", remap = false)
abstract class MmcrStageMachineMixin implements Machine {
    @Shadow @Final private Machine parent;

    @Override public boolean hasFactory() { return parent.hasFactory(); }
    @Override public int factoryThreadLimit() { return parent.factoryThreadLimit(); }
    @Override public List<FactoryThreadSpec> factoryThreads() { return parent.factoryThreads(); }
    @Override public boolean parallelizable() { return parent.parallelizable(); }
    @Override public long maxParallelism() { return parent.maxParallelism(); }
}
