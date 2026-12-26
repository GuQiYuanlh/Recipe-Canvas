package dev.recipecanvas.files;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.recipecanvas.recipe.data.RecipeRemovalMode;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.Token;
import dev.latvian.mods.rhino.ast.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;

public record RecipeSource(Path path, String text, String hash, List<Entry> entries, String error) {
    public static final Path SCRIPTS = Path.of("kubejs/server_scripts");
    public static final Path DATA = Path.of("kubejs/data");
    private static final ContextFactory RHINO = new ContextFactory();
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final java.util.regex.Pattern RECIPE_CALLBACK = java.util.regex.Pattern.compile("\\bServerEvents\\s*\\.\\s*recipes\\s*\\(");

    public enum Kind { GROUP, TEXT, NUMBER, BOOLEAN, EXPRESSION }
    public record Field(String label, Kind kind, String value, int start, int end, List<Field> children) {}
    public static String productFromJson(com.google.gson.JsonElement value) {
        if (!value.isJsonObject()) return "";
        for (var field : value.getAsJsonObject().entrySet()) {
            if (!Entry.OUTPUT_KEYS.contains(field.getKey())) continue;
            String result = resultId(field.getValue());
            if (!result.isEmpty()) return result;
        }
        return "";
    }

    private static String resultId(com.google.gson.JsonElement value) {
        if (value instanceof com.google.gson.JsonPrimitive primitive && primitive.isString()) {
            var match = Entry.RESOURCE.matcher(primitive.getAsString());
            return match.matches() ? match.group(1) : "";
        }
        if (value instanceof com.google.gson.JsonArray array) {
            for (var entry : array) {
                String id = resultId(entry);
                if (!id.isEmpty()) return id;
            }
        } else if (value instanceof com.google.gson.JsonObject object) {
            for (String key : List.of("id", "item", "fluid", "chemical", "block", "stack", "result", "output")) {
                if (!object.has(key)) continue;
                String id = resultId(object.get(key));
                if (!id.isEmpty()) return id;
            }
        }
        return "";
    }

    public record Entry(String type, String id, int line, List<Field> fields, String receiver, int start, int end,
                        boolean standalone, boolean dynamicContext, int operationStart, boolean replacement, boolean shorthand, Field linkedFilter) {
        private static final Set<String> OUTPUT_KEYS = Set.of("result", "results", "output", "outputs", "产物",
                "itemOutput", "item_output", "output_items", "result_items", "item_result", "main_output", "result_block", "block_result",
                "fluid_output", "fluidOutputs", "chemical_output", "left_chemical_output", "to_block", "outcomes");
        private static final java.util.regex.Pattern RESOURCE = java.util.regex.Pattern.compile(
                "^((?:[0-9]+x\\s*)?[a-z0-9_.-]+:[a-z0-9_./-]+)(?:\\[.*)?$", java.util.regex.Pattern.DOTALL);

        public String product() {
            if (type.equals("ad_astra:space_station_recipe")) {
                return fields.stream().filter(field -> field.label().equals("dimension"))
                        .map(Entry::resourceId).findFirst().orElse("");
            }
            if (type.equals("mmcr:machine_recipe")) {
                return fields.stream().filter(field -> field.label().equals("requirements")).flatMap(field -> field.children().stream())
                        .filter(requirement -> requirement.children().stream().anyMatch(field -> field.label().equals("io") && field.value().equals("output")))
                        .flatMap(requirement -> requirement.children().stream()).filter(field -> !Set.of("type", "io").contains(field.label()))
                        .map(Entry::resourceId).filter(value -> !value.isEmpty()).findFirst().orElse("");
            }
            var product = fields.stream().filter(Entry::outputField).map(Entry::resourceId).filter(value -> !value.isEmpty()).findFirst();
            if (product.isEmpty() && type.equals("anvilcraft:anvil_collision")) {
                return fields.stream().filter(field -> field.label().equals("transform_blocks"))
                        .flatMap(field -> field.children().stream()).flatMap(transform -> transform.children().stream())
                        .filter(Entry::outputField).map(Entry::resourceId).filter(value -> !value.isEmpty()).findFirst().orElse("");
            }
            return product.orElse("");
        }

        public static boolean outputField(Field field) {
            return OUTPUT_KEYS.contains(field.label()) || field.label().startsWith("产物 · ");
        }

        Entry withRemoval(Entry removal, boolean replacement) {
            return new Entry(type, id, line, fields, receiver, start, end, standalone, dynamicContext,
                    removal.operationStart(), replacement, shorthand, removal.removalFilter());
        }

        Field removalFilter() {
            if (!type.equals("remove") || fields.size() != 1) return null;
            var filter = fields.getFirst().children();
            return filter.size() == 1 && filter.getFirst().kind() == Kind.TEXT ? filter.getFirst() : null;
        }

        String removedId() {
            var filter = removalFilter();
            if (filter == null || !filter.label().equals("id")) return "";
            try { return RecipeRemovalMode.ID.normalize(filter.value()); }
            catch (IllegalArgumentException unsupported) { return ""; }
        }

        public boolean definesRecipe(String expectedId) {
            return !id.isEmpty() && !Set.of("remove", "replaceInput", "replaceOutput").contains(type)
                    && expectedId.equals(id.contains(":") ? id : "kubejs:" + id);
        }

        public static String resourceId(Field field) {
            if (field.kind() == Kind.TEXT) {
                var resource = RESOURCE.matcher(field.value());
                if (resource.matches()) return resource.group(1);
            }
            var children = field.children();
            for (var child : children) {
                if (Set.of("id", "item", "block", "fluid").contains(child.label())) {
                    String id = resourceId(child);
                    if (!id.isEmpty()) return id;
                }
            }
            return children.stream().filter(child -> !Set.of("type", "count", "components").contains(child.label()))
                    .map(Entry::resourceId).filter(value -> !value.isEmpty()).findFirst().orElse("");
        }
    }

