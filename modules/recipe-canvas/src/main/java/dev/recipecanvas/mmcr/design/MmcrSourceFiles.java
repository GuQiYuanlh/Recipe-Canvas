package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.MachineControllerSpec;
import cn.howxu.mmcr.api.machine.MachineStructureRegistry;
import cn.howxu.mmcr.api.machine.level.MachineLevelRegistry;
import cn.howxu.mmcr.api.recipe.modifier.ModifierRegistry;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.recipecanvas.files.RecipeScriptDocument;
import dev.recipecanvas.files.FileTransactions;
import dev.recipecanvas.kubejs.WorkbenchReload;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

public final class MmcrSourceFiles {
   public static final String STARTUP = "kubejs/startup_scripts/mmcr.js";
   private static final String MANAGED_STARTUP = "kubejs/startup_scripts/recipe_canvas/machines/machines.js";
   private static final String MANAGED_STRUCTURE = "kubejs/server_scripts/recipe_canvas/machines/structures.js";
   static final String RECIPE_OVERRIDES = "kubejs/server_scripts/recipe_canvas/machines/overrides.js";
   static final String OVERRIDE_HEADER = "// Recipe Canvas machine overrides.\n";
   private static final String POOLS = "workbench/mmcr-pools.json";
   private static final String EMPTY_STARTUP = "MMCREvents.startup(event=>{});\n";
   private static final String EMPTY_STRUCTURE = "MMCREvents.server(event=>{var api=event.getAPI();});\n";
   private static final int LIMIT = 1000000;
   private final Path root;
   private final FileTransactions transactions;
   private final String startupFile;
   private final String structureFile;
   private final boolean discover;
   private static MmcrSourceFiles.CachedCatalog cachedCatalog;

   public MmcrSourceFiles(Path root) {
      this(root, "kubejs/startup_scripts/mmcr.js", "kubejs/server_scripts/machine/mmcr_structures.js", true);
   }

   private MmcrSourceFiles(Path root, String startup, String structure, boolean discover) {
      this.root = root.toAbsolutePath().normalize();
      this.transactions = new FileTransactions(this.root);
      this.startupFile = startup;
      this.structureFile = structure;
      this.discover = discover;
   }

   private MmcrSourceFiles.Locations locations() throws IOException {
      Map<String, List<String>> startups = new LinkedHashMap<>();
      Map<String, List<String>> structures = new LinkedHashMap<>();
      var startupFiles = new LinkedHashMap<String, MmcrPoolImpact.Source>();
      JsonArray problems = new JsonArray();

      for (String directory : List.of("kubejs/startup_scripts", "kubejs/server_scripts")) {
         Path folder = this.path(directory);
         if (Files.isDirectory(folder)) {
            try (Stream<Path> walk = Files.walk(folder)) {
               List<Path> files = walk.filter(p -> p.toString().endsWith(".js")).sorted().limit(2001L).toList();
               if (files.size() > 2000) {
                  throw new IOException("source discovery exceeds 2000 scripts");
               }

               for (Path candidate : files) {
                  String relative = this.root.relativize(candidate).toString().replace('\\', '/');
                  String source = this.text(relative);
                  boolean startup = directory.endsWith("startup_scripts");
                  if (source.contains(startup ? "MMCREvents.startup" : "MMCREvents.server")) {
                     try {
                        Set<String> ids;
                        if (startup) {
                           var machines = MmcrStartupSource.parse(source);
                           startupFiles.put(relative, new MmcrPoolImpact.Source(digest(source), machines));
                           ids = machines.keySet();
                        } else ids = MmcrStructureSource.parse(source).keySet();
                        for (String id : ids) {
                           (startup ? startups : structures).computeIfAbsent(id, ignored -> new ArrayList<>()).add(relative);
                        }
                     } catch (IllegalArgumentException var18) {
                        problems.add(relative + ": " + var18.getMessage());
                     }
                  }
               }
            }
         }
      }

      return new MmcrSourceFiles.Locations(startups, structures, problems, startupFiles);
   }

   private static String unique(Map<String, List<String>> paths, String id, String fallback) {
      List<String> found = paths.getOrDefault(id, List.of());
      if (found.size() > 1) {
         throw new IllegalArgumentException("ambiguous source for " + id + ": " + found);
      } else {
         return found.isEmpty() ? fallback : found.getFirst();
      }
   }

   private MmcrSourceFiles scoped(String id) throws IOException {
      return this.scoped(id, this.locations());
   }

   private MmcrSourceFiles scoped(String id, MmcrSourceFiles.Locations found) {
      String startup = unique(found.startups(), id, "");
      if (startup.isEmpty()) {
         throw new IllegalArgumentException("no safely editable startup source for " + id);
      } else {
         return new MmcrSourceFiles(this.root, startup, unique(found.structures(), id, "kubejs/server_scripts/recipe_canvas/machines/structures.js"), false);
      }
   }

   public JsonObject catalog() throws IOException {
      return this.catalog(false);
   }

   public JsonObject catalog(boolean refresh) throws IOException {
      return catalog(refresh, null);
   }

