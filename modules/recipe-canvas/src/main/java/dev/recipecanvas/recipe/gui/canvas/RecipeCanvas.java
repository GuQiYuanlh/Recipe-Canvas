package dev.recipecanvas.recipe.gui.canvas;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.client.WorkbenchSlotGesture;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.gui.editor.*;
import dev.recipecanvas.recipe.gui.views.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import java.util.*;
import java.util.function.*;

public abstract class RecipeCanvas<D extends RecipeBody> extends UIElement {
    protected static final char[] SHAPED_SYMBOLS="ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();
    public boolean alignToTop() { return false; }
    public boolean usesSharedProperties() { return true; }

    public static ItemSlot createEditorSlot(int size) {
        var view=new ItemSlot().xeiPhantom().slotStyle(style->style.showItemTooltips(true));
        view.layout(box->box.width(size).height(size).flexShrink(0));
        return view;
    }
    public static final int SLOT_SIZE=24, JEI_SLOT_SIZE=18, OUTPUT_SLOT_SIZE=30;
    public static final int MAX_INGREDIENT=1024, MAX_OUTPUT=32;
    protected final NavigationView navigationView;
    protected final RecipeEntry entry;
    public final IngredientDisplaySlot[] visualIngredientSlots=new IngredientDisplaySlot[MAX_INGREDIENT];
    public final ItemSlot[] visualOutputSlots=new ItemSlot[MAX_OUTPUT], extraItemSlots=new ItemSlot[8];
    public RecipeOutputData[] visualOutputs=new RecipeOutputData[MAX_OUTPUT];
    private final ResourceLocation canvasType;
    private final WorkbenchSlotGesture<SlotSelection> gestures=new WorkbenchSlotGesture<>();
    private final Map<String,Consumer<UIElement>> forms=new HashMap<>();

