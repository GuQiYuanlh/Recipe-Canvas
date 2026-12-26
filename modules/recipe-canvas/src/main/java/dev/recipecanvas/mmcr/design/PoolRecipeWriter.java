package dev.recipecanvas.mmcr.design;

import static dev.recipecanvas.mmcr.design.MmcrSourceFiles.*;
import com.google.gson.*;
import dev.recipecanvas.files.RecipeScriptDocument;
import java.nio.file.Files;
import java.util.*;
import java.util.Map.Entry;
import java.io.IOException;

/** Stage local patches, new definitions and explicit overrides in the same file transaction. */
record PoolRecipeWriter(MmcrSourceFiles files) {
   void stage(JsonObject result, JsonObject draft, JsonObject catalog) throws IOException {
      JsonObject overrides = new JsonObject();
      Map<String, Map<String, JsonObject>> scriptEdits = new LinkedHashMap<>();
      Map<String, String> scriptSources = new LinkedHashMap<>();

      for (Entry<String, JsonElement> entry : draft.getAsJsonObject("recipes").entrySet()) {
         String id = entry.getKey();
         if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("invalid recipe ID");
         }

         JsonObject wrapper = entry.getValue().getAsJsonObject();
         if (wrapper.has("source") && wrapper.getAsJsonObject("source").get("layer").getAsString().equals("local")) {
            JsonObject origin = wrapper.getAsJsonObject("source");
            String relative = origin.get("path").getAsString();
            boolean script = relative.startsWith("kubejs/server_scripts/") && relative.endsWith(".js");
            if ((!script && !relative.equals(recipePath(id))) || origin.has("ambiguous"))
               throw new IllegalArgumentException("recipe source is ambiguous or invalid: " + id);
            String before = scriptSources.containsKey(relative) ? scriptSources.get(relative) : files.text(relative);
            if (!id.equals(origin.get("id").getAsString())
               || !Files.exists(files.path(relative))
               || !digest(before).equals(origin.get("hash").getAsString())) {
               throw new IllegalStateException("recipe source changed; reopen " + id);
            }

            boolean deleted = wrapper.has("deleted") && wrapper.get("deleted").getAsBoolean();
            if (script) {
               scriptSources.put(relative, before);
               scriptEdits.computeIfAbsent(relative, ignored -> new LinkedHashMap<>())
                     .put(id, deleted ? null : wrapper.getAsJsonObject("recipe"));
            } else {
               var original = JsonParser.parseString(before).getAsJsonObject();
               if (!"mmcr:machine_recipe".equals(original.get("type").getAsString()))
                  throw new IllegalArgumentException("not an MMCR recipe: " + id);
               if (!deleted) {
                  String updated = editDataRecipe(before, original, wrapper.getAsJsonObject("recipe"));
                  if (!before.equals(updated)) files.addFile(result, relative, before, updated);
                  continue;
               }
               files.addFile(result, relative, before, "");
               result.getAsJsonArray("files").get(result.getAsJsonArray("files").size() - 1).getAsJsonObject().addProperty("delete", true);
            }
         } else if (wrapper.has("new") && wrapper.get("new").getAsBoolean()) {
            if (catalog.getAsJsonObject("recipes").has(id)) {
               throw new IllegalStateException("new recipe already exists: " + id);
            }
            var previous = wrapper.has("renamedFrom") ? draft.getAsJsonObject("recipes").getAsJsonObject(wrapper.get("renamedFrom").getAsString()) : null;
            if (previous != null && previous.has("deleted") && previous.get("deleted").getAsBoolean()
                  && previous.has("source") && previous.getAsJsonObject("source").get("layer").getAsString().equals("local")
                  && previous.getAsJsonObject("source").get("path").getAsString().endsWith(".json")) {
               String target = recipePath(id);
               if (Files.exists(files.path(target)) || catalog.getAsJsonObject("deletedRecipes").has(id))
                  throw new IllegalStateException("目标配方已存在或被覆盖：" + id);
               String original = files.text(recipePath(wrapper.get("renamedFrom").getAsString()));
               files.addFile(result, target, "", editDataRecipe(original, JsonParser.parseString(original).getAsJsonObject(), wrapper.getAsJsonObject("recipe")));
            } else if (catalog.getAsJsonObject("deletedRecipes").has(id)) overrides.add(id, wrapper);
            else addRecipeScript(result, id, wrapper.getAsJsonObject("recipe"));
         } else {
            if (!wrapper.has("override")
               || !wrapper.get("override").getAsBoolean()
               || !wrapper.has("source")
               || !wrapper.getAsJsonObject("source").get("id").getAsString().equals(id)
               || !wrapper.has("deleted") && !wrapper.getAsJsonObject("recipe").has("type")) {
               throw new IllegalArgumentException("recipe override requires an explicit matching source ID");
            }

            String layer = wrapper.getAsJsonObject("source").get("layer").getAsString();
            if (layer.equals("managed")) {
               String before = files.text(RECIPE_OVERRIDES);
               if (!RECIPE_OVERRIDES.equals(wrapper.getAsJsonObject("source").get("path").getAsString())
                     || !digest(before).equals(wrapper.getAsJsonObject("source").get("hash").getAsString())
                     || !recipeOverrides(before).containsKey(id)) throw new IllegalStateException("recipe override changed; reopen " + id);
            } else if (!Set.of("static", "kubejs", "datapack").contains(layer)) {
               throw new IllegalArgumentException("external source layer is required");
            }

            overrides.add(id, wrapper);
         }
      }

