package dev.recipecanvas.mmcr.client;

import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchRecipeIO;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect.Context;
import dev.recipecanvas.mmcr.design.MmcrModifierEffect.Target;
import net.minecraft.network.chat.Component;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class MmcrModifierForm {
    private MmcrModifierForm() {}

    record Value(MmcrModifierEffect effect, boolean speed) {}
    record Range(float min, float max) {}
    static String targetName(Target target) {
        return switch (target.key()) {
            case "duration" -> "加工时间（tick）";
            case "energy" -> "能耗（FE/t）";
            case "output" -> "统一产出";
            case "heat" -> target.direction().isInput() ? "热量输入（最低温度）" : "热量产出";
            case "parallelism" -> "机器并行上限";
            case "factory_threads" -> "工厂线程上限";
            case "recipe_threads" -> "配方线程上限";
            case "parallelized" -> "配方并行开关";
            default -> Component.translatable("recipe_canvas.machine.value."
                + target.key().substring(target.key().indexOf(':') + 1)).getString()
                + (target.direction().isInput() ? "输入" : "产出");
        };
    }

    static String operationName(Operation operation) {
        return switch (operation) {
            case ADD -> "加";
            case SUBTRACT -> "减";
            case MULTIPLY -> "乘以";
            case DIVIDE -> "除以";
            case ADD_RATIO -> "增加比例";
        };
    }

    static String number(double value) {
        if (value != 0 && (Math.abs(value) < 0.0001 || Math.abs(value) >= 1e7)) return Double.toString(value);
        return new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
    }

    static String summary(MmcrModifierEffect effect, boolean speed, Range range) {
        if (speed) {
            return range == null ? "处理速度 ×" + number(1 / effect.value())
                : "处理速度 ×" + number(range.min()) + " → ×" + number(range.max());
        }
        if (effect.target().equals("parallelized")) return effect.value() == 1 ? "启用配方并行" : "禁用配方并行";
        return targetName(new Target(effect.target(), effect.direction(), effect.chance())) + (effect.chance() ? "概率" : "")
            + " · " + operationName(effect.operation()) + " " + (range == null ? number(effect.value())
                : number(range.min()) + " → " + number(range.max()));
    }

    static void edit(UIElement parent, Context context, List<Target> supportedTargets, Value current, Range range, Consumer<Value> save) {
        var targets = supportedTargets.stream().filter(target -> WorkbenchRecipeIO.available(target.key())
                || current != null && target.matches(current.effect())).toList();
        var dialog = WorkbenchDialogs.form("修饰效果");
        dialog.setId("mmcr_modifier_effect");
        var body = WorkbenchDialogs.scrollForm(dialog);
        var presets = new LinkedHashMap<String, String>();
        for (int index = 0; index < targets.size(); index++) {
            var target = targets.get(index);
            presets.put(Integer.toString(index), target.key().equals("duration") ? "处理速度" : targetName(target));
        }
        var initial = current == null ? null : current.effect();
        var initialTarget = targets.stream().filter(target -> initial != null && target.matches(initial))
            .findFirst().orElse(targets.getFirst());
        var chosen = new LinkedHashSet<>(List.of(Integer.toString(targets.indexOf(initialTarget))));
        var settings = column().layout(layout -> layout.widthPercent(100).gapAll(4));
        var error = label(Component.empty());
        class FormState {
            Target target = initialTarget;
            Operation operation = initial == null ? Operation.MULTIPLY : initial.operation();
            boolean chance = initial != null && initial.chance();
            boolean directDuration = current != null && !current.speed() && target.key().equals("duration");
            boolean parallelized = initial == null || initial.value() == 1;
            String valueText = initial == null || range != null ? "1" : Double.toString(current.speed() ? 1 / initial.value() : initial.value());

            boolean speed() {
                return target.key().equals("duration") && !directDuration;
            }

            void render() {
                settings.clearAllChildren();
                if (target.key().equals("parallelized")) {
                    var toggle = new Switch().setOn(parallelized, false).setOnSwitchChanged(next -> parallelized = next);
                    toggle.setId("mmcr_modifier_parallelized");
                    settings.addChild(fieldGroup("启用配方并行", toggle));
                    return;
                }
                if (target.key().equals("output")) {
                    settings.addChild(label(Component.literal("对配方中支持修饰的产出项统一生效")));
                }
                if (target.key().equals("duration")) {
                    var toggle = new Switch().setOn(directDuration, false);
                    toggle.setId("mmcr_modifier_direct_duration");
                    toggle.setOnSwitchChanged(next -> {
                        directDuration = next;
                        operation = Operation.MULTIPLY;
                        render();
                    });
                    settings.addChild(fieldGroup("按加工时间（tick）运算", toggle));
                }
                if (target.chance()) {
                    var toggle = new Switch().setOn(chance, false);
                    toggle.setId("mmcr_modifier_chance");
                    toggle.setOnSwitchChanged(next -> {
                        chance = next;
                        render();
                    });
                    settings.addChild(fieldGroup(target.direction().isInput() ? "修改消耗概率" : "修改产出概率", toggle));
                }
                var operations = speed() ? List.of(Operation.MULTIPLY) : MmcrModifierEffect.operations(context, target, chance);
                if (!operations.contains(operation)) operation = operations.getFirst();
                if (operations.size() > 1) {
                    settings.addChild(fieldGroup("运算方式", selector(operations, operation,
                        value -> Component.literal(operationName(value)), next -> operation = next).setId("mmcr_modifier_operation")));
                }
                if (range == null) {
                    var input = textField(valueText, next -> valueText = next);
                    input.setId("mmcr_modifier_value");
                    settings.addChild(fieldGroup(speed() ? "速度倍率" : operations.size() == 1 ? "倍率" : "数值", input));
                } else {
                    String description = speed() ? "速度倍率 " : operations.size() == 1 ? "倍率 " : "参数值 ";
                    settings.addChild(label(Component.literal(description + number(range.min()) + " 至 " + number(range.max()))));
                }
            }
        }
        var state = new FormState();
        body.addChild(WorkbenchDialogs.formChoices(presets, chosen, key -> {
            if (chosen.contains(key)) return;
            chosen.clear();
            chosen.add(key);
            state.target = targets.get(Integer.parseInt(key));
            state.operation = Operation.MULTIPLY;
            state.chance = false;
            state.directDuration = false;
            state.parallelized = true;
            error.setText(Component.empty());
            state.render();
        }, "mmcr_modifier_preset", false));
        body.addChild(settings);
        body.addChild(error);
        state.render();
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("应用", () -> {
            try {
                Target target = state.target;
                Operation operation = state.operation;
                double value = target.key().equals("parallelized") ? (state.parallelized ? 1 : 0)
                    : range == null ? Double.parseDouble(state.valueText) : 1;
                boolean speed = state.speed();
                if (speed && (range == null && (value <= 0 || !Double.isFinite(value)) || range != null && (range.min() <= 0 || !Float.isFinite(1 / range.min()))))
                    throw new IllegalArgumentException("处理速度倍率必须为有限正数");
                if (range != null && operation == Operation.DIVIDE && range.min() <= 0 && range.max() >= 0)
                    throw new IllegalArgumentException("除法的参数范围不能包含零");
                if (speed && range == null) value = 1 / value;
                var effect = new MmcrModifierEffect(target.key(), target.direction(), operation, value, state.chance);
                effect.validate(context);
                save.accept(new Value(effect, speed));
                dialog.close();
            } catch (RuntimeException failure) {
                error.setText(Component.literal(String.valueOf(failure.getMessage())));
            }
        }).setId("mmcr_modifier_apply").addClass("primary"));
        dialog.show(parent.getModularUI());
    }
}
