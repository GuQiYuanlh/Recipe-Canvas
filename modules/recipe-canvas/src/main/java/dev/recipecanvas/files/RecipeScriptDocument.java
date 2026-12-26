package dev.recipecanvas.files;

import com.google.gson.*;
import dev.recipecanvas.recipe.data.RecipeRemovalMode;
import dev.latvian.mods.kubejs.core.RecipeManagerKJS;
import dev.latvian.mods.kubejs.recipe.KubeRecipe;
import dev.latvian.mods.kubejs.recipe.RecipesKubeEvent;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.EvaluatorException;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.Token;
import dev.latvian.mods.rhino.ast.*;
import com.mojang.serialization.DynamicOps;

import java.math.BigDecimal;
import dev.recipecanvas.project.RecipeNumbers;
import java.util.*;
import java.util.regex.Pattern;

/** Static KubeJS document. Reading never evaluates the script. */
public final class RecipeScriptDocument {
    public static final String DEFAULT_NAMESPACE = "recipe_canvas";
    private static final String REMOVE_TYPE = "minecraft:crafting_shaped";
    private static final String BASIC_OPEN = "ServerEvents.recipes(function (event) {\n";
    private static final String REMOVE_AND_ADD = "/* remove and add */";
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    static final Gson INLINE = new GsonBuilder().disableHtmlEscaping().create();
    static final ContextFactory RHINO = new ContextFactory();
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private RecipeScriptDocument() {}

    record Statement(JsonObject row, int start, int end, int customStart, int customEnd, boolean implicit, int recipeStart) {
        String key() { return rowKey(row); }
    }

    record Callback(String receiver, List<Statement> statements, int insertAt, boolean expression) {}

    record Located(String id, String type, String operation, int start) {}

    static List<Located> locate(String source) {
        try {
            AstRoot root = new Parser(RHINO.enter()).parse(source, "recipe.js", 1);
            List<Located> entries = new ArrayList<>();
            locateIn(root, null, entries);
            return List.copyOf(entries);
        } catch (EvaluatorException malformed) {
            return List.of();
        }
    }

    private static void locateIn(AstNode node, String receiver, List<Located> entries) {
        if (node instanceof IfStatement condition) {
            locateIn(condition.getThenPart(), receiver, entries);
            locateIn(condition.getElsePart(), receiver, entries);
            return;
        }
        if (node instanceof Loop loop) {
            locateIn(loop.getBody(), receiver, entries);
            return;
        }
        if (node instanceof Scope || node instanceof Block) {
            for (var child : node) if (child instanceof AstNode ast) locateIn(ast, receiver, entries);
            return;
        }
        AstNode expression = node instanceof ExpressionStatement statement ? statement.getExpression()
                : node instanceof ReturnStatement statement ? statement.getReturnValue() : null;
        if (!(unwrap(expression) instanceof FunctionCall call)) return;
        if (receiver == null) {
            if (member(call, "ServerEvents", "recipes") && call.getArguments().size() == 1
                    && unwrap(call.getArguments().getFirst()) instanceof FunctionNode callback && callback.getParams().size() == 1
                    && callback.getParams().getFirst() instanceof Name parameter) locateIn(callback.getBody(), parameter.getIdentifier(), entries);
            return;
        }
        try {
            String id = "";
            var base = call;
            while (base.getTarget() instanceof PropertyGet property && unwrap(property.getTarget()) instanceof FunctionCall) {
                if (property.getProperty().getIdentifier().equals("id")) id = resource(string(onlyArgument(base)), "kubejs");
                base = asCall(property.getTarget());
            }
            if (member(base, receiver, "remove")) {
                var filter = onlyArgument(base).getAsJsonObject();
                if (filter.has("id")) entries.add(new Located(resource(string(filter.get("id")), "minecraft"), "", "REMOVE", call.getAbsolutePosition()));
                return;
            }
            String type = "";
            if (member(base, receiver, "custom") && base.getArguments().size() == 1
                    && unwrap(base.getArguments().getFirst()) instanceof ObjectLiteral fields) {
                for (var field : fields.getElements()) {
                    if (name(field.getLeft(), "type") || field.getLeft() instanceof StringLiteral key && key.getValue().equals("type")) {
                        type = resource(string(literal(field.getRight())), "minecraft");
                        break;
                    }
                }
            } else if (base.getTarget() instanceof PropertyGet method && name(method.getTarget(), receiver)) {
                String methodName = method.getProperty().getIdentifier();
                if (Set.of("shaped", "shapeless", "vanillaShaped", "vanillaShapeless", "smelting", "blasting",
                        "smoking", "campfireCooking", "stonecutting", "smithing", "smithingTrim").contains(methodName)) type = "KubeJS · " + methodName;
            }
            if (!type.isEmpty() || !id.isEmpty()) entries.add(new Located(id, type, "ADD", call.getAbsolutePosition()));
        } catch (IllegalArgumentException | IllegalStateException unsupported) {
            return;
        }
    }

    record Parsed(JsonObject document, List<Callback> callbacks) {
        Set<String> definitionIds() {
            Set<String> ids = new HashSet<>();
            for (var callback : callbacks) for (var statement : callback.statements())
                if (!statement.implicit() && statement.row().has("recipe")) ids.add(statement.key());
            return ids;
        }

        Set<String> explicitIds() {
            Set<String> ids = new HashSet<>();
            for (var callback : callbacks) for (var statement : callback.statements())
                if (!statement.implicit() && statement.row().has("id")) ids.add(statement.key());
            return ids;
        }

        Set<String> addedIds() {
            Set<String> ids = new HashSet<>();
            for (var callback : callbacks) for (var statement : callback.statements())
                if (!statement.implicit() && statement.row().get("operation").getAsString().equals("ADD")) ids.add(statement.key());
            return ids;
        }
    }

    public static String render(JsonObject document) {
        return render(document, Set.of());
    }

