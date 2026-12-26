package dev.recipecanvas.files;

import com.google.gson.JsonObject;
import dev.recipecanvas.recipe.data.RecipeRemovalMode;
import java.util.*;

/** Rebuilt from parsed source snapshots. Never executes scripts or follows arbitrary strings. */
public final class RecipeReferences {
    private RecipeReferences() {}
    private static final Set<String> FILTERS = Set.of("remove", "replaceInput", "replaceOutput", "forEachRecipe");
    private record Site(String file, int line, String relation) {
        String display() { return file + " · 第 " + line + " 行 · " + relation; }
    }

    public static Set<String> removed(RecipeDocuments.Prepared prepared) {
        var ids = definitions(prepared.previous());
        ids.removeAll(definitions(prepared.written()));
        return ids;
    }

    private static Set<String> definitions(JsonObject document) {
        var ids = new TreeSet<String>();
        if (document.has("entries")) for (var value : document.getAsJsonArray("entries")) {
            var row = value.getAsJsonObject();
            if (row.has("id") && row.has("recipe")) ids.add(row.get("id").getAsString());
        }
        return ids;
    }

    public static List<String> inspect(List<RecipeSource> sources, Set<String> ids, boolean research) {
        if (ids.isEmpty()) return List.of();
        var matches = new TreeMap<String, Set<Site>>();
        var uncertain = new LinkedHashSet<Site>();
        for (var source : sources) {
            var path = source.path().toString().replace('\\','/');
            if (!source.error().isEmpty()) uncertain.add(new Site(path, 1, "文件未能完整解析"));
            var lines = new RecipeSource.SourceLines(source.text());
            for (var row : source.entries()) {
                boolean gate = row.type().startsWith("molecularmanipulator:") || row.type().startsWith("recipes.molecularmanipulator.");
                if (gate && !research) continue;
                if (FILTERS.contains(row.type())
                        && !row.fields().isEmpty()) {
                    filter(row.fields().getFirst(), path, lines, row, ids, matches, uncertain);
                }
                // A linked remove belongs to the same entry. Its input/output is not a recipe ID.
                var linked = row.linkedFilter();
                if (linked != null && linked.label().equals("id") && !row.replacement())
                    collect(path, lines, row, linked, "脚本筛选", ids, matches, uncertain);
                if (gate) for (var field : row.fields()) research(path, lines, row, field, ids, matches, uncertain);
                if (row.dynamicContext() && !FILTERS.contains(row.type())
                        && (row.id().isEmpty() || ids.contains(row.id())))
                    uncertain.add(new Site(path, row.line(), "动态生成的配方"));
            }
        }
        var result = new ArrayList<String>();
        matches.forEach((id, refs) -> refs.forEach(ref -> result.add("引用 " + id + " · " + ref.display())));
        uncertain.forEach(ref -> result.add("需手动核对 · " + ref.display()));
        return List.copyOf(result);
    }

    // Descend only through filter containers. Ingredient stacks may also have an "id".
    private static void filter(RecipeSource.Field field, String path, RecipeSource.SourceLines lines,
                               RecipeSource.Entry row, Set<String> ids, Map<String, Set<Site>> matches, Set<Site> uncertain) {
        if (field.kind() == RecipeSource.Kind.EXPRESSION || field.label().contains(" · ")) {
            uncertain.add(new Site(path, lines.at(field.start()), "动态脚本筛选"));
            return;
        }
        for (var child : field.children()) {
            var key = child.label();
            if (key.equals("id") || key.startsWith("id · "))
                collect(path, lines, row, child, "脚本筛选", ids, matches, uncertain);
            else if (key.startsWith("[") || Set.of("not", "or", "and").contains(key))
                filter(child, path, lines, row, ids, matches, uncertain);
        }
    }

    private static void research(String path, RecipeSource.SourceLines lines, RecipeSource.Entry row, RecipeSource.Field field, Set<String> ids,
                                 Map<String, Set<Site>> matches, Set<Site> uncertain) {
        String relation = switch (field.label()) {
            case "unlocks" -> "研究解锁";
            case "prerequisites", "requires" -> "研究前置";
            case "recipe_ids", "recipe_id", "machine_recipe" -> "配方绑定";
            default -> null;
        };
        if (relation != null) collect(path, lines, row, field, relation, ids, matches, uncertain);
        else if (!Set.of("components", "ingredients", "results", "id", "item", "nbt").contains(field.label()))
            for (var child : field.children()) research(path, lines, row, child, ids, matches, uncertain);
    }

    private static void collect(String path, RecipeSource.SourceLines lines, RecipeSource.Entry row, RecipeSource.Field field, String relation,
                                Set<String> ids, Map<String, Set<Site>> matches, Set<Site> uncertain) {
        int line = field.start() < 0 ? row.line() : lines.at(field.start());
        var site = new Site(path, line, relation);
        if (field.kind() == RecipeSource.Kind.EXPRESSION || field.label().contains(" · ")) {
            uncertain.add(site);
            return;
        }
        if (field.kind() == RecipeSource.Kind.GROUP) {
            for (var child : field.children()) if (child.label().startsWith("[") || child.label().equals("id"))
                collect(path, lines, row, child, relation, ids, matches, uncertain);
            return;
        }
        if (field.kind() != RecipeSource.Kind.TEXT) return;
        String value = field.value();
        if (relation.equals("脚本筛选") && value.indexOf(':') < 0) {
            try { value = RecipeRemovalMode.ID.normalize(value); }
            catch (IllegalArgumentException unsupported) { uncertain.add(site); return; }
        }
        if (!ids.contains(value)) return;
        if (row.dynamicContext()) uncertain.add(site);
        else matches.computeIfAbsent(value, key -> new LinkedHashSet<>()).add(site);
    }
}
