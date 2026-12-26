package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.rhino.ast.ArrayLiteral;
import dev.latvian.mods.rhino.ast.AstNode;
import dev.latvian.mods.rhino.ast.Block;
import dev.latvian.mods.rhino.ast.ExpressionStatement;
import dev.latvian.mods.rhino.ast.FunctionCall;
import dev.latvian.mods.rhino.ast.FunctionNode;
import dev.latvian.mods.rhino.ast.KeywordLiteral;
import dev.latvian.mods.rhino.ast.Name;
import dev.latvian.mods.rhino.ast.NumberLiteral;
import dev.latvian.mods.rhino.ast.PropertyGet;
import dev.latvian.mods.rhino.ast.StringLiteral;
import dev.latvian.mods.rhino.ast.VariableDeclaration;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MmcrUpgradeSource {
    public static final String PATH = "kubejs/startup_scripts/recipe_canvas/machines/upgrades.js";
    static final String DEFINITION = "registerModifier";
    static final String ITEM = "registerModifierItem";
    static final String LIMIT = "limitModifierItems";
    private static final Set<String> METHODS = Set.of(DEFINITION, ITEM, LIMIT);

    private MmcrUpgradeSource() {}
    private record Declaration(JsonObject data, FunctionCall call, String event) {}
    private record Patch(int start, int end, String value) {}

    private static String method(FunctionCall call) {
        return call.getTarget() instanceof PropertyGet property ? property.getProperty().getIdentifier() : "";
    }

    private static boolean startup(FunctionCall call) {
        return method(call).equals("startup") && ((PropertyGet) call.getTarget()).getTarget() instanceof Name name
            && name.getIdentifier().equals("MMCREvents");
    }

    private static List<Declaration> declarations(String source) {
        var declarations = new ArrayList<Declaration>();
        MmcrScriptSyntax.walk(MmcrScriptSyntax.parse(source), node -> {
            if (!(node instanceof FunctionCall call) || !METHODS.contains(method(call))) return;
            var args = call.getArguments();
            var row = new JsonObject();
            row.addProperty("method", method(call));
            if (!args.isEmpty() && args.getFirst() instanceof StringLiteral id && ResourceLocation.tryParse(id.getValue()) != null)
                row.addProperty("id", ResourceLocation.parse(id.getValue()).toString());
            String event = directEvent(call);
            String text = text(source, call);
            row.addProperty("source", text);
            try {
                if (event.isEmpty() || !row.has("id") || text.contains("//") || text.contains("/*")) throw new IllegalArgumentException();
                readDetails(source, row, args, event, (Block) call.getParent().getParent());
            } catch (RuntimeException unsupported) {
                row.addProperty("readOnly", true);
            }
            declarations.add(new Declaration(row, call, event));
        });
        return declarations;
    }

    private static String directEvent(FunctionCall call) {
        if (!(call.getParent() instanceof ExpressionStatement statement) || !(statement.getParent() instanceof Block block)
            || !(block.getParent() instanceof FunctionNode callback) || callback.getParams().size() != 1
            || !(callback.getParams().getFirst() instanceof Name parameter) || !(callback.getParent() instanceof FunctionCall registration)
            || !startup(registration) || !(registration.getParent() instanceof ExpressionStatement rootStatement)
            || !(rootStatement.getParent() instanceof dev.latvian.mods.rhino.ast.AstRoot)
            || !(((PropertyGet) call.getTarget()).getTarget() instanceof Name receiver)
            || !receiver.getIdentifier().equals(parameter.getIdentifier())) return "";
        return receiver.getIdentifier();
    }

    private static void readDetails(String source, JsonObject row, List<AstNode> args, String event, Block body) {
        String method = row.get("method").getAsString();
        if (method.equals(ITEM) && args.size() == 2) {
            row.addProperty("effect", ResourceLocation.parse(((StringLiteral) args.get(1)).getValue()).toString());
            return;
        }
        if (method.equals(LIMIT) && args.size() == 2 && args.get(1) instanceof NumberLiteral number) {
            int limit = new java.math.BigDecimal(number.getValue()).intValueExact();
            if (limit < 1) throw new IllegalArgumentException();
            row.addProperty("limit", limit);
            return;
        }
        if (!method.equals(DEFINITION) || args.size() < 2 || args.size() > 4
            || !(args.get(1) instanceof FunctionCall definition) || !method(definition).equals("modifierDefinition")
            || !api(source, definition, event, body) || definition.getArguments().size() != 1
            || !(definition.getArguments().getFirst() instanceof ArrayLiteral array)) throw new IllegalArgumentException();
        var effects = new JsonArray();
        for (var element : array.getElements()) {
            if (!(element instanceof FunctionCall effect) || !method(effect).equals("modifier")
                || !api(source, effect, event, body)) throw new IllegalArgumentException();
            var values = effect.getArguments();
            if (values.size() != 3 && values.size() != 5) throw new IllegalArgumentException();
            String target = ((StringLiteral) values.get(0)).getValue().toLowerCase(Locale.ROOT);
            String scope = ((StringLiteral) values.get(1)).getValue().toLowerCase(Locale.ROOT);
            boolean flag = target.equals("parallelized");
            if (flag != (values.size() == 3)) throw new IllegalArgumentException();
            var direction = Set.of("machine", "recipe").contains(scope) ? IOType.INPUT : IOType.byKey(scope);
            var nativeEffect = new MmcrModifierEffect(target, direction,
                flag ? Operation.MULTIPLY : Operation.valueOf(((StringLiteral) values.get(3)).getValue().toUpperCase(Locale.ROOT)),
                flag ? (bool(source, values.get(2)) ? 1 : 0) : Double.parseDouble(text(source, values.get(2))),
                !flag && bool(source, values.get(4)));
            if (direction == null || !nativeEffect.nativeScope().equals(scope)) throw new IllegalArgumentException();
            nativeEffect.validate(MmcrModifierEffect.Context.UPGRADE);
            effects.add(nativeEffect.json());
        }
        row.add("effects", effects);
        boolean stack = args.size() >= 3 && bool(source, args.get(2));
        String stacking = args.size() == 2 ? "legacy" : !stack ? "unique" : args.size() == 3 ? "add" : ((StringLiteral) args.get(3)).getValue();
        if (args.size() == 4 && !Set.of("add", "multiply").contains(((StringLiteral) args.get(3)).getValue())) throw new IllegalArgumentException();
        row.addProperty("stacking", stacking);
    }

    private static boolean api(String source, FunctionCall call, String event, Block body) {
        var receiver = ((PropertyGet) call.getTarget()).getTarget();
        var permitted = Set.of(event + ".getAPI()", "MMCR.getAPI()");
        if (permitted.contains(text(source, receiver).replaceAll("\\s+", ""))) return true;
        if (!(receiver instanceof Name alias)) return false;
        for (var node : body) {
            if (node instanceof VariableDeclaration variables) for (var variable : variables.getVariables()) {
                if (variable.getTarget() instanceof Name name && name.getIdentifier().equals(alias.getIdentifier())
                    && variable.getInitializer() != null && permitted.contains(text(source, variable.getInitializer()).replaceAll("\\s+", ""))) return true;
            }
        }
        return false;
    }

    private static boolean bool(String source, AstNode value) {
        String literal = text(source, value);
        if (!(value instanceof KeywordLiteral) || !Set.of("true", "false").contains(literal)) throw new IllegalArgumentException();
        return literal.equals("true");
    }

    public static JsonArray read(String source) {
        var result = new JsonArray();
        if (!source.isBlank()) declarations(source).forEach(row -> result.add(row.data()));
        return result;
    }

    // Use the actual reference expression even when the rest of the structure is dynamic.
    static boolean usesStructureEffect(String source, String id) {
        if (!source.contains("modifierUse")) return false;
        boolean[] found = {false};
        try {
            MmcrScriptSyntax.walk(MmcrScriptSyntax.parse(source), node -> {
                if (node instanceof FunctionCall call && method(call).equals("modifierUse") && !call.getArguments().isEmpty()) {
                    var target = call.getArguments().getFirst();
                    if (!(target instanceof StringLiteral literal) || ResourceLocation.parse(literal.getValue()).toString().equals(id)) found[0] = true;
                }

            });
        } catch (RuntimeException dynamic) {
            return true;
        }
        return found[0];
    }

    static String write(String original, JsonArray changes) {
        String source = original.isBlank() ? "MMCREvents.startup(event => {\n});\n" : original;
        var old = declarations(source);
        var patches = new ArrayList<Patch>();
        var added = new StringBuilder();
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        for (var entry : changes) {
            var row = entry.getAsJsonObject();
            var matches = old.stream().filter(value -> row.get("method").equals(value.data().get("method"))
                && row.get("id").equals(value.data().get("id"))).toList();
            if (row.has("hash")) {
                if (matches.size() != 1 || matches.getFirst().data().has("readOnly")) throw new IllegalArgumentException("升级声明来源不唯一或不可编辑");
                var previous = matches.getFirst();
                var call = previous.call();
                boolean remove = row.has("remove") && row.get("remove").getAsBoolean();
                var span = remove ? call.getParent() : call;
                patches.add(new Patch(span.getAbsolutePosition(), span.getAbsolutePosition() + span.getLength(), remove ? "" : code(row, previous.event())));
            } else {
                if (!matches.isEmpty()) throw new IllegalArgumentException("升级声明已存在");
                added.append(newline).append("    ").append(code(row, "event")).append(';');
            }
        }
        if (!added.isEmpty()) {
            var root = MmcrScriptSyntax.parse(source);
            if (!(root.getFirstChild() instanceof ExpressionStatement statement) || statement.getNext() != null
                || !(statement.getExpression() instanceof FunctionCall call) || !startup(call) || call.getArguments().size() != 1
                || !(call.getArguments().getFirst() instanceof FunctionNode callback) || callback.getParams().size() != 1
                || !(callback.getParams().getFirst() instanceof Name parameter) || !parameter.getIdentifier().equals("event")
                || !(callback.getBody() instanceof Block)) throw new IllegalArgumentException("专用升级脚本的事件入口已改动");
            int end = callback.getBody().getAbsolutePosition() + callback.getBody().getLength() - 1;
            patches.add(new Patch(end, end, added.append(newline).toString()));
        }
        var result = new StringBuilder(source);
        patches.sort(Comparator.comparingInt(Patch::start).reversed());
        for (var patch : patches) result.replace(patch.start(), patch.end(), patch.value());
        MmcrScriptSyntax.parse(result.toString());
        return result.toString();
    }

    static String code(JsonObject row, String event) {
        String method = row.get("method").getAsString();
        String head = event + "." + method + "(" + quote(qualifiedId(row.get("id").getAsString())) + ", ";
        return switch (method) {
            case DEFINITION -> {
                var effects = new ArrayList<String>();
                for (var entry : row.getAsJsonArray("effects")) {
                    var effect = MmcrModifierEffect.read(entry.getAsJsonObject());
                    effect.validate(MmcrModifierEffect.Context.UPGRADE);
                    String arguments = effect.target().equals("parallelized") ? Boolean.toString(effect.value() == 1)
                        : effect.value() + ", " + quote(effect.operation().name().toLowerCase(Locale.ROOT)) + ", " + effect.chance();
                    effects.add(event + ".getAPI().modifier(" + quote(effect.target()) + ", " + quote(effect.nativeScope()) + ", " + arguments + ")");
                }
                if (effects.isEmpty() || effects.size() > 64) throw new IllegalArgumentException("请添加 1 到 64 条升级效果");
                String stacking = switch (row.get("stacking").getAsString()) {
                    case "unique" -> ", false";
                    case "add" -> ", true, \"add\"";
                    case "multiply" -> ", true, \"multiply\"";
                    case "legacy" -> "";
                    default -> throw new IllegalArgumentException("无效的叠加方式");
                };
                yield head + event + ".getAPI().modifierDefinition([" + String.join(", ", effects) + "])" + stacking + ")";
            }
            case ITEM -> head + quote(qualifiedId(row.get("effect").getAsString())) + ")";
            case LIMIT -> {
                int limit = row.get("limit").getAsBigDecimal().intValueExact();
                if (limit < 1) throw new IllegalArgumentException("生效数量上限必须为正整数");
                yield head + limit + ")";
            }
            default -> throw new IllegalArgumentException("无效的升级注册类型");
        };
    }

    static String qualifiedId(String value) {
        var id = ResourceLocation.tryParse(value);
        if (id == null || !id.toString().equals(value) || value.length() > 128)
            throw new IllegalArgumentException("请输入有效的命名空间 ID");
        return value;
    }

    private static String quote(String value) { return new JsonPrimitive(value).toString(); }
    private static String text(String source, AstNode node) {
        return source.substring(node.getAbsolutePosition(), node.getAbsolutePosition() + node.getLength());
    }
}
