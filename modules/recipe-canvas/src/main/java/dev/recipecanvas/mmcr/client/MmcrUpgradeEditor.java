package dev.recipecanvas.mmcr.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect.Context;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class MmcrUpgradeEditor {
    private static final String DEFINITION = "registerModifier";
    private static final String ITEM = "registerModifierItem";
    private static final String LIMIT = "limitModifierItems";
    private static final Map<String, String> STACKING = Map.of(
        "unique", "只生效一次", "add", "按数量叠加 · 比例加算", "multiply", "按数量叠加 · 比例连乘", "legacy", "原生旧版叠加");
    private final Map<String, JsonObject> changes = new LinkedHashMap<>();

    private final ArrayDeque<Map<String, JsonObject>> undo = new ArrayDeque<>();
    private String selected = "";

    boolean dirty() { return !changes.isEmpty(); }
    void clear() { changes.clear(); undo.clear(); }
    boolean canUndo() { return !undo.isEmpty(); }
    void undo() {
        if (undo.isEmpty()) return;
        changes.clear();
        changes.putAll(undo.removeLast());
    }

    private void remember() {
        if (undo.size() == 32) undo.removeFirst();
        undo.addLast(new LinkedHashMap<>(changes));
    }

    JsonObject draft() {
        var draft = new JsonObject();
        var rows = new JsonArray();
        changes.values().forEach(row -> rows.add(row.deepCopy()));
        draft.add("changes", rows);
        return draft;
    }

    private static String key(JsonObject row) { return row.get("method").getAsString() + " " + row.get("id").getAsString(); }

    private List<JsonObject> rows(JsonArray source, String method) {
        var active = new LinkedHashMap<String, JsonObject>();
        int index = 0;
        for (var entry : source) {
            var row = entry.getAsJsonObject();
            if (!row.get("method").getAsString().equals(method)) continue;
            active.put(row.has("id") && !row.has("ambiguous") ? key(row) : "source " + index++, row);
        }
        for (var entry : changes.entrySet()) {
            var row = entry.getValue();
            if (!row.get("method").getAsString().equals(method)) continue;
            if (row.has("remove")) active.remove(entry.getKey());
            else active.put(entry.getKey(), row);
        }
        return List.copyOf(active.values());
    }

    static Map<String, String> available(JsonArray catalog) {
        var editor = new MmcrUpgradeEditor();
        var definitions = editor.rows(catalog, DEFINITION).stream()
            .filter(row -> row.has("id") && !row.has("ambiguous")).map(row -> row.get("id").getAsString()).toList();
        var mapped = itemsByEffect(catalog);
        mapped.keySet().retainAll(definitions);
        return mapped;
    }

    static Map<String, String> itemsByEffect(JsonArray catalog) {
        var mapped = new LinkedHashMap<String, String>();
        for (var row : catalog) {
            var item = row.getAsJsonObject();
            if (!item.get("method").getAsString().equals(ITEM) || !item.has("id") || !item.has("effect") || item.has("ambiguous")) continue;
            mapped.merge(item.get("effect").getAsString(), itemName(item.get("id").getAsString()), (first, next) -> first + "、" + next);
        }
        return mapped;
    }

    private Map<String, String> effectNames(JsonArray source) {
        var names = new LinkedHashMap<String, String>();
        for (var row : rows(source, DEFINITION)) {
            if (row.has("id") && !row.has("ambiguous")) names.put(row.get("id").getAsString(), effectName(row));
        }
        return names;
    }

    private static String effectName(JsonObject row) {
        if (!row.has("effects") || row.getAsJsonArray("effects").isEmpty()) {
            if (!row.has("id")) return "动态升级声明";
            String id = row.get("id").getAsString();
            return id.substring(id.indexOf(':') + 1);
        }
        var effects = row.getAsJsonArray("effects");
        String summary = MmcrModifierForm.summary(MmcrModifierEffect.read(effects.get(0).getAsJsonObject()), false, null);
        return effects.size() == 1 ? summary : summary + " · 共 " + effects.size() + " 项";
    }

    private static String itemName(String id) {
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        return item.getDefaultInstance().isEmpty() ? id : item.getDefaultInstance().getHoverName().getString();
    }

    private Map<String, JsonObject> entries(JsonArray source) {
        var entries = new LinkedHashMap<String, JsonObject>();
        for (var method : List.of(ITEM, DEFINITION)) {
            int index = 0;
            for (var row : rows(source, method)) {
                entries.put(row.has("id") && !row.has("ambiguous") ? key(row) : method + " #" + index, row);
                index++;
            }
        }
        return entries;
    }

    private static String title(JsonObject entry) {
        if (entry.get("method").getAsString().equals(DEFINITION)) return effectName(entry);
        return entry.has("id") ? itemName(entry.get("id").getAsString()) : "动态物品映射";
    }

    void directory(UIElement list, JsonArray source, String query, Runnable rebuild) {
        boolean any = false;
        for (var entry : entries(source).entrySet()) {
            var value = entry.getValue();
            String title = title(value);
            String searchable = title + " " + hint(value) + (value.has("effect") ? " " + value.get("effect").getAsString() : "");
            if (!dev.recipecanvas.client.WorkbenchSearch.matchesQuery(searchable, query)) continue;
            if (value.get("method").getAsString().equals(DEFINITION)) title = "效果 · " + title;
            var button = WorkbenchDialogs.entry(title, hint(value), () -> { selected = entry.getKey(); rebuild.run(); });
            button.setId("mmcr_upgrade/" + entry.getKey());
            if (entry.getKey().equals(selected)) button.addClass("selected");
            list.addChild(button);
            any = true;
        }
        if (!any) list.addChild(label(Component.literal(query.isBlank() ? "暂无升级物品" : "没有匹配的升级声明")));
    }

    List<String> sourcePaths(JsonArray source) {
        var paths = new LinkedHashSet<String>();
        var entries = entries(source);
        var entry = entries.get(selected);
        if (entry != null) {
            if (entry.has("path")) paths.add(entry.get("path").getAsString());
            if (entry.has("effect")) {
                var definition = entries.get(DEFINITION + " " + entry.get("effect").getAsString());
                if (definition != null && definition.has("path")) paths.add(definition.get("path").getAsString());
            }
        }
        changes.values().forEach(row -> paths.add(row.has("path") ? row.get("path").getAsString() : dev.recipecanvas.mmcr.design.MmcrUpgradeSource.PATH));
        return List.copyOf(paths);
    }

    void render(UIElement body, JsonArray source, boolean editable, Runnable refresh) {
        var entries = entries(source);
        var current = entries.get(selected);
        var names = effectNames(source);
        var actions = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        if (editable) {
            actions.addChild(WorkbenchTheme.button("登记升级物品", () -> createItem(body, source, refresh))
                .setId("mmcr_upgrade_add_item").setActive(!names.isEmpty()));
            actions.addChild(WorkbenchTheme.button("新建效果", () -> editDefinition(body, null, source, refresh))
                .setId("mmcr_upgrade_add_effect"));
        }
        body.addChildren(sectionTitle("升级物品"), actions);
        if (current == null) {
            body.addChild(label(Component.literal("选择已登记的物品或共享效果。")));
            return;
        }
        body.addChildren(sectionTitle(title(current)), label(Component.literal(hint(current))));
        if (current.get("method").getAsString().equals(DEFINITION)) {
            var items = rows(source, ITEM).stream().filter(item -> item.has("id") && item.has("effect")
                && item.get("effect").equals(current.get("id"))).map(MmcrUpgradeEditor::title).toList();
            body.addChild(label(Component.literal(items.isEmpty() ? "未绑定物品" : String.join("、", items))));
            if (editable && !readOnly(current)) body.addChild(WorkbenchTheme.button("编辑共享效果", () -> editDefinition(body, current, source, refresh)));
        } else if (current.has("effect")) {
            String effect = current.get("effect").getAsString();
            var definition = entries.get(DEFINITION + " " + effect);
            body.addChild(label(Component.literal("绑定效果 · " + names.getOrDefault(effect, effect))));
            if (definition != null) body.addChild(WorkbenchTheme.button("查看共享效果", () -> {
                selected = key(definition); refresh.run();
            }));
            if (editable && !readOnly(current)) body.addChild(WorkbenchTheme.button("编辑物品绑定", () -> editMapping(body, current, names, refresh)));
        }
        if (current.has("source")) body.addChild(WorkbenchTheme.button("查看声明", () -> showSource(body, current)));
    }

    private void createItem(UIElement parent, JsonArray source, Runnable refresh) {
        var used = new LinkedHashSet<String>();
        rows(source, ITEM).forEach(row -> { if (row.has("id")) used.add(row.get("id").getAsString()); });
        MaterialPicker.showItems(parent.getModularUI(), stack -> !used.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()), stack -> {
            var row = new JsonObject();
            row.addProperty("method", ITEM);
            row.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            var prior = changes.get(key(row));
            if (prior != null && prior.has("remove")) {
                row = prior.deepCopy();
                row.remove("remove");
                row.remove("effect");
            }
            editMapping(parent, row, effectNames(source), refresh);
        });
    }

    private void editDefinition(UIElement parent, JsonObject previous, JsonArray catalog, Runnable refresh) {
        var dialog = WorkbenchDialogs.form("升级效果");
        dialog.setId("mmcr_upgrade_definition");
        var body = WorkbenchDialogs.scrollForm(dialog);
        String currentId = previous == null ? "" : previous.get("id").getAsString();
        var id = textField(currentId, ignored -> {});
        id.setId("mmcr_upgrade_effect_id").setActive(previous == null);
        var modes = new LinkedHashMap<String, String>();
        for (String mode : List.of("unique", "add", "multiply", "legacy")) {
            if (!mode.equals("legacy") || previous != null && previous.get("stacking").getAsString().equals("legacy")) modes.put(mode, STACKING.get(mode));
        }
        var stacking = new LinkedHashSet<String>();
        stacking.add(previous == null ? "unique" : previous.get("stacking").getAsString());
        var oldLimit = rows(catalog, LIMIT).stream().filter(row -> row.has("id") && row.get("id").getAsString().equals(currentId)).findFirst().orElse(null);
        var limit = textField(oldLimit == null || !oldLimit.has("limit") ? "" : oldLimit.get("limit").getAsString(), ignored -> {});
        limit.setId("mmcr_upgrade_limit").setActive(oldLimit == null || !readOnly(oldLimit));
        var effects = previous == null ? new JsonArray() : previous.getAsJsonArray("effects").deepCopy();
        var list = column().layout(layout -> layout.widthPercent(100).gapAll(3));
        var error = label(Component.empty());
        var rebuild = new Runnable[1];
        rebuild[0] = () -> {
            list.clearAllChildren();
            for (int i = 0; i < effects.size(); i++) {
                int index = i;
                var effect = MmcrModifierEffect.read(effects.get(i).getAsJsonObject());
                String title = MmcrModifierForm.summary(effect, false, null);
                boolean ignored = effect.target().equals("recipe_threads");
                if (ignored) title += "（当前版本已忽略）";
                list.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                    WorkbenchDialogs.entry(title, title, () -> editEffect(list, effects, index, effect, rebuild[0])).setActive(!ignored)
                        .setId("mmcr_upgrade_edit_effect").layout(layout -> layout.flex(1).minWidth(0)),
                    WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, Component.translatable("recipe_canvas.machine.action.delete"), () -> {
                        effects.remove(index); rebuild[0].run();
                    }).layout(layout -> layout.width(20).height(20))));
            }
            list.addChild(WorkbenchTheme.button("添加修饰效果", () -> editEffect(list, effects, -1, null, rebuild[0]))
                .setId("mmcr_upgrade_add_modifier"));
        };
        rebuild[0].run();
        body.addChildren(fieldGroup("效果 ID", id), list, label(Component.literal("叠加方式")),
            WorkbenchDialogs.formChoices(modes, stacking, mode -> {
                stacking.clear(); stacking.add(mode);
            }, "mmcr_upgrade_stacking", false), fieldGroup("生效物品上限（可留空）", limit), error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("应用", () -> {
            try {
                String nextId = id.getText().strip();
                if (!WorkbenchDialogs.validId(nextId) || previous == null && effectNames(catalog).containsKey(nextId))
                    throw new IllegalArgumentException("请输入未使用的效果 ID");
                if (effects.isEmpty()) throw new IllegalArgumentException("请至少添加一条修饰效果");
                String input = limit.getText().strip();
                int count = input.isEmpty() ? 0 : Integer.parseInt(input);
                if (!input.isEmpty() && count < 1) throw new IllegalArgumentException("数量上限必须为正整数");
                var row = previous == null ? new JsonObject() : previous.deepCopy();
                row.addProperty("id", nextId);
                row.addProperty("method", DEFINITION);
                row.addProperty("stacking", stacking.getFirst());
                row.add("effects", effects);
                remember();
                changes.put(key(row), row);
                selected = key(row);
                if (oldLimit == null && count > 0 || oldLimit != null && !readOnly(oldLimit)) {
                    var nextLimit = new JsonObject();
                    nextLimit.addProperty("id", nextId);
                    nextLimit.addProperty("method", LIMIT);
                    var prior = oldLimit == null ? changes.get(key(nextLimit)) : oldLimit;
                    if (prior != null) nextLimit = prior.deepCopy();
                    if (count > 0) {
                        nextLimit.addProperty("limit", count);
                        nextLimit.remove("remove");
                        changes.put(key(nextLimit), nextLimit);
                    } else remove(nextLimit);
                }
                dialog.close(); refresh.run();
            } catch (RuntimeException failure) {
                error.setText(Component.literal(String.valueOf(failure.getMessage())));
            }
        }).setId("mmcr_upgrade_apply_definition").addClass("primary"));
        dialog.show(parent.getModularUI());
    }

    private static void editEffect(UIElement parent, JsonArray values, int index, MmcrModifierEffect current, Runnable redraw) {
        MmcrModifierForm.edit(parent, Context.UPGRADE, MmcrModifierEffect.targets(Context.UPGRADE),
            current == null ? null : new MmcrModifierForm.Value(current, false), null, next -> {
                if (index < 0) values.add(next.effect().json()); else values.set(index, next.effect().json());
                redraw.run();
            });
    }

    private void editMapping(UIElement parent, JsonObject row, Map<String, String> choices, Runnable refresh) {
        var dialog = WorkbenchDialogs.form(itemName(row.get("id").getAsString()));
        dialog.setId("mmcr_upgrade_mapping");
        var selected = new LinkedHashSet<String>();
        if (row.has("effect") && choices.containsKey(row.get("effect").getAsString())) selected.add(row.get("effect").getAsString());
        var apply = WorkbenchTheme.button("应用", () -> {
            var next = row.deepCopy();
            next.addProperty("effect", selected.getFirst());
            remember();
            changes.put(key(next), next);
            this.selected = key(next);
            dialog.close(); refresh.run();
        }).setId("mmcr_upgrade_apply_mapping").addClass("primary").setActive(!selected.isEmpty());
        WorkbenchDialogs.scrollForm(dialog).addChild(WorkbenchDialogs.formChoices(choices, selected, value -> {
            selected.clear(); selected.add(value); apply.setActive(true);
        }, "mmcr_upgrade_mapping_choice", choices.size() > 5));
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        if (row.has("effect")) dialog.addButton(WorkbenchTheme.button("移除映射", () -> {
            remember(); remove(row); dialog.close(); refresh.run();
        }));
        dialog.addButton(apply);
        dialog.show(parent.getModularUI());
    }

    private void remove(JsonObject row) {
        if (!row.has("hash")) changes.remove(key(row));
        else {
            var removed = row.deepCopy();
            removed.addProperty("remove", true);
            changes.put(key(row), removed);
        }
    }

    private static boolean readOnly(JsonObject row) { return row.has("readOnly") || row.has("ambiguous"); }
    private static String hint(JsonObject row) { return row.has("id") ? row.get("id").getAsString() : row.has("path") ? row.get("path").getAsString() : ""; }
    private static void showSource(UIElement parent, JsonObject row) {
        String path = row.has("path") ? row.get("path").getAsString() : "";
        if (row.has("structurePath")) path += "\n" + row.get("structurePath").getAsString();
        WorkbenchDialogs.text(parent, "升级声明来源", path + "\n\n" + row.get("source").getAsString(), null);
    }
}
