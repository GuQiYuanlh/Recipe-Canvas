package dev.recipecanvas.recipe.gui.editor;
public record SlotSelection(Kind kind,int index,String key) {
    public enum Kind { RECIPE, INGREDIENT, RESULT, FLUID, EXTRA_ITEM, CANVAS_FORM, ADVANCED }
    public SlotSelection(Kind kind,int index) { this(kind,index,""); }
    public static final SlotSelection RECIPE=new SlotSelection(Kind.RECIPE,0);
    public static final SlotSelection ADVANCED=new SlotSelection(Kind.ADVANCED,0);
    public static final SlotSelection EXTRA_ITEM=new SlotSelection(Kind.EXTRA_ITEM,0);
    public static SlotSelection ingredient(int i) { return new SlotSelection(Kind.INGREDIENT,i); }
    public static SlotSelection result(int i) { return new SlotSelection(Kind.RESULT,i); }
    public static SlotSelection fluid(int i) { return new SlotSelection(Kind.FLUID,i); }
}