   private JsonObject catalog(boolean refresh, Locations snapshot) throws IOException {
      String revision = catalogRevision();
      if (!refresh && cachedCatalog != null && cachedCatalog.root().equals(this.root) && cachedCatalog.revision().equals(revision)) {
         return cachedCatalog.data().deepCopy();
      } else {
         MmcrSourceFiles.Locations found = snapshot == null ? this.locations() : snapshot;
         JsonObject result = new JsonObject();
         result.addProperty("fileFirst", true);
         result.addProperty("structureSyncLimit", MmcrStructureLimits.syncLimit());
         JsonArray machines = new JsonArray();
         result.add("machines", machines);
         result.add("advancedRegistrations", this.advancedRegistrations());
         result.add("upgrades", this.upgrades());
         result.add("problems", found.problems());
         JsonArray templates = new JsonArray();
         for (String preset : List.of(MmcrStructureDocument.STANDARD, MmcrStructureDocument.ITEM_PROCESSING,
               MmcrStructureDocument.EXPANDABLE)) {
            JsonObject template = new JsonObject();
            template.addProperty("id", preset);
            template.addProperty("safeClone", true);
            templates.add(template);
         }
         JsonObject bindings = new JsonObject();
         Map<String, Map<String, MmcrStartupSource.Machine>> startupSources = new HashMap<>();
         found.startupFiles().forEach((path, file) -> startupSources.put(path, file.machines()));
         Map<String, Map<String, JsonObject>> interfaceSources = new HashMap<>();
         Map<String, Map<String, MmcrStructureSource.Machine>> structureSources = new HashMap<>();
         Set<String> ids = new LinkedHashSet<>(found.startups().keySet());
         ids.addAll(found.structures().keySet());

         for (String id : ids) {
            JsonObject item = new JsonObject();
            item.addProperty("id", id);
            item.addProperty("stages", 0);
            JsonObject template = new JsonObject();
            template.addProperty("id", id);
            template.addProperty("safeClone", false);

            try {
               MmcrSourceFiles files = this.scoped(id, found);
               if (!startupSources.containsKey(files.startupFile)) {
                  startupSources.put(files.startupFile, MmcrStartupSource.parse(this.text(files.startupFile)));
               }

               MmcrStartupSource.Machine machine = startupSources.get(files.startupFile).get(id);
               if (!interfaceSources.containsKey(files.startupFile)) interfaceSources.put(files.startupFile, MmcrStartupSource.searchMetadata(this.text(files.startupFile)));
               interfaceSources.get(files.startupFile).getOrDefault(id, new JsonObject()).entrySet().forEach(entry -> item.add(entry.getKey(), entry.getValue().deepCopy()));
               if (item.has("roleError")) throw new IllegalArgumentException(item.remove("roleError").getAsString());
               JsonArray pools = new JsonArray();
               machine.pools().forEach(pools::add);
               bindings.add(id, pools);
               if (!structureSources.containsKey(files.structureFile)) {
                  String structure = this.text(files.structureFile);
                  structureSources.put(files.structureFile, structure.isBlank() ? Map.of() : MmcrStructureSource.parse(structure));
               }

               MmcrStructureSource.Machine parsed = structureSources.get(files.structureFile).get(id);
               if (parsed == null) {
                  item.addProperty("readOnlyReason", "no static structure definition");
               } else {
                  item.addProperty("stages", parsed.data().has("stages") ? parsed.data().getAsJsonArray("stages").size() : 0);
                  if (parsed.data().has("readOnlyReason")) {
                     item.add("readOnlyReason", parsed.data().get("readOnlyReason"));
                  }

                  if (parsed.data().has("stages")) {
                     item.add("levelTypes", MmcrStructureDocument.levelTypes(parsed.data()));
                  }
                  template.addProperty("safeClone", machine.safeClone() && !parsed.data().has("readOnlyReason"));
               }

               item.addProperty("startupPath", files.startupFile);
               item.addProperty("path", files.structureFile);
            } catch (IllegalArgumentException var30) {
               item.addProperty("readOnlyReason", var30.getMessage());
            }

            item.addProperty("editable", !item.has("readOnlyReason"));
            machines.add(item);
            templates.add(template);
         }

         JsonObject names = new JsonObject();
         JsonObject deletedPools = new JsonObject();
         if (Files.exists(this.path(POOLS))) {
            JsonObject pools = JsonParser.parseString(this.text(POOLS)).getAsJsonObject();
            pools.entrySet().forEach(entry -> {
               var metadata = entry.getValue().getAsJsonObject();
               if (metadata.has("deleted") && metadata.get("deleted").getAsBoolean()) deletedPools.addProperty(entry.getKey(), true);
               else names.addProperty(entry.getKey(), metadata.has("name") ? metadata.get("name").getAsString() : entry.getKey());
            });
         }
         Map<String, JsonObject> languages = new HashMap<>();

         for (Entry<String, JsonElement> binding : bindings.entrySet()) {
            for (JsonElement pool : binding.getValue().getAsJsonArray()) {
               String poolId = pool.getAsString();
               if (!names.has(poolId)) names.addProperty(poolId, poolId);
               String namespace = poolId.split(":", 2)[0];
               String relative = "kubejs/assets/" + namespace + "/lang/zh_cn.json";
               if (Files.exists(this.path(relative))) {
                  if (!languages.containsKey(relative)) {
                     languages.put(relative, JsonParser.parseString(this.text(relative)).getAsJsonObject());
                  }

                  JsonObject lang = languages.get(relative);
                  String key = "recipe_pool." + poolId.replace(':', '.').replace('/', '.');
                  if (lang.has(key)) {
                     names.add(poolId, lang.get(key).deepCopy());
                  }
               }
            }
         }

         JsonObject recipes = new JsonObject();
         Path scripts = this.path("kubejs/server_scripts");
         if (Files.isDirectory(scripts)) {
            try (var walk = Files.walk(scripts)) {
               for (Path script : walk.filter(path -> path.toString().endsWith(".js")
                       && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                  String relative = this.root.relativize(script).toString().replace('\\', '/');
                  try {
                     String source = this.text(relative);
                     if (!source.contains("mmcr:machine_recipe") || relative.equals(RECIPE_OVERRIDES)) continue;
                     for (var value : RecipeScriptDocument.parse(source).getAsJsonArray("entries")) {
                        var row = value.getAsJsonObject();
                        var recipe = row.getAsJsonObject("recipe");
                        if (recipe != null && "ADD".equals(row.get("operation").getAsString())
                              && "mmcr:machine_recipe".equals(recipe.get("type").getAsString())) {
                           String id = row.get("id").getAsString();
                           if (recipes.has(id)) {
                              var existing = recipes.getAsJsonObject(id).getAsJsonObject("source");
                              existing.addProperty("ambiguous", true);
                              found.problems().add(relative + ": duplicate MMCR recipe " + id);
                           } else {
                              addLocalRecipe(recipes, id, recipe, relative, source);
                           }
                        }
                     }
                  } catch (IllegalArgumentException | IllegalStateException | IOException failure) {
                     found.problems().add(relative + ": " + failure.getMessage());
                  }
               }
            }
         }
         Path data = this.path("kubejs/data");
         if (Files.isDirectory(data)) {
            try (Stream<Path> walk = Files.walk(data)) {
               List<Path> definitions = walk.filter(p -> p.toString().endsWith(".json")).sorted().limit(10001L).toList();
               if (definitions.size() > 10000) {
                  throw new IOException("recipe discovery exceeds 10000 files");
               }

               for (Path definition : definitions) {
                  String relative = this.root.relativize(definition).toString().replace('\\', '/');
                  String[] parts = relative.substring("kubejs/data/".length()).split("/recipe/", 2);
                  if (parts.length == 2) {
                     try {
                        String source = this.text(relative);
                        JsonObject recipe = JsonParser.parseString(source).getAsJsonObject();
                        if (recipe.has("type") && recipe.get("type").getAsString().equals("mmcr:machine_recipe")) {
                           String recipeId = parts[0] + ":" + parts[1].substring(0, parts[1].length() - 5);
                           if (!recipes.has(recipeId)) addLocalRecipe(recipes, recipeId, recipe, relative, source);
                           else {
                              recipes.getAsJsonObject(recipeId).getAsJsonObject("source").addProperty("ambiguous", true);
                              found.problems().add(relative + ": duplicate MMCR recipe " + recipeId);
                           }
                        }
                     } catch (IllegalArgumentException var28) {
                        found.problems().add(relative + ": " + var28.getMessage());
                     }
                  }
               }
            }
         }

         JsonObject deletedRecipes = new JsonObject();
         String overrideSource = this.text(RECIPE_OVERRIDES);
         for (var entry : recipeOverrides(overrideSource).entrySet()) {
            String id = entry.getKey();
            var row = entry.getValue();
            if (row.has("recipe")) {
               addLocalRecipe(recipes, id, row.getAsJsonObject("recipe"), RECIPE_OVERRIDES, overrideSource);
               recipes.getAsJsonObject(id).getAsJsonObject("source").addProperty("layer", "managed");
            } else {
               recipes.remove(id);
               deletedRecipes.addProperty(id, true);
            }
         }
         result.add("deletedRecipes", deletedRecipes);
         result.add("recipes", recipes);
         result.add("poolNames", names);
         result.add("deletedPools", deletedPools);
         result.add("templates", templates);
         result.add("bindings", bindings);
         try {
            String informationSource = this.text(MmcrRecipeInformation.PATH);
            result.add("recipeInformation", MmcrRecipeInformation.read(informationSource));
            result.addProperty("recipeInformationHash", digest(informationSource));
         } catch (IOException | RuntimeException error) {
            result.addProperty("recipeInformationError", "无法读取配方信息：" + error.getMessage());
         }
         cachedCatalog = new MmcrSourceFiles.CachedCatalog(this.root, revision, result.deepCopy(), found);
         return result;
      }
   }

   private static void addLocalRecipe(JsonObject recipes, String id, JsonObject recipe, String path, String source) {
      var origin = new JsonObject();
      origin.addProperty("id", id);
      origin.addProperty("path", path);
      origin.addProperty("hash", digest(source));
      origin.addProperty("layer", "local");
      var wrapper = new JsonObject();
      wrapper.addProperty("id", id);
      wrapper.add("recipe", recipe);
      wrapper.add("source", origin);
      recipes.add(id, wrapper);
   }

   public JsonObject previewCreation(JsonObject draft) throws IOException {
      if (this.discover) {
         MmcrSourceFiles.Locations found = this.locations();
         String id = draft.get("id").getAsString();
         if (!found.startups().containsKey(id) && !found.structures().containsKey(id)) {
            var files = new MmcrSourceFiles(this.root,
               Files.exists(this.path(STARTUP)) ? STARTUP : MANAGED_STARTUP,
               Files.exists(this.path("kubejs/server_scripts/machine/mmcr_structures.js"))
                  ? "kubejs/server_scripts/machine/mmcr_structures.js" : MANAGED_STRUCTURE, false);
            var result = files.previewCreation(draft);
            this.previewAdvanced(result, draft, files);
            return result;
         } else {
            throw new IllegalArgumentException("machine already exists: " + id);
         }
      } else {
         String startup = this.text(this.startupFile);
         String structure = this.text(this.structureFile);
         String id = draft.get("id").getAsString();
         String template = draft.get("template").getAsString();
         String baseStartup = startup.isBlank() ? "MMCREvents.startup(event=>{});\n" : startup;
         String baseStructure = structure.isBlank() ? "MMCREvents.server(event=>{var api=event.getAPI();});\n" : structure;
         String title = draft.get("name").getAsString();
         String pool = draft.has("pool") ? draft.get("pool").getAsString() : "";
         String language = draft.has("nameLanguage") ? draft.get("nameLanguage").getAsString() : null;
         var machineId = ResourceLocation.parse(id);
         String nextStartup;
         if (!MmcrStructureDocument.isPreset(template) && !MmcrStartupSource.parse(baseStartup).containsKey(template)) {
            MmcrSourceFiles original = this.scoped(template);
            String cloned = MmcrStartupSource.create(this.text(original.startupFile), id, template, title, pool);
            MmcrStartupSource.Machine copied = MmcrStartupSource.parse(cloned).get(id);
            nextStartup = MmcrStartupSource.create(baseStartup, id, MmcrStructureDocument.STANDARD, title, pool);
            MmcrStartupSource.Machine added = MmcrStartupSource.parse(nextStartup).get(id);
            nextStartup = nextStartup.substring(0, added.start()) + cloned.substring(copied.start(), copied.end()) + nextStartup.substring(added.end());
         } else {
            nextStartup = MmcrStartupSource.create(baseStartup, id, template, title, pool);
         }

         if (draft.has("initialProperties")) {
            nextStartup = MmcrStartupSource.properties(nextStartup, id, draft.getAsJsonArray("initialProperties"));
         }
         if (draft.has("properties")) {
            nextStartup = MmcrStartupSource.properties(nextStartup, id, draft.getAsJsonArray("properties"));
         }
         nextStartup = modifierChanges(nextStartup, id, draft);
         if (draft.has("screenText")) nextStartup = MmcrStartupSource.screenText(nextStartup, id, draft.getAsJsonArray("screenText"));
         if (draft.has("bindings")) {
            JsonObject bindings = new JsonObject();
            bindings.add(id, draft.getAsJsonArray("bindings").deepCopy());
            nextStartup = MmcrStartupSource.bind(nextStartup, bindings);
         }

         var role = MmcrStartupSource.staticRole(nextStartup, id);
         JsonObject data;
         if (MmcrStructureDocument.isPreset(template)) {
            data = MmcrStructureDocument.preset(template, role != null && role != cn.howxu.mmcr.api.machine.MachineRole.NORMAL);
         } else {
            MmcrSourceFiles original = this.scoped(template);
            MmcrStructureSource.Machine machine = MmcrStructureSource.parse(this.text(original.structureFile)).get(template);
            if (machine == null) {
               throw new IllegalArgumentException("template has no editable source structure");
            }

            data = machine.data();
         }

         if (draft.has("structure")) {
            data = draft.getAsJsonObject("structure").deepCopy();
         }

         String nextStructure = MmcrStructureSource.append(baseStructure, id, data);
         MmcrStructureDocument.validateCouplers(data, role);
         validateModifierAllowlist(nextStartup, id, data);
         if (data.getAsJsonArray("stages").size() > 1 && !MmcrStartupSource.expandable(nextStartup, id)) {
            throw new IllegalArgumentException("多阶段结构需要可扩展职责或启用阶段扩展");
         }
         JsonObject result = preview("creation", draft);
         JsonObject view = new JsonObject();
         JsonObject machine = data.deepCopy();
         machine.addProperty("id", id);
         view.add("machine", machine);
         view.add("properties", MmcrStartupSource.declarations(nextStartup, id));
         view.add("screenText", MmcrStartupSource.screenText(nextStartup, id));
         view.add("smartModifiers", MmcrStartupSource.smartModifiers(nextStartup, id));
         if (language != null) {
            String itemName = draft.has("itemName") ? draft.get("itemName").getAsString().strip() : title;
            validateControllerName(itemName);
            String key = controllerNameKey(machineId, view.getAsJsonArray("properties"));
            LanguageFile file = languageFile(machineId, language, key);
            view.add("controllerName", controllerNameMetadata(language, key, file, itemName));
            result.addProperty("controllerNameKey", key);
            addNameTranslation(result, file, key, itemName);
            if (!language.equals("en_us")) {
               LanguageFile fallback = languageFile(machineId, "en_us", key);
               if (!fallback.entries().has(key)) addNameTranslation(result, fallback, key, itemName);
            }
         }
         result.add("view", view);
         addFile(result, this.startupFile, startup, nextStartup);
         addFile(result, this.structureFile, structure, nextStructure);
         JsonArray warnings = new JsonArray();
         validateStructureCount(id, data, null, warnings);
         new MmcrStructureDocument(data).warnings().forEach(warnings::add);
         result.add("warnings", warnings);
         result.addProperty("restartRequired", true);
         return result;
      }
   }

   public JsonObject open(String id, String language) throws IOException {
      JsonObject result = this.open(id);
      try {
         var machineId = ResourceLocation.parse(id);
         String key = controllerNameKey(machineId, result.getAsJsonArray("properties"), language);
         LanguageFile file = languageFile(machineId, language, key);
         JsonElement value = file.entries().get(key);
         result.add("controllerName", controllerNameMetadata(language, key, file, value == null ? null : value.getAsString()));
      } catch (IllegalArgumentException | IOException error) {
         result.addProperty("controllerNameError", error.getMessage());
      }
      return result;
   }

   private static JsonObject controllerNameMetadata(String language, String key, LanguageFile file, String text) {
      JsonObject translation = new JsonObject();
      translation.addProperty("language", language);
      translation.addProperty("key", key);
      translation.addProperty("path", file.path());
      translation.addProperty("hash", digest(file.source()));
      if (text != null) translation.addProperty("text", text);
      return translation;
   }

   private static String controllerBlockKey(ResourceLocation id) {
      String path = MachineControllerSpec.defaultsFor(id).id().getPath();
      return ResourceLocation.fromNamespaceAndPath("mmcr", path).toLanguageKey("block");
   }

   private static String controllerNameKey(ResourceLocation id, JsonArray properties) {
      String key = controllerBlockKey(id);
      // Legacy workbench saves could point the registration at the block's translation key.
      // Dynamic declarations can also reference it, so use the item-only key when they cannot be inspected.
      for (JsonElement row : properties.asList().reversed()) {
         var property = row.getAsJsonObject();
         if (!MmcrStartupSource.isDisplayNameMethod(property.get("method").getAsString())) continue;
         if (!property.get("editable").getAsBoolean() || key.equals(property.getAsJsonArray("args").get(0).getAsString())) {
            return controllerItemOverrideKey(key);
         }
         break;
      }
      return key;
   }

   public static String controllerItemOverrideKey(String blockKey) {
      return blockKey + ".item";
   }

   private String controllerNameKey(ResourceLocation id, JsonArray properties, String language) throws IOException {
      String key = controllerNameKey(id, properties);
      String override = controllerItemOverrideKey(controllerBlockKey(id));
      if (key.equals(override) || languageFile(id, language, override).entries().has(override)
            || !language.equals("en_us") && languageFile(id, "en_us", override).entries().has(override)) return override;
      return key;
   }

   private static void validateControllerName(String name) {
      if (name.isBlank() || name.length() > 160) throw new IllegalArgumentException("控制器物品名称须为 1 至 160 个字符");
   }

   private record LanguageFile(String path, String source, JsonObject entries) {}

   private LanguageFile languageFile(ResourceLocation id, String language, String key) throws IOException {
      if (!language.matches("[a-z0-9_]{1,32}")) throw new IllegalArgumentException("无效的游戏语言代码");
      String assets = "kubejs/assets";
      String filename = "lang/" + language + ".json";
      String preferred = assets + "/" + id.getNamespace() + "/" + filename;
      LanguageFile match = null;
      Path folder = this.path(assets);
      if (Files.isDirectory(folder)) {
         try (Stream<Path> namespaces = Files.list(folder)) {
            for (Path namespace : namespaces.filter(p -> p.getFileName().toString().matches("[a-z0-9_.-]+")).toList()) {
               String candidate = assets + "/" + namespace.getFileName() + "/" + filename;
               if (!Files.isRegularFile(this.path(candidate))) continue;
               LanguageFile file = readLanguageFile(candidate);
               if (!file.entries().has(key)) continue;
               if (match != null) throw new IllegalArgumentException("翻译键在多个语言文件中定义：" + key);
               match = file;
            }
         }
      }
      return match == null ? readLanguageFile(preferred) : match;
   }

   private LanguageFile readLanguageFile(String path) throws IOException {
      String source = this.text(path);
      try {
         var entries = source.isBlank() ? new JsonObject() : JsonParser.parseString(source).getAsJsonObject();
         return new LanguageFile(path, source, entries);
      } catch (RuntimeException error) {
         throw new IOException("无法读取语言文件 " + path, error);
      }
   }

   private void addNameTranslation(JsonObject result, LanguageFile file, String key, String name) throws IOException {
      var next = file.entries().deepCopy();
      next.addProperty(key, name);
      if (next.equals(file.entries())) return;
      String after = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(next) + "\n";
      if (file.source().contains("\r\n")) after = after.replace("\n", "\r\n");
      addFile(result, file.path(), file.source(), after);
   }

   public JsonObject open(String id) throws IOException {
      if (this.discover) {
         var cache = cachedCatalog;
         if (cache != null && cache.root().equals(this.root) && cache.locations().startups().getOrDefault(id, List.of()).size() == 1
               && cache.locations().structures().getOrDefault(id, List.of()).size() <= 1) {
            try {
               var result = this.scoped(id, cache.locations()).open(id);
               if (result.getAsJsonObject("machine").has("before")) return result;
            } catch (IllegalArgumentException changedSource) {
            }
         }
         return this.scoped(id).open(id);
      } else {
         String structure = this.text(this.structureFile);
         var parsed = structure.isBlank() ? null : MmcrStructureSource.parse(structure).get(id);
         JsonObject result = new JsonObject();
         JsonObject machine;
         if (parsed != null) {
            machine = parsed.data().deepCopy();
            machine.addProperty("before", structure.substring(parsed.start(), parsed.end()));
         } else {
            machine = new JsonObject();
            machine.addProperty("readOnlyReason", "no static structure definition");
         }
         machine.addProperty("id", id);
         machine.addProperty("hash", digest(structure));
         result.add("machine", machine);
         var nativeStructure = MachineStructureRegistry.effectiveSnapshot().get(ResourceLocation.parse(id));
         if (nativeStructure != null && !dynamicExpressions(machine).isEmpty()) {
            long entries = MmcrStructureLimits.dynamicEntries(nativeStructure);
            if (entries > 0L) result.addProperty("dynamicSyncEntries", entries);
         }

         String startup = this.text(this.startupFile);
         result.addProperty("startupPath", this.startupFile);
         result.addProperty("path", this.structureFile);
         MmcrStartupSource.addOpenMetadata(result, startup, id);

         result.addProperty("startupHash", digest(startup));
         return result;
      }
   }

   public JsonObject previewMachine(String id, JsonObject draft) throws IOException {
      if (this.discover) {
         var locations = this.locations();
         var files = this.scoped(id, locations);
         JsonObject result = files.previewMachine(id, draft);
         for (var value : result.getAsJsonArray("files")) {
            var file = value.getAsJsonObject();
            if (!files.startupFile.equals(file.get("path").getAsString())) continue;
            String before = file.get("before").getAsString();
            String after = file.get("after").getAsString();
            var oldRole = MmcrStartupSource.staticRole(before, id);
            var newRole = MmcrStartupSource.staticRole(after, id);
            if (oldRole == newRole) continue;
            if (oldRole == cn.howxu.mmcr.api.machine.MachineRole.MODULE) {
               var paths = new LinkedHashSet<String>();
               locations.startups().values().forEach(paths::addAll);
               for (String path : paths) {
                  var hosts = MmcrStartupSource.hostsAccepting(path.equals(files.startupFile) ? after : this.text(path), id);
                  if (!hosts.isEmpty()) throw new IllegalArgumentException("请先从主机的接纳名单移除此模块：" + String.join("、", hosts));
               }
               var registered = cn.howxu.mmcr.api.machine.MachineDefinitions.effectiveSnapshot();
               var moduleId = net.minecraft.resources.ResourceLocation.parse(id);
               for (var entry : registered.entrySet()) {
                  if (!entry.getValue().acceptedModuleIds().contains(moduleId)) continue;
                  var hostSources = locations.startups().getOrDefault(entry.getKey().toString(), List.of());
                  if (hostSources.size() != 1 || MmcrStartupSource.staticRole(this.text(hostSources.getFirst()), entry.getKey().toString()) == null)
                     throw new IllegalArgumentException("此模块仍被原生或动态主机接纳：" + entry.getKey());
               }
            }
            if (oldRole == cn.howxu.mmcr.api.machine.MachineRole.HOST) {
               var recipes = this.catalog().getAsJsonObject("recipes");
               var hostId = new com.google.gson.JsonPrimitive(id);
               for (var recipe : recipes.entrySet()) {
                  var definition = recipe.getValue().getAsJsonObject().getAsJsonObject("recipe");
                  var hosts = definition.getAsJsonArray("required_host_ids");
                  if (hosts != null && hosts.contains(hostId)) throw new IllegalArgumentException("请先调整配方的主机要求：" + recipe.getKey());
               }
            }
         }
         this.previewAdvanced(result, draft, files);
         if (!draft.has("newId")) return result;
         String nextId = draft.get("newId").getAsString();
         recipePath(nextId);
         if (locations.startups().containsKey(nextId) || locations.structures().containsKey(nextId)) {
            throw new IllegalArgumentException("机器 ID 已存在：" + nextId);
         }
         var references = new MmcrMachineReferences(id, nextId);
         for (String other : locations.startups().keySet()) {
            if (!other.equals(id) && references.newController().equals(MmcrMachineReferences.controllerId(other))) {
               throw new IllegalArgumentException("控制器方块 ID 已被机器使用：" + other);
            }
         }
         if (locations.structures().containsKey(id)) {
            String structure = this.text(files.structureFile);
            if (!draft.has("structureHash") || !digest(structure).equals(draft.get("structureHash").getAsString())) {
               throw new IllegalStateException("结构来源已变化，请重新打开机器");
            }
         }
         syncMachineReferences(result, references);
         for (var entry : result.getAsJsonArray("files")) {
            var file = entry.getAsJsonObject();
            String path = file.get("path").getAsString();
            String after = file.get("after").getAsString();
            if (path.equals(files.startupFile) && !MmcrStartupSource.parse(after).containsKey(nextId)
                  || path.equals(files.structureFile) && locations.structures().containsKey(id) && !MmcrStructureSource.parse(after).containsKey(nextId)) {
               throw new IllegalArgumentException("无法同步机器声明：" + path);
            }
         }
         if (result.getAsJsonArray("files").asList().stream().noneMatch(value ->
               value.getAsJsonObject().get("path").getAsString().equals(files.startupFile))) {
            throw new IllegalArgumentException("无法同步机器声明：" + files.startupFile);
         }
         result.getAsJsonArray("warnings").add("机器注册 ID 将修改，现有世界方块以及动态或模组内引用需另行迁移。");
         result.addProperty("restartRequired", true);
         result.addProperty("manualReloadRequired", true);
         return result;
      } else {
         String startup = this.text(this.startupFile);
         String structure = this.text(this.structureFile);
         if (!draft.get("startupHash").getAsString().equals(digest(startup))) {
            throw new IllegalStateException("startup source changed; reopen this machine");
         } else {
            String nextStartup = startup;
            String nextStructure = structure;
            JsonArray warnings = new JsonArray();
            if (draft.has("structure")) {
               JsonObject preview = this.previewStructure(id, draft.getAsJsonObject("structure"));

               for (JsonElement entry : preview.getAsJsonArray("files")) {
                  JsonObject file = entry.getAsJsonObject();
                  if (file.get("path").getAsString().equals(this.structureFile)) {
                     nextStructure = file.get("after").getAsString();
                  }
               }

               warnings = preview.getAsJsonArray("warnings").deepCopy();
            }

            if (draft.has("properties") && !draft.getAsJsonArray("properties").isEmpty()) {
               nextStartup = MmcrStartupSource.properties(nextStartup, id, draft.getAsJsonArray("properties"));
            }
            nextStartup = modifierChanges(nextStartup, id, draft);
            if (draft.has("screenText")) nextStartup = MmcrStartupSource.screenText(nextStartup, id, draft.getAsJsonArray("screenText"));

            if (draft.has("bindings")) {
               JsonObject bindings = new JsonObject();
               bindings.add(id, draft.getAsJsonArray("bindings").deepCopy());
               nextStartup = MmcrStartupSource.bind(nextStartup, bindings);
            }

            JsonObject input = draft.deepCopy();
            input.addProperty("id", id);
            JsonObject result = preview("machine", input);
            if (draft.has("controllerName")) {
               var edit = draft.getAsJsonObject("controllerName");
               String language = edit.get("language").getAsString();
               String name = edit.get("text").getAsString().strip();
               validateControllerName(name);
               var currentId = ResourceLocation.parse(id);
               String currentKey = controllerNameKey(currentId, MmcrStartupSource.declarations(startup, id), language);
               var currentFile = languageFile(currentId, language, currentKey);
               if (!currentKey.equals(edit.get("key").getAsString())
                     || !currentFile.path().equals(edit.get("path").getAsString())
                     || !digest(currentFile.source()).equals(edit.get("hash").getAsString())) {
                  throw new IllegalStateException("控制器物品名称来源已变化，请重新打开机器");
               }
               var targetId = draft.has("newId") ? ResourceLocation.parse(draft.get("newId").getAsString()) : currentId;
               String key = currentKey.equals(controllerItemOverrideKey(controllerBlockKey(currentId)))
                     ? controllerItemOverrideKey(controllerBlockKey(targetId))
                     : controllerNameKey(targetId, MmcrStartupSource.declarations(nextStartup, id), language);
               var targetFile = draft.has("newId") && currentFile.entries().has(currentKey)
                     ? currentFile : languageFile(targetId, language, key);
               addNameTranslation(result, targetFile, key, name);
               result.addProperty("controllerNameKey", key);
               warnings.add("重载客户端资源后应用控制器物品名称。");
            }
            var editedStructure = !nextStructure.isBlank() && (draft.has("structure") || !startup.equals(nextStartup))
                  ? MmcrStructureSource.parse(nextStructure).get(id) : null;
            var oldRole = MmcrStartupSource.staticRole(startup, id);
            var newRole = MmcrStartupSource.staticRole(nextStartup, id);
            boolean touchedRole = draft.has("properties") && draft.getAsJsonArray("properties").asList().stream()
                  .anyMatch(row -> Set.of("role", "module", "host").contains(row.getAsJsonObject().get("method").getAsString()));
            if (touchedRole || oldRole != newRole || MmcrStartupSource.expandable(startup, id) != MmcrStartupSource.expandable(nextStartup, id)) {
               if (oldRole == null || newRole == null || editedStructure == null || editedStructure.data().has("readOnlyReason"))
                  throw new IllegalArgumentException("修改机器职责需要可静态校验的启动声明和结构");
            }
            if (editedStructure != null) {
               MmcrStructureDocument.validateCouplers(editedStructure.data(), newRole);
               validateModifierAllowlist(nextStartup, id, editedStructure.data());
            }
            if (editedStructure != null && editedStructure.data().has("stages")
                  && editedStructure.data().getAsJsonArray("stages").size() > 1 && !MmcrStartupSource.expandable(nextStartup, id)) {
               throw new IllegalArgumentException("多阶段结构需要可扩展职责或启用阶段扩展");
            }

            if (!startup.equals(nextStartup)) {
               addFile(result, this.startupFile, startup, nextStartup);
            }

            if (!structure.equals(nextStructure)) {
               addFile(result, this.structureFile, structure, nextStructure);
            }

            result.add("warnings", warnings);
            result.addProperty("restartRequired", !startup.equals(nextStartup));
            result.addProperty("manualReloadRequired", !structure.equals(nextStructure));
            return result;
         }
      }
   }

   private void syncMachineReferences(JsonObject result, MmcrMachineReferences references) throws IOException {
      for (String directory : List.of("kubejs/startup_scripts", "kubejs/server_scripts", "kubejs/client_scripts", "kubejs/data", "kubejs/assets")) {
         Path folder = this.path(directory);
         if (!Files.isDirectory(folder)) continue;
         boolean json = directory.endsWith("data") || directory.endsWith("assets");
         try (var walk = Files.walk(folder)) {
            for (var file : walk.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                  && path.toString().endsWith(json ? ".json" : ".js")).sorted().toList()) {
               String path = this.root.relativize(file).toString().replace('\\', '/');
               if (Files.size(this.path(path)) > (json ? 8000000 : LIMIT)) continue;
               String before = this.text(path);
               if (!references.mayReference(previewSource(result, path, before))) continue;
               if (directory.endsWith("assets") && path.contains("/lang/")) {
                  syncControllerLanguage(result, path, before, references);
               } else {
                  try {
                     updatePreviewFile(result, path, before, source -> references.rewrite(source, json));
                  } catch (IllegalArgumentException error) {
                     result.getAsJsonArray("warnings").add("含旧 ID 的文件需手动检查：" + path);
                  }
               }
            }
         }
      }
   }