    static String render(JsonObject document, Set<String> implicitIds) {
        validate(document);
        RecipeNumbers.validate(document);
        StringBuilder script = new StringBuilder(BASIC_OPEN);
        for (var value : document.getAsJsonArray("entries")) {
            var row = value.getAsJsonObject();
            script.append("  ").append(renderRow(row, "event", implicitIds.contains(rowKey(row)), "\n")).append('\n');
        }
        return script.append("});\n").toString();
    }

    static String preferSchemaCalls(String source, Set<String> existing, DynamicOps<JsonElement> ops) {
        var parsed = inspect(source);
        var schemas = new RecipeSchemaCalls();
        var updated = new StringBuilder(source);
        for (var callback : parsed.callbacks().reversed()) {
            for (var statement : callback.statements().reversed()) {
                if (statement.customStart() < 0 || existing.contains(statement.key())) continue;
                String call = schemas.render(callback.receiver(), statement.row().getAsJsonObject("recipe"), ops);
                if (call != null) {
                    int start = statement.customStart() - 1;
                    while (Character.isWhitespace(source.charAt(start))) start--;
                    int end = statement.customEnd();
                    while (Character.isWhitespace(source.charAt(end))) end++;
                    int method = start - "custom".length();
                    if (method >= 0 && end < source.length() && source.regionMatches(method, "custom(", 0, 7)
                            && source.charAt(end) == ')') {
                        int lineStart = source.lastIndexOf('\n', method) + 1;
                        int indentEnd = lineStart;
                        while (indentEnd < method && (source.charAt(indentEnd) == ' ' || source.charAt(indentEnd) == '\t')) indentEnd++;
                        String newline = source.contains("\r\n") ? "\r\n" : "\n";
                        updated.replace(method, end + 1, call.replace("\n", newline + source.substring(lineStart, indentEnd)));
                    }
                }
            }
        }
        return updated.toString();
    }

    static String renderRow(JsonObject row, String receiver, boolean implicit, String newline) {
        String operation = row.get("operation").getAsString();
        if (operation.equals("REMOVE") && row.has("filter")) return receiver + ".remove(" + removalFilter(row) + ");";
        String id = GSON.toJson(row.get("id"));
        StringBuilder script = new StringBuilder();
        if (operation.equals("ADD")) {
            script.append(additionPrefix(row, receiver, newline));
        } else {
            script.append(receiver).append(".remove(").append(removalFilter(row)).append(");");
            if (row.has("filter")) script.append(replacementNote(row));
            if (!operation.equals("REMOVE")) script.append(newline).append("  ");
        }
        if (!operation.equals("REMOVE")) {
            script.append(receiver).append(".custom(").append(recipeJson(row, newline)).append(')');
            if (!implicit) script.append(".id(").append(id).append(')');
            script.append(';');
        }
        return script.toString();
    }

    static String additionPrefix(JsonObject row, String receiver, String newline) {
        if (!row.has("filter")) return "";
        return receiver + ".remove(" + removalFilter(row) + "); " + REMOVE_AND_ADD + newline + "  ";
    }

    static boolean linkedAddition(String source, int removalEnd, int recipeStart) {
        return source.substring(removalEnd, recipeStart).contains(REMOVE_AND_ADD);
    }

    // Distinguish an intentional filtered replacement from two unrelated statements.
    private static String replacementNote(JsonObject row) {
        return " /* replace " + row.get("id").getAsString() + " */";
    }

    static String linkedReplacement(String source, int from, int until) {
        var gap = source.substring(from, until);
        int start = gap.startsWith(";") ? 1 : 0;
        if (!gap.startsWith(" /* replace ", start)) return "";
        int end = gap.indexOf(" */", start + 12);
        if (end < 0) return "";
        String id = gap.substring(start + 12, end);
        return ID.matcher(id).matches() ? id : "";
    }

    private static String removalFilter(JsonObject row) {
        var condition = row.has("filter") ? row.getAsJsonObject("filter").entrySet().iterator().next()
                : Map.entry("id", row.get("id"));
        return "{\"" + condition.getKey() + "\": " + GSON.toJson(condition.getValue()) + "}";
    }

