package dev.recipecanvas.recipe.gui.canvas;

import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.gui.editor.*;
import dev.recipecanvas.recipe.gui.views.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot;
import net.neoforged.neoforge.fluids.FluidStack;

public abstract class FluidRecipeCanvas<D extends RecipeBody> extends RecipeCanvas<D> {
    public final FluidDisplaySlot[] fluidInputSlots=new FluidDisplaySlot[81];
    public final FluidSlot[] fluidOutputSlots=new FluidSlot[32];
    protected FluidRecipeCanvas(NavigationView editor,RecipeEntry entry) { super(editor,entry); }
    protected int fluidOutputOffset() { return fluidInputSlots.length; }

    private void mount(FluidSlot slot,int position,int size) {
        slot.xeiPhantom().setAllowClickFilled(false).setAllowClickDrained(false).slotStyle(settings->settings.showFluidTooltips(true));
        slot.layout(box->box.width(size).height(size).flexShrink(0));
        bindSlotSelection(slot,SlotSelection.fluid(position));
    }
    public String selectedFluidConfigNameKey(){ return selectedSlotIndex()>=fluidOutputOffset()?"输出流体":"输入流体"; }
    public void setSelectedFluidIngredientKind(FluidIngredientKind kind) {
        setSelectedFluidInput(getSelectedFluidInput().setKind(kind));
        reloadProperties();
    }
    public FluidDisplaySlot createFluidInputSlot(int index) {
        var slot=fluidInputSlots[index]=new FluidDisplaySlot();
        mount(slot,index,SLOT_SIZE);
        slot.registerValueListener(stack->{
            var before=getVisualFluidInput(index);
            var next=FluidIngredientData.fluid(stack);
            if(!before.isEmpty()) next.setAmount(before.getAmount());
            setVisualFluidInput(index,next);
            changed();
        });
        return slot;
    }
    public FluidSlot createFluidOutputSlot(int index) { return createFluidOutputSlot(index,SLOT_SIZE); }
    public FluidSlot createFluidOutputSlot(int index,int size) {
        var slot=fluidOutputSlots[index]=new FluidSlot();
        mount(slot,index+fluidOutputOffset(),size);
        slot.registerValueListener(value->changed());
        return slot;
    }
    public FluidIngredientData getVisualFluidInput(int index) {
        var slot=fluidInputSlots[index];
        return slot==null?FluidIngredientData.empty():slot.getFluidIngredient().copy();
    }
    public void setVisualFluidInput(int index,FluidIngredientData value) { fluidInputSlots[index].setFluidIngredient(value); }
    public FluidStack getVisualFluidOutput(int index) { return fluidOutputSlots[index]==null?FluidStack.EMPTY:fluidOutputSlots[index].getValue().copy(); }
    public void setVisualFluidOutput(int index,FluidStack stack) { fluidOutputSlots[index].setFluid(stack.copy(),false); }
    public FluidIngredientData getSelectedFluidInput() { return getVisualFluidInput(selectedSlotIndex()); }
    public void setSelectedFluidInput(FluidIngredientData next) { setVisualFluidInput(selectedSlotIndex(),next); }
    public FluidStack getSelectedFluidOutput() { return getVisualFluidOutput(selectedSlotIndex()-fluidOutputOffset()); }
    public void setSelectedFluidOutput(FluidStack value) { setVisualFluidOutput(selectedSlotIndex()-fluidOutputOffset(),value); }

    @Override public void buildFluidProperties(UIElement box) {
        if(selectedSlotIndex()>=fluidOutputOffset()) {
            box.addChildren(PropertiesView.createFluidStackConfigurator("输出流体",this::getSelectedFluidOutput,this::setSelectedFluidOutput),
                    intField("产量 (mB)",Math.max(1,getSelectedFluidOutput().getAmount()),1,Integer.MAX_VALUE,n->setSelectedFluidOutput(getSelectedFluidOutput().copyWithAmount(n))));
            return;
        }
        var value=getSelectedFluidInput();
        box.addChild(switchField("流体标签",value.getKind()==FluidIngredientKind.TAG,on->setSelectedFluidInput(
                value.setKind(on?FluidIngredientKind.TAG:FluidIngredientKind.FLUID)),this::reloadProperties));
        if(value.getKind()==FluidIngredientKind.TAG)
            box.addChild(PropertiesView.createFluidTagConfigurator(value,tag->setSelectedFluidInput(value.setTag(tag.location()))));
        else box.addChild(PropertiesView.createFluidStackConfigurator("输入流体",value::getFluid,stack->setSelectedFluidInput(
                FluidIngredientData.fluid(stack).setAmount(getSelectedFluidInput().getAmount()))));
        box.addChild(intField("用量 (mB)",value.getAmount(),1,Integer.MAX_VALUE,n->setSelectedFluidInput(getSelectedFluidInput().setAmount(n))));
    }
}