   private void syncControllerLanguage(JsonObject result, String path, String before, MmcrMachineReferences references) throws IOException {
      if (references.oldNameKey().equals(references.newNameKey())) return;
      var original = readLanguageFile(path).entries();
      var language = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
      var machine = ResourceLocation.parse(references.newMachine());
      for (String suffix : List.of("", ".item")) {
         String previous = references.oldNameKey() + suffix;
         String next = references.newNameKey() + suffix;
         if (!original.has(previous)) continue;
         if (languageFile(machine, language, next).entries().has(next)) {
            throw new IllegalArgumentException("控制器新翻译键已存在：" + next + "（" + language + "）");
         }
         updatePreviewFile(result, path, before, source -> {
            var entries = JsonParser.parseString(source).getAsJsonObject();
            var name = entries.remove(previous);
            if (!entries.has(next)) entries.add(next, name);
            var after = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(entries) + "\n";
            return source.contains("\r\n") ? after.replace("\n", "\r\n") : after;
         });
      }
   }

   private void updatePreviewFile(JsonObject result, String path, String before, java.util.function.UnaryOperator<String> update) throws IOException {
      for (var entry : result.getAsJsonArray("files")) {
         JsonObject file = entry.getAsJsonObject();
         if (!path.equals(file.get("path").getAsString())) continue;
         String after = update.apply(file.get("after").getAsString());
         file.addProperty("after", after);
         file.addProperty("candidateHash", digest(after));
         return;
      }
      String after = update.apply(before);
      if (!before.equals(after)) addFile(result, path, before, after);
   }