    public RecipeCanvas(NavigationView owner,RecipeEntry row) {
        navigationView=owner;
        entry=row;
        canvasType=row.getType();
        layout(box->box.flexShrink(0).gapAll(5).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
    }

    public final RecipeEntry getEntry() { return entry; }
    public D getData() { return entry.getData(); }
    public ResourceLocation getCanvasType() { return canvasType; }
    public abstract UIElement createCanvas();
    public abstract void load();
    public abstract void save();
    public void initVisualState() {
        clearAllChildren();
        forms.clear();
        Arrays.fill(visualIngredientSlots,null);
        Arrays.fill(extraItemSlots,null);
        Arrays.fill(visualOutputSlots,null);
        Arrays.setAll(visualOutputs,index->RecipeOutputData.empty());
        addChild(createCanvas());
    }
    public void copyViewState(RecipeCanvas<?> previous) {}
    public void copyPreviewState(RecipeCanvas<?> previous) {}
    public void reloadCanvas() { navigationView.reloadCanvas(); }
    public void reloadProperties() { navigationView.refreshPropertiesView(); }
    protected void changed() {
        var project=navigationView.getProject();
        if (project.getWorkbenchView()!=null && project.getWorkbenchView().getCanvas()==this) {
            project.commitSlot();
            reloadProperties();
        } else save();
    }
    public void validateSlotEdit() {}
    public void commitSlotEdit(SlotSelection selection) { validateSlotEdit(); }
    public boolean ingredientHasCount(int index) { return false; }
    public boolean inlineRecipeProperties() { return false; }
    protected boolean inlineSlotProperties(SlotSelection selection) { return false; }
    public boolean hasAdvancedProperties() {
        try { return getClass().getMethod("buildRecipeProperties",UIElement.class).getDeclaringClass()!=RecipeCanvas.class; }
        catch(NoSuchMethodException absent) { return false; }
    }
    public void buildRecipeOverview(UIElement panel) {}
    public void buildRecipeProperties(UIElement panel) {}
    public boolean buildSelectedProperties(UIElement panel) { return false; }
    public void buildSlotProperties(UIElement panel,SlotSelection cursor) {
        if (buildSelectedProperties(panel)) return;
        switch(cursor.kind()) {
            case INGREDIENT -> buildIngredientProperties(panel);
            case RESULT -> buildResultProperties(panel);
            case EXTRA_ITEM -> buildExtraItemProperties(panel);
            case FLUID -> buildFluidProperties(panel);
            case CANVAS_FORM -> { var build=forms.get(cursor.key()); if(build!=null) build.accept(panel); }
            default -> buildRecipeProperties(panel);
        }
    }
    public void buildFluidProperties(UIElement panel) {}
    public void buildExtraItemProperties(UIElement panel) {
        int index=selectedSlotIndex();
        panel.addChild(PropertiesView.createItemStackConfigurator("物品",()->getExtraItem(index),stack->setExtraItem(index,stack)));
    }
    public void buildIngredientProperties(UIElement panel) {
        var value=getSelectedIngredient();
        boolean counted=ingredientHasCount(selectedSlotIndex());
        Consumer<RecipeIngredient> update=next->{ setSelectedIngredient(next); reloadProperties(); };
        if(value.getNativePredicate()!=null && !IngredientPredicateControls.materials(panel,value,update)) {
            IngredientPredicateControls.build(panel,value,counted,update);
            return;
        }
        if(value.getNativePredicate()==null) {
            panel.addChild(RecipeEditorUi.optionButtons("匹配方式",List.of(IngredientValueKind.ITEM,IngredientValueKind.TAG),
                    value.getKind(),k->Component.literal(k==IngredientValueKind.TAG?"标签":"物品"),
                    k->update.accept(k==IngredientValueKind.TAG?RecipeIngredient.tag(PropertiesView.defaultTag()):RecipeIngredient.empty())));
            if (!IngredientPredicateControls.materials(panel,value,update))
                panel.addChild(PropertiesView.createItemStackConfigurator("原料",value::toStack,stack->update.accept(RecipeIngredient.item(stack))));
        }
        if(counted) panel.addChild(intField("数量",value.getCount(),1,Integer.MAX_VALUE,x->setSelectedIngredient(getSelectedIngredient().setCount(x))));
        panel.addChild(WorkbenchTheme.button("清空材料",()->update.accept(RecipeIngredient.empty())));
    }
    public void buildResultProperties(UIElement panel) {
        panel.addChild(PropertiesView.createCountedRecipeStackPicker("产物",()->getSelectedOutput().getItem(),this::setSelectedOutput,
            Integer.MAX_VALUE,"recipe_result_count"));
    }
    public int selectedSlotIndex() { return navigationView.getSlotSelection().index(); }
    public void selectRecipe() { navigationView.selectRecipe(); }
    public void returnToRecipeProperties() { selectRecipe(); }
    public void selectSlot(SlotSelection cursor) {
        if(inlineSlotProperties(cursor) && navigationView.getProject().getWorkbenchView()!=null) navigationView.inspectSlot(cursor);
        else navigationView.setSlotSelection(cursor);
    }
    protected void editRecipeProperties() { selectSlot(SlotSelection.ADVANCED); }
    protected UIElement canvasForm(String key,String label,Consumer<UIElement> builder) {
        return canvasForm(key,Component.translatable(label),builder);
    }
    protected UIElement canvasForm(String key,Component label,Consumer<UIElement> builder) {
        forms.put(key,builder);
        return WorkbenchTheme.button(label,()->selectSlot(new SlotSelection(SlotSelection.Kind.CANVAS_FORM,0,key))).setId(key);
    }
    protected UIElement canvasAction(String key,String label,Runnable run) { return WorkbenchTheme.button(label,run).setId(key); }

    protected void bindSlotSelection(UIElement slot,SlotSelection cursor) {
        slot.setFocusable(true);
        slot.addEventListener(UIEvents.MOUSE_DOWN,event->{
            if(event.button!=0 && event.button!=1) return;
            event.stopPropagation();
            if(event.button==1 && slot instanceof ItemSlot item) item.setItem(ItemStack.EMPTY,true);
            else if(event.button==1 && slot instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot fluid)
                fluid.setFluid(net.neoforged.neoforge.fluids.FluidStack.EMPTY,true);
            else if(slot instanceof ItemSlot item && gestures.shouldPick(cursor,item.getValue().isEmpty(),true))
                pickItem(item);
            else selectSlot(cursor);
        });
        slot.addEventListener(UIEvents.KEY_DOWN,event->{
            if(event.keyCode==32 && slot instanceof ItemSlot item) pickItem(item);
            else if(event.keyCode==257) selectSlot(cursor);
            else return;
            event.stopPropagation();
        });
    }
    private void pickItem(ItemSlot slot) {
        MaterialPicker.showItems(slot.getModularUI(),stack->slot.setItem(stack.copy(),true));
    }
    private void attach(ItemSlot widget,int size,SlotSelection cursor,Consumer<ItemStack> apply) {
        widget.xeiPhantom().slotStyle(style->style.showItemTooltips(true));
        widget.layout(box->box.width(size).height(size).flexShrink(0));
        widget.registerValueListener(stack->{ apply.accept(stack==null?ItemStack.EMPTY:stack.copy()); changed(); });
        bindSlotSelection(widget,cursor);
    }
    public IngredientDisplaySlot createIngredientSlot(int index,int size) {
        return createIngredientSlot(index,size,new IngredientDisplaySlot());
    }
    protected IngredientDisplaySlot createIngredientSlot(int index,int size,IngredientDisplaySlot widget) {
        visualIngredientSlots[index]=widget;
        widget.setId("ingredient_"+index);
        attach(widget,size,SlotSelection.ingredient(index),stack->{
            var value=RecipeIngredient.item(stack);
            if(!stack.isEmpty() && ingredientHasCount(index) && !widget.getIngredient().isEmpty())
                value.setCount(widget.getIngredient().getCount());
            widget.setIngredient(value);
        });
        return widget;
    }
    public ItemSlot createOutputSlot(int index,int size) { return createOutputSlot(index,size,new ItemSlot()); }
    protected ItemSlot createOutputSlot(int index,int size,ItemSlot widget) {
        visualOutputSlots[index]=widget;
        widget.setId("result_"+index);
        attach(widget,size,SlotSelection.result(index),stack->{
            int count=getVisualOutput(index).getItem().getCount();
            setVisualOutput(index,count>0?stack.copyWithCount(count):stack);
        });
        return widget;
    }
    public ItemSlot createExtraItemSlot(int size,Component... info) { return createExtraItemSlotAt(0,size,info); }
    protected ItemSlot createExtraItemSlotAt(int index,int size,Component... info) {
        var widget=extraItemSlots[index]=new ItemSlot();
        attach(widget,size,new SlotSelection(SlotSelection.Kind.EXTRA_ITEM,index),stack->{});
        tooltip(widget,info);
        return widget;
    }
    public static void configureJeiOverlaySlotVisual(ItemSlot... slots) {
        for(var widget:slots) widget.slotStyle(style->style.showItemTooltips(true));
    }
    public RecipeIngredient getVisualIngredient(int i) {
        var widget=visualIngredientSlots[i];
        return widget==null?RecipeIngredient.empty():widget.getIngredient().copy();
    }
    public void setVisualIngredient(int i,RecipeIngredient material) {
        if(visualIngredientSlots[i]!=null) visualIngredientSlots[i].setIngredient(material==null?RecipeIngredient.empty():material);
    }
    public void loadIngredientSlot(int i,RecipeIngredient material) { setVisualIngredient(i,material); }
    public RecipeIngredient getSelectedIngredient() { return getVisualIngredient(selectedSlotIndex()); }
    public void setSelectedIngredient(RecipeIngredient value) { setVisualIngredient(selectedSlotIndex(),value); }
    public List<RecipeIngredient> getIngredients(int n,boolean... all) { return getIngredients(n,0,all); }
    public List<RecipeIngredient> getIngredients(int n,int offset,boolean... all) {
        var result=new ArrayList<RecipeIngredient>();
        for(int i=offset;i<n+offset;i++) {
            var slot=getVisualIngredient(i);
            if(!slot.isEmpty() || all.length>0 && all[0]) result.add(slot);
        }
        return result;
    }
    protected List<RecipeIngredient> getIngredientsThroughLastOccupied(int n,int offset) {
        var result=getIngredients(n,offset,true);
        while(!result.isEmpty() && result.getLast().isEmpty()) result.removeLast();
        return result;
    }
    public void loadIngredients(List<RecipeIngredient> source,int offset) {
        for (var material:source) setVisualIngredient(offset++,material);
    }
    public void loadIngredients(List<RecipeIngredient> source) { loadIngredients(source,0); }
    public RecipeOutputData getVisualOutput(int index) { return visualOutputs[index]; }
    public RecipeOutputData getSelectedOutput() { return getVisualOutput(selectedSlotIndex()); }
    public void setVisualOutput(int index,RecipeOutputData product) {
        visualOutputs[index]=product==null?RecipeOutputData.empty():product.copy();
        if(visualOutputSlots[index]!=null) visualOutputSlots[index].setItem(visualOutputs[index].getItem().copy(),false);
    }
    public void setVisualOutput(int index,ItemStack stack,float p) { setVisualOutput(index,RecipeOutputData.of(stack,p)); }
    public void setVisualOutput(int index,ItemStack stack) { setVisualOutput(index,stack,visualOutputs[index].getChance()); }
    public void setVisualOutput(int index,float p) { visualOutputs[index].setChance(p); }
    public void setSelectedOutput(ItemStack stack) { setVisualOutput(selectedSlotIndex(),stack); }
    public void setSelectedOutput(float chance) { setVisualOutput(selectedSlotIndex(),chance); }
    public ItemStack getExtraItem(int i) { return extraItemSlots[i]==null?ItemStack.EMPTY:extraItemSlots[i].getValue().copy(); }
    public ItemStack getExtraItem() { return getExtraItem(0); }
    public void setExtraItem(int i,ItemStack stack) { extraItemSlots[i].setItem(stack.copy(),false); }
    public void setExtraItem(ItemStack stack) { setExtraItem(0,stack); }
    public static boolean matches(ItemStack left,ItemStack right) { return ItemStack.matches(left,right); }
    public static void tooltip(UIElement widget,Component... lines) { if(lines.length>0) widget.style(style->style.tooltips(lines)); }
    public static void tooltip(UIElement widget,String... lines) { tooltip(widget,Arrays.stream(lines).map(Component::translatable).toArray(Component[]::new)); }
    public static void setTexture(UIElement widget,ItemStack item) { widget.style(style->style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(item))); }
    public static UIElement createItemIcon(ItemStack item,int size) {
        var image=new UIElement().layout(box->box.width(size).height(size));
        setTexture(image,item);
        return image;
    }
    public static UIElement createDownArrowElement(int w,int h) { return RecipeEditorUi.label(Component.literal("↓")).layout(box->box.width(w).height(h)); }
    public static UIElement sectionTitle(String key) { return RecipeEditorUi.sectionTitle(key); }
    public static UIElement field(String key,UIElement widget,Component... help) { return RecipeEditorUi.fieldGroup(key,widget,help); }
    public static UIElement switchField(String key,boolean value,Consumer<Boolean> set,Component... help) {
        return switchField(key,value,set,null,help);
    }
    public static UIElement switchField(String key,boolean value,Consumer<Boolean> set,Runnable change,Component... help) {
        Consumer<Boolean> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return RecipeEditorUi.optionButtons(key,List.of(true,false),value,v->Component.literal(v?"启用":"关闭"),edit);
    }
    public static UIElement intField(String key,int value,int min,int max,Consumer<Integer> set,Component... help) {
        return intField(key,value,min,max,set,null,help);
    }
    public static UIElement intField(String key,int value,int min,int max,Consumer<Integer> set,Runnable change,Component... help) {
        Consumer<Integer> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return field(key,RecipeEditorUi.intField(value,min,max,edit),help);
    }
    public static UIElement floatField(String key,float value,float min,float max,Consumer<Float> set,Component... help) {
        return floatField(key,value,min,max,set,null,help);
    }
    public static UIElement floatField(String key,float value,float min,float max,Consumer<Float> set,Runnable change,Component... help) {
        Consumer<Float> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return field(key,RecipeEditorUi.floatField(value,min,max,edit),help);
    }
    public static UIElement textField(String key,String value,Consumer<String> set,Component... help) {
        return textField(key,value,set,null,help);
    }
    public static UIElement textField(String key,String value,Consumer<String> set,Runnable change,Component... help) {
        Consumer<String> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return field(key,RecipeEditorUi.textField(value,edit),help);
    }
    public static UIElement resourceField(String key,ResourceLocation value,Consumer<ResourceLocation> set,Component... help) {
        return resourceField(key,value,set,null,help);
    }
    public static UIElement resourceField(String key,ResourceLocation value,Consumer<ResourceLocation> set,Runnable change,Component... help) {
        Consumer<ResourceLocation> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return field(key,RecipeEditorUi.resourceLocationField(value,edit),help);
    }
    public static void blockStateFields(UIElement panel, BlockState state, Consumer<BlockState> update) {
        for (var property : state.getProperties()) panel.addChild(blockStateField(state, property, update));
    }

    private static <T extends Comparable<T>> UIElement blockStateField(BlockState state, Property<T> property,
                                                                      Consumer<BlockState> update) {
        var options = List.copyOf(property.getPossibleValues());
        var current = state.getValue(property);
        return selector(property.getName(), options, current, option -> Component.literal(property.getName(option)),
                option -> update.accept(state.setValue(property, option)));
    }

    public static <T> UIElement selector(String key,List<T> options,T value,Function<T,Component> label,Consumer<T> set,Component... help) {
        return selector(key,options,value,label,set,null,help);
    }
    public static <T> UIElement selector(String key,List<T> options,T value,Function<T,Component> label,Consumer<T> set,Runnable change,Component... help) {
        Consumer<T> edit=v->{ set.accept(v); if(change!=null) change.run(); };
        return field(key,RecipeEditorUi.selector(options,value,label,edit),help);
    }
}
