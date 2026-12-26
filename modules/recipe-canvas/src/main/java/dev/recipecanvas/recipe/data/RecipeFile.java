package dev.recipecanvas.recipe.data;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import dev.recipecanvas.files.RecipeScriptDocument;

public final class RecipeFile {
    public static final int CURRENT_FORMAT_VERSION = 1;
    private String namespace = RecipeScriptDocument.DEFAULT_NAMESPACE;
    private final ArrayList<RecipeEntry> rows = new ArrayList<>();

    public int getFormatVersion() { return CURRENT_FORMAT_VERSION; }
    public List<RecipeEntry> getEntries() { return rows; }
    public RecipeFile setEntries(List<RecipeEntry> replacement) {
        if (replacement != rows) { rows.clear(); rows.addAll(replacement); }
        return this;
    }
    public static boolean isValidRecipeNamespace(String name) {
        return name != null && !name.isBlank() && ResourceLocation.isValidNamespace(name);
    }
    public String getRecipeNamespace() { return namespace; }
    public RecipeFile setRecipeNamespace(String value) {
        if (!isValidRecipeNamespace(value)) throw new IllegalArgumentException("命名空间格式无效");
        namespace = value;
        return this;
    }

    public CompoundTag serializeNBT(HolderLookup.Provider registry) {
        var snapshot = new CompoundTag();
        var data = new ListTag();
        for (var row : rows) data.add(row.serializeNBT(registry));
        snapshot.put("rows", data);
        snapshot.putString("namespace", namespace);
        return snapshot;
    }

    public void deserializeNBT(HolderLookup.Provider registry, CompoundTag snapshot) {
        var scratch = new ArrayList<RecipeEntry>();
        for (var node : snapshot.getList("rows", Tag.TAG_COMPOUND))
            scratch.add(RecipeEntry.restore(registry,(CompoundTag)node));
        setRecipeNamespace(snapshot.getString("namespace"));
        setEntries(scratch);
    }
}
