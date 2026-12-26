package dev.recipecanvas.project;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class StructureGrid {
    public enum Order { YZX, ZYX }

    private final JsonArray layers;
    private final JsonObject mapping;
    private final Order order;

    public StructureGrid(JsonArray layers, JsonObject mapping, Order order) {
        this.layers = layers;
        this.mapping = mapping;
        this.order = order;
    }

    private String symbol(BlockPos cell) {
        int layer = order == Order.YZX ? cell.getY() : cell.getZ();
        int row = order == Order.YZX ? cell.getZ() : cell.getY();
        if (layer < 0 || layer >= layers.size()) return null;
        var rows = layers.get(layer).getAsJsonArray();
        if (row < 0 || row >= rows.size()) return null;
        var line = rows.get(row).getAsString();
        if (cell.getX() < 0 || cell.getX() >= line.length()) return null;
        return String.valueOf(line.charAt(cell.getX()));
    }

    private void visit(java.util.function.BiConsumer<BlockPos, String> visitor) {
        for (int layer = 0; layer < layers.size(); layer++) {
            var rows = layers.get(layer).getAsJsonArray();
            for (int row = 0; row < rows.size(); row++) {
                var line = rows.get(row).getAsString();
                for (int column = 0; column < line.length(); column++) {
                    var cell = order == Order.YZX ? new BlockPos(column, layer, row) : new BlockPos(column, row, layer);
                    visitor.accept(cell, String.valueOf(line.charAt(column)));
                }
            }
        }
    }

    public List<BlockPos> matching(BlockPos sample) {
        String key = symbol(sample);
        if (key == null) throw new IllegalArgumentException("选格超出结构范围：" + sample);
        JsonElement predicate = mapping.get(key);
        if (predicate == null) return List.of();
        var equivalent = new java.util.HashSet<String>();
        mapping.entrySet().forEach(field -> {
            if (RecipeNumbers.same(predicate, field.getValue())) equivalent.add(field.getKey());
        });
        var result = new ArrayList<BlockPos>();
        visit((cell, symbol) -> { if (equivalent.contains(symbol)) result.add(cell); });
        return result;
    }

    public Set<BlockPos> differences(StructureGrid other) {
        var result = new LinkedHashSet<BlockPos>();
        visit((cell, key) -> {
            String target = other.symbol(cell);
            if (target == null) result.add(cell);
            else if (mapping.has(key) || other.mapping.has(target)) {
                if (!RecipeNumbers.same(mapping.get(key), other.mapping.get(target))) result.add(cell);
            } else if (!key.equals(target)) result.add(cell);
        });
        other.visit((cell, key) -> { if (symbol(cell) == null) result.add(cell); });
        return result;
    }
}
