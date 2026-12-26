package dev.recipecanvas.recipe.gui.editor;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
public final class RecipeSearchComponents {
    private RecipeSearchComponents() {}
    public static UIElement search(String title, ResourceLocation current,List<ResourceLocation> keys, Function<ResourceLocation,Component> name,
            Function<ResourceLocation,String> search, Consumer<ResourceLocation> pick) {
        return dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.fieldGroup(title,MaterialPicker.<ResourceLocation>fieldButton(
            ()->current==null?Component.literal("请选择"):name.apply(current),
            (ui,accept)->MaterialPicker.showChoices(ui,title,keys,name,search,null,accept),pick));
    }
    public static UIElement catalog(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh,
            List<ResourceLocation> keys,Function<ResourceLocation,Component> name,ResourceLocation initial) {
        return search(title,Optional.ofNullable(current.get()).orElse(initial),keys,name,key->name.apply(key).getString()+" "+key,
            key->{put.accept(key); if(refresh!=null)refresh.run();});
    }
    public static UIElement entityType(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh,net.minecraft.world.entity.EntityType<?> initial) {
        var registry=BuiltInRegistries.ENTITY_TYPE;
        return catalog(title,current,put,refresh,registry.keySet().stream().sorted().toList(),
                key->registry.get(key).getDescription(),registry.getKey(initial));
    }
    public static UIElement block(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh,net.minecraft.world.level.block.Block initial) {
        var registry=BuiltInRegistries.BLOCK;
        return catalog(title,current,put,refresh,registry.keySet().stream().sorted().toList(),
                key->registry.get(key).getName(),registry.getKey(initial));
    }
    public static UIElement fluid(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh,net.minecraft.world.level.material.Fluid initial) {
        var registry=BuiltInRegistries.FLUID;
        return catalog(title,current,put,refresh,registry.keySet().stream().sorted().toList(),
                key->registry.get(key).getFluidType().getDescription(),registry.getKey(initial));
    }
    public static UIElement entityTag(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh) {
        var registry=BuiltInRegistries.ENTITY_TYPE;
        return catalog(title,current,put,refresh,registry.getTagNames().map(tag->tag.location()).sorted().toList(),
                key->Component.literal("#"+key),ResourceLocation.withDefaultNamespace("empty"));
    }
    public static UIElement fluidTag(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh) {
        var registry=BuiltInRegistries.FLUID;
        return catalog(title,current,put,refresh,registry.getTagNames().map(tag->tag.location()).sorted().toList(),
                key->Component.literal("#"+key),ResourceLocation.withDefaultNamespace("empty"));
    }
    public static UIElement blockTag(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh) {
        var registry=BuiltInRegistries.BLOCK;
        return catalog(title,current,put,refresh,registry.getTagNames().map(tag->tag.location()).sorted().toList(),
                key->Component.literal("#"+key),ResourceLocation.withDefaultNamespace("empty"));
    }
    public static UIElement itemTag(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh) {
        var registry=BuiltInRegistries.ITEM;
        return catalog(title,current,put,refresh,registry.getTagNames().map(tag->tag.location()).sorted().toList(),
                key->Component.literal("#"+key),ResourceLocation.withDefaultNamespace("empty"));
    }
    public static UIElement structureTag(String title,Supplier<ResourceLocation> current,Consumer<ResourceLocation> put,Runnable refresh) {
        var server=net.minecraft.client.Minecraft.getInstance().getSingleplayerServer();
        if(server==null) return RecipeEditorUi.fieldGroup(title,RecipeEditorUi.resourceLocationField(current.get(),put));
        var registry=server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        return catalog(title,current,put,refresh,registry.getTagNames().map(tag->tag.location()).sorted().toList(),
                key->Component.literal("#"+key),ResourceLocation.withDefaultNamespace("empty"));
    }
}
