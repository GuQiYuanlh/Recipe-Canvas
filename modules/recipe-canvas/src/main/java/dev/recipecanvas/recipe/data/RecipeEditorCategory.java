package dev.recipecanvas.recipe.data;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

public record RecipeEditorCategory(ResourceLocation id, String translationKey, String ownerModId,
                                   ResourceLocation defaultType, ResourceLocation workstationItemId) {
    public static RecipeEditorCategory of(ResourceLocation key,String title,String owner,ResourceLocation first,ResourceLocation icon) {
        return new RecipeEditorCategory(key,title,owner,first,icon);
    }
    public static RecipeEditorCategory of(ResourceLocation key,String title,String owner,ResourceLocation first) {
        return of(key,title,owner,first,key);
    }
    public ItemStack workstationStack() {
        if (workstationItemId == null) return ItemStack.EMPTY;
        return BuiltInRegistries.ITEM.getOptional(workstationItemId).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }
    public Component displayName() { return RecipeEditorTypes.title(translationKey,id); }
    public Component ownerName() { return displayName(); }
}
