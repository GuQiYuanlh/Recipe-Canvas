package dev.recipecanvas.mmcr.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect.Context;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class MmcrSmartInterfaces {
    private MmcrSmartInterfaces() {}

    static void render(UIElement body, JsonObject opened, boolean editable, Runnable changed, Runnable rebuild) {
        var edits = opened.has("smartChanges") ? opened.getAsJsonArray("smartChanges").deepCopy() : new JsonArray();
        var parameters = parameters(opened);
        Consumer<JsonObject> apply = next -> {
            edits.asList().removeIf(entry -> next.has("index") ? next.get("index").equals(entry.getAsJsonObject().get("index"))
                : !entry.getAsJsonObject().has("index") && next.get("name").equals(entry.getAsJsonObject().get("name")));
            if (!next.has("remove") || next.has("index")) edits.add(next);
            if (edits.isEmpty()) opened.remove("smartChanges");
            else opened.add("smartChanges", edits);
            changed.run();
            rebuild.run();
        };
        if (parameters.isEmpty()) body.addChild(label(Component.literal("尚未定义智能接口")));
        var names = new ArrayList<String>();
        for (var entry : parameters) {
            var parameter = entry.getAsJsonObject();
            if (parameter.has("name")) names.add(parameter.get("name").getAsString());
        }
        for (var entry : parameters) {
            var parameter = entry.getAsJsonObject();
            String name = parameter.has("name") ? parameter.get("name").getAsString() : "动态智能接口";
            var title = Component.translatableWithFallback("mmcr.smart_interface." + name, name).getString();
            String description = parameter.has("min") && parameter.has("max")
                ? " · " + MmcrModifierForm.number(parameter.get("min").getAsFloat()) + "–" + MmcrModifierForm.number(parameter.get("max").getAsFloat()) : "";
            boolean sourceOwned = !editable || parameter.has("readOnly");
            var action = WorkbenchDialogs.entry(title + description, opened.has("startupPath") ? opened.get("startupPath").getAsString() : name, () -> {
                if (sourceOwned) showSource(body, opened, parameter);
                else edit(body, parameter, names, apply);
            });
            body.addChild(action.setId("mmcr_smart_parameter_row"));
        }
        if (editable) body.addChild(WorkbenchTheme.button("添加智能接口", () -> edit(body, null, names, apply)).setId("mmcr_smart_add_parameter"));
    }

    static JsonArray parameters(JsonObject opened) {
        var parameters = opened.has("smartModifiers") ? opened.getAsJsonArray("smartModifiers").deepCopy() : new JsonArray();
        if (!opened.has("smartChanges")) return parameters;
        for (var entry : opened.getAsJsonArray("smartChanges")) {
            var edit = entry.getAsJsonObject();
            if (edit.has("index")) {
                for (int i = 0; i < parameters.size(); i++) {
                    var previous = parameters.get(i).getAsJsonObject();
                    if (edit.get("index").equals(previous.get("index"))) {
                        if (edit.has("remove")) parameters.remove(i);
                        else parameters.set(i, edit);
                        break;
                    }
                }
            } else parameters.add(edit);
        }
        return parameters;
    }

    private static void showSource(UIElement body, JsonObject opened, JsonObject parameter) {
        String path = opened.has("startupPath") ? opened.get("startupPath").getAsString() : "";
        String source = parameter.has("source") ? parameter.get("source").getAsString() : "";
        WorkbenchDialogs.text(body, "智能接口来源", path + "\n\n" + source, null);
    }

    private static void edit(UIElement parent, JsonObject previous, List<String> names, Consumer<JsonObject> save) {
        var dialog = WorkbenchDialogs.form("智能接口");
        dialog.setId("mmcr_smart_parameter");
        var body = WorkbenchDialogs.scrollForm(dialog);
        var name = textField(previous == null ? "" : previous.get("name").getAsString(), ignored -> {});
        name.setId("mmcr_smart_name");
        name.setActive(previous == null);
        var integer = new Switch().setOn(previous != null && previous.get("type").getAsString().equals("INTEGER"), false);
        var render = new Runnable[1];
        var minimum = textField(previous == null ? "1" : previous.get("min").getAsString(), ignored -> { if (render[0] != null) render[0].run(); });
        var maximum = textField(previous == null ? "4" : previous.get("max").getAsString(), ignored -> { if (render[0] != null) render[0].run(); });
        minimum.setId("mmcr_smart_min");
        maximum.setId("mmcr_smart_max");
        var error = label(Component.empty());
        var effects = previous == null ? new JsonArray() : previous.getAsJsonArray("effects").deepCopy();
        var list = column().layout(layout -> layout.widthPercent(100).gapAll(3));
        render[0] = () -> renderEffects(list, effects, minimum.getText(), maximum.getText(), render[0], error);
        body.addChildren(fieldGroup("接口名称", name), fieldGroup("仅整数", integer),
            row().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(
                fieldGroup("下限", minimum).layout(layout -> layout.flex(1).minWidth(0)),
                fieldGroup("上限", maximum).layout(layout -> layout.flex(1).minWidth(0))),
            list, error);
        render[0].run();
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        if (previous != null) dialog.addButton(WorkbenchTheme.button("删除接口", () -> {
            var next = previous.deepCopy();
            next.addProperty("remove", true);
            dialog.close();
            save.accept(next);
        }).setId("mmcr_smart_remove_parameter"));
        dialog.addButton(WorkbenchTheme.button("应用", () -> {
            try {
                String key = name.getText().strip();
                if (key.isBlank() || key.length() > 120 || previous == null && names.contains(key))
                    throw new IllegalArgumentException("请填写未使用的接口名称");
                var range = range(minimum.getText(), maximum.getText());
                if (integer.isOn() && (Math.rint(range.min()) != range.min() || Math.rint(range.max()) != range.max()))
                    throw new IllegalArgumentException("整数参数需要整数上下限");
                for (var entry : effects) {
                    var data = entry.getAsJsonObject();
                    if (data.get("speed").getAsBoolean() && (range.min() <= 0 || !Float.isFinite(1 / range.min())))
                        throw new IllegalArgumentException("处理速度倍率必须为有限正数");
                    if (data.get("operation").getAsString().equals("DIVIDE") && range.min() <= 0 && range.max() >= 0)
                        throw new IllegalArgumentException("除法的参数范围不能包含零");
                }
                var next = previous == null ? new JsonObject() : previous.deepCopy();
                next.remove("source");
                next.addProperty("name", key);
                next.addProperty("type", integer.isOn() ? "INTEGER" : "FLOAT");
                next.addProperty("min", range.min());
                next.addProperty("max", range.max());
                next.add("effects", effects);
                dialog.close();
                save.accept(next);
            } catch (RuntimeException failure) {
                error.setText(Component.literal(String.valueOf(failure.getMessage())));
            }
        }).setId("mmcr_smart_apply_parameter").addClass("primary"));
        dialog.show(parent.getModularUI());
    }

    private static MmcrModifierForm.Range range(String minimum, String maximum) {
        try {
            float min = Float.parseFloat(minimum), max = Float.parseFloat(maximum);
            if (Float.isFinite(min) && Float.isFinite(max) && min <= max) return new MmcrModifierForm.Range(min, max);
        } catch (NumberFormatException ignored) {
            // Display the same error for incomplete input and invalid limits.
        }
        throw new IllegalArgumentException("请输入有效的上下限，下限不能大于上限");
    }

    private static void renderEffects(UIElement list, JsonArray effects, String minimum, String maximum, Runnable rebuild,
                                      com.lowdragmc.lowdraglib2.gui.ui.elements.Label error) {
        list.clearAllChildren();
        MmcrModifierForm.Range range;
        try { range = range(minimum, maximum); }
        catch (IllegalArgumentException invalid) { return; }
        for (int i = 0; i < effects.size(); i++) {
            int index = i;
            var data = effects.get(i).getAsJsonObject();
            var entry = new MmcrModifierForm.Value(MmcrModifierEffect.read(data), data.get("speed").getAsBoolean());
            String title = MmcrModifierForm.summary(entry.effect(), entry.speed(), range);
            list.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                WorkbenchDialogs.entry(title, title, () -> editEffect(list, effects, range, entry, index, rebuild))
                    .layout(layout -> layout.flex(1).minWidth(0)),
                WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, Component.translatable("recipe_canvas.machine.action.delete"), () -> {
                    effects.remove(index); rebuild.run();
                }).layout(layout -> layout.width(20).height(20))));
        }
        list.addChild(WorkbenchTheme.button("添加数值映射", () -> {
            error.setText(Component.empty());
            editEffect(list, effects, range, null, -1, rebuild);
        }).setId("mmcr_smart_add_effect"));
    }

    private static void editEffect(UIElement list, JsonArray effects, MmcrModifierForm.Range range,
                                   MmcrModifierForm.Value entry, int index, Runnable rebuild) {
        MmcrModifierForm.edit(list, Context.SMART, MmcrModifierEffect.targets(Context.SMART), entry, range, next -> {
            var row = next.effect().json();
            row.addProperty("speed", next.speed());
            if (index >= 0) effects.set(index, row); else effects.add(row);
            rebuild.run();
        });
    }
}