    public static final class UnsupportedShorthand extends IllegalArgumentException {
        private UnsupportedShorthand() { super("无法无损定位简写参数，已保留原脚本"); }
        UnsupportedShorthand(IllegalArgumentException cause) { super("KubeJS 无法重新读取修改后的简写", cause); }
    }

    private static UnsupportedShorthand unsupportedEdit() {
        return new UnsupportedShorthand();
    }

    static String patchCustomId(String text, Entry entry, String nextId) {
        if (entry.dynamicContext()) throw unsupportedEdit();
        var calls = entry.fields().stream().filter(field -> field.label().equals("id") && field.start() < 0).toList();
        if (calls.isEmpty() && entry.id().isEmpty())
            return text.substring(0, entry.end()) + ".id(" + new JsonPrimitive(nextId) + ")" + text.substring(entry.end());
        return replaceLiterals(text, Map.of(idLiteral(entry, calls), nextId));
    }

    private static Field idLiteral(Entry entry, List<Field> calls) {
        if (calls.size() != 1 || calls.getFirst().children().size() != 1) throw unsupportedEdit();
        var literal = calls.getFirst().children().getFirst();
        if (literal.kind() != Kind.TEXT || literal.start() < entry.start() || literal.end() > entry.end()) throw unsupportedEdit();
        return literal;
    }

    static String patchShorthand(String text, Entry entry, JsonElement before, JsonElement after, String nextId) {
        if (entry.dynamicContext()) throw unsupportedEdit();
        var fields = new ArrayList<Field>();
        var edits = new HashMap<Field, String>();
        var calls = new ArrayList<Field>();
        for (var field : entry.fields()) {
            if (field.label().equals("id") && field.start() < 0) calls.add(field);
            else collectLiterals(field, fields);
        }
        if (!calls.isEmpty() || nextId != null) {
            var literal = idLiteral(entry, calls);
            if (nextId != null) edits.put(literal, nextId);
        }
        if (before instanceof JsonObject old && after instanceof JsonObject next
                && Objects.equals(old.get("type"), next.get("type"))
                && Set.of("recipes.molecularmanipulator.matter_research", "recipes.molecularmanipulator.star_research",
                          "recipes.molecularmanipulator.matter_machine_import").contains(entry.type())) {
            var arguments = entry.fields().stream().filter(field -> field.start() >= 0).toList();
            if (entry.fields().size() == arguments.size() + calls.size() && arguments.size() == 1) {
                var argument = arguments.getFirst();
                if (argument.kind() == Kind.GROUP && text.charAt(argument.start()) == '{') {
                    // The ID follows the argument, so editing it first preserves the argument's offsets.
                    return RecipeScriptDocument.patchResearchArgument(replaceLiterals(text, edits),
                            argument.start(), argument.end(), old, next);
                }
            }
        }
        var baseline = before.deepCopy();
        if (baseline.isJsonObject() && after.isJsonObject()) {
            if (!Objects.equals(baseline.getAsJsonObject().get("type"), after.getAsJsonObject().get("type")))
                return switchCrafting(text, entry, baseline.getAsJsonObject(), after.getAsJsonObject(), edits);
            patchCrafting(text, entry, baseline.getAsJsonObject(), after.getAsJsonObject(), fields, edits);
            if (new JsonPrimitive("draconicevolution:fusion_crafting").equals(baseline.getAsJsonObject().get("type")))
                patchFusionResultCount(text, entry, baseline.getAsJsonObject(), after.getAsJsonObject(), edits);
            for (String key : List.of("result", "output", "input", "item_input", "main_input", "extra_input")) {
                var from = baseline.getAsJsonObject().get(key);
                var to = after.getAsJsonObject().get(key);
                if (from instanceof com.google.gson.JsonObject oldStack && to instanceof com.google.gson.JsonObject newStack)
                    patchStack(entry, key, oldStack, newStack, edits);
            }
        }
        matchChanges(baseline, after, fields, edits);
        return replaceLiterals(text, edits);
    }

