package dev.recipecanvas.recipe.gui.editor;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import net.neoforged.neoforge.fluids.FluidStack;

public class FluidDisplaySlot extends com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot {
    private FluidIngredientData data=FluidIngredientData.empty();
    private FluidStack[] examples={};
    private int tick;
    public void setFluidIngredient(FluidIngredientData material) {
        data=material.copy();
        examples=material.getFluidStacks();
        tick=0;
        setFluid(examples.length==0 ? FluidStack.EMPTY : examples[0].copy(),false);
    }
    public FluidIngredientData getFluidIngredient() { return data; }
    @Override public void screenTick() {
        super.screenTick();
        if (examples.length>1 && ++tick%20==0) setFluid(examples[tick/20%examples.length].copy(),false);
    }
}
