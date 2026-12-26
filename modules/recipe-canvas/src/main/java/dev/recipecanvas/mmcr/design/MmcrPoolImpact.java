package dev.recipecanvas.mmcr.design;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class MmcrPoolImpact {
    record Source(String hash, Map<String, MmcrStartupSource.Machine> machines) {}

    static void describe(JsonObject result, JsonObject draft, JsonObject catalog, Map<String, Source> files, boolean incomplete) {
        var pools = new TreeSet<>(draft.getAsJsonObject("pools").keySet());
        var existing = catalog.getAsJsonObject("recipes");
        for (var entry : draft.getAsJsonObject("recipes").entrySet()) {
            var previous = existing.getAsJsonObject(entry.getKey());
            if (previous != null) collectPool(pools, previous);
            collectPool(pools, entry.getValue().getAsJsonObject());
        }
        var bindings = draft.getAsJsonObject("bindings");
        var sources = new JsonObject();
        var impact = new JsonObject();
        var references = new TreeMap<String, Set<String>>();
        for (var file : new TreeMap<>(files).entrySet()) {
            for (var entry : file.getValue().machines().entrySet()) {
                String machine = entry.getKey();
                var linked = new TreeSet<>(entry.getValue().pools());
                if (bindings.has(machine)) bindings.getAsJsonArray(machine).forEach(value -> linked.add(value.getAsString()));
                linked.retainAll(pools);
                if (linked.isEmpty() && !bindings.has(machine)) continue;
                sources.addProperty(file.getKey(), file.getValue().hash());
                for (String pool : linked) references.computeIfAbsent(pool, ignored -> new TreeSet<>()).add(machine);
                var paths = impact.has(machine) ? impact.getAsJsonArray(machine) : new JsonArray();
                paths.add(file.getKey());
                impact.add(machine, paths);
            }
        }
        result.add("affectedMachines", impact);
        result.add("sources", sources);
        var warnings = new JsonArray();
        references.forEach((pool, machines) -> {
            if (machines.size() > 1) warnings.add("共享配方池 " + pool + " 影响机器：" + String.join("、", machines));
        });
        if (incomplete) warnings.add("部分机器来源无法解析，影响清单仅包含可定位的静态绑定");
        if (!warnings.isEmpty()) result.add("warnings", warnings);
    }

    private static void collectPool(Set<String> pools, JsonObject wrapper) {
        var recipe = wrapper.getAsJsonObject("recipe");
        if (recipe != null && recipe.has("recipe_pool")) pools.add(recipe.get("recipe_pool").getAsString());
    }
}