   public JsonObject previewDelete(String id, JsonObject draft) throws IOException {
      if (this.discover) {
         return this.scoped(id).previewDelete(id, draft);
      } else {
         String startup = this.text(this.startupFile);
         String structure = this.text(this.structureFile);
         if (draft.get("startupHash").getAsString().equals(digest(startup)) && draft.get("hash").getAsString().equals(digest(structure))) {
            MmcrStructureSource.Machine machine = MmcrStructureSource.parse(structure).get(id);
            JsonObject input = draft.deepCopy();
            input.addProperty("id", id);
            JsonObject result = preview("delete", input);
            addFile(result, this.startupFile, startup, MmcrStartupSource.delete(startup, id));
            if (machine != null) {
               addFile(result, this.structureFile, structure, structure.substring(0, machine.start()) + structure.substring(machine.end()));
            }
            result.addProperty("restartRequired", true);
            return result;
         } else {
            throw new IllegalStateException("source changed; reopen before deleting");
         }
      }
   }

   public JsonObject previewPool(JsonObject draft) throws IOException {
      var found = locations();
      boolean incomplete = !found.problems().isEmpty();
      var catalog = catalog(false, found);
      JsonObject bindings = draft.getAsJsonObject("bindings");
      Map<String, JsonObject> bindingsByFile = new LinkedHashMap<>();

      for (Entry<String, JsonElement> entry : bindings.entrySet()) {
         String relative = this.scoped(entry.getKey(), found).startupFile;
         bindingsByFile.computeIfAbsent(relative, ignored -> new JsonObject()).add(entry.getKey(), entry.getValue());
      }

      Map<String, JsonObject> languageFiles = new LinkedHashMap<>();

      for (Entry<String, JsonElement> entry : draft.getAsJsonObject("pools").entrySet()) {
         String poolId = entry.getKey();
         if (!poolId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("invalid pool ID");
         }

         JsonObject pool = entry.getValue().getAsJsonObject();
         if (pool.has("deleted") && pool.get("deleted").getAsBoolean()) {
            String[] parts = poolId.split(":", 2);
            String langPath = "kubejs/assets/" + parts[0] + "/lang/zh_cn.json";
            if (Files.exists(this.path(langPath))) languageFiles.computeIfAbsent(langPath, ignored -> new JsonObject())
               .add("recipe_pool." + parts[0] + "." + parts[1].replace('/', '.'), com.google.gson.JsonNull.INSTANCE);
            continue;
         }
         if (pool.has("name") && !pool.get("name").getAsString().isBlank()) {
            String[] parts = poolId.split(":", 2);
            String langPath = "kubejs/assets/" + parts[0] + "/lang/zh_cn.json";
            languageFiles.computeIfAbsent(langPath, ignored -> new JsonObject())
               .addProperty("recipe_pool." + parts[0] + "." + parts[1].replace('/', '.'), pool.get("name").getAsString());
         }
      }

      JsonObject result = preview("pools", draft);
      if (!draft.getAsJsonObject("pools").isEmpty()) {
         String before = Files.exists(this.path(POOLS)) ? this.text(POOLS) : "";
         JsonObject pools = JsonParser.parseString(before.isBlank() ? "{}" : before).getAsJsonObject();
         draft.getAsJsonObject("pools").entrySet().forEach(entry -> {
            if (entry.getValue().getAsJsonObject().has("deleted") && entry.getValue().getAsJsonObject().get("deleted").getAsBoolean()) {
               // Keep the deletion marker so stale runtime recipes cannot recreate the pool before reload.
               pools.add(entry.getKey(), entry.getValue().deepCopy());
               return;
            }
            JsonObject metadata = pools.has(entry.getKey()) ? pools.getAsJsonObject(entry.getKey()) : new JsonObject();
            metadata.remove("deleted");
            entry.getValue().getAsJsonObject().entrySet().forEach(field -> metadata.add(field.getKey(), field.getValue().deepCopy()));
            pools.add(entry.getKey(), metadata);
         });
         String after = new GsonBuilder().setPrettyPrinting().create().toJson(pools) + "\n";
         if (!before.equals(after)) addFile(result, POOLS, before, after);
      }

      for (Entry<String, JsonObject> entry : bindingsByFile.entrySet()) {
         String startup = this.text(entry.getKey());
         String next = MmcrStartupSource.bind(startup, entry.getValue());
         if (draft.has("startupHash") && !draft.get("startupHash").getAsString().equals(digest(startup))) {
            throw new IllegalStateException("startup source changed; reopen recipe pools");
         }

         if (!startup.equals(next)) {
            addFile(result, entry.getKey(), startup, next);
         }
      }

      if (draft.has("poolRenames")) {
         var names = draft.getAsJsonObject("poolRenames");
         var startupPaths = new java.util.TreeSet<String>();
         found.startups().values().forEach(startupPaths::addAll);
         for (String relative : startupPaths) {
            updatePreviewFile(result, relative, this.text(relative), source -> MmcrStartupSource.renamePoolWorkstations(source, names));
         }
      }

      for (Entry<String, JsonObject> languageFile : languageFiles.entrySet()) {
         String relative = languageFile.getKey();
         String before = Files.exists(this.path(relative)) ? this.text(relative) : "";
         JsonObject merged = JsonParser.parseString(before.isEmpty() ? "{}" : before).getAsJsonObject();
         languageFile.getValue().entrySet().forEach(entryx -> {
            if (entryx.getValue().isJsonNull()) merged.remove(entryx.getKey());
            else merged.add(entryx.getKey(), entryx.getValue());
         });
         String nextLang = new GsonBuilder().setPrettyPrinting().create().toJson(merged) + "\n";
         if (!before.equals(nextLang)) {
            addFile(result, relative, before, nextLang);
         }
      }

      new PoolRecipeWriter(this).stage(result, draft, catalog);

      if (!result.getAsJsonArray("files").isEmpty()) {
         MmcrPoolImpact.describe(result, draft, catalog, found.startupFiles(), incomplete);
         var removed = new java.util.TreeSet<String>();
         draft.getAsJsonObject("recipes").entrySet().forEach(entry -> {
            var edit = entry.getValue().getAsJsonObject();
            if (edit.has("deleted") && edit.get("deleted").getAsBoolean()) removed.add(entry.getKey());
         });
         if (!removed.isEmpty()) {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            var roots = server == null ? java.util.List.<Path>of() : dev.recipecanvas.files.RecipeSource.activeDataRoots(root, server);
            boolean research = net.neoforged.fml.ModList.get() != null && dev.recipecanvas.RecipeCanvasMod.isResearchLoaded();
            var warnings = result.has("warnings") ? result.getAsJsonArray("warnings") : new JsonArray();
            dev.recipecanvas.files.RecipeReferences.inspect(dev.recipecanvas.files.RecipeSource.scan(root, roots), removed, research)
                    .forEach(warnings::add);
            if (!warnings.isEmpty()) result.add("warnings", warnings);
         }
      }
      result.addProperty(
         "restartRequired",
         result.getAsJsonArray("files").asList().stream().anyMatch(e -> e.getAsJsonObject().get("path").getAsString().startsWith("kubejs/startup_scripts/"))
      );
      result.addProperty("manualReloadRequired", result.getAsJsonArray("files").asList().stream().anyMatch(file -> {
         String path = file.getAsJsonObject().get("path").getAsString();
         return path.startsWith("kubejs/server_scripts/") || path.startsWith("kubejs/data/");
      }));
      return result;
   }