    static String patchFilter(String source, int start, int recipeStart, String receiver, JsonObject row, String newline) {
        boolean addition = "ADD".equals(row.get("operation").getAsString());
        if (addition && start == recipeStart)
            return source.substring(0, start) + additionPrefix(row, receiver, newline) + source.substring(recipeStart);

        String prefix = "ServerEvents.recipes(function (" + receiver + ") {";
        var root = new Parser(RHINO.enter()).parse(prefix + source.substring(start, recipeStart) + "\n});", "recipe", 1);
        var callback = (FunctionNode) statementCall(root.getFirstChild()).getArguments().getFirst();
        var first = statementCall(callback.getBody().getFirstChild());
        var remove = statementCall(callback.getBody().getLastChild());
        require(member(remove, receiver, "remove"));
        var argument = remove.getArguments().getFirst();
        int shift = start - prefix.length();
        var rewrite = new StringBuilder(source);
        int offset = end(remove) + shift;
        if (offset < recipeStart && source.charAt(offset) == ';') offset++;
        if (addition) {
            int marker = source.indexOf(REMOVE_AND_ADD, offset);
            require(first == remove && marker >= offset && marker + REMOVE_AND_ADD.length() <= recipeStart);
            if (!row.has("filter")) {
                // Discard only the linked statement and our marker, leaving hand-written notes intact.
                rewrite.delete(marker, marker + REMOVE_AND_ADD.length());
                rewrite.delete(start, offset);
                return rewrite.toString();
            }
        } else if ("REPLACE".equals(row.get("operation").getAsString())) {
            var oldId = linkedReplacement(source, offset, recipeStart);
            int oldLength = oldId.isEmpty() ? 0 : (" /* replace " + oldId + " */").length();
            rewrite.replace(offset, offset + oldLength, row.has("filter") ? replacementNote(row) : "");
        }
        require(argument instanceof ObjectLiteral && ((ObjectLiteral) argument).getElements().size() == 1);
        var property = ((ObjectLiteral) argument).getElements().getFirst();
        var key = property.getLeft();
        var value = property.getRight();
        require(value instanceof StringLiteral && (key instanceof StringLiteral || key instanceof Name));
        var condition = row.has("filter") ? row.getAsJsonObject("filter").entrySet().iterator().next()
                : Map.entry("id", row.get("id"));
        String target = string(condition.getValue());
        require(RecipeRemovalMode.forKey(condition.getKey()).normalize(target).equals(target));
        if (!((StringLiteral) value).getValue().equals(target))
            rewrite.replace(value.getAbsolutePosition() + shift, end(value) + shift, quoteLike((StringLiteral) value, target));
        String name = key instanceof Name n ? n.getIdentifier() : ((StringLiteral) key).getValue();
        if (!name.equals(condition.getKey()))
            rewrite.replace(key.getAbsolutePosition() + shift, end(key) + shift,
                    key instanceof StringLiteral literal ? quoteLike(literal, condition.getKey()) : condition.getKey());
        if (first != remove && addedRemovals(first, receiver)) {
            var match = addedRemovalId(first, receiver);
            require("REMOVE".equals(row.get("operation").getAsString()) && match.equals(((StringLiteral) value).getValue())
                    || row.has("id") && match.equals(row.get("id").getAsString()));
            int limit = end((AstNode)callback.getBody().getFirstChild()) + shift;
            while (limit < remove.getAbsolutePosition() + shift && Character.isWhitespace(source.charAt(limit))) limit++;
            rewrite.delete(start, limit);
        }
        return rewrite.toString();
    }

    // Filter keys and targets have already passed RecipeRemovalMode validation.
    private static String quoteLike(StringLiteral original, String value) {
        return original.getQuoteCharacter() + value + original.getQuoteCharacter();
    }

    private static String recipeJson(JsonObject row, String newline) {
        return GSON.toJson(row.get("recipe")).indent(2).strip().replace("\n", newline);
    }

    static String patchRecipe(String source, AstNode node, JsonElement before, JsonElement after) {
        return patchRecipe(source, node, before, after, false);
    }

    private static String patchRecipe(String source, AstNode node, JsonElement before, JsonElement after, boolean addFields) {
        if (RecipeNumbers.same(before, after)) return source.substring(node.getAbsolutePosition(), end(node));
        if (node instanceof ObjectLiteral object && before instanceof JsonObject old && after instanceof JsonObject next
                && (addFields ? next.keySet().containsAll(old.keySet()) : old.keySet().equals(next.keySet()))) {
            int start = node.getAbsolutePosition();
            var result = new StringBuilder(source.substring(start, end(node)));
            for (var property : object.getElements().reversed()) {
                var key = property.getLeft() instanceof Name name ? name.getIdentifier() : string(literal(property.getLeft()));
                var value = property.getRight();
                result.replace(value.getAbsolutePosition() - start, end(value) - start,
                        patchRecipe(source, value, old.get(key), next.get(key), addFields));
            }
            if (next.size() > old.size()) {
                String newline = source.contains("\r\n") ? "\r\n" : "\n";
                String indent = object.getElements().isEmpty() ? lineIndent(source, start) + "  "
                        : lineIndent(source, object.getElements().getFirst().getAbsolutePosition());
                var newFields = next.entrySet().stream().filter(field -> !old.has(field.getKey()))
                        .map(field -> INLINE.toJson(field.getKey()) + ": " + INLINE.toJson(field.getValue())).toList();
                if (result.indexOf("\n") < 0) {
                    result.insert(1, old.isEmpty() ? String.join(", ", newFields) : " " + String.join(", ", newFields) + ", ");
                } else {
                    result.insert(1, newline + indent + String.join("," + newline + indent, newFields) + (old.isEmpty() ? "" : ","));
                }
            }
            return result.toString();
        }
        if (node instanceof ArrayLiteral array && before instanceof JsonArray old && after instanceof JsonArray next && old.size() == next.size()) {
            var result = new StringBuilder(source.substring(node.getAbsolutePosition(), end(node)));
            for (int index = old.size() - 1; index >= 0; index--) {
                var value = array.getElements().get(index);
                result.replace(value.getAbsolutePosition() - node.getAbsolutePosition(), end(value) - node.getAbsolutePosition(),
                        patchRecipe(source, value, old.get(index), next.get(index), addFields));
            }
            return result.toString();
        }
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        if (addFields) return GSON.toJson(after).replace("\n", newline + lineIndent(source, node.getAbsolutePosition()));
        return GSON.toJson(after).replace("\n", newline);
    }

    private static String lineIndent(String source, int position) {
        int start = source.lastIndexOf('\n', position - 1) + 1;
        int end = start;
        while (end < position && (source.charAt(end) == ' ' || source.charAt(end) == '\t')) end++;
        return source.substring(start, end);
    }

    static String patchResearchArgument(String source, int start, int end, JsonObject before, JsonObject after) {
        String argument = "(" + source.substring(start, end) + "\n)";
        var root = new Parser(RHINO.enter()).parse(argument, "research", 1);
        var node = unwrap(((ExpressionStatement) root.getFirstChild()).getExpression());
        var original = literal(node).getAsJsonObject();
        var updated = original.deepCopy();
        RecipeDocuments.mergeSource(updated, before, after);
        RecipeNumbers.validate(updated);
        String patched = patchRecipe(argument, node, original, updated, true);
        // A single-line argument can acquire a multiline field. Use the script's original line ending.
        if (source.contains("\r\n") && !argument.contains("\r\n")) patched = patched.replace("\n", "\r\n");
        return source.substring(0, start) + patched + source.substring(end);
    }

