package dev.recipecanvas.mmcr.client;

import dev.recipecanvas.client.WorkbenchTheme;

import dev.recipecanvas.client.WorkbenchDialogs;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class MmcrRegistrationEditor {
    private MmcrRegistrationEditor() {}

    static void show(UIElement parent, String method, JsonObject existing, Set<String> used, String levelType, int defaultPriority,
                     Consumer<JsonObject> apply) {
        var draft = existing == null ? new JsonObject() : existing.deepCopy();
        draft.addProperty("method", method);
        String title = switch (method) {
            case "createLevelType" -> "等级类型";
            case "createLevel" -> "等级档位";
            default -> throw new IllegalArgumentException(method);
        };
        var dialog = WorkbenchDialogs.form(title);
        dialog.setId("mmcr_registration_" + method);
        var body = WorkbenchDialogs.scrollForm(dialog);
        var id = textField(value(draft, "id"), text -> draft.addProperty("id", text.strip()));
        id.setId("mmcr_registration_id");
        if (existing == null) body.addChild(fieldGroup("注册 ID", id));
        else body.addChild(label(Component.literal(value(draft, "id"))));
        switch (method) {
            case "createLevelType" -> {
                field(body, draft, "displayName", "显示名称");
                field(body, draft, "displayNameKey", "翻译键（可选）");
            }
            case "createLevel" -> {
                draft.addProperty("type", levelType);
                body.addChild(fieldGroup("等级类型", label(Component.literal(levelType))));
                var state = field(body, draft, "state", "方块状态，例如 minecraft:oak_log[axis=x]");
                body.addChild(WorkbenchTheme.button("选择等级方块", () ->
                    MaterialPicker.showBlocks(parent.getModularUI(), stack -> {
                        if (stack.getItem() instanceof BlockItem item) {
                            String key = BuiltInRegistries.BLOCK.getKey(item.getBlock()).toString();
                            state.setText(key, false);
                            draft.addProperty("state", key);
                        }
                    })).setId("mmcr_registration_pick_block"));
                if (!draft.has("priority")) draft.addProperty("priority", defaultPriority);
                field(body, draft, "priority", "优先级（同类型内唯一）");
            }
        }
        var error = label(Component.empty());
        error.textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP));
        body.addChild(error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("应用到草稿", () -> {
            try {
                String key = value(draft, "id");
                if (!WorkbenchDialogs.validId(key) || existing == null && used.contains(key))
                    throw new IllegalArgumentException("注册 ID 无效或已使用");
                if (method.equals("createLevel")) {
                    if (value(draft, "state").isBlank()) throw new IllegalArgumentException("请选择等级方块");
                    if (draft.has("priority")) draft.addProperty("priority", Integer.parseInt(value(draft, "priority")));
                }
                apply.accept(draft);
                dialog.close();
            } catch (RuntimeException failure) { error.setText(Component.literal(String.valueOf(failure.getMessage()))); }
        }).addClass("primary"));
        dialog.show(parent.getModularUI());
    }

    private static com.lowdragmc.lowdraglib2.gui.ui.elements.TextField field(UIElement body, JsonObject draft, String key, String title) {
        var input = textField(value(draft, key), text -> draft.addProperty(key, text.strip()));
        input.setId("mmcr_registration_" + key);
        body.addChild(fieldGroup(title, input));
        return input;
    }

    private static String value(JsonObject data, String key) {
        return data.has(key) ? data.get(key).getAsString() : "";
    }
}
