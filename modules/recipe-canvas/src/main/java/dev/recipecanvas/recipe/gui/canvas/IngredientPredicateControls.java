package dev.recipecanvas.recipe.gui.canvas;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.compat.ars_nouveau.MobJarIngredient;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.registries.BuiltInRegistries;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.crafting.CompoundIngredient;
import net.neoforged.neoforge.common.crafting.DifferenceIngredient;
import net.neoforged.neoforge.common.crafting.IntersectionIngredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

final class IngredientPredicateControls {
    private static final String PREFIX = "recipe_canvas.ingredient_rule.";

    private IngredientPredicateControls() {}

    private static Ingredient alternatives(List<Ingredient> choices, boolean compound) {
        if (choices.size() == 1) return choices.getFirst();
        if (compound || choices.stream().anyMatch(Ingredient::isCustom)) return CompoundIngredient.of(choices.toArray(Ingredient[]::new));
        return Ingredient.fromValues(choices.stream().flatMap(choice -> Arrays.stream(choice.getValues())));
    }

    static boolean materials(UIElement content, RecipeIngredient ingredient, Consumer<RecipeIngredient> update) {
        if (ingredient.isEmpty() || ingredient.getComponentPredicate() != null) return false;
        var original = ingredient.compile();
        boolean compound = original.getCustomIngredient() instanceof CompoundIngredient;
        if (original.isCustom() && !compound) return false;
        var choices = compound ? ((CompoundIngredient) original.getCustomIngredient()).children()
                : Arrays.stream(original.getValues()).map(value -> Ingredient.fromValues(java.util.stream.Stream.of(value))).toList();
        if (choices.isEmpty() || choices.stream().anyMatch(choice -> choice.isCustom() || choice.getValues().length != 1)) return false;
        int count = ingredient.getCount();
        Consumer<List<Ingredient>> apply = next -> update.accept(asSlot(alternatives(next, compound)).setCount(count));
        var header = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
        Consumer<Ingredient> append = selected -> {
            var next = new ArrayList<>(choices);
            next.add(selected);
            apply.accept(next);
        };
        header.addChildren(RecipeEditorUi.sectionTitle("可用材料").layout(layout -> layout.flex(1)),
                WorkbenchTheme.icon(WorkbenchTheme.Glyph.ADD, "添加替代物品", () -> pickItem(header, append)).setId("ingredient_add_item"),
                WorkbenchTheme.button("#", () -> pickTag(header, append)).setId("ingredient_add_tag")
                        .layout(layout -> layout.width(22).height(22)).style(style -> style.tooltips(Component.literal("添加材料标签"))));
        content.addChild(header);
        for (int index = 0; index < choices.size(); index++) {
            int position = index;
            var choice = choices.get(index);
            var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4)
                    .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
            Consumer<Ingredient> replace = selected -> {
                var next = new ArrayList<>(choices);
                next.set(position, selected);
                apply.accept(next);
            };
            Runnable remove = () -> {
                var next = new ArrayList<>(choices);
                next.remove(position);
                if (next.isEmpty()) update.accept(RecipeIngredient.empty()); else apply.accept(next);
            };
            if (choice.getValues()[0] instanceof Ingredient.TagValue tag) {
                var label = Component.literal("#" + tag.tag().location());
                row.addChild(RecipeEditorUi.textButton(label, null, event -> pickTag(row, replace))
                        .style(style -> style.tooltips(label)).layout(layout -> layout.flex(1).minWidth(0).height(22)));
                row.addChildren(WorkbenchTheme.icon(WorkbenchTheme.Glyph.REMOVE, "从标签中排除物品", () ->
                        MaterialPicker.showItems(row.getModularUI(), choice::test, stack -> replace.accept(
                                DifferenceIngredient.of(choice, Ingredient.of(stack.getItem()))))),
                        WorkbenchTheme.button("∩", () -> pickTag(row, other -> replace.accept(IntersectionIngredient.of(choice, other))))
                                .layout(layout -> layout.width(22).height(22)).style(style -> style.tooltips(Component.literal("仅保留也属于另一个标签的材料"))));
            } else if (choice.getValues()[0] instanceof Ingredient.ItemValue item) {
                var stack = item.item();
                var slot = PropertiesView.createItemStackConfigurator("recipe_canvas.editor.ingredient.item_slot", stack::copy, selected -> {
                    if (selected.isEmpty()) remove.run(); else replace.accept(RecipeIngredient.item(selected).compile());
                });
                var name = RecipeEditorUi.label(stack.getHoverName()).textStyle(style -> style.adaptiveWidth(false)
                        .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
                name.layout(layout -> layout.flex(1).minWidth(0));
                name.style(style -> style.tooltips(Component.literal("更换物品 · " + BuiltInRegistries.ITEM.getKey(stack.getItem()))));
                name.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_DOWN, event -> {
                    if (event.button == 0) pickItem(row, replace);
                });
                row.addChildren(slot, name);
            }
            row.addChild(WorkbenchTheme.icon(WorkbenchTheme.Glyph.CLOSE, "移除此材料", remove).setId("ingredient_remove_" + index));
            content.addChild(row);
        }
        return true;
    }

    static void summary(UIElement content, Ingredient predicate, Runnable edit) {
        var custom = predicate.getCustomIngredient();
        String title = custom instanceof DifferenceIngredient ? "排除指定材料"
                : custom instanceof IntersectionIngredient all ? "同时满足 " + all.children().size() + " 个条件"
                : custom instanceof CompoundIngredient any ? "可用材料 · " + any.children().size() + " 种选择"
                : predicate.isCustom() ? "模组自定义条件" : "可用材料 · " + predicate.getValues().length + " 种选择";
        content.addChildren(RecipeEditorUi.sectionTitle("匹配规则"), RecipeEditorUi.label(Component.literal(title)),
                WorkbenchTheme.button("编辑规则…", edit));
    }

    private static void pickItem(UIElement parent, Consumer<Ingredient> update) {
        MaterialPicker.showItems(parent.getModularUI(), stack -> update.accept(RecipeIngredient.item(stack).compile()));
    }

    private static void pickTag(UIElement parent, Consumer<Ingredient> update) {
        var tags = BuiltInRegistries.ITEM.getTagNames().sorted(java.util.Comparator.comparing(tag -> tag.location().toString())).toList();
        MaterialPicker.showChoices(parent.getModularUI(), "选择材料标签", tags, tag -> Component.literal("#" + tag.location()),
                tag -> "#" + tag.location(), tag -> com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture.EMPTY,
                tag -> update.accept(Ingredient.of(tag)));
    }

    static void build(UIElement content, RecipeIngredient ingredient, boolean counted, Consumer<RecipeIngredient> update) {
        content.addChild(RecipeEditorUi.sectionTitle("recipe_canvas.editor.properties.ingredient"));
        int amount = ingredient.getCount();
        buildNode(content, ingredient.getNativePredicate(), next -> update.accept(asSlot(next).setCount(amount)));
        if (counted) {
            content.addChild(RecipeCanvas.intField("recipe_canvas.config.kaleidoscope_cookery.ingredient_count",
                    amount, 1, Integer.MAX_VALUE, value -> update.accept(ingredient.setCount(value))));
        }
    }

    private static RecipeIngredient asSlot(Ingredient ingredient) {
        if (!ingredient.isCustom() && ingredient.getValues().length == 1) {
            return switch (ingredient.getValues()[0]) {
                case Ingredient.ItemValue item -> RecipeIngredient.item(item.item());
                case Ingredient.TagValue tag -> RecipeIngredient.tag(tag.tag().location());
                default -> RecipeIngredient.fromPredicate(ingredient);
            };
        }
        return RecipeIngredient.fromPredicate(ingredient);
    }

    private static void buildNode(UIElement content, Ingredient ingredient, Consumer<Ingredient> update) {
        var node = RecipeEditorUi.column().layout(layout -> layout.gapAll(3).paddingLeft(3));
        content.addChild(node);
        if (ingredient.getCustomIngredient() instanceof DifferenceIngredient difference) {
            node.addChild(RecipeEditorUi.sectionTitle(PREFIX + "difference"));
            node.addChild(RecipeEditorUi.label(Component.translatable(PREFIX + "base")));
            buildNode(node, difference.base(), value -> update.accept(DifferenceIngredient.of(value, difference.subtracted())));
            node.addChild(RecipeEditorUi.label(Component.translatable(PREFIX + "excluded")));
            buildNode(node, difference.subtracted(), value -> update.accept(DifferenceIngredient.of(difference.base(), value)));
        } else if (ingredient.getCustomIngredient() instanceof IntersectionIngredient intersection) {
            buildList(node, PREFIX + "intersection", intersection.children(),
                    children -> IntersectionIngredient.of(children.toArray(Ingredient[]::new)), update, 2);
        } else if (ingredient.getCustomIngredient() instanceof CompoundIngredient compound) {
            buildList(node, PREFIX + "any", compound.children(),
                    children -> CompoundIngredient.of(children.toArray(Ingredient[]::new)), update, 1);
        } else if (ingredient.getCustomIngredient() instanceof MobJarIngredient jar) {
            node.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("recipe_canvas.editor.ingredient.item_slot",
                    () -> jar.getItems().findFirst().orElseThrow(), value -> {
                        if (!value.isEmpty()) update.accept(RecipeIngredient.item(value).compile());
                    })));
        } else if (ingredient.isCustom()) {
            node.addChild(RecipeEditorUi.label(Component.translatable(PREFIX + "custom")));
        } else if (ingredient.getValues().length > 1) {
            var alternatives = Arrays.stream(ingredient.getValues()).map(value -> Ingredient.fromValues(java.util.stream.Stream.of(value))).toList();
            buildList(node, PREFIX + "any", alternatives, children -> children.stream().anyMatch(Ingredient::isCustom)
                    ? CompoundIngredient.of(children.toArray(Ingredient[]::new))
                    : Ingredient.fromValues(children.stream().flatMap(child -> Arrays.stream(child.getValues()))), update, 1);
        } else {
            buildLeaf(node, ingredient, update);
            return;
        }
        node.addChild(RecipeEditorUi.textButton(Component.translatable(PREFIX + "replace"), null,
                event -> pickItem(node, update)));
    }

    private static void buildList(UIElement node, String title, List<Ingredient> children,
                                  Function<List<Ingredient>, Ingredient> build, Consumer<Ingredient> update, int minimum) {
        node.addChild(RecipeEditorUi.sectionTitle(title));
        for (int index = 0; index < children.size(); index++) {
            int childIndex = index;
            buildNode(node, children.get(index), value -> {
                var next = new ArrayList<>(children);
                next.set(childIndex, value);
                update.accept(build.apply(next));
            });
            if (children.size() > minimum) {
                node.addChild(RecipeEditorUi.textButton(Component.translatable(PREFIX + "remove"), null, event -> {
                    var next = new ArrayList<>(children);
                    next.remove(childIndex);
                    update.accept(build.apply(next));
                }));
            }
        }
        node.addChild(RecipeEditorUi.textButton(Component.translatable(PREFIX + "add"), null, event -> pickItem(node, selected -> {
            var next = new ArrayList<>(children);
            next.add(selected);
            update.accept(build.apply(next));
        })));
    }

    private static void buildLeaf(UIElement node, Ingredient ingredient, Consumer<Ingredient> update) {
        var values = ingredient.getValues();
        boolean tag = values.length == 1 && values[0] instanceof Ingredient.TagValue;
        node.addChild(WorkbenchTheme.button(tag ? "换为物品…" : "换为标签…", () -> {
            if (tag) pickItem(node, update);
            else pickTag(node, update);
        }));
        if (tag) {
            var tagValue = (Ingredient.TagValue) values[0];
            node.addChild(PropertiesView.createItemTagConfigurator(tagValue.tag().location(), value -> update.accept(Ingredient.of(value))));
        } else {
            var items = ingredient.getItems();
            var preview = items.length == 0 ? ItemStack.EMPTY : items[0];
            node.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("recipe_canvas.editor.ingredient.item_slot",
                    () -> preview, value -> {
                        if (!value.isEmpty()) update.accept(RecipeIngredient.item(value).compile());
                    })));
        }
    }
}
