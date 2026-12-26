package dev.recipecanvas.recipe.data;

import net.minecraft.resources.ResourceLocation;

public enum RecipeRemovalMode {
    ID("id", "按配方 ID"),
    OUTPUT("output", "按产物"),
    INPUT("input", "按输入");

    private final String key;
    private final String label;

    RecipeRemovalMode(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() { return key; }
    public String label() { return label; }

    public String normalize(String target) {
        String value = target.strip();
        boolean tag = this != ID && value.startsWith("#");
        String id = tag ? value.substring(1) : value;
        if (!id.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+"))
            throw new IllegalArgumentException(this == ID ? "请填写有效的原配方 ID" : "请填写有效的物品 ID 或 #标签");
        return (tag ? "#" : "") + ResourceLocation.parse(id);
    }

    public static RecipeRemovalMode forKey(String key) {
        for (var mode : values()) if (mode.key.equals(key)) return mode;
        throw new IllegalArgumentException("不支持的删除条件：" + key);
    }
}