    private static String switchCrafting(String text, Entry entry, com.google.gson.JsonObject before,
                                         com.google.gson.JsonObject after, Map<Field, String> edits) {
        if (!entry.standalone() || !after.has("type") || !(after.get("result") instanceof com.google.gson.JsonObject result))
            throw unsupportedEdit();
        boolean shaped = switch (after.get("type").getAsString()) {
            case "minecraft:crafting_shaped", "kubejs:shaped" -> true;
            case "minecraft:crafting_shapeless", "kubejs:shapeless" -> false;
            default -> throw unsupportedEdit();
        };
        String method = switch (entry.type()) {
            case "recipes.minecraft.crafting_shaped", "recipes.minecraft.crafting_shapeless", "vanillaShaped", "vanillaShapeless" ->
                    shaped ? "recipes.minecraft.crafting_shaped" : "recipes.minecraft.crafting_shapeless";
            case "shaped", "shapeless", "recipes.kubejs.shaped", "recipes.kubejs.shapeless" ->
                    after.get("type").getAsString().startsWith("minecraft:")
                            ? (shaped ? "recipes.minecraft.crafting_shaped" : "recipes.minecraft.crafting_shapeless")
                            : (shaped ? "shaped" : "shapeless");
            default -> throw unsupportedEdit();
        };
        var args = entry.fields().stream().filter(field -> field.start() >= 0).toList();
        if (args.size() != (shaped ? 2 : 3)) throw unsupportedEdit();
        var output = args.getFirst();
        int end = args.getLast().end();
        String call = text.substring(entry.start(), end);
        if (call.contains("//") || call.contains("/*")) throw unsupportedEdit();
        String product = text.substring(output.start(), output.end());
        if (!Objects.equals(before.get("result"), result)) {
            if (!result.has("id") || !Set.of("id", "count").containsAll(result.keySet())) throw unsupportedEdit();
            product = new JsonPrimitive((result.has("count") ? result.get("count").getAsString() + "x " : "")
                    + result.get("id").getAsString()).toString();
        }
        String inputs;
        if (shaped) {
            var keys = new com.google.gson.JsonObject();
            after.getAsJsonObject("key").entrySet().forEach(pair -> keys.add(pair.getKey(), ingredientLiteral(pair.getValue())));
            inputs = after.getAsJsonArray("pattern") + ", " + keys;
        } else {
            var ingredients = new com.google.gson.JsonArray();
            after.getAsJsonArray("ingredients").forEach(item -> ingredients.add(ingredientLiteral(item)));
            inputs = ingredients.toString();
        }
        String updated = replaceLiterals(text, edits);
        return updated.substring(0, entry.start()) + entry.receiver() + "." + method + "(" + product + ", " + inputs + updated.substring(end);
    }

    private static void patchCrafting(String text, Entry entry, com.google.gson.JsonObject before,
                                      com.google.gson.JsonObject after, List<Field> fields, Map<Field, String> edits) {
        List<String> arguments = switch (entry.type()) {
            case "shaped", "vanillaShaped", "recipes.minecraft.crafting_shaped", "recipes.kubejs.shaped" -> List.of("pattern", "key");
            case "shapeless", "vanillaShapeless", "recipes.minecraft.crafting_shapeless", "recipes.kubejs.shapeless" -> List.of("ingredients");
            default -> List.of();
        };
        for (int index = 0; index < arguments.size(); index++) {
            String name = arguments.get(index);
            if (Objects.equals(before.get(name), after.get(name))) continue;
            if (!after.has(name) || entry.fields().size() <= index + 1) throw unsupportedEdit();
            var field = entry.fields().get(index + 1);
            if (field.kind() != Kind.GROUP || field.start() < 0) throw unsupportedEdit();
            var raw = text.substring(field.start(), field.end());
            if (!raw.startsWith(name.equals("key") ? "{" : "[")) throw unsupportedEdit();
            var value = after.get(name).deepCopy();
            if (name.equals("key")) {
                var keys = value.getAsJsonObject();
                for (String symbol : List.copyOf(keys.keySet())) keys.add(symbol, ingredientLiteral(keys.get(symbol)));
            } else if (name.equals("ingredients")) {
                var items = value.getAsJsonArray();
                for (int slot = 0; slot < items.size(); slot++) items.set(slot, ingredientLiteral(items.get(slot)));
            }
            if (!patchChildren(field, value, edits)) {
                if (raw.contains("//") || raw.contains("/*")) throw unsupportedEdit();
                edits.put(field, value.toString());
            }
            fields.removeIf(child -> child.start() >= field.start() && child.end() <= field.end());
            before.add(name, after.get(name));
        }
    }

    private static JsonElement ingredientLiteral(JsonElement value) {
        if (value instanceof com.google.gson.JsonObject ingredient && ingredient.size() == 1) {
            if (ingredient.has("item")) return ingredient.get("item");
            if (ingredient.has("tag")) return new JsonPrimitive("#" + ingredient.get("tag").getAsString());
        }
        return value;
    }

    private static boolean patchChildren(Field field, JsonElement value, Map<Field, String> edits) {
        var children = field.children();
        if (children.size() != (value.isJsonArray() ? value.getAsJsonArray().size() : value.getAsJsonObject().size())) return false;
        var replacements = new HashMap<Field, String>();
        for (int index = 0; index < children.size(); index++) {
            var child = children.get(index);
            var item = value.isJsonArray() ? value.getAsJsonArray().get(index) : value.getAsJsonObject().get(child.label());
            if (item == null || !item.isJsonPrimitive() || child.kind() != Kind.TEXT) return false;
            if (!child.value().equals(item.getAsString())) replacements.put(child, item.getAsString());
        }
        edits.putAll(replacements);
        return true;
    }

    private static final java.util.regex.Pattern STACK = java.util.regex.Pattern.compile(
            "^(?:(\\d+)(x\\s*))?(#?(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+)(\\[.*])?$", java.util.regex.Pattern.DOTALL);

