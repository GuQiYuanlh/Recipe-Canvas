package dev.recipecanvas.recipe.data;

import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.function.*;

public record RecipeEditorType(ResourceLocation id, ResourceLocation category, String translationKey,
                               Class<? extends RecipeBody> dataClass, Supplier<? extends RecipeBody> dataSupplier,
                               BiFunction<NavigationView,RecipeEntry,RecipeCanvas<?>> canvasSupplier, boolean creationPreset) {
    public Component displayName() { return RecipeEditorTypes.title(translationKey,id); }
    public RecipeModel describe(RecipeEntry row) {
        var model = new RecipeModel.Builder();
        row.getData().describe(id,row.getRecipeId(),model);
        if (!model.declared()) model.fallback("recipe", RecipeModel.Access.ADAPTER_ONLY);
        return model.build();
    }
    public static RecipeEditorType of(ResourceLocation key,ResourceLocation group,String title,
            Class<? extends RecipeBody> model,Class<? extends RecipeCanvas<?>> view) {
        return create(key,group,title,model,view,true);
    }
    public static RecipeEditorType fromSource(ResourceLocation key,ResourceLocation group,String title,
            Class<? extends RecipeBody> model,Class<? extends RecipeCanvas<?>> view) {
        return create(key,group,title,model,view,false);
    }
    private static RecipeEditorType create(ResourceLocation key,ResourceLocation group,String title,
            Class<? extends RecipeBody> model,Class<? extends RecipeCanvas<?>> view,boolean allowCreate) {
        try {
            var body = model.getDeclaredConstructor();
            var pane = view.getDeclaredConstructor(NavigationView.class,RecipeEntry.class);
            body.setAccessible(true);
            pane.setAccessible(true);
            return new RecipeEditorType(key,group,title,model,() -> {
                try { return body.newInstance(); }
                catch (ReflectiveOperationException ex) { throw new IllegalStateException("无法创建配方 " + key,ex); }
            },(navigation,row) -> {
                try { return pane.newInstance(navigation,row); }
                catch (ReflectiveOperationException ex) { throw new IllegalStateException("无法创建画布 " + key,ex); }
            },allowCreate);
        } catch (NoSuchMethodException ex) {
            throw new IllegalArgumentException("配方适配器缺少构造器 " + key,ex);
        }
    }
}