   /** Stage the pool, its recipes and all source bindings in the existing preview/save transaction. */
   public static void stagePoolDeletion(JsonObject draft, String pool, JsonObject catalog) {
      recipePath(pool);
      var recipes = catalog.getAsJsonObject("recipes").deepCopy();
      draft.getAsJsonObject("recipes").entrySet().forEach(entry -> recipes.add(entry.getKey(), entry.getValue().deepCopy()));
      for (var entry : recipes.entrySet()) {
         var wrapper = entry.getValue().getAsJsonObject();
         if (!pool.equals(wrapper.getAsJsonObject("recipe").get("recipe_pool").getAsString())) continue;
         if (wrapper.has("new") && wrapper.get("new").getAsBoolean()) draft.getAsJsonObject("recipes").remove(entry.getKey());
         else {
            wrapper.addProperty("deleted", true);
            if (!wrapper.getAsJsonObject("source").get("layer").getAsString().equals("local")) wrapper.addProperty("override", true);
            draft.getAsJsonObject("recipes").add(entry.getKey(), wrapper);
         }
      }
      var bindings = catalog.getAsJsonObject("bindings").deepCopy();
      draft.getAsJsonObject("bindings").entrySet().forEach(entry -> bindings.add(entry.getKey(), entry.getValue().deepCopy()));
      for (var entry : bindings.entrySet()) {
         var values = entry.getValue().getAsJsonArray();
         if (values.asList().removeIf(value -> value.getAsString().equals(pool))) draft.getAsJsonObject("bindings").add(entry.getKey(), values);
      }
      var deleted = new JsonObject(); deleted.addProperty("deleted", true);
      draft.getAsJsonObject("pools").add(pool, deleted);
   }

   public static void stagePoolRename(JsonObject draft, String previous, String next, JsonObject catalog) {
      recipePath(next);
      var pools = draft.getAsJsonObject("pools");
      var recipes = catalog.getAsJsonObject("recipes").deepCopy();
      var edits = draft.getAsJsonObject("recipes");
      edits.entrySet().forEach(entry -> recipes.add(entry.getKey(), entry.getValue().deepCopy()));
      for (var entry : recipes.entrySet()) {
         var wrapper = entry.getValue().getAsJsonObject();
         if (wrapper.has("deleted")) continue;
         var recipe = wrapper.getAsJsonObject("recipe");
         if (!previous.equals(recipe.get("recipe_pool").getAsString())) continue;
         recipe.addProperty("recipe_pool", next);
         if (!wrapper.has("new") && !wrapper.getAsJsonObject("source").get("layer").getAsString().equals("local")) {
            wrapper.addProperty("override", true);
         }
         edits.add(entry.getKey(), wrapper);
      }
      var bindings = catalog.getAsJsonObject("bindings").deepCopy();
      var changedBindings = draft.getAsJsonObject("bindings");
      changedBindings.entrySet().forEach(entry -> bindings.add(entry.getKey(), entry.getValue().deepCopy()));
      for (var entry : bindings.entrySet()) {
         var values = entry.getValue().getAsJsonArray();
         for (int index = 0; index < values.size(); index++) {
            if (previous.equals(values.get(index).getAsString())) {
               values.set(index, new com.google.gson.JsonPrimitive(next));
               changedBindings.add(entry.getKey(), values);
            }
         }
      }
      var names = catalog.getAsJsonObject("poolNames");
      var metadata = pools.remove(previous);
      JsonObject nextPool = metadata == null ? new JsonObject() : metadata.getAsJsonObject();
      if (!nextPool.has("name")) nextPool.addProperty("name", names.has(previous) ? names.get(previous).getAsString() : next);
      pools.add(next, nextPool);
      if (!draft.has("poolRenames")) draft.add("poolRenames", new JsonObject());
      var renames = draft.getAsJsonObject("poolRenames");
      renames.entrySet().forEach(entry -> {
         if (entry.getValue().getAsString().equals(previous)) entry.setValue(new com.google.gson.JsonPrimitive(next));
      });
      var deleted = new JsonObject(); deleted.addProperty("deleted", true);
      pools.add(previous, deleted);
      renames.addProperty(previous, next);
   }