    public static String patchDataRecipe(String source, JsonObject before, JsonObject after) {
        if (RecipeNumbers.same(before, after)) return source;
        String result = patchRecipe(source, source.indexOf('{'), source.lastIndexOf('}') + 1, before, after);
        if (!RecipeNumbers.same(JsonParser.parseString(result), after)) throw new IllegalArgumentException("数据配方写回校验失败");
        return result;
    }

    static String patchRecipe(String source, int start, int end, JsonObject before, JsonObject after) {
        String object = source.substring(start, end);
        var root = new Parser(RHINO.enter()).parse("(" + object + "\n)", "recipe", 1);
        var expression = ((ExpressionStatement) root.getFirstChild()).getExpression();
        String rewritten = patchRecipe("(" + object + "\n)", unwrap(expression), before, after);
        return source.substring(0, start) + rewritten + source.substring(end);
    }

    public static JsonObject parse(String source) {
        return inspect(source).document();
    }

    static Parsed inspect(String source) {
        return inspect(source, true);
    }

    static Parsed inspect(String source, boolean loadSchemas) {
        try {
            AstRoot root = new Parser(RHINO.enter()).parse(source, "recipe.js", 1);
            List<Callback> callbacks = new ArrayList<>();
            JsonObject document = new JsonObject();
            document.addProperty("schema", 1);
            document.addProperty("recipeNamespace", DEFAULT_NAMESPACE);
            JsonArray entries = new JsonArray();
            document.add("entries", entries);
            int index = 0;
            var schemas = new RecipeSchemaCalls();
            for (var node : root) {
                var registration = statementCall(node);
                require(member(registration, "ServerEvents", "recipes") && registration.getArguments().size() == 1
                        && unwrap(registration.getArguments().getFirst()) instanceof FunctionNode);
                var function = (FunctionNode) unwrap(registration.getArguments().getFirst());
                require(!function.isGenerator() && !function.isES6Generator() && !function.hasRestParameter()
                        && (function.getDefaultParams() == null || function.getDefaultParams().isEmpty())
                        && function.getParams().size() == 1 && function.getParams().getFirst() instanceof Name
                        && function.getBody() instanceof Block);
                String receiver = ((Name) function.getParams().getFirst()).getIdentifier();
                List<Statement> statements = new ArrayList<>();
                AstNode body = function.getBody();
                boolean expression = function.isExpressionClosure();
                int insertAt = end(body) - 1;
                require(expression || insertAt >= 0 && insertAt < source.length() && source.charAt(insertAt) == '}');
                String pendingRemoval = null;
                String filteredReplacementId = null;
                int removalStart = 0;
                for (var child : body) {
                    var call = expression && child instanceof ReturnStatement returned ? asCall(returned.getReturnValue()) : statementCall(child);
                    int start = call.getAbsolutePosition(), end = end(call);
                    int statementEnd = end((AstNode) child);
                    if (!expression && statementEnd > end && source.charAt(statementEnd - 1) == ';') end = statementEnd;
                    if (addedRemovals(call, receiver)) {
                        require(pendingRemoval == null && filteredReplacementId == null);
                        pendingRemoval = addedRemovalId(call, receiver);
                        removalStart = start;
                        continue;
                    }
                    if (member(call, receiver, "remove")) {
                        JsonObject filter = onlyArgument(call).getAsJsonObject();
                        require(filter.size() == 1);
                        var condition = filter.entrySet().iterator().next();
                        var mode = RecipeRemovalMode.forKey(condition.getKey());
                        String target = mode.normalize(string(condition.getValue()));
                        require(filteredReplacementId == null);
                        if (pendingRemoval != null) {
                            if (mode == RecipeRemovalMode.ID) require(pendingRemoval.equals(target));
                            else filteredReplacementId = pendingRemoval;
                        }
                        var row = mode == RecipeRemovalMode.ID ? row(target, REMOVE_TYPE, "REMOVE") : removalRow(mode, target);
                        statements.add(new Statement(row, pendingRemoval == null ? start : removalStart,
                                end, -1, -1, false, -1));
                        pendingRemoval = null;
                        continue;
                    }
                    require(pendingRemoval == null);
                    String id = null;
                    List<FunctionCall> settings = new ArrayList<>();
                    while (call.getTarget() instanceof PropertyGet property && unwrap(property.getTarget()) instanceof FunctionCall) {
                        if (property.getProperty().getIdentifier().equals("id")) {
                            require(id == null);
                            id = resource(string(onlyArgument(call)), "kubejs");
                        } else {
                            settings.addFirst(call);
                        }
                        call = asCall(property.getTarget());
                    }
                    boolean implicit = id == null;
                    if (implicit) id = DEFAULT_NAMESPACE + ":auto/" + (++index);
                    JsonObject recipe;
                    int customStart = -1, customEnd = -1;
                    if (member(call, receiver, "custom") && settings.isEmpty()) {
                        recipe = onlyArgument(call).getAsJsonObject();
                        var argument = call.getArguments().getFirst();
                        customStart = argument.getAbsolutePosition();
                        customEnd = end(argument);
                    } else {
                        if (!loadSchemas) {
                            require(!member(call, receiver, "replaceInput") && !member(call, receiver, "replaceOutput"));
                            throw new IllegalArgumentException("包含 KubeJS 简写，打开文件时校验");
                        }
                        recipe = schemas.decode(call, receiver, settings);
                    }
                    String type = resource(string(recipe.get("type")), "minecraft");
                    recipe.addProperty("type", type);
                    String operation = "ADD";
                    int recipeStart = start;
                    JsonElement filter = null;
                    if (filteredReplacementId == null && !statements.isEmpty() && statements.getLast().row().has("filter")
                            && "REMOVE".equals(statements.getLast().row().get("operation").getAsString())) {
                        var linked = linkedReplacement(source, statements.getLast().end(), recipeStart);
                        if (!linked.isEmpty()) filteredReplacementId = linked;
                    }
                    if (filteredReplacementId != null) {
                        require(!implicit && filteredReplacementId.equals(id));
                        var removal = statements.removeLast();
                        start = removal.start();
                        filter = removal.row().get("filter");
                        operation = "REPLACE";
                        filteredReplacementId = null;
                    } else if (!implicit && !statements.isEmpty()
                            && statements.getLast().row().get("operation").getAsString().equals("REMOVE")
                            && linkedAddition(source, statements.getLast().end(), recipeStart)) {
                        var removal = statements.removeLast();
                        start = removal.start();
                        filter = removal.row().has("filter") ? removal.row().get("filter")
                                : filter(RecipeRemovalMode.ID, removal.key());
                    } else if (!implicit && !statements.isEmpty()) {
                        var previous = statements.getLast();
                        if (previous.key().equals(id) && previous.row().get("operation").getAsString().equals("REMOVE")) {
                            start = statements.removeLast().start();
                            operation = "REPLACE";
                        }
                    }
                    var row = row(id, type, operation);
                    row.add("recipe", recipe);
                    if (filter != null) row.add("filter", filter);
                    statements.add(new Statement(row, start, end, customStart, customEnd, implicit, recipeStart));
                }
                require(pendingRemoval == null && filteredReplacementId == null);
                if (expression) require(statements.size() == 1 && !statements.getFirst().row().get("operation").getAsString().equals("REPLACE"));
                callbacks.add(new Callback(receiver, statements, insertAt, expression));
                for (var statement : statements) entries.add(statement.row());
            }
            for (var callback : callbacks) {
                var explicit = callback.statements().stream().filter(statement -> !statement.implicit() && statement.row().has("id")).findFirst();
                if (explicit.isPresent()) {
                    document.addProperty("recipeNamespace", explicit.get().key().split(":", 2)[0]);
                    break;
                }
            }
            validate(document);
            return new Parsed(document, callbacks);
        } catch (EvaluatorException | IllegalStateException | NullPointerException | UnsupportedOperationException malformed) {
            throw new IllegalArgumentException("配方定义无法无损读取", malformed);
        }
    }

