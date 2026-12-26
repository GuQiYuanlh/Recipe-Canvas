package dev.recipecanvas.recipe.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.Platform;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;

public abstract class NativeRecipeData implements RecipeBody {
    private JsonObject document = new JsonObject();
    private HolderLookup.Provider sourceRegistry;

    public NativeRecipeData sourceRegistry(HolderLookup.Provider provider) { sourceRegistry = provider; return this; }

    public JsonObject document() { return document; }
    public JsonObject documentForWrite() { return document.deepCopy(); }
    public boolean usesSourceDocumentValidation(ResourceLocation type) { return false; }
    public boolean canEditSource(JsonObject source) { return false; }
    public NativeRecipeData document(JsonObject value) { document = value.deepCopy(); return this; }

    @Override public CompoundTag serializeNBT(HolderLookup.Provider provider) {
        var tag = new CompoundTag();
        tag.putString("json", document.toString());
        return tag;
    }

    @Override public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
        sourceRegistry = provider;
        document = JsonParser.parseString(tag.getString("json")).getAsJsonObject();
    }

    @Override public Recipe<?> compile(ResourceLocation type) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, sourceRegistry == null ? Platform.getFrozenRegistry() : sourceRegistry);
        var serializer = RecipeEditorTypes.serializerId(type);
        if (document.has("neoforge:conditions") || !serializer.toString().equals(document.get("type").getAsString()))
            throw new IllegalArgumentException("配方类型不一致或包含加载条件");
        return Recipe.CODEC.parse(ops, document).getOrThrow();
    }
}
