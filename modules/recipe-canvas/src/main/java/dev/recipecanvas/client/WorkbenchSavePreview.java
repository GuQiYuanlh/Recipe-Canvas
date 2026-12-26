package dev.recipecanvas.client;

import dev.recipecanvas.mmcr.client.DraftStructurePreview;

import com.google.gson.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.RecipeCanvasMod;
import dev.recipecanvas.mmcr.design.MmcrRecipeInformation;
import dev.recipecanvas.mmcr.design.MmcrStartupSource;
import dev.recipecanvas.mmcr.design.MmcrStructureSource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Semantic before/after rows shared by recipe, machine and pool saves. */
public final class WorkbenchSavePreview {
    public record Change(String group, String title, JsonElement before, JsonElement after, boolean recipe) {}
    private WorkbenchSavePreview() {}

    public static List<Change> recipes(JsonObject before, JsonObject after) {
        return recipes(before, after, Set.of());
    }

    public static List<Change> recipes(JsonObject before, JsonObject after, Set<String> implicitIds) {
        return recipes(before, after, implicitIds, Map.of());
    }

    public static List<Change> recipes(JsonObject before, JsonObject after, Set<String> implicitIds, Map<String, String> originalIds) {
        var changes = new ArrayList<Change>();
        var old = entries(before); var next = entries(after);
        var matched = new HashSet<String>();
        int index = 0;
        for (var entry : next.entrySet()) {
            index++;
            String id = entry.getKey();
            String previous = originalIds.getOrDefault(id, id);
            matched.add(previous);
            String group = implicitIds.contains(id) ? "KubeJS 自动分配 · 第 " + index + " 项" : id;
            add(changes, group, "配方", old.get(previous), entry.getValue(), true);
        }
        for (var entry : old.entrySet()) if (!matched.contains(entry.getKey()))
            add(changes, entry.getKey(), "配方", entry.getValue(), null, true);
        add(changes, "配方文件", "默认命名空间", before.get("recipeNamespace"), after.get("recipeNamespace"), false);
        var previousOrder = old.keySet().stream().filter(matched::contains).toList();
        var nextOrder = next.keySet().stream().map(id -> originalIds.getOrDefault(id, id)).filter(old::has).toList();
        if (!previousOrder.equals(nextOrder)) {
            var from = new JsonArray(); var to = new JsonArray();
            previousOrder.forEach(from::add); nextOrder.forEach(to::add);
            add(changes, "配方执行顺序", "从上到下", from, to, false);
        }
        return changes;
    }

    private static JsonObject entries(JsonObject document) {
        var entries = new JsonObject();
        if (document.has("entries")) for (var value : document.getAsJsonArray("entries")) {
            var entry = value.getAsJsonObject(); entries.add(dev.recipecanvas.files.RecipeScriptDocument.rowKey(entry), entry);
        }
        return entries;
    }