    private static void patchFusionResultCount(String text, Entry entry, JsonObject before, JsonObject after,
                                               Map<Field, String> edits) {
        if (!(before.get("result") instanceof JsonObject previous) || !(after.get("result") instanceof JsonObject next)
                || !Objects.equals(previous.get("id"), next.get("id"))
                || Objects.equals(previous.get("count"), next.get("count"))) return;
        var arguments = entry.fields().stream().filter(field -> field.start() >= 0).toList();
        Field result;
        if (arguments.size() == 1) {
            result = arguments.getFirst().children().stream()
                    .filter(field -> field.label().equals("result") || field.label().equals("result · Item.of"))
                    .findFirst().orElseThrow(RecipeSource::unsupportedEdit);
        } else if (arguments.size() == 5) {
            // KubeJS DE constructor order: catalyst, ingredients, result, techLevel, totalEnergy.
            result = arguments.get(2);
        } else {
            throw unsupportedEdit();
        }
        int count = next.has("count") ? next.get("count").getAsInt() : 1;
        if (result.kind() == Kind.TEXT || result.label().endsWith(" · Item.of") && result.children().size() == 1
                && result.children().getFirst().kind() == Kind.TEXT) {
            patchStack(result, previous, next, edits);
            return;
        }
        if (result.label().endsWith(" · Item.of")) {
            if (result.children().size() != 2 || result.children().get(1).kind() != Kind.NUMBER) throw unsupportedEdit();
            edits.put(result.children().get(1), Integer.toString(count));
        } else if (result.kind() == Kind.GROUP && text.charAt(result.start()) == '{') {
            var quantity = result.children().stream().filter(field -> field.label().equals("count")).findFirst();
            if (quantity.isPresent()) {
                if (quantity.get().kind() != Kind.NUMBER) throw unsupportedEdit();
                edits.put(quantity.get(), Integer.toString(count));
            } else {
                int offset = result.start() + 1;
                edits.put(new Field("count", Kind.NUMBER, "", offset, offset, List.of()), "count: " + count + ", ");
            }
        } else {
            throw unsupportedEdit();
        }
        if (next.has("count")) previous.add("count", next.get("count")); else previous.remove("count");
    }

    private static void patchStack(Entry entry, String key, com.google.gson.JsonObject before,
                                   com.google.gson.JsonObject after, Map<Field, String> edits) {
        int position = switch (key) { case "input", "item_input", "main_input" -> 1; case "extra_input" -> 2; default -> 0; };
        if (position >= entry.fields().size()) return;
        patchStack(entry.fields().get(position), before, after, edits);
    }

    private static void patchStack(Field field, JsonObject before, JsonObject after, Map<Field, String> edits) {
        boolean quantityChanged = !Objects.equals(before.get("count"), after.get("count"));
        if (field.label().endsWith(" · Item.of") && field.children().size() == 1) field = field.children().getFirst();
        if (field.kind() != Kind.TEXT) return;
        var match = STACK.matcher(field.value());
        if (!match.matches()) return;
        if (!quantityChanged && match.group(1) == null) return;
        String name = before.has("id") ? "id" : before.has("item") ? "item" : "tag";
        if (!before.has(name) || !after.has(name) || !before.get(name).isJsonPrimitive() || !after.get(name).isJsonPrimitive()) return;
        String prefix = name.equals("tag") ? "#" : "";
        String oldId = before.get(name).getAsString();
        String written = match.group(3);
        if (!written.equals(prefix + oldId) && !(oldId.startsWith("minecraft:") && written.equals(prefix + oldId.substring(10)))) return;
        String count = before.has("count") ? before.get("count").getAsString() : "1";
        if (!count.equals(Objects.requireNonNullElse(match.group(1), "1"))) return;
        String next = after.has("count") ? after.get("count").getAsString() : "1";
        if (!next.matches("[1-9][0-9]*")) throw unsupportedEdit();
        String id = after.get(name).getAsString();
        if (!quantityChanged && id.equals(oldId)) return;
        String amount = next.equals("1") ? "" : next + Objects.requireNonNullElse(match.group(2), "x ");
        edits.put(field, amount + (id.equals(oldId) ? written : prefix + id) + Objects.requireNonNullElse(match.group(4), ""));
        before.add(name, after.get(name));
        if (after.has("count")) before.add("count", after.get("count")); else before.remove("count");
    }

    private static String replaceLiterals(String text, Map<Field, String> edits) {
        var result = new StringBuilder(text);
        for (var field : edits.keySet().stream().sorted(Comparator.comparingInt(Field::start).reversed()).toList()) {
            String value = edits.get(field);
            if (field.kind() == Kind.TEXT) {
                String quoted = new JsonPrimitive(value).toString();
                value = text.charAt(field.start()) == '\'' ? "'" + quoted.substring(1, quoted.length() - 1).replace("'", "\\'") + "'" : quoted;
            }
            result.replace(field.start(), field.end(), value);
        }
        return result.toString();
    }

    private static void collectLiterals(Field field, List<Field> fields) {
        if (field.kind() == Kind.GROUP) field.children().forEach(child -> collectLiterals(child, fields));
        else if (field.kind() != Kind.EXPRESSION) fields.add(field);
    }

