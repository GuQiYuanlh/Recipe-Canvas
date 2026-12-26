package dev.recipecanvas.recipe.compat.omnisequence;
import com.google.gson.*;
import dev.recipecanvas.files.RecipeComponentJson;
import com.lowdragmc.lowdraglib2.Platform;
import com.mojang.serialization.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.*;
import net.minecraft.world.item.crafting.Recipe;
public final class OmniSequenceRecipeFactory {
    private OmniSequenceRecipeFactory() {}
    public static JsonObject defaultCost() {
        var material=new JsonObject();
        material.addProperty("item","minecraft:iron_ingot");
        var cost=new JsonObject();
        cost.add("ingredient",material);
        cost.addProperty("count","1");
        return cost;
    }
    public static ResourceLocation type(Recipe<?> value) { return BuiltInRegistries.RECIPE_SERIALIZER.getKey(value.getSerializer()); }
    public static <T> T decode(Codec<T> codec,JsonElement input) {
        return codec.parse(RegistryOps.create(JsonOps.INSTANCE,Platform.getFrozenRegistry()),input).getOrThrow();
    }
    public static <T> JsonElement encode(Codec<T> codec,T value) {
        return RecipeComponentJson.encode(codec,RegistryOps.create(JsonOps.INSTANCE,Platform.getFrozenRegistry()),value);
    }
    public static String encode(Recipe<?> value,HolderLookup.Provider registry) {
        return RecipeComponentJson.encode(Recipe.CODEC,RegistryOps.create(JsonOps.INSTANCE,registry),value).toString();
    }
    public static Recipe<?> compile(ResourceLocation key,String source) {
        var value=decode(Recipe.CODEC,JsonParser.parseString(source));
        if(!key.equals(type(value))) throw new IllegalArgumentException("研究类型不一致");
        return value;
    }
}
