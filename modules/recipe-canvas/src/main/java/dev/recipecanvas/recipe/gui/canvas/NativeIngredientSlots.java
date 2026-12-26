package dev.recipecanvas.recipe.gui.canvas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.data.vanilla.ShapedKeyEntry;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.List;

public final class NativeIngredientSlots {
    private final RecipeCanvas<?> canvas;
    private final RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    private final List<String> pattern = new ArrayList<>();
    private final List<ShapedKeyEntry> keys = new ArrayList<>();
    private final JsonElement[] originals;
    private final JsonElement[] encoded;

    public NativeIngredientSlots(RecipeCanvas<?> canvas, int capacity) {
        this.canvas = canvas;
        originals = new JsonElement[capacity];
        encoded = new JsonElement[capacity];
    }

    private RecipeIngredient decode(JsonElement value) {
        var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, value).getOrThrow();
        try { return RecipeImporter.importIngredient(ingredient); }
        catch (RecipeImportException unsupported) { return RecipeIngredient.fromPredicate(ingredient); }
    }

    private JsonElement encode(RecipeIngredient value) {
        return Ingredient.CODEC_NONEMPTY.encodeStart(ops, value.compile()).getOrThrow();
    }

    public void load(int index, JsonElement node) {
        var value = node == null ? RecipeIngredient.empty() : decode(node);
        originals[index] = node;
        encoded[index] = node == null ? null : encode(value);
        canvas.setVisualIngredient(index, value);
    }

    public JsonElement read(int index) {
        var value = canvas.getVisualIngredient(index);
        if (value.isEmpty()) return null;
        var next = encode(value);
        return next.equals(encoded[index]) ? originals[index] : next;
    }

    public void loadList(JsonArray list, int capacity) {
        if (list.size() > capacity) throw new IllegalArgumentException("材料超出槽位容量");
        for (int index = 0; index < capacity; index++) load(index, index < list.size() ? list.get(index) : null);
    }

    public JsonArray compact(int capacity) {
        var list = new JsonArray();
        for (int index = 0; index < capacity; index++) {
            var value = read(index);
            if (value != null) list.add(value);
        }
        return list;
    }

    public void loadGrid(JsonObject source, int size) {
        pattern.clear();
        keys.clear();
        source.getAsJsonArray("pattern").forEach(line -> pattern.add(line.getAsString()));
        if (pattern.size() > size || pattern.stream().anyMatch(line -> line.length() > size))
            throw new IllegalArgumentException("配方超出网格尺寸");
        source.getAsJsonObject("key").entrySet().forEach(pair -> keys.add(ShapedKeyEntry.of(pair.getKey().charAt(0), decode(pair.getValue()))));
        for (int index = 0; index < size * size; index++) canvas.setVisualIngredient(index, RecipeIngredient.empty());
        ShapedGridHelper.loadGrid(canvas, pattern, keys, size, size, size);
    }

    public void saveGrid(JsonObject target, int size) {
        if (ShapedGridHelper.matchesGrid(canvas, pattern, keys, size, size, size)) return;
        var grid = ShapedGridHelper.saveGrid(canvas, size, size, size);
        var lines = new JsonArray();
        grid.pattern().forEach(lines::add);
        var mapping = new JsonObject();
        var previous = target.getAsJsonObject("key");
        for (var key : grid.key()) {
            var encodedValue = encode(key.getIngredient());
            var original = keys.stream().filter(old -> encode(old.getIngredient()).equals(encodedValue))
                    .map(old -> previous.get(old.getSymbol())).filter(java.util.Objects::nonNull).findFirst();
            mapping.add(key.getSymbol(), original.orElse(encodedValue));
        }
        target.add("pattern", lines);
        target.add("key", mapping);
        pattern.clear();
        pattern.addAll(grid.pattern());
        keys.clear();
        keys.addAll(grid.key());
    }
}
