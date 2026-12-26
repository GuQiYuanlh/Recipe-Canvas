package dev.recipecanvas.recipe.compat.process;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import net.minecraft.network.chat.Component;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.RecipeCanvas.field;
import static dev.recipecanvas.recipe.gui.canvas.RecipeCanvas.intField;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.label;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.sectionTitle;

final class ProcessProperties {
    private ProcessProperties() {}

    static void build(UIElement content, JsonObject recipe) {
        for (String key : List.of("enchantment", "bee", "results", "biomes")) {
            var node = recipe.get(key);
            if (node == null || key.equals("results") && !recipe.has("spawn_item")) continue;
            String title = switch (key) {
                case "enchantment" -> "附魔";
                case "biomes" -> "生物群系";
                default -> "蜜蜂种类";
            };
            content.addChild(sectionTitle(title));
            if (node.isJsonArray()) node.getAsJsonArray().forEach(value -> reference(content, value));
            else reference(content, node);
        }
        integer(content, recipe, "time", "加工时间 (tick)", 1);
        integer(content, recipe, "bonusLimit", "额外产量上限", 0);
        decimal(content, recipe, "cost_multiplier", "消耗倍率");
        decimal(content, recipe, "bonusMultiplier", "额外产量倍率");
        decimal(content, recipe, "chance", "概率 (%)");
        decimal(content, recipe, "chanceToUse", "消耗催化剂概率 (%)");
    }

    private static void reference(UIElement content, JsonElement node) {
        var text = Component.literal(node.isJsonPrimitive() ? node.getAsString() : node.toString());
        content.addChild(label(text).textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP))
                .layout(layout -> layout.widthPercent(100).minWidth(0)));
    }

    private static void integer(UIElement content, JsonObject owner, String key, String title, int min) {
        if (owner.has(key)) content.addChild(intField(title, owner.get(key).getAsInt(), min, Integer.MAX_VALUE,
                value -> owner.addProperty(key, value)));
    }

    private static void decimal(UIElement content, JsonObject owner, String key, String title) {
        if (!owner.has(key)) return;
        boolean fraction = key.equals("chance");
        boolean percent = fraction || key.equals("chanceToUse");
        var value = owner.get(key).getAsBigDecimal();
        var input = RecipeEditorUi.checkedDecimal(value.movePointRight(fraction ? 2 : 0).stripTrailingZeros().toPlainString(),
                false, percent ? "100" : Double.toString(Double.MAX_VALUE), null,
                number -> owner.addProperty(key, number.movePointLeft(fraction ? 2 : 0)));
        input.setId("process_" + key);
        content.addChild(field(title, input));
    }
}
