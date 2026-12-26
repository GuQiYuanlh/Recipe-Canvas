package dev.recipecanvas.recipe.data;

import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.core.registries.*;
import net.minecraft.tags.TagKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.FluidStack;

public final class FluidIngredientData implements com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
    @Persisted private FluidStack content=FluidStack.EMPTY;
    @Persisted private ResourceLocation label=ResourceLocation.withDefaultNamespace("water");
    @Persisted private int volume=1000;
    @Persisted private boolean matchTag;
    public static FluidIngredientData of() { return new FluidIngredientData(); }
    public static FluidIngredientData empty() { return of(); }
    public static FluidIngredientData fluid(FluidStack stack) { return of().setFluid(stack); }
    public static FluidIngredientData tag(ResourceLocation id) { return of().setTag(id).setKind(FluidIngredientKind.TAG); }
    public FluidIngredientData setTag(ResourceLocation id) { label=id; return this; }
    public FluidIngredientData setFluid(FluidStack stack) {
        content=stack.copy();
        if (!stack.isEmpty()) volume=stack.getAmount();
        return this;
    }
    public int getAmount() { return volume; }
    public FluidIngredientData setAmount(int amount) {
        volume=Math.max(1,amount);
        if (!content.isEmpty()) content.setAmount(volume);
        return this;
    }
    public FluidIngredientData setKind(FluidIngredientKind kind) { matchTag=kind==FluidIngredientKind.TAG; return this; }
    public FluidIngredientKind getKind() { return matchTag ? FluidIngredientKind.TAG : FluidIngredientKind.FLUID; }
    public FluidStack getFluid() { return content; }
    public ResourceLocation getTag() { return label; }
    public boolean isEmpty() { return !matchTag && content.isEmpty(); }
    public FluidIngredientData copy() { return fluid(content).setTag(label).setKind(getKind()).setAmount(volume); }
    public FluidStack[] getFluidStacks() {
        if(matchTag) return BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID,label)).stream()
                .flatMap(named->named.stream()).map(ref->new FluidStack(ref.value(),volume)).toArray(FluidStack[]::new);
        return content.isEmpty() ? new FluidStack[0] : new FluidStack[]{content.copy()};
    }
}
