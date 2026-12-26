package dev.recipecanvas.recipe.compat.ritual;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import net.minecraft.network.chat.Component;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

public final class RuneRitualCanvas extends RitualCanvas {
    private static final int CENTER = 32;
    private static final int RUNES = CENTER + 1;
    private int inputs;

    public RuneRitualCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

    @Override public UIElement createCanvas() {
        var json = recipe();
        NativeRitualEditor.validate(rule, json);
        var runes = json.getAsJsonArray("runes");
        int radius = 1;
        for (var node : runes) {
            var rune = node.getAsJsonObject();
            radius = Math.max(radius, Math.max(Math.abs(rune.get("x").getAsInt()), Math.abs(rune.get("z").getAsInt())));
        }
        int origin = radius * 20;
        int side = origin * 2 + 20;
        inputs = Math.min(CENTER, Math.max(4, json.getAsJsonArray("inputs").size() + 1));
        int rows = (inputs + 3) / 4;
        int resultTop = rows * 20 + 40;
        int outputCount = json.has("outputs") ? json.getAsJsonArray("outputs").size() : 0;
        var panel = panel("rune_ritual", side + 108, Math.max(side + 16, resultTop + 20 * Math.max(1, (outputCount + 3) / 4)));
        panel.addChildren(label(Component.literal("北 ↑"), origin, 0, 40), ingredient(CENTER, origin, origin + 16),
                label(Component.literal("消耗材料"), side + 16, 0, 84), label(Component.literal("产物"), side + 16, resultTop - 16, 84));
        for (int index = 0; index < runes.size(); index++) {
            var rune = runes.get(index).getAsJsonObject();
            int east = rune.get("x").getAsInt();
            int south = rune.get("z").getAsInt();
            var slot = ingredient(RUNES + index, origin + east * 20, origin + south * 20 + 16);
            tooltip(slot, Component.literal("X " + east + "  Z " + south));
            panel.addChild(slot);
        }
        for (int index = 0; index < inputs; index++)
            panel.addChild(ingredient(index, side + 16 + index % 4 * 20, 16 + index / 4 * 20));
        if (json.has("special_output")) panel.addChild(label(Component.literal("原生特殊结果"), side + 16, resultTop, 84));
        for (int index = 0; index < outputCount; index++)
            panel.addChild(product(index, side + 16 + index % 4 * 20, resultTop + index / 4 * 20));
        return centered(panel);
    }

    @Override public void load() {
        var json = recipe();
        materials.loadList(json.getAsJsonArray("inputs"), inputs);
        materials.load(CENTER, json.get("center"));
        var runes = json.getAsJsonArray("runes");
        for (int index = 0; index < runes.size(); index++) materials.load(RUNES + index, runes.get(index).getAsJsonObject().get("rune"));
        var outputs = json.getAsJsonArray("outputs");
        if (outputs == null) return;
        for (int index = 0; index < outputs.size(); index++) setVisualOutput(index, stack(outputs.get(index)));
    }

    @Override public void save() {
        var json = recipe();
        json.add("inputs", materials.compact(inputs));
        json.add("center", materials.read(CENTER));
        var runes = json.getAsJsonArray("runes");
        for (int index = 0; index < runes.size(); index++) runes.get(index).getAsJsonObject().add("rune", materials.read(RUNES + index));
        var outputs = json.getAsJsonArray("outputs");
        if (outputs == null) return;
        for (int index = 0; index < outputs.size(); index++) outputs.set(index, output(index, outputs.get(index)));
    }

    @Override public void buildIngredientProperties(UIElement content) {
        int selected = selectedSlotIndex();
        if (selected >= RUNES) {
            var rune = recipe().getAsJsonArray("runes").get(selected - RUNES).getAsJsonObject();
            content.addChild(sectionTitle("符文位置 · X " + rune.get("x") + "  Z " + rune.get("z")));
        } else if (selected == CENTER) content.addChild(sectionTitle("仪式中心"));
        super.buildIngredientProperties(content);
    }
}