    public static List<Change> mmcr(JsonObject preview, JsonObject catalog) {
        var changes = new ArrayList<Change>();
        var draft = preview.getAsJsonObject("draft");
        boolean poolSave = "pools".equals(preview.get("kind").getAsString());
        var recipes = draft.getAsJsonObject("recipes");
        if (recipes != null) {
            var renamed = new HashSet<String>();
            recipes.entrySet().forEach(entry -> {
                var wrapper = entry.getValue().getAsJsonObject();
                if (wrapper.has("renamedFrom") && !wrapper.has("deleted")) renamed.add(wrapper.get("renamedFrom").getAsString());
            });
            for (var entry : recipes.entrySet()) {
                String id = entry.getKey();
                var wrapper = entry.getValue().getAsJsonObject();
                if (wrapper.has("deleted") && renamed.contains(id)) continue;
                String previous = wrapper.has("renamedFrom") ? wrapper.get("renamedFrom").getAsString() : id;
                var old = catalog.getAsJsonObject("recipes").getAsJsonObject(previous);
                if (old != null && !id.equals(previous)) add(changes, id, "配方 ID", new JsonPrimitive(previous), new JsonPrimitive(id), false);
                add(changes, id, "配方", old == null ? null : old.get("recipe"), wrapper.has("deleted") ? null : wrapper.get("recipe"), true);
            }
        }
        if (draft.has("newId"))
            add(changes, draft.get("newId").getAsString(), "机器 ID", draft.get("id"), draft.get("newId"), false);
        for (var value : preview.getAsJsonArray("files")) {
            var file = value.getAsJsonObject(); String path = file.get("path").getAsString();
            String before = file.get("before").getAsString(), after = file.get("after").getAsString();
            if (MmcrRecipeInformation.PATH.equals(path)) {
                String id = draft.get("id").getAsString();
                String field = draft.get("scope").getAsString().equals("pools") ? "配方池信息" : "配方信息";
                add(changes, id, field, preview.get("previousLines"), preview.get("nextLines"), false);
            } else if (path.startsWith("kubejs/startup_scripts/") && after.contains("MMCREvents.startup")) {
                if ("upgrades".equals(preview.get("kind").getAsString())) {
                    add(changes, path, "升级物品声明", new JsonPrimitive(before), new JsonPrimitive(after), false);
                    continue;
                }
                Map<String, MmcrStartupSource.Machine> old, next;
                try {
                    old = before.isBlank() ? Map.of() : MmcrStartupSource.parse(before);
                    next = MmcrStartupSource.parse(after);
                } catch (IllegalArgumentException unsupported) {
                    if (draft.has("newId")) continue;
                    throw unsupported;
                }
                if (draft.has("advancedRegistrations")) {
                    var previous = registrations(before);
                    var updated = registrations(after);
                    var registrationIds = new LinkedHashSet<>(previous.keySet()); registrationIds.addAll(updated.keySet());
                    String machine = (draft.has("newId") ? draft.get("newId") : draft.get("id")).getAsString();
                    for (String key : registrationIds) add(changes, machine, key, previous.get(key), updated.get(key), false);
                }
                var ids = affectedMachineIds(draft, old.keySet(), next.keySet());
                for (String id : ids) {
                    String previous = priorMachineId(draft, id, old.keySet(), next.keySet());
                    compare(changes, id, "属性", properties(before, previous, old.containsKey(previous)), properties(after, id, next.containsKey(id)));
                    if (draft.has("smartChanges")) add(changes, id, "机器修饰符",
                        old.containsKey(previous) ? MmcrStartupSource.smartModifiers(before, previous) : null,
                        next.containsKey(id) ? MmcrStartupSource.smartModifiers(after, id) : null, false);
                    add(changes, id, "动态控制器文本", old.containsKey(previous) ? MmcrStartupSource.screenText(before, previous) : null,
                        next.containsKey(id) ? MmcrStartupSource.screenText(after, id) : null, false);
                    add(changes, id, "配方池绑定", old.containsKey(previous) ? new Gson().toJsonTree(old.get(previous).pools()) : null,
                        next.containsKey(id) ? new Gson().toJsonTree(next.get(id).pools()) : null, false);
                }
            } else if (!poolSave && path.endsWith(".js") && path.startsWith("kubejs/server_scripts/")
                    && (before.contains("MMCREvents.server") && before.contains("createStructure")
                        || after.contains("MMCREvents.server") && after.contains("createStructure"))) {
                Map<String, MmcrStructureSource.Machine> old, next;
                try {
                    old = before.isBlank() ? Map.of() : MmcrStructureSource.parse(before);
                    next = after.isBlank() ? Map.of() : MmcrStructureSource.parse(after);
                } catch (IllegalArgumentException unsupported) {
                    if (draft.has("newId")) continue;
                    throw unsupported;
                }
                for (String id : affectedMachineIds(draft, old.keySet(), next.keySet())) {
                    String previous = priorMachineId(draft, id, old.keySet(), next.keySet());
                    add(changes, id, "结构", old.containsKey(previous) ? structure(id, old.get(previous).data()) : null,
                        next.containsKey(id) ? structure(id, next.get(id).data()) : null, false);
                }
            } else if (path.startsWith("kubejs/assets/") && path.contains("/lang/") && preview.has("controllerNameKey")) {
                String key = preview.get("controllerNameKey").getAsString();
                add(changes, draft.has("newId") ? draft.get("newId").getAsString() : draft.get("id").getAsString(), "控制器物品名称 · " + key, object(before).get(key), object(after).get(key), false);
            } else if (path.equals(dev.recipecanvas.mmcr.design.MmcrSourceFiles.POOL_METADATA)) {
                var old = object(before); var next = object(after);
                var ids = new LinkedHashSet<>(old.keySet()); ids.addAll(next.keySet());
                for (String id : ids) add(changes, "配方池 · " + id, "配方池属性", old.get(id), next.get(id), false);
            }
        }
        return changes;
    }

