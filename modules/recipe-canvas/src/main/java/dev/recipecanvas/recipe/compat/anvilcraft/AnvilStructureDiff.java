package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonObject;
import dev.recipecanvas.project.StructureGrid;
import net.minecraft.core.BlockPos;

import java.util.Set;

public final class AnvilStructureDiff {
    private AnvilStructureDiff() {}

    public static Set<BlockPos> between(JsonObject current, JsonObject other) {
        if (other == null) return Set.of();
        return grid(current).differences(grid(other));
    }

    private static StructureGrid grid(JsonObject pattern) {
        return new StructureGrid(pattern.getAsJsonArray("grid"), pattern.getAsJsonObject("mapping"), StructureGrid.Order.YZX);
    }
}
