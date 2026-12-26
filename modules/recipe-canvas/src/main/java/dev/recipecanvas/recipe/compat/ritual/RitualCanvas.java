package dev.recipecanvas.recipe.compat.ritual;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.compat.ritual.NativeRitualEditor.Rule;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.NativeIngredientSlots;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.files.RecipeComponentJson;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

public class RitualCanvas extends RecipeCanvas<NativeRitualEditor.Data> {
    protected final Rule rule;
    protected final NativeIngredientSlots materials = new NativeIngredientSlots(this, 400);
    protected final RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    private int capacity;
    private int gridSize;

    public RitualCanvas(NavigationView navigation, RecipeEntry entry) {
        super(navigation, entry);
        rule = Rule.find(entry.getType());
    }

    protected JsonObject recipe() { return getData().document(); }
    @Override public boolean inlineRecipeProperties() { return true; }
    @Override protected boolean inlineSlotProperties(SlotSelection selection) {
        return selection.kind() == SlotSelection.Kind.INGREDIENT || selection.kind() == SlotSelection.Kind.RESULT;
    }

    protected UIElement ingredient(int index, int left, int top) {
        return standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "ritual_material_" + index, left, top);
    }

    protected UIElement product(int index, int left, int top) {
        return standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "ritual_product_" + index, left, top);
    }

    protected ItemStack stack(JsonElement value) { return ItemStack.CODEC.parse(ops, value).getOrThrow(); }

    protected JsonElement output(int index, JsonElement previous) {
        var stack = getVisualOutput(index).getItem();
        if (stack.isEmpty()) return null;
        if (previous != null && !previous.isJsonNull() && ItemStack.matches(stack, stack(previous))) return previous;
        return RecipeComponentJson.encode(ItemStack.CODEC, ops, stack);
    }

    @Override public UIElement createCanvas() {
        var json = recipe();
        NativeRitualEditor.validate(rule, json);
        gridSize = 3;
        if (rule == Rule.RETAINED || rule == Rule.TABLE) {
            if (json.has("tier")) gridSize = Math.clamp(json.get("tier").getAsInt(), 1, 4) * 2 + 1;
            for (var line : json.getAsJsonArray("pattern")) gridSize = Math.max(gridSize, line.getAsString().length());
            gridSize = Math.max(gridSize, json.getAsJsonArray("pattern").size());
        }
        if (rule == Rule.CATALYST) gridSize = Math.max(3, (int) Math.ceil(Math.sqrt(json.getAsJsonArray("ingredients").size())));
        if (gridSize > 9) throw new IllegalArgumentException("超出 9×9 合成范围");
        int width = rule.altar() ? 162 : rule == Rule.INFUSER ? 102 : gridSize * 20;
        var panel = panel("ritual_" + rule.type.getPath(), width + 80, width + 28);
        int middle = width / 2;
        if (rule.altar() || rule == Rule.INFUSER) {
            capacity = rule.altar() ? 16 : 9;
            for (int index = 0; index < capacity; index++) {
                double angle = Math.PI * 2 * index / capacity;
                int radius = middle - 10;
                panel.addChild(ingredient(index, middle - 9 + (int)Math.round(radius * Math.sin(angle)),
                        middle - 9 - (int)Math.round(radius * Math.cos(angle))));
            }
            if (rule.altar()) panel.addChild(ingredient(90, middle - 9, middle - 9));
            if (rule == Rule.AUGMENT) panel.addChildren(ingredient(91, width + 34, middle - 9),
                    label(Component.literal("每级追加"), width + 25, middle + 14, 54));
        } else if (rule == Rule.CRUCIBLE) {
            panel.addChild(ingredient(90, middle - 9, middle - 9));
        } else if (rule.grid() || json.has(rule.list())) {
            capacity = rule == Rule.CORE ? 8 : gridSize * gridSize;
            for (int index = 0; index < capacity; index++) {
                int cell = rule == Rule.CORE && index >= 4 ? index + 1 : index;
                panel.addChild(ingredient(index, cell % gridSize * 20, cell / gridSize * 20));
            }
            if (rule == Rule.CORE) panel.addChild(standardSlot(createExtraItemSlot(JEI_SLOT_SIZE, Component.literal("所需核心")), "required_core", 20, 20));
        } else {
            panel.addChild(label(Component.literal(rule == Rule.BLUEPRINT ? "外部蓝图" : rule == Rule.TAG ? "方块标签" : "目标方块"), 4, middle - 4, width));
        }
        if (json.has(rule.result())) panel.addChildren(arrow(width + 9, middle - 8), product(0, width + 44, middle - 9));
        if (rule == Rule.CATALYST) panel.addChild(label(Component.literal("催化剂配料"), 0, width + 4, width + 50));
        if (rule == Rule.ENCHANT) panel.addChild(label(Component.literal("附魔"), width + 20, middle - 4, 50));
        return centered(panel);
    }

    @Override public void load() {
        var json = recipe();
        if (rule.grid()) materials.loadGrid(json, gridSize);
        else if (json.has(rule.list())) materials.loadList(json.getAsJsonArray(rule.list()), capacity);
        if (rule.altar() || rule == Rule.CRUCIBLE) materials.load(90, json.get(rule.center()));
        if (rule == Rule.AUGMENT) materials.load(91, json.get("per_level"));
        if (rule == Rule.CORE) setExtraItem(stack(json.get("required_core")));
        if (json.has(rule.result())) setVisualOutput(0, stack(json.get(rule.result())));
    }

    @Override public void save() {
        var json = recipe();
        if (rule.grid()) materials.saveGrid(json, gridSize);
        else if (json.has(rule.list())) json.add(rule.list(), materials.compact(capacity));
        if (rule.altar() || rule == Rule.CRUCIBLE) json.add(rule.center(), materials.read(90));
        if (rule == Rule.AUGMENT) json.add("per_level", materials.read(91));
        if (rule == Rule.CORE && !ItemStack.isSameItemSameComponents(getExtraItem(), stack(json.get("required_core"))))
            json.add("required_core", RecipeComponentJson.encode(ItemStack.CODEC, ops, getExtraItem()));
        if (visualOutputSlots[0] != null) json.add(rule.result(), output(0, json.get(rule.result())));
    }

    @Override public void buildExtraItemProperties(UIElement content) {
        content.addChild(PropertiesView.createItemStackConfigurator("所需核心", this::getExtraItem, stack -> !stack.isEmpty(), this::setExtraItem, Runnable::run, false));
    }

    @Override public void buildRecipeProperties(UIElement content) {
        var json = recipe();
        if (json.has("research")) {
            var research = json.get("research");
            content.addChild(sectionTitle("前置研究"));
            if (research instanceof JsonObject node && node.has("entry")) {
                content.addChild(RecipeEditorUi.label(Component.literal(node.get("entry").getAsString())));
                if (node.has("stage")) content.addChild(RecipeEditorUi.label(Component.literal("阶段 " + node.get("stage").getAsString())));
            } else content.addChild(RecipeEditorUi.label(Component.literal(research.toString())));
        }
        for (var key : List.of("target", "target_tag", "blueprint", "enchantment")) if (json.has(key)) {
            String title = switch (key) {
                case "target" -> "目标方块";
                case "target_tag" -> "目标方块标签";
                case "blueprint" -> "蓝图引用";
                default -> "附魔";
            };
            content.addChildren(sectionTitle(title), RecipeEditorUi.label(Component.literal(json.get(key).getAsString())));
        }
        for (var key : List.of("vis", "mana", "tier", "instability", "fromColor", "toColor")) if (json.has(key)) {
            String title = switch (key) {
                case "vis" -> "魔力消耗 (Vis)";
                case "mana" -> "魔力消耗 (Mana)";
                case "tier" -> "工作台等级";
                case "instability" -> "不稳定度";
                case "fromColor" -> "起始颜色 (RGB)";
                default -> "结束颜色 (RGB)";
            };
            content.addChild(intField(title, json.get(key).getAsInt(), 0, key.endsWith("Color") ? 0xffffff : Integer.MAX_VALUE,
                    value -> json.addProperty(key, value)));
        }
        for (var key : List.of("aspects", "crystals")) if (json.has(key) && !json.getAsJsonArray(key).isEmpty()) {
            content.addChild(sectionTitle(key.equals("aspects") ? "要素消耗" : "晶体消耗"));
            for (var element : json.getAsJsonArray(key)) {
                if (element instanceof JsonObject node && node.has("aspect") && node.has("amount"))
                    content.addChild(intField(node.get("aspect").getAsString(), node.get("amount").getAsInt(), 1, Integer.MAX_VALUE,
                            value -> node.addProperty("amount", value)));
                else content.addChild(RecipeEditorUi.label(Component.literal(element.toString())));
            }
        }
    }
}