   public static void stageRecipeRename(JsonObject recipes, String previous, String next) {
      recipePath(next);
      if (recipes.has(next)) throw new IllegalArgumentException("配方 ID 已存在：" + next);
      var old = recipes.getAsJsonObject(previous);
      if (old == null || old.has("deleted")) throw new IllegalArgumentException("请先选择配方");
      var renamed = new JsonObject();
      renamed.addProperty("new", true);
      if (old.has("renamedFrom")) renamed.add("renamedFrom", old.get("renamedFrom"));
      else if (!old.has("new")) renamed.addProperty("renamedFrom", previous);
      renamed.add("recipe", old.getAsJsonObject("recipe").deepCopy());
      if (old.has("new")) recipes.remove(previous);
      else old.addProperty("deleted", true);
      recipes.add(next, renamed);
   }

   public static void stageRecipe(JsonObject draft, String sourcePool, String originalId, JsonObject candidate) {
      String id = candidate.get("id").getAsString();
      String destination = candidate.getAsJsonObject("recipe").get("recipe_pool").getAsString();
      recipePath(id);
      recipePath(destination);
      if (!sourcePool.equals(destination) && !originalId.isBlank() && !originalId.equals(id)) {
         throw new IllegalArgumentException("moving a recipe must preserve its ID");
      } else {
         JsonObject pools = draft.getAsJsonObject("pools");
         if (pools.has(destination) && !pools.get(destination).isJsonObject()) {
            throw new IllegalArgumentException("invalid destination pool");
         } else {
            if (!pools.has(destination)) {
               JsonObject pool = new JsonObject();
               pool.addProperty("name", "");
               pools.add(destination, pool);
            }

            draft.getAsJsonObject("recipes").add(id, candidate.deepCopy());
         }
      }
   }

   static Map<String, JsonObject> recipeOverrides(String source) {
      Map<String, JsonObject> result = new LinkedHashMap<>();
      if (source.isBlank()) return result;
      if (!source.startsWith(OVERRIDE_HEADER.stripTrailing())) throw new IllegalStateException("无法识别 机器配方覆盖文件");
      for (var value : RecipeScriptDocument.parse(source).getAsJsonArray("entries")) {
         var row = value.getAsJsonObject();
         String operation = row.get("operation").getAsString();
         if (!row.has("id") || row.has("filter") || !(operation.equals("REMOVE")
               || operation.equals("REPLACE") && row.get("type").getAsString().equals("mmcr:machine_recipe"))) {
            throw new IllegalStateException("无法识别 机器配方覆盖条目");
         }
         if (result.put(row.get("id").getAsString(), row) != null) throw new IllegalStateException("重复的 机器配方覆盖条目");
      }
      return result;
   }


   private JsonObject previewStructure(String id, JsonObject patch) throws IOException {
      if (this.discover) {
         return this.scoped(id).previewStructure(id, patch);
      } else {
         String source = this.text(this.structureFile);
         if (patch.has("hash") && !patch.get("hash").getAsString().equals(digest(source))) {
            throw new IllegalStateException("structure source changed; reopen this machine");
         } else {
            String candidate = source;
            if (patch.has("replacement")) {
               JsonObject replacement = new JsonObject();
               replacement.add("replacement", patch.get("replacement").deepCopy());
               candidate = MmcrStructureSource.replace(source, id, replacement);
            }

            if (patch.has("cells")) {
               JsonObject cells = new JsonObject();
               cells.add("cells", patch.get("cells").deepCopy());
               candidate = MmcrStructureSource.replace(candidate, id, cells);
            }

            for (String key : patch.keySet()) {
               if (!key.equals("replacement") && !key.equals("cells") && !key.equals("hash")) {
                  throw new IllegalArgumentException("unsupported structure patch " + key);
               }
            }

            JsonObject draft = new JsonObject();
            draft.addProperty("id", id);
            draft.add("patch", patch.deepCopy());
            JsonObject result = preview("structure", draft);
            addFile(result, this.structureFile, source, candidate);
            JsonArray warnings = new JsonArray();
            var edited = MmcrStructureSource.parse(candidate).get(id).data();
            validateStructureCount(id, edited, MmcrStructureSource.parse(source).get(id).data(), warnings);
            new MmcrStructureDocument(edited).warnings().forEach(warnings::add);
            result.add("warnings", warnings);
            if (!result.has("restartRequired")) {
               result.addProperty("restartRequired", false);
            }

            result.addProperty("manualReloadRequired", true);
            return result;
         }
      }
   }

   private static void validateModifierAllowlist(String startup, String id, JsonObject structure) {
      var stages = structure.getAsJsonArray("stages");
      if (stages == null) return;
      var required = new java.util.TreeSet<String>();
      for (var stage : stages) {
         var rules = stage.getAsJsonObject().getAsJsonArray("symbolModifiers");
         if (rules != null) for (var rule : rules) required.add(rule.getAsJsonObject().get("id").getAsString());
      }
      if (required.isEmpty()) return;
      for (var entry : MmcrStartupSource.declarations(startup, id)) {
         var row = entry.getAsJsonObject();
         if (!row.get("method").getAsString().equals("allowModifier")) continue;
         if (!row.get("editable").getAsBoolean()) return;
         required.remove(row.getAsJsonArray("args").get(0).getAsString());
      }
      if (!required.isEmpty()) throw new IllegalArgumentException("结构引用了本机未允许的修饰符：" + String.join("、", required));
   }

   private static void validateStructureCount(String id, JsonObject data, JsonObject baseline, JsonArray warnings) {
      long count = MmcrStructureLimits.staticEntries(data.getAsJsonArray("stages"));
      var expressions = dynamicExpressions(data);
      if (!expressions.isEmpty()) {
         var registered = MachineStructureRegistry.effectiveSnapshot().get(ResourceLocation.parse(id));
         if (registered != null && baseline != null && expressions.equals(dynamicExpressions(baseline))) {
            long dynamic = MmcrStructureLimits.dynamicEntries(registered);
            count += dynamic;
            if (dynamic == 0L) warnings.add("动态结构尚未加载，机器 重载时会校验完整的同步条目数。");
         } else warnings.add("动态结构表达式将在 机器 重载时求值并校验完整的同步条目数。");
      }
      MmcrStructureLimits.validateCount(count, MmcrStructureLimits.syncLimit());
   }

   private static Map<Integer, JsonArray> dynamicExpressions(JsonObject data) {
      var expressions = new LinkedHashMap<Integer, JsonArray>();
      if (data.has("dynamicPatterns")) expressions.put(-1, data.getAsJsonArray("dynamicPatterns"));
      var stages = data.getAsJsonArray("stages");
      if (stages != null) for (int i = 0; i < stages.size(); i++) {
         var patterns = stages.get(i).getAsJsonObject().getAsJsonArray("dynamicPatterns");
         if (patterns != null && !patterns.isEmpty()) expressions.put(i, patterns);
      }
      return expressions;
   }

   public static String recipePath(String id) {
      String[] parts = id.split(":", 2);
      if (parts.length == 2 && parts[0].matches("[a-z0-9_.-]+") && parts[1].matches("[a-z0-9_./-]+") && !parts[1].contains("..")) {
         return "kubejs/data/" + parts[0] + "/recipe/" + parts[1] + ".json";
      } else {
         throw new IllegalArgumentException("invalid recipe ID");
      }
   }

   private String modifierChanges(String source, String id, JsonObject draft) throws IOException {
      if (draft.has("smartChanges")) source = MmcrStartupSource.smartModifiers(source, id, draft.getAsJsonArray("smartChanges"));
      if (!draft.has("upgradeAllow")) return source;
      var changes = draft.getAsJsonObject("upgradeAllow");
      var available = upgradeItems(upgrades());
      for (var change : changes.entrySet()) {
         if (change.getValue().getAsBoolean() && !available.contains(change.getKey()))
            throw new IllegalArgumentException("未找到已映射物品的修饰符：" + change.getKey());
      }
      return MmcrStartupSource.upgradeAllowlist(source, id, changes);
   }

   private static Set<String> upgradeItems(JsonArray rows) {
      var definitions = new LinkedHashSet<String>();
      var mapped = new LinkedHashSet<String>();
      for (var value : rows) {
         var row = value.getAsJsonObject();
         if (row.has("id") && row.get("method").getAsString().equals(MmcrUpgradeSource.DEFINITION) && !row.has("ambiguous"))
            definitions.add(row.get("id").getAsString());
         if (row.has("effect") && !row.has("ambiguous")) mapped.add(row.get("effect").getAsString());
      }
      mapped.retainAll(definitions);
      return mapped;
   }