    private static Set<String> affectedMachineIds(JsonObject draft, Set<String> old, Set<String> next) {
        var ids = new LinkedHashSet<>(old); ids.addAll(next);
        if (draft.has("newId") && next.contains(draft.get("newId").getAsString())) ids.remove(draft.get("id").getAsString());
        return ids;
    }

    private static String priorMachineId(JsonObject draft, String id, Set<String> old, Set<String> next) {
        if (draft.has("newId") && id.equals(draft.get("newId").getAsString()) && next.contains(id)
                && old.contains(draft.get("id").getAsString())) return draft.get("id").getAsString();
        return id;
    }


    private static Map<String, JsonObject> registrations(String source) {
        var result = new LinkedHashMap<String, JsonObject>();
        if (!source.isBlank()) for (var value : MmcrStartupSource.advancedRegistrations(source)) {
            var data = value.getAsJsonObject().deepCopy();
            String method = data.remove("method").getAsString();
            String id = data.remove("id").getAsString();
            String title = switch (method) {
                case "createLevelType" -> "等级类型";
                case "createLevel" -> "等级档位";
                case "registerModifier" -> "修饰效果";
                case "registerModifierItem" -> "升级物品";
                default -> method;
            };
            result.put(title + " · " + id, data);
        }
        return result;
    }

    private static JsonObject properties(String source, String id, boolean present) {
        var result = new JsonObject();
        if (present) for (var value : MmcrStartupSource.declarations(source, id)) {
            var property = value.getAsJsonObject(); String method = property.get("method").getAsString();
            // Repeated declarations keep their order and each argument list.
            if (!result.has(method)) result.add(method, new JsonArray());
            if (property.has("args")) result.getAsJsonArray(method).add(property.get("args"));
            else {
                var declaration = property.deepCopy();
                declaration.remove("index");
                result.getAsJsonArray(method).add(declaration);
            }
        }
        return result;
    }

    private static JsonObject object(String text) { return text.isBlank() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject(); }

    private static JsonObject structure(String id, JsonObject data) {
        var copy = data.deepCopy(); copy.addProperty("id", id); return copy;
    }

    private static void compare(List<Change> changes, String group, String title, JsonObject before, JsonObject after) {
        var keys = new LinkedHashSet<>(before.keySet()); keys.addAll(after.keySet());
        for (String key : keys) add(changes, group, title + " · " + name(key), before.get(key), after.get(key), false);
    }

    private static void add(List<Change> changes, String group, String title, JsonElement before, JsonElement after, boolean recipe) {
        if (!Objects.equals(before, after)) changes.add(new Change(group, title, before == null ? JsonNull.INSTANCE : before.deepCopy(), after == null ? JsonNull.INSTANCE : after.deepCopy(), recipe));
    }

    public static void show(UIElement parent, List<Change> changes, JsonObject raw, Runnable save) {
        show(parent, changes, raw, save, null);
    }