    static String rewrite(String source, JsonObject baseline, JsonObject next, Map<String, String> originals) {
        var renames = new HashMap<String, String>();
        var existing = rows(baseline);
        for (var row : rows(next).values()) {
            String key = rowKey(row);
            String prior = originals.get(key);
            if (prior == null || prior.equals(key) || !row.has("recipe")) continue;
            if (!"ADD".equals(row.get("operation").getAsString()) || !existing.containsKey(prior)
                    || !"ADD".equals(existing.get(prior).get("operation").getAsString())
                    || existing.containsKey(key) || renames.put(prior, key) != null)
                throw new IllegalArgumentException("无法独立更改配方 ID，请单独打开原定义：" + prior);
        }
        if (renames.isEmpty()) return rewrite(source, baseline, next);
        var adjusted = baseline.deepCopy();
        var adjustedRows = rows(adjusted);
        var result = new StringBuilder(source);
        for (var callback : inspect(source).callbacks().reversed()) {
            for (var statement : callback.statements().reversed()) {
                String target = renames.remove(statement.key());
                if (target == null) continue;
                String prefix = "ServerEvents.recipes(" + callback.receiver() + " => {\n";
                String suffix = "\n});";
                var snippet = RecipeSource.parse(RecipeSource.SCRIPTS.resolve("rename.js"),
                        prefix + source.substring(statement.start(), statement.end()) + suffix);
                if (snippet.entries().size() != 1 || !snippet.error().isEmpty() || statement.implicit() && statement.customStart() < 0)
                    throw new IllegalArgumentException("无法无损定位配方 ID：" + statement.key());
                String patched = RecipeSource.patchCustomId(snippet.text(), snippet.entries().getFirst(), target);
                result.replace(statement.start(), statement.end(), patched.substring(prefix.length(), patched.length() - suffix.length()));
                adjustedRows.get(statement.key()).addProperty("id", target);
            }
        }
        if (!renames.isEmpty()) throw new IllegalArgumentException("原配方已移动：" + renames.keySet());
        return rewrite(result.toString(), adjusted, next);
    }

