package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonParser;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;

public final class AnvilRecipeData extends NativeRecipeData {
    @Override public void applyDefaultData(ResourceLocation type) {
        var preset = JsonParser.parseString("""
                {"ingredients":[{"items":"minecraft:iron_ingot"}],"results":[{"id":"minecraft:iron_nugget"}]}
                """).getAsJsonObject();
        preset.addProperty("type", type.toString());
        if (type.getPath().equals("item_inject")) preset.add("block_ingredient", JsonParser.parseString("{\"blocks\":\"minecraft:iron_block\"}"));
        if (type.getPath().equals("solid_liquid")) preset.addProperty("fluid", "minecraft:water");
        if (type.getPath().equals("jewel_crafting") || type.getPath().equals("stamping_unique_items")) {
            var ingredient = preset.getAsJsonArray("ingredients").get(0).getAsJsonObject();
            ingredient.add("item", ingredient.remove("items"));
        }
        if (type.getPath().equals("energy_weapon_make") || type.getPath().equals("jewel_crafting")) {
            preset.add("result", preset.getAsJsonArray("results").get(0));
            preset.remove("results");
        }
        document(preset);
    }

    @Override public Recipe<?> compile(ResourceLocation type) {
        boolean injection = type.getPath().equals("item_inject");
        if (type.getPath().equals("energy_weapon_make") || type.getPath().equals("jewel_crafting")) return super.compile(type);
        boolean fluidProduct = AnvilRecipeCanvas.hasCauldron(type) && document().has("transform")
                && (!document().get("transform").isJsonArray() || !document().getAsJsonArray("transform").isEmpty());
        boolean fluidInput = AnvilRecipeCanvas.hasCauldron(type) && document().has("consume") && document().get("consume").getAsInt() > 0;
        if ((!injection && !fluidInput && empty("ingredients")) || (empty("results") && !fluidProduct && !(injection && document().has("block_result"))))
            throw new IllegalArgumentException("铁砧加工至少需要一项输入和产物");
        return super.compile(type);
    }

    private boolean empty(String key) {
        return !document().has(key) || document().getAsJsonArray(key).isEmpty();
    }
}