    public static void show(UIElement parent, List<Change> changes, JsonObject raw, Runnable save,
                            Runnable undo) {
        var groups = new LinkedHashMap<String, List<Change>>();
        changes.forEach(change -> groups.computeIfAbsent(change.group(), ignored -> new ArrayList<>()).add(change));
        var dialog = WorkbenchDialogs.list(save == null ? "查看改动" : "保存预览");
        dialog.setId("workbench_save_preview");
        var list = WorkbenchDialogs.scrollForm(dialog);
        list.setId("workbench_change_list");
        var warnings = new LinkedHashSet<String>();
        if (raw.has("restartRequired") && raw.get("restartRequired").getAsBoolean()) warnings.add("保存后需重启游戏");
        if (raw.get("warnings") instanceof JsonArray entries)
            entries.forEach(entry -> warnings.add(entry.getAsString()));
        warnings.forEach(warning -> list.addChild(wrapped(warning)));
        var affectedFiles = new LinkedHashMap<String, String>();
        if (raw.get("files") instanceof JsonArray files) for (var entry : files) {
            var file = entry.getAsJsonObject();
            boolean delete = file.has("delete") && file.get("delete").getAsBoolean();
            if (delete || !file.get("before").equals(file.get("after")))
                affectedFiles.put(file.get("path").getAsString(), delete ? "删除文件" : "");
        }
        if (raw.get("files") instanceof JsonObject files) files.entrySet().forEach(file ->
            affectedFiles.put(file.getKey(), file.getValue().getAsString()));
        if (changes.isEmpty() && affectedFiles.isEmpty()) list.addChild(wrapped("无改动"));
        groups.forEach((name, rows) -> {
            var block = column().setId("workbench_change_group").layout(layout -> layout.widthPercent(100).gapAll(4).paddingAll(5));
            block.style(style -> style.backgroundTexture(WorkbenchTheme.INPUT_SURFACE));
            var details = column().layout(layout -> layout.widthPercent(100).gapAll(4)).setDisplay(false);
            String groupTitle = name + "（" + rows.size() + " 项）";
            var header = WorkbenchTheme.button("▸ " + groupTitle, () -> {});
            header.setId("workbench_change_expand");
            header.layout(layout -> layout.widthPercent(100).minWidth(0));
            header.text.textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
            java.util.function.Consumer<Boolean> setOpen = opened -> {
                if (opened && details.getChildren().isEmpty()) {
                    details.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(5)).addChildren(
                        wrapped("修改前").layout(layout -> layout.width(0).flex(1)), wrapped("修改后").layout(layout -> layout.width(0).flex(1))));
                    for (var change : rows) details.addChild(changeRow(change));
                    if (dialog.getModularUI() != null) WorkbenchTheme.prepareDialog(dialog, parent);
                }
                details.setDisplay(opened);
                header.setText((opened ? "▾ " : "▸ ") + groupTitle);
            };
            header.setOnClick(event -> setOpen.accept(!details.isDisplayed()));
            block.addChildren(header, details); list.addChild(block);
            if (groups.size() == 1) setOpen.accept(true);
        });
        if (!affectedFiles.isEmpty()) {
            list.addChild(sectionTitle("涉及文件"));
            affectedFiles.forEach((path, action) -> list.addChild(wrapped(action.isEmpty() ? path : action + " · " + path)));
        }
        dialog.addButton(WorkbenchTheme.button(save == null ? "关闭" : "取消", dialog::close));
        if (undo != null) dialog.addButton(WorkbenchTheme.button("撤回上一次修改", () -> { dialog.close(); undo.run(); })
            .setId("workbench_change_revert_all"));
        if (save != null) dialog.addButton(WorkbenchTheme.button("保存", () -> { dialog.close(); save.run(); }).addClass("primary"));
        dialog.show(parent.getModularUI());
    }

    private static UIElement changeRow(Change change) {
        var line = column().setId("workbench_change_row").layout(layout -> layout.widthPercent(100).gapAll(2));
        var sides = row().layout(layout -> layout.widthPercent(100).gapAll(5));
        var divider = new UIElement().layout(layout -> layout.width(1).alignSelf(dev.vfyjxf.taffy.style.AlignItems.STRETCH));
        divider.style(style -> style.backgroundTexture(new ColorRectTexture(WorkbenchTheme.DIVIDER)));
        sides.addChildren(side(change.before(), change.after(), change.recipe(), false), divider,
            side(change.after(), change.before(), change.recipe(), true));
        return line.addChildren(wrapped(change.title()), sides);
    }

    private static UIElement side(JsonElement value, JsonElement other, boolean recipe, boolean after) {
        var body = column().setId(after ? "workbench_change_after" : "workbench_change_before")
                .layout(layout -> layout.width(0).flex(1).minWidth(0).gapAll(3).paddingAll(5));
        body.style(style -> style.backgroundTexture(new ColorRectTexture(after ? WorkbenchTheme.CHANGE_AFTER : WorkbenchTheme.CHANGE_BEFORE)));
        if (value == null || value.isJsonNull()) body.addChild(wrapped(after ? "已移除" : "无"));
        else if (other != null && !other.isJsonNull()) {
            if (!recipe && value instanceof JsonObject object && object.get("stages") instanceof JsonArray stages)
                body.addChild(wrapped("共 " + stages.size() + " 个结构阶段"));
            JsonElement difference = difference(value, other);
            if (recipe && difference instanceof JsonObject object && object.has("recipe")) {
                var payload = object.remove("recipe");
                if (!object.isEmpty()) value(body, object);
                value(body, payload);
            } else value(body, difference);
        } else if (recipe) recipe(body, value.getAsJsonObject());
        else if (RecipeCanvasMod.isMmcrLoaded() && value.isJsonObject() && value.getAsJsonObject().has("stages") && !value.getAsJsonObject().has("readOnlyReason"))
            DraftStructurePreview.addStages(body, value.getAsJsonObject());
        else value(body, value);
        return body;
    }

    static JsonElement difference(JsonElement value, JsonElement other) {
        if (value instanceof JsonObject object && other instanceof JsonObject comparison) {
            var result = new JsonObject();
            var keys = new LinkedHashSet<>(object.keySet()); keys.addAll(comparison.keySet());
            for (String key : keys) {
                var current = object.get(key); var previous = comparison.get(key);
                if (!Objects.equals(current, previous)) result.add(key, current == null ? JsonNull.INSTANCE : difference(current, previous));
            }
            return result;
        }
        if (value instanceof JsonArray array && other instanceof JsonArray comparison) {
            int leading = 0, trailing = 0, common = Math.min(array.size(), comparison.size());
            while (leading < common && array.get(leading).equals(comparison.get(leading))) leading++;
            while (trailing < common - leading && array.get(array.size() - 1 - trailing).equals(comparison.get(comparison.size() - 1 - trailing))) trailing++;
            var result = new JsonObject();
            boolean aligned = array.size() == comparison.size();
            for (int index = leading; index < array.size() - trailing; index++) {
                if (!aligned || !array.get(index).equals(comparison.get(index))) result.add("第 " + (index + 1) + " 项",
                    aligned ? difference(array.get(index), comparison.get(index)) : array.get(index).deepCopy());
            }
            return result.isEmpty() ? JsonNull.INSTANCE : result;
        }
        return value.deepCopy();
    }

    private static UIElement wrapped(String text) {
        return label(Component.literal(text))
            .textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP).adaptiveHeight(true))
            .layout(layout -> layout.heightAuto().minHeight(13).flexShrink(0));
    }

    private static void recipe(UIElement body, JsonObject wrapper) {
        String operation = wrapper.has("operation") ? wrapper.get("operation").getAsString() : "";
        if (operation.equals("REMOVE") || operation.equals("REPLACE") || wrapper.has("filter")) {
            var mode = dev.recipecanvas.recipe.data.RecipeRemovalMode.ID;
            String target;
            if (wrapper.has("filter")) {
                var condition = wrapper.getAsJsonObject("filter").entrySet().iterator().next();
                mode = dev.recipecanvas.recipe.data.RecipeRemovalMode.forKey(condition.getKey());
                target = condition.getValue().getAsString();
            } else target = wrapper.get("id").getAsString();
            body.addChild(fieldGroup(mode.label(), label(Component.literal(target))));
            if (operation.equals("REPLACE") && mode != dev.recipecanvas.recipe.data.RecipeRemovalMode.ID)
                body.addChild(fieldGroup("继承的 ID", label(Component.literal(wrapper.get("id").getAsString()))));
            if (operation.equals("REMOVE")) return;
        }
        var recipe = wrapper.has("recipe") ? wrapper.getAsJsonObject("recipe") : wrapper;
        if (!recipe.has("type")) { value(body, wrapper); return; }
        String type = recipe.get("type").getAsString();
        body.addChild(label(Component.literal(RecipeEditorTypes.get(ResourceLocation.tryParse(type)).map(t -> t.displayName().getString()).orElse(type))));
        var shown = new HashSet<String>(); shown.add("type");
        // Native decoding provides the real crafting grid, ingredient alternatives and output stack.
        if (type.startsWith("minecraft:") && !type.equals("minecraft:smithing_transform")) {
            try {
                var level = Minecraft.getInstance().level;
                var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, level.registryAccess());
                var nativeRecipe = net.minecraft.world.item.crafting.Recipe.CODEC.parse(ops, recipe).getOrThrow();
                var ingredients = nativeRecipe.getIngredients(); var output = nativeRecipe.getResultItem(level.registryAccess());
                if (!ingredients.isEmpty() && !output.isEmpty()) {
                    var grid = column().layout(layout -> layout.gapAll(2));
                    int width = nativeRecipe instanceof net.minecraft.world.item.crafting.ShapedRecipe shaped ? shaped.getWidth() : Math.min(3, ingredients.size());
                    for (int i = 0; i < ingredients.size(); i += width) {
                        var line = row().layout(layout -> layout.gapAll(2));
                        for (int j = i; j < Math.min(i + width, ingredients.size()); j++) {
                            var stacks = ingredients.get(j).getItems();
                            var ingredient = new dev.recipecanvas.recipe.gui.editor.IngredientDisplaySlot();
                            ingredient.setTagDisplayStacks(stacks); ingredient.setActive(false);
                            ingredient.layout(layout -> layout.width(24).height(24));
                            line.addChild(ingredient);
                        }
                        grid.addChild(line);
                    }
                    body.addChild(row().layout(layout -> layout.gapAll(6)).addChildren(grid, label(Component.literal("→")), slot(output), label(Component.literal("× " + output.getCount()))));
                    shown.addAll(List.of("key", "pattern", "ingredient", "ingredients", "result"));
                }
            } catch (RuntimeException ignored) { /* Complete field rendering below also covers extended recipes. */ }
        }
        for (var field : recipe.entrySet()) if (!shown.contains(field.getKey())) body.addChild(fieldGroup(name(field.getKey()), render(field.getValue())));
        for (String field : List.of("operation")) if (wrapper.has(field)) body.addChild(fieldGroup(name(field), render(wrapper.get(field))));
    }

    private static UIElement slot(ItemStack stack) {
        var icon = RecipeCanvas.createItemIcon(stack, 20).layout(layout -> layout.paddingAll(2).width(24).height(24));
        icon.style(style -> style.tooltips(stack.isEmpty() ? Component.literal("空槽位") : stack.getHoverName()));
        return column().layout(layout -> layout.width(24).height(24)).style(style -> style.backgroundTexture(WorkbenchTheme.INPUT_SURFACE)).addChild(icon);
    }

    private static UIElement render(JsonElement value) {
        var body = column().layout(layout -> layout.widthPercent(100).gapAll(3)); value(body, value); return body;
    }

    private static void value(UIElement body, JsonElement value) {
        if (value == null || value.isJsonNull()) { body.addChild(label(Component.literal("未设置"))); return; }
        if (value.isJsonArray()) {
            if (value.getAsJsonArray().isEmpty()) body.addChild(label(Component.literal("空")));
            for (var child : value.getAsJsonArray()) body.addChild(render(child));
        } else if (value.isJsonObject()) {
            var object = value.getAsJsonObject();
            boolean chemical = new JsonPrimitive("mekanism:chemical").equals(object.get("type"));
            for (var field : object.entrySet()) {
                var entry = field.getValue();
                UIElement content;
                if (entry.isJsonPrimitive() && (field.getKey().equals("tag") || chemical && field.getKey().equals("id")
                        && new JsonPrimitive("tag").equals(object.get("kind")))) content = wrapped("#" + entry.getAsString());
                else if (chemical && field.getKey().equals("id") && entry.isJsonPrimitive()) {
                    var id = ResourceLocation.tryParse(entry.getAsString());
                    content = id == null ? wrapped(entry.getAsString()) : label(dev.recipecanvas.recipe.gui.editor.MaterialPicker.chemicalName(id));
                } else content = render(entry);
                body.addChild(fieldGroup(name(field.getKey()), content));
            }
        } else {
            String text = value.getAsString(); var id = ResourceLocation.tryParse(text);
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                var stack = BuiltInRegistries.ITEM.get(id).getDefaultInstance();
                body.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(slot(stack), label(stack.getHoverName()).layout(layout -> layout.flex(1))));
            } else if (id != null && BuiltInRegistries.FLUID.containsKey(id)) {
                var stack = new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(id), 1000);
                var icon = new com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot().setAllowClickFilled(false).setAllowClickDrained(false);
                icon.setFluid(stack, false); icon.layout(layout -> layout.width(24).height(24));
                body.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(icon, label(stack.getHoverName()).layout(layout -> layout.flex(1))));
            } else {
                String key = "recipe_canvas.machine.value." + text.toLowerCase(Locale.ROOT);
                String display = net.minecraft.locale.Language.getInstance().has(key) ? Component.translatable(key).getString() : switch (text) {
                    case "ADD" -> "新增"; case "REPLACE" -> "替换"; case "REMOVE" -> "删除"; default -> text;
                };
                body.addChild(wrapped(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                    ? value.getAsBoolean() ? "开启" : "关闭" : display));
            }
        }
    }

    private static String name(String key) {
        if (MmcrStartupSource.isDisplayNameMethod(key)) return Component.translatable("recipe_canvas.machine.property.machineName").getString();
        var language = net.minecraft.locale.Language.getInstance();
        for (String prefix : List.of("recipe_canvas.machine.property.", "recipe_canvas.machine.field.", "recipe_canvas.field."))
            if (language.has(prefix + key)) return Component.translatable(prefix + key).getString();
        return switch (key) {
            case "recipePool", "recipe_pool" -> "配方池"; case "requirements", "ingredients", "ingredient" -> "输入";
            case "outputs", "result" -> "输出"; case "count", "amount" -> "数量"; case "type" -> "类型";
            case "operation" -> "操作"; case "name" -> "名称"; case "deleted" -> "删除";
            case "recipeNamespace" -> "配方命名空间"; default -> key;
        };
    }
}