    public static String rewrite(String source, JsonObject baseline, JsonObject next) {
        validate(next);
        RecipeNumbers.validate(next);
        var parsed = inspect(source);
        Map<String, JsonObject> oldRows = rows(baseline);
        Map<String, JsonObject> nextRows = rows(next);
        String unmodified = source;
        // Only canonicalize an old generated prelude when its own recipe has changed.
        for (var group : parsed.callbacks().reversed()) for (var statement : group.statements().reversed()) {
            var desired = nextRows.get(statement.key());
            if (desired == null || statement.recipeStart() <= statement.start()
                    || !source.startsWith(group.receiver() + ".addedRecipes",statement.start())
                    || desired.equals(oldRows.get(statement.key()))
                    || !"REPLACE".equals(statement.row().get("operation").getAsString())) continue;
            source = patchFilter(source, statement.start(), statement.recipeStart(), group.receiver(), statement.row(), "\n");
        }
        if (!source.equals(unmodified)) parsed = inspect(source);
        if (parsed.callbacks().isEmpty())
            return nextRows.isEmpty() ? source : source + "\n" + render(next);
        Map<String, Integer> callbackById = new HashMap<>();
        Map<String, Statement> statements = new HashMap<>();
        List<List<JsonObject>> ordered = new ArrayList<>();
        for (int index = 0; index < parsed.callbacks().size(); index++) {
            ordered.add(new ArrayList<>());
            for (var statement : parsed.callbacks().get(index).statements()) {
                callbackById.put(statement.key(), index);
                statements.put(statement.key(), statement);
            }
        }
        int group = 0;
        for (var statement : statements.values()) {
            if (statement.recipeStart() < 0 || statement.customStart() >= 0) continue;
            var row = nextRows.get(statement.key());
            if (row == null && !oldRows.keySet().containsAll(nextRows.keySet()))
                throw new IllegalArgumentException("请单独打开简写配方更改 ID，不能将删除和新建合并为自动转换");
            if (row != null && !statement.row().get("operation").equals(row.get("operation")))
                throw new IllegalArgumentException("无法无损更改简写配方的操作类型");
        }
        boolean permutation = callbackById.keySet().equals(nextRows.keySet());
        for (var row : nextRows.values()) {
            if (permutation) {
                while (ordered.get(group).size() == parsed.callbacks().get(group).statements().size()) group++;
            } else {
                int targetGroup = callbackById.getOrDefault(rowKey(row), group);
                if (targetGroup < group) throw new IllegalArgumentException("跨回调重排请先单独保存顺序");
                group = targetGroup;
            }
            ordered.get(group).add(row);
        }
        String newline = source.contains("\r\n") ? "\r\n" : source.contains("\r") ? "\r" : "\n";
        StringBuilder result = new StringBuilder(source);
        for (int index = parsed.callbacks().size() - 1; index >= 0; index--) {
            var callback = parsed.callbacks().get(index);
            var slots = callback.statements();
            var desired = ordered.get(index);
            if (callback.expression()) {
                var original = slots.getFirst();
                if (desired.size() == 1) {
                    var row = desired.getFirst();
                    if (rowKey(row).equals(original.key()) && row.equals(oldRows.get(original.key()))) continue;
                    if (rowKey(row).equals(original.key()) && original.customStart() >= 0
                            && row.get("operation").equals(original.row().get("operation"))
                            && Objects.equals(row.get("filter"), original.row().get("filter"))) {
                        result.replace(original.customStart(), original.customEnd(), patchedCustom(source, original, oldRows.get(original.key()), row));
                        continue;
                    }
                }
                StringBuilder block = new StringBuilder("{").append(newline);
                for (var row : desired)
                    block.append("  ").append(terminated(renderChange(row, oldRows, statements, source, callback.receiver(), newline))).append(newline);
                result.replace(original.start(), original.end(), block.append('}').toString());
                continue;
            }
            var desiredKeys = desired.stream().map(RecipeScriptDocument::rowKey).toList();
            if (desired.size() < slots.size() && slots.stream().map(Statement::key).filter(nextRows::containsKey).toList().equals(desiredKeys)) {
                for (var original : slots.reversed()) {
                    var row = nextRows.get(original.key());
                    if (row == null) result.delete(original.start(), original.end());
                    else if (!row.equals(oldRows.get(original.key()))) result.replace(original.start(), original.end(),
                            terminated(renderChange(row, oldRows, statements, source, callback.receiver(), newline)));
                }
                continue;
            }
            if (desired.size() > slots.size()) {
                StringBuilder extra = new StringBuilder(newline);
                for (var row : desired.subList(slots.size(), desired.size())) {
                    var text = renderChange(row, oldRows, statements, source, callback.receiver(), newline);
                    extra.append("  ").append(terminated(text)).append(newline);
                }
                result.insert(callback.insertAt(), extra);
            }
            for (int slot = slots.size() - 1; slot >= 0; slot--) {
                var original = slots.get(slot);
                if (slot >= desired.size()) {
                    result.delete(original.start(), original.end());
                    continue;
                }
                var row = desired.get(slot);
                String id = rowKey(row);
                int previousGroup = callbackById.getOrDefault(id, index);
                if (!parsed.callbacks().get(previousGroup).receiver().equals(callback.receiver())) {
                    if (statements.get(id).recipeStart() >= 0 && statements.get(id).customStart() < 0)
                        throw new IllegalArgumentException("无法无损跨回调移动简写配方");
                    result.replace(original.start(), original.end(), renderRow(row, callback.receiver(), statements.get(id).implicit(), newline));
                    continue;
                }
                if (id.equals(original.key())) {
                    if (row.equals(oldRows.get(id))) continue;
                    if (original.customStart() >= 0 && row.get("operation").equals(original.row().get("operation"))
                            && Objects.equals(row.get("filter"), original.row().get("filter"))) {
                        result.replace(original.customStart(), original.customEnd(), patchedCustom(source, original, oldRows.get(id), row));
                        continue;
                    }
                }
                var text = renderChange(row, oldRows, statements, source, callback.receiver(), newline);
                result.replace(original.start(), original.end(), terminated(text));
            }
        }
        return result.toString();
    }

