package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.modifier.MachineModifier;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** An editable native effect shared by the three MMCR authoring surfaces. */
public record MmcrModifierEffect(String target, IOType direction, Operation operation, double value, boolean chance) {
    public enum Context { RECIPE, UPGRADE, SMART }
    public record Target(String key, IOType direction, boolean chance) {
        public boolean matches(MmcrModifierEffect effect) {
            return key.equals(effect.target()) && direction == effect.direction() && (!effect.chance() || chance);
        }
    }

    private static final List<Target> SHARED = List.of(
        new Target("duration", IOType.INPUT, false), new Target("energy", IOType.INPUT, false),
        new Target("chemical", IOType.INPUT, true), new Target("heat", IOType.INPUT, false),
        new Target("output", IOType.OUTPUT, true));
    private static final List<Target> RECIPE = withTargets(
        new Target("item", IOType.INPUT, true), new Target("item", IOType.OUTPUT, true),
        new Target("fluid", IOType.INPUT, true), new Target("fluid", IOType.OUTPUT, true),
        new Target("chemical", IOType.OUTPUT, true), new Target("heat", IOType.OUTPUT, false),
        new Target("create:stress", IOType.INPUT, false), new Target("create:stress", IOType.OUTPUT, false),
        new Target("mana", IOType.INPUT, true), new Target("mana", IOType.OUTPUT, true),
        new Target("source", IOType.INPUT, true), new Target("source", IOType.OUTPUT, true));
    private static final List<Target> UPGRADE = withTargets(
        new Target("parallelism", IOType.INPUT, false), new Target("factory_threads", IOType.INPUT, false),
        new Target("recipe_threads", IOType.INPUT, false), new Target("parallelized", IOType.INPUT, false));

    private static List<Target> withTargets(Target... extra) {
        var targets = new ArrayList<>(SHARED);
        targets.addAll(List.of(extra));
        return List.copyOf(targets);
    }

    public static List<Target> targets(Context context) {
        return switch (context) {
            case SMART -> SHARED;
            case RECIPE -> RECIPE;
            case UPGRADE -> UPGRADE;
        };
    }

    public static List<Operation> operations(Context context, Target target, boolean chance) {
        if (context == Context.SMART && !chance && Set.of("output", "chemical", "heat").contains(target.key())) {
            return List.of(Operation.MULTIPLY);
        }
        return List.of(Operation.values());
    }

    public void validate(Context context) {
        var targetType = targets(context).stream().filter(target -> target.matches(this)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("此入口不支持该修饰目标或概率设置"));
        if (target.equals("parallelized")) {
            if (operation != Operation.MULTIPLY || value != 0 && value != 1)
                throw new IllegalArgumentException("配方并行只接受启用或禁用");
            return;
        }
        if (!operations(context, targetType, chance).contains(operation) || !Double.isFinite(value)
                || context != Context.SMART && operation == Operation.DIVIDE && value == 0) {
            throw new IllegalArgumentException("请输入此运算支持的有限数值，除数不能为零");
        }
        if (context != Context.RECIPE) MachineModifier.numeric(target, nativeScope(), value, operation.name(), chance);
    }

    String nativeScope() {
        return switch (target) {
            case "parallelism", "factory_threads" -> "machine";
            case "recipe_threads", "parallelized" -> "recipe";
            default -> direction.getKey();
        };
    }

    public RecipeModifier recipeModifier() {
        validate(Context.RECIPE);
        return new RecipeModifier(target.equals("output") ? "" : target, direction, value, operation, chance);
    }

    public static MmcrModifierEffect fromRecipe(RecipeModifier modifier) {
        String target = modifier.getTarget();
        if (target == null || target.isEmpty()) target = modifier.getIOTarget() == IOType.OUTPUT ? "output" : "";
        return new MmcrModifierEffect(target, modifier.getIOTarget(), modifier.getOperation(), modifier.getModifier(), modifier.affectsChance());
    }

    public JsonObject json() {
        var row = new JsonObject();
        row.addProperty("target", target);
        row.addProperty("direction", direction.getKey());
        row.addProperty("operation", operation.name());
        row.addProperty("value", value);
        row.addProperty("chance", chance);
        return row;
    }

    public static MmcrModifierEffect read(JsonObject row) {
        return new MmcrModifierEffect(row.get("target").getAsString(), IOType.byKey(row.get("direction").getAsString()),
            Operation.valueOf(row.get("operation").getAsString().toUpperCase(Locale.ROOT)), row.get("value").getAsDouble(),
            row.get("chance").getAsBoolean());
    }

    String smartMethod() {
        return switch (target) {
            case "duration", "energy" -> target + "ByInterface";
            case "output" -> "itemOutput" + (chance ? "Chance" : "") + "ByInterface";
            case "chemical", "heat" -> target + "Input" + (chance ? "Chance" : "") + "ByInterface";
            default -> throw new IllegalArgumentException("不支持的智能接口效果");
        };
    }
}