    private static void matchChanges(JsonElement before, JsonElement after, List<Field> fields, Map<Field, String> edits) {
        if (before.equals(after)) return;
        if (before.isJsonObject() && after.isJsonObject() && before.getAsJsonObject().keySet().equals(after.getAsJsonObject().keySet())) {
            before.getAsJsonObject().entrySet().forEach(pair -> matchChanges(pair.getValue(), after.getAsJsonObject().get(pair.getKey()), fields, edits));
        } else if (before.isJsonArray() && after.isJsonArray() && before.getAsJsonArray().size() == after.getAsJsonArray().size()) {
            for (int index = 0; index < before.getAsJsonArray().size(); index++)
                matchChanges(before.getAsJsonArray().get(index), after.getAsJsonArray().get(index), fields, edits);
        } else if (before instanceof JsonPrimitive old && after instanceof JsonPrimitive next
                && old.isString() == next.isString() && old.isNumber() == next.isNumber()) {
            Kind kind = old.isString() ? Kind.TEXT : old.isNumber() ? Kind.NUMBER : Kind.BOOLEAN;
            var matches = fields.stream().filter(field -> field.kind() == kind && field.value().equals(old.getAsString())).toList();
            if (matches.size() != 1 || edits.putIfAbsent(matches.getFirst(), next.getAsString()) != null) throw unsupportedEdit();
        } else throw unsupportedEdit();
    }

