package dev.recipecanvas.recipe.gui.canvas;

import java.util.*;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.ShapedKeyEntry;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;

public final class ShapedGridHelper {
    private ShapedGridHelper() {}
    public record Grid(List<String> pattern,List<ShapedKeyEntry> key) {}
    private static RecipeIngredient resolve(List<String> rows,List<ShapedKeyEntry> keys,int x,int y) {
        if(y>=rows.size() || x>=rows.get(y).length()) return RecipeIngredient.empty();
        char c=rows.get(y).charAt(x);
        if(c==' ') return RecipeIngredient.empty();
        for(var key:keys) if(key.getSymbol().equals(String.valueOf(c))) return key.getIngredient();
        throw new IllegalArgumentException("未定义材料符号 "+c);
    }
    public static void loadGrid(RecipeCanvas<?> view,List<String> rows,List<ShapedKeyEntry> keys,int w,int h,int stride) {
        if(rows.size()>h || rows.stream().anyMatch(r->r.length()>w)) throw new IllegalArgumentException("合成区域过小");
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) view.setVisualIngredient(y*stride+x,resolve(rows,keys,x,y));
    }
    public static boolean matchesGrid(RecipeCanvas<?> view,List<String> rows,List<ShapedKeyEntry> keys,int w,int h,int stride) {
        for(int y=0;y<h;y++) for(int x=0;x<w;x++)
            if(!RecipeImporter.ingredientKey(resolve(rows,keys,x,y)).equals(RecipeImporter.ingredientKey(view.getVisualIngredient(y*stride+x)))) return false;
        return true;
    }
    public static Grid saveGrid(RecipeCanvas<?> view,int w,int h,int stride) {
        return encode(w,h,(x,y)->view.getVisualIngredient(y*stride+x));
    }
    public static Grid encode(int w,int h,java.util.function.BiFunction<Integer,Integer,RecipeIngredient> cell) {
        var map=new LinkedHashMap<String,ShapedKeyEntry>();
        var rows=new ArrayList<String>();
        int right=0,bottom=0;
        for(int y=0;y<h;y++) {
            StringBuilder row=new StringBuilder();
            for(int x=0;x<w;x++) {
                var value=cell.apply(x,y);
                if(value.isEmpty()) row.append(' ');
                else {
                    right=Math.max(right,x+1);
                    bottom=y+1;
                    var key=map.computeIfAbsent(RecipeImporter.ingredientKey(value),ignore->
                        ShapedKeyEntry.of((char)(map.size()<26?'A'+map.size():0x100+map.size()-26),value.copy()));
                    row.append(key.getSymbol());
                }
            }
            rows.add(row.toString());
        }
        var pattern=new ArrayList<String>();
        for(int y=0;y<bottom;y++) pattern.add(rows.get(y).substring(0,right));
        return new Grid(pattern,new ArrayList<>(map.values()));
    }
}