   private List<String> scriptPaths(String directory) throws IOException {
      Path folder = this.path(directory);
      if (!Files.isDirectory(folder)) return List.of();
      try (var walk = Files.walk(folder)) {
         return walk.filter(file -> file.toString().endsWith(".js") && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            .sorted().limit(2001).map(file -> root.relativize(file).toString().replace('\\', '/')).toList();
      }
   }

   private JsonArray upgrades() throws IOException {
      var rows = new JsonArray();
      var counts = new HashMap<String, Integer>();
      var scripts = scriptPaths("kubejs/startup_scripts");
      var structures = new LinkedHashMap<String, String>();
      for (String path : scriptPaths("kubejs/server_scripts")) {
         String source = text(path);
         if (source.contains("modifierUse")) structures.put(path, source);
      }
      for (String path : scripts) {
         String source = text(path);
         if (!source.contains("registerModifier") && !source.contains("limitModifierItems")) continue;
         try {
            for (var value : MmcrUpgradeSource.read(source)) {
               var row = value.getAsJsonObject();
               row.addProperty("path", path);
               row.addProperty("hash", digest(source));
               rows.add(row);
               if (row.has("id")) counts.merge(registrationKey(row), 1, Integer::sum);
            }
         } catch (IllegalArgumentException unsupported) {
            var row = new JsonObject();
            row.addProperty("method", MmcrUpgradeSource.DEFINITION);
            row.addProperty("readOnly", true);
            row.addProperty("path", path);
            row.addProperty("source", "此脚本由来源维护。");
            rows.add(row);
         }
      }
      // Programmatic registrations are useful for authorization and source collision checks.
      ModifierRegistry.definitions().keySet().stream().sorted().forEach(id -> {
         if (!counts.containsKey(MmcrUpgradeSource.DEFINITION + " " + id))
            rows.add(runtimeUpgrade(MmcrUpgradeSource.DEFINITION, id));
      });
      ModifierRegistry.modifierItems().forEach((id, items) -> items.forEach(stack -> {
         var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
         if (counts.containsKey(MmcrUpgradeSource.ITEM + " " + item)) return;
         var row = runtimeUpgrade(MmcrUpgradeSource.ITEM, item);
         row.addProperty("effect", id.toString());
         rows.add(row);
      }));
      for (var value : rows) {
         var row = value.getAsJsonObject();
         if (!row.has("id")) continue;
         String id = row.get("id").getAsString();
         if (counts.getOrDefault(registrationKey(row), 0) > 1) row.addProperty("ambiguous", true);
         if (!row.get("method").getAsString().equals(MmcrUpgradeSource.DEFINITION)) continue;
         var use = structures.entrySet().stream().filter(entry -> MmcrUpgradeSource.usesStructureEffect(entry.getValue(), id)).findFirst();
         boolean nativeUse = MachineStructureRegistry.effectiveSnapshot().values().stream()
            .flatMap(structure -> structure.declarations().stream())
            .flatMap(stage -> stage.requirements().modifierReplacements().values().stream()).flatMap(List::stream)
            .anyMatch(replacement -> replacement.getModifierName().equals(id));
         use.ifPresent(entry -> row.addProperty("structurePath", entry.getKey()));
         if (use.isPresent() || nativeUse) row.addProperty("readOnly", true);
      }
      return rows;
   }

   private static JsonObject runtimeUpgrade(String method, ResourceLocation id) {
      var row = new JsonObject();
      row.addProperty("method", method);
      row.addProperty("id", id.toString());
      row.addProperty("readOnly", true);
      row.addProperty("source", "运行时注册，由模组或脚本维护。");
      return row;
   }

   public JsonObject previewUpgrades(JsonObject draft) throws IOException {
      var requested = draft.getAsJsonArray("changes");
      if (requested.isEmpty() || requested.size() > 64) throw new IllegalArgumentException("升级改动数量无效");
      var existing = upgrades();
      var result = preview("upgrades", draft);
      var groups = new LinkedHashMap<String, JsonArray>();
      var seen = new LinkedHashSet<String>();
      for (var entry : requested) {
         var row = entry.getAsJsonObject();
         String id = MmcrUpgradeSource.qualifiedId(row.get("id").getAsString());
         String method = row.get("method").getAsString();
         String key = registrationKey(row);
         if (!seen.add(key)) throw new IllegalArgumentException("重复的升级改动：" + key);
         boolean remove = row.has("remove") && row.get("remove").getAsBoolean();
         var matches = existing.asList().stream().map(JsonElement::getAsJsonObject)
            .filter(value -> value.has("id") && registrationKey(value).equals(key)).toList();
         String path = MmcrUpgradeSource.PATH;
         if (row.has("hash")) {
            if (matches.size() != 1 || matches.getFirst().has("readOnly") || matches.getFirst().has("ambiguous")
                  || !row.get("hash").equals(matches.getFirst().get("hash")) || !row.get("path").equals(matches.getFirst().get("path"))) {
               throw new IllegalArgumentException("升级声明已变化、由脚本维护或来源不唯一：" + key);
            }
            path = matches.getFirst().get("path").getAsString();
         } else if (!matches.isEmpty() || remove) throw new IllegalArgumentException("升级声明已存在或需要重新读取：" + key);
         if (!remove) MmcrUpgradeSource.code(row, "event");
         if (method.equals(MmcrUpgradeSource.ITEM) && !remove) {
            if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)) || id.equals("minecraft:air"))
               throw new IllegalArgumentException("物品尚未注册：" + id);
            if (!upgradeDefinitionExists(existing, requested, row.get("effect").getAsString()))
               throw new IllegalArgumentException("未找到物品映射引用的修饰符");
         }
         if (method.equals(MmcrUpgradeSource.LIMIT) && !upgradeDefinitionExists(existing, requested, id))
            throw new IllegalArgumentException("未找到数量上限对应的修饰符");
         // Remove mappings and limits from this surface. Effect identifiers may be referenced by machine scripts.
         if (remove && method.equals(MmcrUpgradeSource.DEFINITION)) throw new IllegalArgumentException("效果 ID 可能被机器引用，请在来源脚本维护注册");
         groups.computeIfAbsent(path, ignored -> new JsonArray()).add(row);
      }
      for (var group : groups.entrySet()) {
         var path = group.getKey();
         var before = text(path);
         requireWritable(path);
         addFile(result, path, before, MmcrUpgradeSource.write(before, group.getValue()));
      }
      var warnings = new JsonArray();
      warnings.add("升级注册写入启动脚本，重启后生效。");
      result.add("warnings", warnings);
      result.addProperty("restartRequired", true);
      result.addProperty("manualReloadRequired", false);
      return result;
   }

   private static boolean upgradeDefinitionExists(JsonArray existing, JsonArray draft, String id) {
      return Stream.concat(existing.asList().stream(), draft.asList().stream()).map(JsonElement::getAsJsonObject)
         .anyMatch(value -> value.has("id") && !value.has("ambiguous") && value.get("id").getAsString().equals(id)
            && value.get("method").getAsString().equals(MmcrUpgradeSource.DEFINITION));
   }

   private JsonArray advancedRegistrations() throws IOException {
      var rows = new JsonArray();
      Path folder = this.path("kubejs/startup_scripts");
      if (!Files.isDirectory(folder)) return rows;
      try (var walk = Files.walk(folder)) {
         for (Path file : walk.filter(path -> path.toString().endsWith(".js")
               && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
            String relative = this.root.relativize(file).toString().replace('\\', '/');
            String source = this.text(relative);
            if (!source.contains("MMCREvents.startup")) continue;
            try {
               var registrations = MmcrStartupSource.advancedRegistrations(source);
               for (var value : registrations) {
                  var row = value.getAsJsonObject();
                  row.addProperty("path", relative);
                  row.addProperty("hash", digest(source));
                  rows.add(row);
               }
            } catch (IllegalArgumentException dynamicSource) {
               // The machine catalog separately reports an unsupported startup file.
            }
         }
      }
      var counts = new HashMap<String, Integer>();
      for (var row : rows) counts.merge(registrationKey(row.getAsJsonObject()), 1, Integer::sum);
      for (var row : rows) if (counts.get(registrationKey(row.getAsJsonObject())) > 1) row.getAsJsonObject().addProperty("ambiguous", true);
      return rows;
   }

   private static String registrationKey(JsonObject row) {
      return row.get("method").getAsString() + " " + row.get("id").getAsString();
   }

   private void previewAdvanced(JsonObject result, JsonObject draft, MmcrSourceFiles files) throws IOException {
      if (draft.has("advancedRegistrations")) {
         var existing = advancedRegistrations();
         var changes = draft.getAsJsonArray("advancedRegistrations");
         var registrations = new LinkedHashMap<String, JsonObject>();
         Stream.concat(existing.asList().stream(), changes.asList().stream()).map(JsonElement::getAsJsonObject)
            .filter(row -> !row.has("ambiguous")).forEach(row -> registrations.put(registrationKey(row), row));
         var grouped = new LinkedHashMap<String, JsonArray>();
         for (var value : changes) {
            var change = value.getAsJsonObject();
            String method = change.get("method").getAsString();
            String key = change.get("id").getAsString();
            var matches = existing.asList().stream().map(JsonElement::getAsJsonObject).filter(row ->
                  row.get("method").getAsString().equals(method) && row.get("id").getAsString().equals(key)).toList();
            String path = files.startupFile;
            if (change.has("hash")) {
               if (matches.size() != 1 || matches.getFirst().has("ambiguous") || !matches.getFirst().get("hash").equals(change.get("hash"))
                     || !matches.getFirst().get("path").equals(change.get("path")))
                  throw new IllegalArgumentException("注册项来源已变化或不唯一：" + key);
               path = matches.getFirst().get("path").getAsString();
            } else if (!matches.isEmpty() || registeredAdvanced(method, ResourceLocation.parse(key)))
               throw new IllegalArgumentException("注册项已存在：" + key);
            validateAdvancedRegistration(change, registrations);
            grouped.computeIfAbsent(path, ignored -> new JsonArray()).add(change);
         }
         for (var group : grouped.entrySet()) {
            String path = group.getKey();
            String before = this.text(path);
            this.updatePreviewSource(result, path, before, MmcrStartupSource.advancedRegistrations(
                  previewSource(result, path, before), group.getValue()));
         }
         result.getAsJsonArray("warnings").add("等级注册已写入启动声明，重启后生效。");
         result.addProperty("restartRequired", true);
      }
   }

   private static boolean registeredAdvanced(String method, ResourceLocation id) {
      return switch (method) {
         case "createLevelType" -> MachineLevelRegistry.getType(id) != null;
         case "createLevel" -> MachineLevelRegistry.getLevel(id) != null;
         default -> throw new IllegalArgumentException("不支持的 机器 注册项：" + method);
      };
   }

   private static void validateAdvancedRegistration(JsonObject row, Map<String, JsonObject> registrations) {
      String method = row.get("method").getAsString();
      if (method.equals("createLevelType")) return;
      if (!method.equals("createLevel")) throw new IllegalArgumentException("不支持的 机器 注册项：" + method);
      String id = row.get("id").getAsString();
      String type = row.get("type").getAsString();
      var typeId = ResourceLocation.parse(type);
      if (MachineLevelRegistry.getType(typeId) == null && !registrations.containsKey("createLevelType " + type))
         throw new IllegalArgumentException("未找到 机器 等级类型：" + type);
      int priority = levelPriority(row);
      var state = levelState(row);
      for (var other : registrations.values()) {
         if (!"createLevel".equals(other.get("method").getAsString()) || !type.equals(other.get("type").getAsString())) continue;
         String otherId = other.get("id").getAsString();
         if (!id.equals(otherId)) checkLevelConflict(type, otherId, priority == levelPriority(other), state.equals(levelState(other)));
      }
      for (var other : MachineLevelRegistry.levelsForType(typeId)) {
         String otherId = other.id().toString();
         if (!id.equals(otherId) && !registrations.containsKey("createLevel " + otherId))
            checkLevelConflict(type, otherId, priority == other.priority(), other.statePredicate().matches(state));
      }
   }

   private static int levelPriority(JsonObject row) {
      return row.has("priority") ? row.get("priority").getAsBigDecimal().intValueExact() : 0;
   }

   private static BlockState levelState(JsonObject row) {
      try {
         return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), row.get("state").getAsString(), false).blockState();
      } catch (com.mojang.brigadier.exceptions.CommandSyntaxException error) {
         throw new IllegalArgumentException("等级方块状态无效（" + row.get("id").getAsString() + "）：" + error.getMessage());
      }
   }

   private static void checkLevelConflict(String type, String other, boolean samePriority, boolean sameState) {
      if (samePriority || sameState) throw new IllegalArgumentException("等级类型 " + type + " 的" +
         (samePriority ? "优先级" : "方块状态") + "已被档位 " + other + " 使用。");
   }

   private static JsonObject previewFile(JsonObject result, String path) {
      return result.getAsJsonArray("files").asList().stream().map(JsonElement::getAsJsonObject)
            .filter(file -> path.equals(file.get("path").getAsString())).findFirst().orElse(null);
   }

   private static String previewSource(JsonObject result, String path, String before) {
      var file = previewFile(result, path);
      return file == null ? before : file.get("after").getAsString();
   }

   private void updatePreviewSource(JsonObject result, String path, String before, String after) throws IOException {
      validateSourceSize(path, after);
      var file = previewFile(result, path);
      if (file != null) {
         file.addProperty("after", after);
         file.addProperty("candidateHash", digest(after));
      } else if (!before.equals(after)) addFile(result, path, before, after);
   }

   private void requireWritable(String path) throws IOException {
      Path file = transactions.resolve(path);
      if (Files.exists(file) && !Files.isWritable(file)) throw new IOException("来源不可写：" + path);
      Path directory = file.getParent();
      while (!Files.exists(directory)) directory = directory.getParent();
      if (!Files.isWritable(directory)) throw new IOException("来源目录不可写：" + path);
   }

   public JsonObject previewRecipeInformation(JsonObject draft) throws IOException {
      String before = this.text(MmcrRecipeInformation.PATH);
      if (!digest(before).equals(draft.get("hash").getAsString())) {
         throw new IllegalStateException("配方信息已变化，请刷新后重新编辑。");
      }
      String id = informationTargetId(draft.get("id").getAsString());
      String scope = draft.get("scope").getAsString();
      if (!scope.equals("pools") && !scope.equals("recipes")) throw new IllegalArgumentException("无效的配方信息范围");
      var information = MmcrRecipeInformation.read(before);
      var targets = information.has(scope) ? information.getAsJsonObject(scope) : new JsonObject();
      var lines = new JsonArray();
      var submittedLines = draft.getAsJsonArray("lines");
      if (submittedLines.size() > 32) throw new IllegalArgumentException("配方信息最多 32 行");
      for (var entry : submittedLines) {
         String line = entry.getAsString().strip();
         if (line.length() > 240 || line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0)
            throw new IllegalArgumentException("每条配方信息最多 240 字，换行请另起一行。");
         if (!line.isEmpty()) lines.add(line);
      }
      var result = preview("recipe-information", draft);
      var previous = targets.getAsJsonArray(id);
      if (previous == null) previous = new JsonArray();
      result.add("previousLines", previous.deepCopy());
      result.add("nextLines", lines);
      boolean changed = !lines.equals(previous);
      result.addProperty("restartRequired", changed);
      result.addProperty("manualReloadRequired", false);
      if (!changed) return result;
      if (lines.isEmpty()) targets.remove(id);
      else targets.add(id, lines);
      if (targets.isEmpty()) information.remove(scope);
      else information.add(scope, targets);
      requireWritable(MmcrRecipeInformation.PATH);
      addFile(result, MmcrRecipeInformation.PATH, before, MmcrRecipeInformation.write(information));
      return result;
   }

   private static String informationTargetId(String id) {
      var parsed = ResourceLocation.tryParse(id);
      if (parsed == null || !parsed.toString().equals(id) || id.length() > 128) {
         throw new IllegalArgumentException("无效的命名空间 ID：" + id);
      }
      return id;
   }

   private static JsonObject preview(String kind, JsonObject draft) {
      JsonObject result = new JsonObject();
      result.addProperty("kind", kind);
      result.add("draft", draft.deepCopy());
      result.add("files", new JsonArray());
      result.addProperty("loaded", false);
      return result;
   }

   void addFile(JsonObject result, String path, String before, String after) throws IOException {
      validateSourceSize(path, after);
      JsonObject file = new JsonObject();
      file.addProperty("path", path);
      file.addProperty("before", before);
      file.addProperty("after", after);
      String expected = transactions.hash(path);
      if (!(expected.equals(digest(before)) || before.isEmpty() && expected.equals("missing"))) {
         throw new IOException("源码在生成预览期间已变化：" + path);
      }
      file.addProperty("hash", expected);
      file.addProperty("candidateHash", digest(after));
      result.getAsJsonArray("files").add(file);
      if (path.startsWith("kubejs/assets/")) result.addProperty("clientResourcesRequired", true);
   }

   private static void validateSourceSize(String path, String text) {
      int limit = path.endsWith(".json") ? 8_000_000 : LIMIT;
      if (text.getBytes(StandardCharsets.UTF_8).length > limit) throw new IllegalArgumentException("文件超过工作台源码容量：" + path);
   }

   public static JsonObject previewConfirmation(JsonObject preview) {
      var confirmation = new JsonObject();
      confirmation.add("kind", preview.get("kind"));
      confirmation.add("draft", preview.get("draft"));
      confirmation.addProperty("previewHash", digest(preview.toString()));
      return confirmation;
   }

   public JsonObject save(JsonObject submitted) throws IOException {
      synchronized (FileTransactions.class) {
         WorkbenchReload.requireIdle();
         LegacyMmcrJournal.check(transactions);
         String kind = submitted.get("kind").getAsString();
         JsonObject draft = submitted.getAsJsonObject("draft");
         JsonObject actual = switch (kind) {
            case "machine" -> previewMachine(draft.get("id").getAsString(), draft);
            case "creation" -> previewCreation(draft);
            case "pools" -> previewPool(draft);
            case "delete" -> previewDelete(draft.get("id").getAsString(), draft);
            case "recipe-information" -> previewRecipeInformation(draft);
            case "upgrades" -> previewUpgrades(draft);
            default -> throw new IllegalArgumentException("unsupported source edit");
         };
         if (!(submitted.has("previewHash") ? previewConfirmation(actual).equals(submitted) : actual.equals(submitted))) {
            throw new IllegalStateException("source or draft changed; preview again before saving");
         }
         Map<String, byte[]> writes = new LinkedHashMap<>();
         Map<String, String> hashes = new LinkedHashMap<>();
         for (JsonElement entry : actual.getAsJsonArray("files")) {
            JsonObject file = entry.getAsJsonObject();
            String relative = file.get("path").getAsString();
            if (hashes.putIfAbsent(relative, file.get("hash").getAsString()) != null) {
               throw new IOException("机器 预览中有重复目标：" + relative);
            }
            boolean delete = file.has("delete") && file.get("delete").getAsBoolean();
            writes.put(relative, delete ? null : file.get("after").getAsString().getBytes(StandardCharsets.UTF_8));
         }
         JsonObject result = new JsonObject();
         var checkedSources = new LinkedHashMap<String, String>();
         if (actual.has("sources")) actual.getAsJsonObject("sources").entrySet().forEach(entry ->
               checkedSources.put(entry.getKey(), entry.getValue().getAsString()));
         if (!writes.isEmpty()) {
            String operation = transactions.commit("mmcr-" + kind, writes, hashes, checkedSources);
            result.addProperty("operation", operation);
            dev.recipecanvas.files.WorkbenchRuntimeStatus.savedSources("MMCR", operation, List.copyOf(writes.keySet()), actual.get("restartRequired").getAsBoolean());
         }
         result.addProperty("saved", !writes.isEmpty());
         cachedCatalog = null;
         result.addProperty("loaded", false);
         result.addProperty("restartRequired", actual.get("restartRequired").getAsBoolean());
         result.addProperty("clientResourcesRequired", actual.has("clientResourcesRequired") && actual.get("clientResourcesRequired").getAsBoolean());
         result.addProperty("manualReloadRequired", actual.has("manualReloadRequired") && actual.get("manualReloadRequired").getAsBoolean());
         return result;
      }
   }

   private String catalogRevision() throws IOException {
      StringBuilder revision = new StringBuilder(transactions.hash(POOLS)).append('\0').append(transactions.hash(MmcrRecipeInformation.PATH));
      for (String directory : List.of("kubejs/startup_scripts", "kubejs/server_scripts", "kubejs/data", "kubejs/assets")) {
         Path folder = path(directory);
         if (!Files.isDirectory(folder)) continue;
         try (var paths = Files.walk(folder)) {
            for (Path file : paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                  .filter(path -> path.toString().endsWith(".js") || path.toString().endsWith(".json")).sorted().toList()) {
               BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
               revision.append(root.relativize(file)).append('\0').append(attributes.size())
                     .append(':').append(attributes.lastModifiedTime()).append('\n');
            }
         }
      }
      return digest(revision.toString());
   }

   Path path(String relative) throws IOException {
      return transactions.checkedPath(relative);
   }

   String text(String relative) throws IOException {
      return new String(this.read(this.path(relative)), StandardCharsets.UTF_8);
   }

   private byte[] read(Path path) throws IOException {
      transactions.resolve(this.root.relativize(path).toString());
      if (!Files.exists(path)) {
         return new byte[0];
      } else {
         byte[] var4;
         try (InputStream stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(path.toString().endsWith(".json") ? 8000001 : 1000001);
            if (bytes.length > (path.toString().endsWith(".json") ? 8000000 : 1000000)) {
               throw new IOException("source exceeds size limit");
            }

            var4 = bytes;
         }

         return var4;
      }
   }

   static String digest(String value) {
      return FileTransactions.digest(value.getBytes(StandardCharsets.UTF_8));
   }

   private static record CachedCatalog(Path root, String revision, JsonObject data, Locations locations) {
   }

   private static record Locations(Map<String, List<String>> startups, Map<String, List<String>> structures, JsonArray problems,
                                   Map<String, MmcrPoolImpact.Source> startupFiles) {
   }
}