    public static List<Path> activeDataRoots(Path game, net.minecraft.server.MinecraftServer server) {
        if (server == null) return List.of();
        var packs = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.DATAPACK_DIR).toAbsolutePath().normalize();
        if (!packs.startsWith(game)) return List.of();
        return server.getPackRepository().getSelectedIds().stream().filter(id -> id.startsWith("file/"))
                .map(id -> packs.resolve(id.substring("file/".length())).normalize())
                .filter(pack -> packs.equals(pack.getParent()) && Files.isDirectory(pack, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                .map(pack -> game.relativize(pack.resolve("data"))).toList();
    }

    public static List<RecipeSource> scan(Path game) throws IOException {
        return scan(game, List.of());
    }

    public static List<RecipeSource> scan(Path game, List<Path> worldData) throws IOException {
        return scan(game, worldData, Map.of());
    }

    public static List<RecipeSource> scan(Path game, List<Path> worldData, Map<Path, RecipeSource> previous) throws IOException {
        Path root = game.toRealPath();
        List<RecipeSource> result = new ArrayList<>();
        scanDirectory(root, root.resolve(SCRIPTS), result, previous);
        scanDirectory(root, root.resolve(DATA), result, previous);
        for (var directory : worldData) scanDirectory(root, root.resolve(directory), result, previous);
        return List.copyOf(result);
    }

    private static void scanDirectory(Path root, Path directory, List<RecipeSource> result, Map<Path, RecipeSource> previous) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || !directory.toRealPath().equals(directory)) {
            throw new IOException(directory + " 不是普通目录");
        }
        try (var files = Files.walk(directory)) {
            boolean scripts = directory.equals(root.resolve(SCRIPTS));
            for (var file : files.filter(path -> (scripts ? path.toString().endsWith(".js") : dataRecipe(root.relativize(path)))
                    && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("读取已取消");
                var path = root.relativize(file);
                var source = read(root, path, previous.get(path));
                if (!source.entries().isEmpty() || !source.error().isEmpty()) result.add(source);
            }
        } catch (java.io.UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    public static boolean dataRecipe(Path path) {
        var root = dataRoot(path);
        if (root == null || !path.toString().endsWith(".json")) return false;
        var relative = root.relativize(path);
        return relative.getNameCount() >= 3 && Set.of("recipe", "recipes").contains(relative.getName(1).toString());
    }

    public static Path dataTarget(Path root, net.minecraft.resources.ResourceLocation id) {
        return dataTarget(root, "recipe", id);
    }

    static Path dataTarget(Path root, String folder, net.minecraft.resources.ResourceLocation id) {
        String name = id.getPath();
        if (name.isEmpty() || name.startsWith("/") || name.endsWith("/") || name.contains("//")
                || Arrays.stream(name.split("/")).anyMatch(part -> part.equals(".") || part.equals("..")))
            throw new IllegalArgumentException("配方 ID 不是有效的数据文件名：" + id);
        var path = root.resolve(id.getNamespace()).resolve(folder).resolve(name + ".json");
        if (!dataRecipe(path) || !root.equals(dataRoot(path))) throw new IllegalArgumentException("无效的配方数据目录：" + root);
        return path;
    }

    static Path dataRoot(Path path) {
        if (path.isAbsolute() || !path.equals(path.normalize()) || path.startsWith("..")) return null;
        if (path.startsWith(DATA)) return DATA;
        for (int i = 0; i + 2 < path.getNameCount(); i++) {
            if (path.getName(i).toString().equals("datapacks") && path.getName(i + 2).toString().equals("data"))
                return path.subpath(0, i + 3);
        }
        return null;
    }

    public static RecipeSource read(Path game, Path path) {
        return read(game, path, null);
    }

    private static RecipeSource read(Path game, Path path, RecipeSource previous) {
        String text = "";
        String hash = "missing";
        try {
            Path file = new FileTransactions(game).resolve(path.toString());
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                var bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("文件超过 16 MiB");
                hash = FileTransactions.digest(bytes);
                if (previous != null && previous.path().equals(path) && previous.hash().equals(hash)) return previous;
                text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            }
            if (!dataRecipe(path) && !RECIPE_CALLBACK.matcher(text).find())
                return new RecipeSource(path, text, hash, List.of(), "");
            return parse(path, text, hash);
        } catch (IOException | RuntimeException failure) {
            if (!text.isEmpty() && !dataRecipe(path) && !RECIPE_CALLBACK.matcher(text).find()
                    && !path.startsWith(SCRIPTS.resolve("recipe")) && !path.startsWith(SCRIPTS.resolve("remove")))
                return new RecipeSource(path, text, hash, List.of(), "");
            return new RecipeSource(path, text, hash, List.of(), Objects.toString(failure.getMessage(), failure.getClass().getSimpleName()));
        }
    }

    public static RecipeSource parse(Path path, String text) {
        return parse(path, text, FileTransactions.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static RecipeSource parse(Path path, String text, String hash) {
        List<Entry> entries = new ArrayList<>();
        String error = "";
        if (dataRecipe(path)) {
            var recipe = JsonParser.parseString(text.replaceFirst("^\ufeff", "")).getAsJsonObject();
            String type;
            var conditions = recipe.has("neoforge:conditions") ? recipe.get("neoforge:conditions") : recipe.get("conditions");
            if (conditions instanceof com.google.gson.JsonArray list && list.asList().stream().anyMatch(condition ->
                    condition instanceof com.google.gson.JsonObject object && new JsonPrimitive("neoforge:false").equals(object.get("type")))) {
                type = "数据包加载条件";
            } else if (recipe.get("type") instanceof JsonPrimitive value && value.isString() && !value.getAsString().isBlank()) {
                type = value.getAsString();
            } else if (!recipe.has("type") && (recipe.has("conditions") || recipe.has("neoforge:conditions"))) {
                type = "数据包加载条件";
            } else {
                throw new IllegalArgumentException("缺少配方类型或加载条件");
            }
            var relative = dataRoot(path).relativize(path);
            String name = relative.subpath(2, relative.getNameCount()).toString().replace('\\', '/');
            var root = ast("(" + text.replace('\ufeff', ' ') + "\n)");
            var object = unwrap(((ExpressionStatement) root.getFirstChild()).getExpression());
            entries.add(new Entry(type, relative.getName(0) + ":" + name.substring(0, name.length() - 5), 1,
                    field("", object, text, -1).children(), "", 0, text.length(), true, false, 0, false, false, null));
        } else {
            var problems = new ArrayList<String>();
            var lines = new SourceLines(text);
            walk(ast(text), node -> {
                if (!(node instanceof FunctionCall registration) || !targetName(registration.getTarget(), text).equals("ServerEvents.recipes")) return true;
                if (registration.getArguments().size() != 1 || !(unwrap(registration.getArguments().getFirst()) instanceof FunctionNode callback)
                        || callback.getParams().size() != 1 || !(callback.getParams().getFirst() instanceof Name receiver)) {
                    problems.add("第 " + lines.at(registration.getAbsolutePosition()) + " 行：无法定位配方回调参数");
                    return false;
                }
                int count = entries.size();
                var operations = new IdentityHashMap<FunctionCall, Entry>();
                var linkedRemovals = Collections.newSetFromMap(new IdentityHashMap<FunctionCall, Boolean>());
                walk(callback.getBody(), callNode -> {
                    if (!(callNode instanceof FunctionCall call)) return true;
                    if (linkedRemovals.remove(call)) return false;
                    String parameter = receiver.getIdentifier();
                    Entry entry = operations.remove(call);
                    if (entry == null) entry = entry(call, parameter, text, callback, lines);
                    if (entry == null) return true;
                    var next = nextCall(call);
                    if (entry.standalone() && next != null && RecipeScriptDocument.addedRemovals(call, parameter)) {
                        var removal = entry(next, parameter, text, callback, lines);
                        var filter = removal == null ? null : removal.removalFilter();
                        if (filter != null) {
                            try {
                                String id = RecipeScriptDocument.addedRemovalId(call, parameter);
                                var mode = RecipeRemovalMode.forKey(filter.label());
                                String target = mode.normalize(filter.value());
                                if (mode == RecipeRemovalMode.ID && id.equals(target)) {
                                    operations.put(next, removal.withRemoval(entry, false));
                                    return false;
                                }
                                var recipe = nextCall(next);
                                var added = recipe == null ? null : entry(recipe, parameter, text, callback, lines);
                                if (mode != RecipeRemovalMode.ID && added != null && added.definesRecipe(id)) {
                                    linkedRemovals.add(next);
                                    operations.put(recipe, added.withRemoval(removal.withRemoval(entry, false), true));
                                    return false;
                                }
                            } catch (IllegalArgumentException unsupported) { /* Keep arbitrary JS as its own source entry. */ }
                        }
                    }
                    String removal = entry.removedId();
                    if (entry.standalone() && next != null && entry.removalFilter() != null) {
                        var added = entry(next, parameter, text, callback, lines);
                        String linked = RecipeScriptDocument.linkedReplacement(text, entry.end(), next.getAbsolutePosition());
                        if (!linked.isEmpty() && added != null && added.definesRecipe(linked)) {
                            operations.put(next, added.withRemoval(entry, true));
                            return false;
                        }
                        if (added != null && !added.id().isEmpty() && RecipeScriptDocument.linkedAddition(text, entry.end(), added.start())) {
                            operations.put(next, added.withRemoval(entry, false));
                            return false;
                        }
                    }
                    if (entry.standalone() && !removal.isEmpty() && next != null) {
                        var added = entry(next, parameter, text, callback, lines);
                        if (added != null && added.definesRecipe(removal)) {
                            operations.put(next, added.withRemoval(entry, true));
                            return false;
                        }
                    }
                    entries.add(entry);
                    return false;
                });
                if (entries.size() == count && (!(callback.getBody() instanceof Block body) || body.hasChildren()))
                    problems.add("第 " + lines.at(registration.getAbsolutePosition()) + " 行：回调中没有找到可读取的配方操作");
                return false;
            });
            error = String.join("；", problems);
        }
        return new RecipeSource(path, text, hash, List.copyOf(entries), error);
    }

    private static AstRoot ast(String text) {
        return new Parser(RHINO.enter()).parse(text, "配方", 1);
    }

    private static Entry entry(FunctionCall call, String receiver, String text, FunctionNode callback, SourceLines lines) {
        List<FunctionCall> chain = new ArrayList<>();
        FunctionCall base = call;
        while (base.getTarget() instanceof PropertyGet property && unwrap(property.getTarget()) instanceof FunctionCall previous) {
            chain.addFirst(base);
            base = previous;
        }
        String target = targetName(base.getTarget(), text);
        if (!target.startsWith(receiver + ".") && !target.startsWith(receiver + "[")) return null;
        if (call.getParent() instanceof PropertyGet parent && parent.getTarget() == call
                && parent.getParent() instanceof FunctionCall outer && outer.getTarget() == parent) return null;
        String method = target.substring(receiver.length()).replaceFirst("^\\.", "");
        String type = switch (method) {
            case "recipes.mekanismCrushing" -> "mekanism:crushing";
            case "recipes.mekanismEnriching" -> "mekanism:enriching";
            default -> method;
        };
        String id = "";
        List<Field> fields;
        if (method.equals("custom") && base.getArguments().size() == 1
                && unwrap(base.getArguments().getFirst()) instanceof ObjectLiteral object) {
            fields = new ArrayList<>(field("配方", object, text, 0).children());
            type = fields.stream().filter(value -> value.label().equals("type")).map(Field::value).findFirst().orElse(method);
        } else {
            fields = arguments(base, labels(method), text);
        }
        for (var setting : chain) {
            String property = ((PropertyGet) setting.getTarget()).getProperty().getIdentifier();
            var params = arguments(setting, property.equals("id") ? List.of("配方 ID") : List.of("值"), text);
            if (property.equals("id") && params.size() == 1) id = params.getFirst().value();
            fields.add(new Field(property, Kind.GROUP, "", -1, -1, List.copyOf(params)));
        }
        boolean standalone = call.getParent() instanceof ExpressionStatement statement && statement.getParent() instanceof Block;
        boolean dynamicContext = false;
        for (var parent = call.getParent(); parent != null && parent != callback; parent = parent.getParent()) {
            if (parent instanceof Loop || parent instanceof FunctionNode || parent instanceof FunctionCall
                    || parent instanceof VariableInitializer || parent instanceof Assignment) {
                dynamicContext = true;
                break;
            }
        }
        int start = call.getAbsolutePosition();
        return new Entry(type, id, lines.at(start), List.copyOf(fields), receiver,
                start, start + call.getLength(), standalone, dynamicContext, start, false, !method.equals("custom"), null);
    }

    private static FunctionCall nextCall(FunctionCall call) {
        return call.getParent() instanceof ExpressionStatement statement && statement.getNext() instanceof ExpressionStatement next
                && unwrap(next.getExpression()) instanceof FunctionCall following ? following : null;
    }

    private static List<String> labels(String method) {
        return switch (method) {
            case "shaped", "vanillaShaped" -> List.of("产物", "形状", "材料映射");
            case "shapeless", "vanillaShapeless" -> List.of("产物", "材料");
            case "smelting", "blasting", "smoking", "campfireCooking", "recipes.minecraft.smelting" -> List.of("产物", "材料", "经验", "时间");
            case "smithing" -> List.of("产物", "模板", "基底", "添加材料");
            case "stonecutting", "recipes.minecraft.stonecutting" -> List.of("产物", "材料");
            case "recipes.mekanismCrushing", "recipes.mekanismEnriching", "recipes.mekanism.metallurgic_infusing",
                 "recipes.mekanism.chemical_infusing", "recipes.mekanism.combining" -> List.of("产物", "材料");
            case "recipes.ars_nouveau.imbuement", "recipes.powah.energizing" -> List.of("材料", "产物");
            case "recipes.justdirethings.goospread" -> List.of("配方 ID", "输入方块", "产物", "等级", "时长");
            case "remove" -> List.of("配方筛选条件");
            case "replaceInput", "replaceOutput" -> List.of("配方筛选条件", "原值", "替换值");
            default -> List.of();
        };
    }

    private static List<Field> arguments(FunctionCall call, List<String> labels, String text) {
        List<Field> fields = new ArrayList<>();
        var args = call.getArguments();
        for (int index = 0; index < args.size(); index++) {
            fields.add(field(index < labels.size() ? labels.get(index) : "参数 " + (index + 1), args.get(index), text, 0));
        }
        return fields;
    }

    private static AstNode unwrap(AstNode node) {
        while (node instanceof ParenthesizedExpression expression) node = expression.getExpression();
        return node;
    }

    private static Field field(String label, AstNode raw, String text, int shift) {
        AstNode node = unwrap(raw);
        int start = node.getAbsolutePosition() + shift;
        int end = start + node.getLength();
        List<Field> children = new ArrayList<>();
        if (node instanceof ObjectLiteral object) {
            for (var property : object.getElements()) {
                var key = property.getLeft();
                children.add(field(key instanceof StringLiteral string ? string.getValue() : slice(key, text, shift), property.getRight(), text, shift));
            }
        } else if (node instanceof ArrayLiteral array) {
            for (var child : array.getElements()) children.add(field("[" + (children.size() + 1) + "]", child, text, shift));
        } else if (node instanceof FunctionCall function && !function.getArguments().isEmpty() && shift == 0) {
            String name = targetName(function.getTarget(), text);
            return new Field(label + " · " + name, Kind.GROUP, "", start, end,
                    List.copyOf(arguments(function, name.equals("Item.of") ? List.of("物品", "数量", "组件") : List.of(), text)));
        } else {
            if (node instanceof StringLiteral string) return new Field(label, Kind.TEXT, string.getValue(), start, end, List.of());
            String value = text.substring(start, end);
            Kind kind = node instanceof NumberLiteral || node instanceof UnaryExpression unary && unary.getOperand() instanceof NumberLiteral
                    && (unary.getOperator() == Token.NEG || unary.getOperator() == Token.POS) ? Kind.NUMBER
                    : node.getType() == Token.TRUE || node.getType() == Token.FALSE ? Kind.BOOLEAN : Kind.EXPRESSION;
            return new Field(label, kind, value, start, end, List.of());
        }
        return new Field(label, Kind.GROUP, "", start, end, List.copyOf(children));
    }

    static final class SourceLines {
        private final String text;
        private int scanned;
        private int[] breaks = new int[32];
        private int count;

        SourceLines(String text) { this.text = text; }

        int at(int position) {
            while (scanned < position) {
                char c = text.charAt(scanned);
                if (c == '\n' || c == '\r' && (scanned + 1 == text.length() || text.charAt(scanned + 1) != '\n')) {
                    if (count == breaks.length) breaks = Arrays.copyOf(breaks, count * 2);
                    breaks[count++] = scanned;
                }
                scanned++;
            }
            int index = Arrays.binarySearch(breaks, 0, count, position);
            return index < 0 ? -index : index + 1;
        }
    }

    private static String slice(AstNode node, String text, int shift) {
        int start = node.getAbsolutePosition() + shift;
        return text.substring(start, start + node.getLength());
    }

    private static String targetName(AstNode node, String text) {
        return switch (unwrap(node)) {
            case Name name -> name.getIdentifier();
            case PropertyGet property -> targetName(property.getTarget(), text) + '.' + property.getProperty().getIdentifier();
            case ElementGet element -> targetName(element.getTarget(), text) + "[" + slice(element.getElement(), text, 0) + "]";
            default -> slice(node, text, 0);
        };
    }

    private static void walk(AstNode node, java.util.function.Predicate<AstNode> descend) {
        if (node == null || !descend.test(node)) return;
        switch (node) {
            case ExpressionStatement statement -> walk(statement.getExpression(), descend);
            case ReturnStatement statement -> walk(statement.getReturnValue(), descend);
            case ParenthesizedExpression expression -> walk(expression.getExpression(), descend);
            case IfStatement condition -> {
                walk(condition.getThenPart(), descend);
                walk(condition.getElsePart(), descend);
            }
            case Loop loop -> walk(loop.getBody(), descend);
            case ConditionalExpression condition -> {
                walk(condition.getTrueExpression(), descend);
                walk(condition.getFalseExpression(), descend);
            }
            case InfixExpression expression -> {
                walk(expression.getLeft(), descend);
                walk(expression.getRight(), descend);
            }
            case SwitchStatement selection -> selection.getCases().forEach(branch -> walk(branch, descend));
            case SwitchCase branch -> branch.getStatements().forEach(statement -> walk(statement, descend));
            case TryStatement attempt -> {
                walk(attempt.getTryBlock(), descend);
                attempt.getCatchClauses().forEach(handler -> walk(handler.getBody(), descend));
                walk(attempt.getFinallyBlock(), descend);
            }
            case FunctionNode function -> walk(function.getBody(), descend);
            case FunctionCall call -> call.getArguments().forEach(argument -> walk(argument, descend));
            case VariableDeclaration declaration -> declaration.getVariables().forEach(variable -> walk(variable.getInitializer(), descend));
            default -> {
                for (var child : node) if (child instanceof AstNode ast) walk(ast, descend);
            }
        }
    }

}