    public static String patchTypedRecipes(String source, String type, Map<String, JsonObject> edits) {
        var parsed = inspect(source);
        var remaining = new HashSet<>(edits.keySet());
        for (var callback : parsed.callbacks().reversed()) {
            for (var statement : callback.statements().reversed()) {
                if (!edits.containsKey(statement.key())) continue;
                var recipe = statement.row().getAsJsonObject("recipe");
                if (!remaining.remove(statement.key()) || statement.customStart() < 0 || statement.implicit()
                        || !"ADD".equals(statement.row().get("operation").getAsString())
                        || !type.equals(recipe.get("type").getAsString()))
                    throw new IllegalArgumentException("无法定位独立配方：" + statement.key());
                var replacement = edits.get(statement.key());
                if (replacement == null) {
                    source = source.substring(0, statement.start()) + (callback.expression() ? "{}" : "") + source.substring(statement.end());
                } else {
                    if (!type.equals(replacement.get("type").getAsString())) throw new IllegalArgumentException("配方类型不能改变");
                    RecipeNumbers.validate(replacement);
                    source = patchRecipe(source, statement.customStart(), statement.customEnd(), recipe, replacement);
                }
            }
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("原配方已移动：" + remaining);
        inspect(source);
        return source;
    }

    private static Map<String, JsonObject> rows(JsonObject document) {
        Map<String, JsonObject> rows = new LinkedHashMap<>();
        for (var value : document.getAsJsonArray("entries")) {
            var row = value.getAsJsonObject();
            rows.put(rowKey(row), row);
        }
        return rows;
    }

    private static String patchedCustom(String source, Statement original, JsonObject baseline, JsonObject row) {
        String object = source.substring(original.customStart(), original.customEnd());
        var before = original.row().getAsJsonObject("recipe");
        var after = row.getAsJsonObject("recipe");
        if (baseline != null && Objects.equals(baseline.get("type"), row.get("type"))) {
            var merged = before.deepCopy();
            RecipeDocuments.mergeSource(merged, baseline.getAsJsonObject("recipe"), after);
            after = merged;
        }
        return patchRecipe(object, 0, object.length(), before, after);
    }

    private static String renderChange(JsonObject row, Map<String, JsonObject> oldRows, Map<String, Statement> statements,
                                       String source, String receiver, String newline) {
        String id = rowKey(row);
        var original = statements.get(id);
        if (original == null) return renderRow(row, receiver, false, newline);
        if (row.equals(oldRows.get(id))) return source.substring(original.start(), original.end());
        boolean sameOperation = row.get("operation").equals(original.row().get("operation"));
        if (sameOperation && original.recipeStart() >= 0) {
            boolean changedFilter = !Objects.equals(row.get("filter"), original.row().get("filter"));
            String text = source.substring(original.start(), original.end());
            if (!Objects.equals(row.get("recipe"), oldRows.getOrDefault(id, original.row()).get("recipe"))) {
                if (original.customStart() < 0) {
                    String prefix = "ServerEvents.recipes(" + receiver + " => {\n";
                    var snippet = RecipeSource.parse(RecipeSource.SCRIPTS.resolve("edit.js"), prefix + text + "\n});");
                    if (snippet.entries().size() != 1 || !snippet.error().isEmpty()) throw new IllegalArgumentException("无法定位简写配方");
                    String patched = RecipeSource.patchShorthand(snippet.text(), snippet.entries().getFirst(),
                            oldRows.get(id).get("recipe"), row.get("recipe"), null);
                    text = patched.substring(prefix.length(), patched.length() - "\n});".length());
                } else {
                    text = source.substring(original.start(), original.customStart()) + patchedCustom(source, original, oldRows.get(id), row)
                            + source.substring(original.customEnd(), original.end());
                }
            }
            if (changedFilter) {
                int recipeStart = original.recipeStart() - original.start();
                return patchFilter(text, 0, recipeStart, receiver, row, newline);
            }
            return text;
        }
        return renderRow(row, receiver, original.implicit() && sameOperation, newline);
    }

    private static String terminated(String statement) {
        return statement.endsWith(";") ? statement : statement + ';';
    }

    static boolean addedRemovals(FunctionCall call, String receiver) {
        return call.getTarget() instanceof PropertyGet method && method.getProperty().getIdentifier().equals("forEach")
                && method.getTarget() instanceof PropertyGet collection && collection.getProperty().getIdentifier().equals("addedRecipes")
                && name(collection.getTarget(), receiver);
    }

    static String addedRemovalId(FunctionCall call, String receiver) {
        require(!receiver.equals("String") && call.getArguments().size() == 1
                && call.getArguments().getFirst() instanceof FunctionNode);
        var function = (FunctionNode) call.getArguments().getFirst();
        require(function.getParams().size() == 1 && name(function.getParams().getFirst(), "recipe")
                && !function.isGenerator() && !function.isES6Generator() && !function.hasRestParameter()
                && (function.getDefaultParams() == null || function.getDefaultParams().isEmpty())
                && function.getBody() instanceof Block);
        var body = function.getBody().iterator();
        require(body.hasNext() && body.next() instanceof IfStatement);
        var condition = (IfStatement) function.getBody().getFirstChild();
        require(!body.hasNext() && condition.getElsePart() == null
                && condition.getCondition() instanceof InfixExpression comparison && comparison.getOperator() == Token.SHEQ);
        var comparison = (InfixExpression) condition.getCondition();
        var string = asCall(comparison.getLeft());
        require(name(string.getTarget(), "String") && string.getArguments().size() == 1);
        var getId = asCall(string.getArguments().getFirst());
        var remove = statementCall(condition.getThenPart());
        require(member(getId, "recipe", "getId") && getId.getArguments().isEmpty()
                && member(remove, "recipe", "remove") && remove.getArguments().isEmpty());
        return resource(string(literal(comparison.getRight())), "minecraft");
    }

    public static RecipesKubeEvent recipeEvent(net.minecraft.server.MinecraftServer server) {
        if (server == null) return null;
        var resources = ((RecipeManagerKJS) server.getRecipeManager()).kjs$getResources();
        if (resources == null) return null;
        return new RecipesKubeEvent(resources.kjs$getServerScriptManager(), server.getResourceManager()) {
            @Override public KubeRecipe addRecipe(KubeRecipe recipe, boolean fromJson) { return recipe; }
        };
    }

    static JsonElement literal(AstNode node) {
        node = unwrap(node);
        if (node instanceof StringLiteral text) return new JsonPrimitive(text.getValue());
        if (node instanceof TemplateLiteral template && template.getSubstitutions().isEmpty())
            return new JsonPrimitive(template.getTemplateStrings().stream().map(TemplateCharacters::getValue).reduce("", String::concat));
        if (node instanceof NumberLiteral number && Double.isFinite(number.getNumber())) return jsonNumber(number.getNumber());
        if (node instanceof UnaryExpression unary && (unary.getOperator() == Token.NEG || unary.getOperator() == Token.POS)
                && unwrap(unary.getOperand()) instanceof NumberLiteral number && Double.isFinite(number.getNumber()))
            return jsonNumber(unary.getOperator() == Token.NEG ? -number.getNumber() : number.getNumber());
        if (node instanceof KeywordLiteral) {
            if (node.getType() == Token.TRUE) return new JsonPrimitive(true);
            if (node.getType() == Token.FALSE) return new JsonPrimitive(false);
            if (node.getType() == Token.NULL) return JsonNull.INSTANCE;
        }
        if (node instanceof ArrayLiteral array) {
            var value = new JsonArray();
            for (var element : array.getElements()) value.add(literal(element));
            return value;
        }
        if (node instanceof ObjectLiteral object) {
            var value = new JsonObject();
            for (var property : object.getElements()) {
                require(!property.isMethod() && property.getType() == Token.COLON);
                String key = property.getLeft() instanceof Name name ? name.getIdentifier() : string(literal(property.getLeft()));
                require(!key.equals("__proto__") && !value.has(key));
                value.add(key, literal(property.getRight()));
            }
            return value;
        }
        throw unsupported();
    }

    private static JsonPrimitive jsonNumber(double value) {
        return new JsonPrimitive(new BigDecimal(BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()));
    }

    private static int end(AstNode node) { return node.getAbsolutePosition() + node.getLength(); }

    static AstNode unwrap(AstNode node) {
        while (node instanceof ParenthesizedExpression parentheses) node = parentheses.getExpression();
        return node;
    }

    static FunctionCall asCall(AstNode node) {
        if (unwrap(node) instanceof FunctionCall call && call.getType() == Token.CALL) return call;
        throw unsupported();
    }

    private static FunctionCall statementCall(Object node) {
        if (node instanceof ExpressionStatement expression && expression.getExpression() instanceof FunctionCall call && call.getType() == Token.CALL)
            return call;
        throw unsupported();
    }

    static boolean name(AstNode node, String expected) {
        return node instanceof Name identifier && identifier.getIdentifier().equals(expected);
    }

    static boolean member(FunctionCall call, String receiver, String method) {
        return call.getTarget() instanceof PropertyGet property && name(property.getTarget(), receiver)
                && property.getProperty().getIdentifier().equals(method);
    }

    static JsonElement onlyArgument(FunctionCall call) {
        require(call.getArguments().size() == 1);
        return literal(call.getArguments().getFirst());
    }

    static String string(JsonElement value) {
        if (value instanceof JsonPrimitive primitive && primitive.isString()) return primitive.getAsString();
        throw unsupported();
    }

    private static String resource(String value, String namespace) {
        String id = value.contains(":") ? value : namespace + ':' + value;
        require(ID.matcher(id).matches());
        return id;
    }

    static void require(boolean supported) { if (!supported) throw unsupported(); }

    static IllegalArgumentException unsupported() {
        return new IllegalArgumentException("存在无法可视化的脚本语句");
    }

    private static JsonObject row(String id, String type, String operation) {
        var row = new JsonObject();
        if (id != null) row.addProperty("id", id);
        row.addProperty("type", type);
        row.addProperty("operation", operation);
        return row;
    }

    static JsonObject removalRow(RecipeRemovalMode mode, String target) {
        var row = row(null, REMOVE_TYPE, "REMOVE");
        row.add("filter", filter(mode, target));
        return row;
    }

    static JsonObject filter(RecipeRemovalMode mode, String target) {
        var filter = new JsonObject();
        filter.addProperty(mode.key(), mode.normalize(target));
        return filter;
    }

    public static String rowKey(JsonObject row) {
        if (row.has("id")) return row.get("id").getAsString();
        var condition = row.getAsJsonObject("filter").entrySet().iterator().next();
        return RecipeRemovalMode.forKey(condition.getKey()).label() + " · " + condition.getValue().getAsString();
    }

    private static void validate(JsonObject document) {
        if (!new JsonPrimitive(1).equals(document.get("schema"))) throw new IllegalArgumentException("不支持的脚本版本");
        if (!Set.of("schema", "recipeNamespace", "entries").containsAll(document.keySet())) throw new IllegalArgumentException("未知的项目字段");
        if (!document.get("recipeNamespace").getAsString().matches("[a-z0-9_.-]+")) throw new IllegalArgumentException("配方命名空间无效");
        Set<String> ids = new HashSet<>();
        for (JsonElement value : document.getAsJsonArray("entries")) {
            JsonObject entry = value.getAsJsonObject();
            if (!Set.of("id", "type", "operation", "recipe", "filter").containsAll(entry.keySet())) throw new IllegalArgumentException("未知的配方条目字段");
            String operation = entry.get("operation").getAsString();
            if (entry.has("filter")) {
                var filter = entry.getAsJsonObject("filter");
                require((operation.equals("ADD") || operation.equals("REPLACE") || operation.equals("REMOVE") && !entry.has("id") && !entry.has("recipe"))
                        && filter.size() == 1);
                var condition = filter.entrySet().iterator().next();
                var mode = RecipeRemovalMode.forKey(condition.getKey());
                String target = string(condition.getValue());
                require((mode != RecipeRemovalMode.ID || operation.equals("ADD")) && mode.normalize(target).equals(target));
                if (operation.equals("REMOVE")) {
                    if (!ids.add(rowKey(entry))) throw new IllegalArgumentException("删除条件重复：" + rowKey(entry));
                    continue;
                }
            }
            String id = entry.get("id").getAsString();
            if (!ID.matcher(id).matches() || !ids.add(id)) throw new IllegalArgumentException("配方 ID 无效或重复：" + id);
            if (!ID.matcher(entry.get("type").getAsString()).matches()) throw new IllegalArgumentException("配方类型无效：" + id);
            if (!Set.of("ADD", "REPLACE", "REMOVE").contains(operation)) throw new IllegalArgumentException("未知配方操作：" + operation);
            if (!operation.equals("REMOVE")) {
                JsonObject recipe = entry.getAsJsonObject("recipe");
                if (recipe == null || !recipe.has("type")) throw new IllegalArgumentException("缺少原生配方 JSON：" + id);
            }
        }
    }
}