      for (var change : scriptEdits.entrySet()) {
         String before = scriptSources.get(change.getKey());
         String after = RecipeScriptDocument.patchTypedRecipes(before, "mmcr:machine_recipe", change.getValue());
         if (!before.equals(after)) files.addFile(result, change.getKey(), before, after);
      }

      String beforeOverrides = files.text(RECIPE_OVERRIDES);
      if (!overrides.isEmpty()) {
         var rows = recipeOverrides(beforeOverrides);
         for (var entry : overrides.entrySet()) {
            var wrapper = entry.getValue().getAsJsonObject();
            var row = new JsonObject();
            row.addProperty("id", entry.getKey());
            boolean deleted = wrapper.has("deleted") && wrapper.get("deleted").getAsBoolean();
            row.addProperty("operation", deleted ? "REMOVE" : "REPLACE");
            row.addProperty("type", deleted ? "minecraft:crafting_shaped" : "mmcr:machine_recipe");
            if (!deleted) row.add("recipe", wrapper.getAsJsonObject("recipe").deepCopy());
            rows.put(entry.getKey(), row);
         }
         var document = new JsonObject();
         document.addProperty("schema", 1);
         document.addProperty("recipeNamespace", "recipe_canvas");
         var entries = new JsonArray();
         rows.values().forEach(entries::add);
         document.add("entries", entries);
         String updated = OVERRIDE_HEADER + "// priority: -2147483648\n" + RecipeScriptDocument.render(document);
         if (!beforeOverrides.equals(updated)) files.addFile(result, RECIPE_OVERRIDES, beforeOverrides, updated);
      }

   }

   private static String editDataRecipe(String before, JsonObject original, JsonObject recipe) {
      if (recipe == null || !original.get("type").equals(recipe.get("type"))
            || !java.util.Objects.equals(original.get("neoforge:conditions"), recipe.get("neoforge:conditions")))
         throw new IllegalArgumentException("不能通过配方池更改数据配方类型或加载条件");
      return RecipeScriptDocument.patchDataRecipe(before, original, recipe);
   }

   private void addRecipeScript(JsonObject result, String id, JsonObject recipe) throws IOException {
      recipePath(id);
      String relative = "kubejs/server_scripts/recipe_canvas/machines/recipes/" + id.replace(':', '/') + ".js";
      String before = files.text(relative);
      var row = new JsonObject();
      row.addProperty("id", id);
      row.addProperty("type", "mmcr:machine_recipe");
      row.addProperty("operation", "ADD");
      row.add("recipe", recipe);
      var rows = new JsonArray();
      rows.add(row);
      var document = new JsonObject();
      document.addProperty("schema", 1);
      document.addProperty("recipeNamespace", id.substring(0, id.indexOf(':')));
      document.add("entries", rows);
      if (before.isEmpty()) {
         files.addFile(result, relative, before, RecipeScriptDocument.render(document));
      } else {
         var existing = RecipeScriptDocument.parse(before);
         if (!existing.getAsJsonArray("entries").isEmpty())
            throw new IllegalStateException("new recipe source already exists: " + relative);
         files.addFile(result, relative, before, RecipeScriptDocument.rewrite(before, existing, document));
      }
   }

}
