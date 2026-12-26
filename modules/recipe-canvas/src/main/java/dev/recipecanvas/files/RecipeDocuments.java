package dev.recipecanvas.files;

import com.google.gson.*;
import dev.recipecanvas.project.RecipeNumbers;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.project.ResearchGraph;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData;
import dev.recipecanvas.recipe.data.RecipeFile;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.runtime.RecipeAssetPaths;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.neoforged.fml.loading.FMLPaths;

import java.io.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Shared validation and journal for KubeJS saves and batch editing. */
public final class RecipeDocuments {
    private static final int MAX_SCRIPT_BYTES = 16 * 1024 * 1024;
    private RecipeDocuments() {}
    public static FileTransactions store() { return new FileTransactions(FMLPaths.GAMEDIR.get()); }
    public static String relative(Path path) throws IOException {
        return relative(FMLPaths.GAMEDIR.get(), path);
    }
    static String relative(Path gameDirectory, Path path) throws IOException {
        Path root = gameDirectory.toAbsolutePath().normalize();
        Path target = path.toAbsolutePath().normalize();
        if (!target.startsWith(root.resolve(RecipeAssetPaths.RECIPE_ROOT)) || !target.toString().endsWith(RecipeAssetPaths.RECIPE_SUFFIX))
            throw new IOException("只可打开或保存 kubejs/server_scripts 下的 .js 文件");
        String relative = root.relativize(target).toString().replace('\\', '/');
        new FileTransactions(root).resolve(relative);
        Path existing = target;
        while (!existing.equals(root) && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) existing = existing.getParent();
        if (!existing.toRealPath().equals(root.toRealPath().resolve(root.relativize(existing))))
            throw new IOException("配方脚本路径经过重定向目录：" + relative);
        return relative;
    }
    public static RecipeFile decode(byte[] bytes, HolderLookup.Provider provider) throws IOException {
        if (bytes == null) return new RecipeFile();
        var parsed = RecipeScriptDocument.inspect(sourceText(bytes));
        var file = fromDocument(parsed.document(), provider);
        int index = 0;
        for (var callback : parsed.callbacks()) for (var statement : callback.statements())
            file.getEntries().get(index++).setImplicitId(statement.implicit());
        return file;
    }

    private static RecipeFile fromDocument(JsonObject document, HolderLookup.Provider provider) {
        RecipeFile file = new RecipeFile().setRecipeNamespace(document.get("recipeNamespace").getAsString());
        for (JsonElement value : document.getAsJsonArray("entries")) {
            JsonObject row = value.getAsJsonObject();
            if (row.has("filter") && !row.has("id")) {
                var condition = row.getAsJsonObject("filter").entrySet().iterator().next();
                file.getEntries().add(new RecipeEntry().setRemoval(RecipeRemovalMode.forKey(condition.getKey()), condition.getValue().getAsString()));
                continue;
            }
            ResourceLocation id = ResourceLocation.parse(row.get("id").getAsString());
            RecipeEntry entry = row.has("recipe") ? importJson(id, row.getAsJsonObject("recipe"), provider)
                    : new RecipeEntry().setType(ResourceLocation.parse(row.get("type").getAsString()));
            entry.setRecipeId(id).setOperation(RecipeOperation.valueOf(row.get("operation").getAsString()));
            applyRecipeRemoval(entry, row);
            file.getEntries().add(entry);
        }
        return file;
    }

    private static void applyRecipeRemoval(RecipeEntry entry, JsonObject row) {
        if (entry.getOperation() == RecipeOperation.REMOVE || !row.has("filter")) return;
        var condition = row.getAsJsonObject("filter").entrySet().iterator().next();
        entry.setRecipeRemoval(RecipeRemovalMode.forKey(condition.getKey()), condition.getValue().getAsString());
    }

    public static JsonObject document(byte[] bytes) throws IOException {
        String source = sourceText(bytes);
        try {
            return RecipeScriptDocument.parse(source);
        } catch (IllegalStateException | NullPointerException | UnsupportedOperationException | JsonParseException malformed) {
            throw new IllegalArgumentException("配方定义无法无损读取", malformed);
        }
    }

    public static String sourceText(byte[] bytes) throws IOException {
        if (bytes == null) throw new FileNotFoundException("配方脚本已不存在，请重新选择文件");
        if (bytes.length > MAX_SCRIPT_BYTES) throw new IOException("配方脚本超过 16 MiB");
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }

    static byte[] readScript(Path path) throws IOException {
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_SCRIPT_BYTES + 1);
            if (bytes.length > MAX_SCRIPT_BYTES) throw new IOException("配方脚本超过 16 MiB");
            return bytes;
        }
    }

    public static byte[] encode(RecipeFile file, HolderLookup.Provider provider) throws IOException {
        return RecipeScriptDocument.render(toDocument(file, provider)).getBytes(StandardCharsets.UTF_8);
    }

    public static JsonObject toDocument(RecipeFile file, HolderLookup.Provider provider) {
        return toDocument(file, provider, true);
    }

    private static JsonObject toDocument(RecipeFile file, HolderLookup.Provider provider, boolean forWrite) {
        validateStructure(file);
        JsonObject document = new JsonObject(); document.addProperty("schema", 1);
        document.addProperty("recipeNamespace", file.getRecipeNamespace());
        JsonArray entries = new JsonArray(); document.add("entries", entries);
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        for (RecipeEntry entry : file.getEntries()) {
            if (entry.hasIngredientFilter()) {
                entries.add(RecipeScriptDocument.removalRow(entry.getRemovalMode(), entry.removalTarget()));
                continue;
            }
            JsonObject row = new JsonObject(); entries.add(row);
            row.addProperty("id", entry.getRecipeId().toString()); row.addProperty("type", entry.getType().toString());
            row.addProperty("operation", entry.getOperation().name());
            if (entry.getOperation() == RecipeOperation.REMOVE) continue;
            if (entry.hasRemovalFilter()) row.add("filter", RecipeScriptDocument.filter(entry.getRemovalMode(), entry.removalTarget()));
            Recipe<?> compiled = entry.compile();
            if (compiled == null && !(entry.getData() instanceof RawRecipeData)) throw new IllegalArgumentException("配方尚未完成：" + entry.getRecipeId());
            JsonObject recipe = encodeRecipe(entry, compiled, ops, forWrite);
            omitVanillaDefaults(recipe);
            row.add("recipe", recipe);
        }
        return document;
    }

    private static JsonObject encodeRecipe(RecipeEntry entry, Recipe<?> compiled, DynamicOps<JsonElement> ops, boolean forWrite) {
        if (entry.getData() instanceof NativeRecipeData nativeData) {
            return forWrite ? nativeData.documentForWrite() : nativeData.document().deepCopy();
        }
        if (entry.getData() instanceof OmniSequenceRecipeData data) {
            return JsonParser.parseString(data.getRecipeJson()).getAsJsonObject();
        }
        return encodeNativeRecipe(ops, compiled);
    }

    public static JsonObject encodeNativeRecipe(DynamicOps<JsonElement> ops, Recipe<?> recipe) {
        var document = RecipeComponentJson.encode(Recipe.CODEC, ops, recipe).getAsJsonObject();
        if ("mysticalagriculture:awakening".equals(document.get("type").getAsString())) {
            var ingredients = document.getAsJsonArray("ingredients");
            if (ingredients.size() == 8) {
                var pedestalIngredients = new JsonArray(4);
                for (int index = 1; index < ingredients.size(); index += 2) {
                    pedestalIngredients.add(ingredients.get(index));
                }
                document.add("ingredients", pedestalIngredients);
            }
        }
        return document;
    }

    private static void omitVanillaDefaults(JsonObject recipe) {
        String type = recipe.get("type").getAsString();
        if (!Set.of("minecraft:crafting_shaped", "minecraft:crafting_shapeless", "minecraft:smelting", "minecraft:blasting",
                "minecraft:smoking", "minecraft:campfire_cooking", "minecraft:stonecutting").contains(type)) return;
        if (new JsonPrimitive("").equals(recipe.get("group"))) recipe.remove("group");
        if (new JsonPrimitive("misc").equals(recipe.get("category"))) recipe.remove("category");
        if (new JsonPrimitive(true).equals(recipe.get("show_notification"))) recipe.remove("show_notification");
        if (recipe.has("result") && recipe.get("result").isJsonObject()) {
            var result = recipe.getAsJsonObject("result");
            if (new JsonPrimitive(1).equals(result.get("count"))) result.remove("count");
            if (new JsonObject().equals(result.get("components"))) result.remove("components");
        }
    }

    public static void validate(RecipeFile file) {
        validateStructure(file);
        for (var entry : file.getEntries()) {
            if (entry.getOperation() != RecipeOperation.REMOVE && entry.compile() == null && !(entry.getData() instanceof RawRecipeData))
                throw new IllegalArgumentException("无法编译配方：" + entry.getRecipeId());
        }
    }

    private static void validateStructure(RecipeFile file) {
        if (file.getFormatVersion() != RecipeFile.CURRENT_FORMAT_VERSION) throw new IllegalArgumentException("不支持的配方文件版本");
        Set<ResourceLocation> ids = new HashSet<>();
        Set<JsonObject> filters = new HashSet<>();
        for (var entry : file.getEntries()) {
            if (entry.hasIngredientFilter()) {
                if (!filters.add(RecipeScriptDocument.removalRow(entry.getRemovalMode(), entry.removalTarget())))
                    throw new IllegalArgumentException("删除条件重复：" + entry.removalTarget());
                continue;
            }
            if (entry.getRecipeId() == null || !ids.add(entry.getRecipeId())) throw new IllegalArgumentException("重复或缺失的配方 ID：" + entry.getRecipeId());
        }
    }
    public enum Confirmation { CREATE, DELETE, MIGRATE, APPEND, SCRIPT, IMPLICIT_ID, RAW, COMPLEX_EDIT, COMPONENTS, CONDITIONS }
    public enum FieldChange { VALUE, STRUCTURE, COMPONENTS, CONDITIONS }
    public record RecipeValidationResult(Set<Confirmation> confirmations, Map<String, FieldChange> fields) {
        public RecipeValidationResult {
            confirmations = Set.copyOf(confirmations);
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }
    }

    public record Prepared(byte[] before, byte[] after, JsonObject previous, JsonObject written, Set<String> explicitIds) {
        public Prepared {
            before = before == null ? null : before.clone();
            after = after == null ? null : after.clone();
            previous = previous.deepCopy();
            written = written.deepCopy();
            explicitIds = Set.copyOf(explicitIds);
        }

        public byte[] before() { return before == null ? null : before.clone(); }
        public byte[] after() { return after == null ? null : after.clone(); }
        public JsonObject previous() { return previous.deepCopy(); }
        public JsonObject written() { return written.deepCopy(); }

        public RecipeValidationResult validatePlan(RecipeChangeSet changes, JsonObject draft, boolean sourceEntry,
                                                   boolean appended, boolean implicit, boolean raw) {
            var reasons = EnumSet.noneOf(Confirmation.class);
            if (before == null) reasons.add(Confirmation.CREATE);
            if (after == null || draft.getAsJsonArray("entries").isEmpty()) reasons.add(Confirmation.DELETE);
            if (changes.writes.size() > 1) reasons.add(Confirmation.MIGRATE);
            if (appended) reasons.add(Confirmation.APPEND);
            if (!sourceEntry) reasons.add(Confirmation.SCRIPT);
            if (implicit) reasons.add(Confirmation.IMPLICIT_ID);
            if (raw) reasons.add(Confirmation.RAW);
            var fields = fieldChanges(draft);
            if (fields.containsValue(FieldChange.COMPONENTS)) reasons.add(Confirmation.COMPONENTS);
            if (fields.containsValue(FieldChange.CONDITIONS)) reasons.add(Confirmation.CONDITIONS);
            if (!changes.onlyUpdatesOriginal() || !explicitIds.isEmpty() || !simpleEdit(draft, fields)) reasons.add(Confirmation.COMPLEX_EDIT);
            return new RecipeValidationResult(reasons, fields);
        }

        public RecipeChangeSet changes(Path relative, boolean sourceEntry) {
            String original = relative.toString().replace('\\', '/');
            var writes = new LinkedHashMap<String, byte[]>();
            if (sourceEntry) writes.putAll(sourceWrites(relative, this));
            else if (!Arrays.equals(before, after)) writes.put(original, after);
            return new RecipeChangeSet(original, before != null, writes);
        }

        public boolean simpleEdit(JsonObject draft) {
            return simpleEdit(draft, fieldChanges(draft));
        }

        private Map<String, FieldChange> fieldChanges(JsonObject draft) {
            var fields = new LinkedHashMap<String, FieldChange>();
            compareFields(previous.get("entries"), draft.get("entries"), "/entries", fields);
            return fields;
        }

        private boolean simpleEdit(JsonObject draft, Map<String, FieldChange> fields) {
            if (before == null || after == null || !previous.has("entries") || !draft.has("entries")) return false;
            var oldRows = previous.getAsJsonArray("entries");
            var newRows = draft.getAsJsonArray("entries");
            if (oldRows.size() != 1 || newRows.size() != 1 || !Objects.equals(previous.get("recipeNamespace"), draft.get("recipeNamespace"))) return false;
            var oldRow = oldRows.get(0).getAsJsonObject();
            var newRow = newRows.get(0).getAsJsonObject();
            if (!oldRow.has("id") || oldRow.has("filter") || !"ADD".equals(oldRow.get("operation").getAsString())) return false;
            var metadata = oldRow.deepCopy();
            var recipe = metadata.remove("recipe");
            var changed = newRow.deepCopy();
            var replacement = changed.remove("recipe");
            return metadata.equals(changed) && recipe instanceof JsonObject original && replacement instanceof JsonObject next
                    && Objects.equals(original.get("type"), next.get("type")) && !fields.isEmpty()
                    && fields.values().stream().allMatch(change -> change == FieldChange.VALUE);
        }

        private static void compareFields(JsonElement original, JsonElement next, String path, Map<String, FieldChange> fields) {
            if (original == next) return;
            if (original instanceof JsonObject left && next instanceof JsonObject right) {
                var names = new LinkedHashSet<>(left.keySet());
                names.addAll(right.keySet());
                for (String name : names) {
                    String child = path + "/" + name.replace("~", "~0").replace("/", "~1");
                    if (name.equals("components") || name.equals("neoforge:conditions")) {
                        if (!RecipeNumbers.same(left.get(name), right.get(name)))
                            fields.put(child, name.equals("components") ? FieldChange.COMPONENTS : FieldChange.CONDITIONS);
                    } else compareFields(left.get(name), right.get(name), child, fields);
                }
                return;
            }
            if (original instanceof JsonArray left && next instanceof JsonArray right) {
                if (left.size() != right.size()) fields.put(path, FieldChange.STRUCTURE);
                for (int index = 0; index < Math.min(left.size(), right.size()); index++)
                    compareFields(left.get(index), right.get(index), path + "/" + index, fields);
                return;
            }
            if (RecipeNumbers.same(original, next)) return;
            boolean scalar = original instanceof JsonPrimitive left && next instanceof JsonPrimitive right
                    && left.isString() == right.isString() && left.isNumber() == right.isNumber();
            fields.put(path, scalar ? FieldChange.VALUE : FieldChange.STRUCTURE);
        }
    }

    public record RecipeChangeSet(String original, boolean existing, Map<String, byte[]> writes) {
        public RecipeChangeSet { writes = snapshot(writes); }
        private static Map<String, byte[]> snapshot(Map<String, byte[]> files) {
            var result = new LinkedHashMap<String, byte[]>();
            files.forEach((name, data) -> result.put(name, data == null ? null : data.clone()));
            return Collections.unmodifiableMap(result);
        }
        public Map<String, byte[]> writes() { return snapshot(writes); }
        public boolean empty() { return writes.isEmpty(); }
        public int fileCount() { return writes.size(); }

        public void commit(FileTransactions store, String kind, String expected) throws IOException {
            if (writes.isEmpty()) return;
            var hashes = new LinkedHashMap<String, String>();
            writes.keySet().forEach(name -> hashes.put(name, name.equals(original) ? expected : "missing"));
            String transaction = store.commit(kind, writes, hashes);
            WorkbenchRuntimeStatus.saved("配方", transaction, writes.keySet(), false);
        }

        public boolean onlyUpdatesOriginal() {
            return existing && writes.size() == 1 && writes.get(original) != null;
        }

        public JsonObject preview() {
            var files = new JsonObject();
            writes.forEach((name, bytes) -> files.addProperty(name, bytes == null ? "删除文件"
                    : existing && name.equals(original) ? "修改文件" : "创建文件"));
            var preview = new JsonObject();
            preview.add("files", files);
            return preview;
        }
    }

    public static RecipeFile decodeSource(RecipeSource source, int index, HolderLookup.Provider provider) {
        return decodeSource(source, index, provider, null);
    }

    private static RecipeFile decodeSource(RecipeSource source, int index, HolderLookup.Provider provider, SourceRecipe parsed) {
        var entry = source.entries().get(index);
        if (entry.dynamicContext()) throw new IllegalArgumentException("此配方由脚本动态生成，请编辑源语句");
        if (entry.type().equals("remove")) {
            var document = RecipeScriptDocument.parse("ServerEvents.recipes(" + entry.receiver() + " => {\n"
                    + source.text().substring(entry.operationStart(), entry.end()) + "\n});");
            return fromDocument(document, provider);
        }
        if (Set.of("replaceInput", "replaceOutput", "数据包加载条件").contains(entry.type()))
            throw new IllegalArgumentException("筛选操作没有独立配方画布");
        var definition = parsed == null ? sourceRecipe(source, entry) : parsed;
        var recipe = definition.recipe().deepCopy();
        recipe.remove("neoforge:conditions");
        var id = ResourceLocation.parse(entry.id().isEmpty() ? "recipe_canvas:source/" + index
                : entry.id().contains(":") ? entry.id() : "kubejs:" + entry.id());
        var visual = importJson(id, recipe, provider).setOperation(entry.replacement() ? RecipeOperation.REPLACE : RecipeOperation.ADD)
                .setImplicitId(entry.id().isEmpty());
        applyRecipeRemoval(visual, definition.row());
        return new RecipeFile().setRecipeNamespace(id.getNamespace()).setEntries(new ArrayList<>(List.of(visual)));
    }

    public record Identity(String serializer, String recipeType, String editor, String workstation) {
        static Identity of(RecipeEntry entry, Recipe<?> compiled) {
            var editor = entry.isRaw() || entry.getOperation() == RecipeOperation.REMOVE ? null : RecipeEditorTypes.get(entry.getType()).orElse(null);
            return new Identity(compiled == null ? "" : Objects.toString(net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.getKey(compiled.getSerializer()), ""),
                    compiled == null ? "" : Objects.toString(net.minecraft.core.registries.BuiltInRegistries.RECIPE_TYPE.getKey(compiled.getType()), ""),
                    editor == null ? "" : editor.id().toString(), editor == null ? "" : editor.category().toString());
        }
    }

    public record CatalogEntry(int index, net.minecraft.world.item.ItemStack result, RecipeEntry entry, Identity identity, RecipeModel model) {
        public CatalogEntry withDraft(RecipeEntry draft) { return new CatalogEntry(index, result, draft, identity, model); }
        public ResourceLocation type() { return entry.getType(); }
        public boolean hasCanvas() { return entry.getOperation() != RecipeOperation.REMOVE && !entry.isRaw(); }
        public RecipeEntry copyEntry() { return entry.copy(); }
    }

    public enum Scope { INSTANCE_DATA, WORLD_DATA, SERVER_SCRIPT }
    public enum Editing {
        VISUAL, WHOLE_ENTRY, REMOVAL_RULE, LOCATION_ONLY;

        static Editing of(RecipeEntry decoded) {
            if (decoded.getOperation() == RecipeOperation.REMOVE) return REMOVAL_RULE;
            return decoded.isRaw() ? WHOLE_ENTRY : VISUAL;
        }
    }
    public enum Permission { ALLOWED, CONDITIONAL, DENIED }
    public record FieldPermission(Permission permission, String reason) {}
    public record RecipeCapabilities(Editing editing, boolean copy, boolean rename, boolean delete, String restriction) {
        public FieldPermission field(RecipeModel.Field field, boolean shorthand) {
            if (!restriction.isEmpty()) return new FieldPermission(Permission.DENIED, restriction);
            if (editing != Editing.VISUAL) return new FieldPermission(Permission.DENIED, "此定义不支持逐字段编辑");
            if (field == null || field.access() == RecipeModel.Access.PRESERVE)
                return new FieldPermission(Permission.DENIED, "未声明可编辑，保留来源原值");
            if (field.access() == RecipeModel.Access.ADAPTER_ONLY)
                return new FieldPermission(Permission.CONDITIONAL, "仅通过原生适配器编辑并校验");
            if (shorthand) return new FieldPermission(Permission.CONDITIONAL, "必须能唯一定位简写参数并通过 Schema 回读");
            return new FieldPermission(Permission.ALLOWED, "");
        }

        public static RecipeCapabilities resolve(RecipeSource.Entry definition, Editing editing, boolean writable) {
            if (definition.dynamicContext()) return new RecipeCapabilities(Editing.LOCATION_ONLY, false, false, false, "由脚本动态生成，请编辑源语句");
            if (editing == Editing.LOCATION_ONLY) return new RecipeCapabilities(editing, false, false, false, "无法无损读取此定义，请在来源文件中编辑");
            boolean removal = editing == Editing.REMOVAL_RULE;
            boolean rename = writable && !removal && !definition.replacement();
            return new RecipeCapabilities(editing, !removal, rename, writable, writable ? "" : "文件写入仅限有权限的本地单人世界");
        }
    }

    public record RecipeSourceDescriptor(RecipeSource source, int index, RecipeCapabilities capabilities, Identity identity, RecipeModel model) {
        public FieldPermission field(String name) {
            var definition = source.entries().get(index);
            return capabilities.field(model.fields().get(name), definition.shorthand());
        }
        public String fingerprint() {
            var definition = source.entries().get(index);
            return FileTransactions.digest(source.text().substring(definition.operationStart(), definition.end()).getBytes(StandardCharsets.UTF_8));
        }
        public String restriction() { return capabilities.restriction(); }
        public Scope scope() {
            if (source.path().startsWith(RecipeSource.SCRIPTS)) return Scope.SERVER_SCRIPT;
            return source.path().startsWith(RecipeSource.DATA) ? Scope.INSTANCE_DATA : Scope.WORLD_DATA;
        }
        public String location() {
            return source.path().toString().replace('\\', '/') + ":" + source.entries().get(index).line();
        }
    }

    public static final class SourceCatalog {
        private final Map<Path, List<CatalogEntry>> entries;
        private final List<String> problems;
        private final Map<Path, Map<Integer, CatalogEntry>> byIndex = new HashMap<>();
        private final List<ResearchGraph.Node> research = new ArrayList<>();
        private final Set<String> known = new HashSet<>();
        private record Location(RecipeSource source, int index) {}
        private final Map<String, List<Location>> locations = new HashMap<>();

        public SourceCatalog(Map<Path, List<CatalogEntry>> entries, List<String> problems) {
            this(entries, problems, List.of());
        }

        public SourceCatalog(Map<Path, List<CatalogEntry>> entries, List<String> problems, List<RecipeSource> sources) {
            this.entries = Map.copyOf(entries);
            this.problems = List.copyOf(problems);
            for (var source : sources) {
                for (int index = 0; index < source.entries().size(); index++) {
                    var row = source.entries().get(index);
                    String id = row.id().contains(":") ? row.id() : "kubejs:" + row.id();
                    if (row.definesRecipe(id) && !row.type().equals("mmcr:machine_recipe"))
                        locations.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new Location(source, index));
                }
            }
            entries.forEach((path, rows) -> {
                var index = new HashMap<Integer, CatalogEntry>();
                for (var row : rows) {
                    index.put(row.index(), row);
                    if (row.entry().isImplicitId() || row.entry().getOperation() == RecipeOperation.REMOVE) continue;
                    known.add(row.entry().getRecipeId().toString());
                    if (row.model().research() != null) research.add(row.model().research());
                }
                byIndex.put(path, index);
            });
        }

        public Map<Path, List<CatalogEntry>> entries() { return entries; }
        public List<String> problems() { return problems; }
        public Optional<CatalogEntry> entry(Path path, int index) { return Optional.ofNullable(byIndex.getOrDefault(path, Map.of()).get(index)); }

        public List<ResearchGraph.Issue> inspectResearch(List<ResearchGraph.Node> nodes, Set<String> removed,
                                                        java.util.function.Predicate<String> registered) {
            return inspectResearch(nodes, removed, registered, List.of());
        }

        public List<ResearchGraph.Issue> inspectResearch(List<ResearchGraph.Node> nodes, Set<String> removed,
                                                        java.util.function.Predicate<String> registered,
                                                        List<ResearchGraph.Node> runtime) {
            var indexed = new HashSet<ResearchGraph.Key>();
            research.forEach(node -> indexed.add(node.key()));
            var available = new ArrayList<>(research);
            runtime.stream().filter(node -> !indexed.contains(node.key())).forEach(available::add);
            return new ResearchGraph(available).inspect(nodes, removed, id -> !removed.contains(id) && (known.contains(id) || registered.test(id)));
        }
        public boolean defines(ResourceLocation id) { return locations.containsKey(id.toString()); }

        public List<RecipeSourceDescriptor> definitions(ResourceLocation id, boolean writable) {
            return locations.getOrDefault(id.toString(), List.of()).stream()
                    .map(location -> describe(location.source(), location.index(), writable)).toList();
        }

        public RecipeSourceDescriptor describe(RecipeSource source, int index, boolean writable) {
            var candidate = entry(source.path(), index);
            var editing = candidate.map(row -> Editing.of(row.entry())).orElse(Editing.LOCATION_ONLY);
            return new RecipeSourceDescriptor(source, index, RecipeCapabilities.resolve(source.entries().get(index), editing, writable),
                    candidate.map(CatalogEntry::identity).orElse(new Identity("", "", "", "")), candidate.map(CatalogEntry::model).orElse(RecipeModel.EMPTY));
        }

        public void writeDiagnostics(Path game) throws IOException {
            var directory = game.resolve("workbench");
            Files.createDirectories(directory);
            Files.write(directory.resolve("recipe-read-diagnostics.txt"), problems, LinkOption.NOFOLLOW_LINKS,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        }
    }

    public static SourceCatalog catalogSources(List<RecipeSource> sources, HolderLookup.Provider provider) {
        var catalog = new LinkedHashMap<Path, List<CatalogEntry>>();
        var problems = new ArrayList<String>();
        for (var source : sources) {
            if (!source.error().isEmpty()) problems.add(source.path() + "\t文件读取\t" + source.error());
            var entries = new ArrayList<CatalogEntry>();
            for (int index = 0; index < source.entries().size(); index++) {
                var entry = source.entries().get(index);
                if (Set.of("mmcr:machine_recipe", "replaceInput", "replaceOutput", "addedRecipes.forEach", "数据包加载条件").contains(entry.type())) continue;
                if (entry.dynamicContext() || Set.of("forEachRecipe", "originalRecipes.values").contains(entry.type())) {
                    problems.add(source.path() + ":" + entry.line() + "	动态脚本（可定位）	" + entry.type());
                    continue;
                }
                try {
                    var decoded = decodeSource(source, index, provider).getEntries().getFirst();
                    var compiled = decoded.getOperation() == RecipeOperation.REMOVE ? null : decoded.compile();
                    var product = compiled == null ? net.minecraft.world.item.ItemStack.EMPTY : RecipeImporter.copyResult(compiled, provider);
                    RecipeModel model;
                    try {
                        model = decoded.model();
                    } catch (RuntimeException invalid) {
                        problems.add(source.path() + ":" + entry.line() + "\t字段描述失败：" + invalid.getMessage());
                        model = RecipeModel.EMPTY;
                    }
                    entries.add(new CatalogEntry(index, product, decoded, Identity.of(decoded, compiled), model));
                } catch (RuntimeException failure) {
                    if (entry.type().equals("remove")) continue;
                    String detail = Objects.toString(failure.getMessage(), failure.getClass().getSimpleName());
                    problems.add(source.path() + ":" + entry.line() + "\t" + entry.type() + "\t" + entry.id()
                            + "\t" + detail.replaceAll("[\\r\\n\\t]+", " "));
                }
            }
            if (!entries.isEmpty()) catalog.put(source.path(), List.copyOf(entries));
        }
        return new SourceCatalog(catalog, problems, sources);
    }

    record SourceRecipe(JsonObject row, int start, int end) {
        JsonObject recipe() { return row.getAsJsonObject("recipe"); }
    }

    public record ConversionPreview(String original, String replacement, String sourceHash, String candidateHash) {}

    static String customExpression(RecipeSource source, int index, JsonObject recipe) {
        var entry = source.entries().get(index);
        String expression = source.text().substring(entry.start(), entry.end());
        if (!source.path().startsWith(RecipeSource.SCRIPTS) || !source.error().isEmpty() || !entry.standalone()
                || entry.dynamicContext() || entry.replacement() || entry.operationStart() != entry.start()
                || entry.id().isEmpty() || entry.receiver().isEmpty()
                || expression.contains("//") || expression.contains("/*") || recipe.has("neoforge:conditions"))
            throw new IllegalArgumentException("仅可转换独立、无内嵌注释且具有显式 ID 的静态新增配方");
        RecipeNumbers.validate(recipe);
        return entry.receiver() + ".custom(" + recipe + ").id(" + new JsonPrimitive(entry.id()) + ")";
    }

    public static ConversionPreview previewCustom(RecipeSource source, int index, net.minecraft.server.MinecraftServer server,
                                                   HolderLookup.Provider provider) {
        var entry = source.entries().get(index);
        var original = sourceRecipe(source, entry);
        if (original.start() >= 0 || !"ADD".equals(original.row().get("operation").getAsString()) || original.row().has("filter"))
            throw new IllegalArgumentException("此定义不是可转换的 KubeJS 简写");
        String replacement = customExpression(source, index, original.recipe());
        String candidate = source.text().substring(0, entry.start()) + replacement + source.text().substring(entry.end());
        byte[] bytes = candidate.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_SCRIPT_BYTES) throw new IllegalArgumentException("转换后脚本超过 16 MiB");
        var parsed = RecipeSource.parse(source.path(), candidate);
        if (!parsed.error().isEmpty() || parsed.entries().size() != source.entries().size())
            throw new IllegalArgumentException("转换后脚本结构不一致");
        var converted = sourceRecipe(parsed, parsed.entries().get(index));
        if (converted.start() < 0 || !RecipeNumbers.same(original.row(), converted.row()))
            throw new IllegalArgumentException("转换后配方 ID、操作或字段不一致");
        var event = RecipeScriptDocument.recipeEvent(server);
        if (event == null) throw new IllegalArgumentException("当前世界没有可用的 KubeJS 配方事件");
        var custom = event.parseJson(converted.recipe().deepCopy(), dev.latvian.mods.kubejs.script.SourceLine.UNKNOWN).getOrThrow();
        var restored = custom.serializeChanges().json.deepCopy();
        restored.remove(dev.latvian.mods.kubejs.recipe.KubeRecipe.CHANGED_MARKER);
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        if (!RecipeNumbers.same(original.recipe(), restored) || !RecipeNumbers.same(
                encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, original.recipe()).getOrThrow()),
                encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, restored).getOrThrow())))
            throw new IllegalArgumentException("无法证明 custom 的 Schema 与原生配方等价，保留原脚本");
        return new ConversionPreview(source.text().substring(entry.start(), entry.end()), replacement, source.hash(), FileTransactions.digest(bytes));
    }

    public static ConversionPreview previewCustomEdit(RecipeSource source, int index, JsonObject draft,
                                                       net.minecraft.server.MinecraftServer server, HolderLookup.Provider provider) {
        var conversion = previewCustom(source, index, server, provider);
        var entry = source.entries().get(index);
        var rows = draft.getAsJsonArray("entries");
        if (rows.size() != 1 || !rows.get(0).getAsJsonObject().has("recipe") || rows.get(0).getAsJsonObject().has("filter"))
            throw new IllegalArgumentException("转换时请保留单条独立定义");
        String prefix = source.text().substring(0, entry.start());
        String suffix = source.text().substring(entry.end());
        var converted = RecipeSource.parse(source.path(), prefix + conversion.replacement() + suffix);
        var edit = prepareSource(converted, index, draft, provider);
        validateScriptChanges(edit, server, provider);
        String updated = new String(edit.after, StandardCharsets.UTF_8);
        if (!updated.startsWith(prefix) || !updated.endsWith(suffix)) throw new IllegalArgumentException("转换影响了其他语句");
        return new ConversionPreview(conversion.original(), updated.substring(prefix.length(), updated.length() - suffix.length()),
                source.hash(), FileTransactions.digest(edit.after));
    }

    public static Prepared confirmCustomEdit(RecipeSource source, int index, JsonObject draft, ConversionPreview confirmed,
                                             net.minecraft.server.MinecraftServer server, HolderLookup.Provider provider) {
        if (!previewCustomEdit(source, index, draft, server, provider).equals(confirmed))
            throw new IllegalArgumentException("转换内容已变化，请重新查看表达式差异");
        var entry = source.entries().get(index);
        String updated = source.text().substring(0, entry.start()) + confirmed.replacement() + source.text().substring(entry.end());
        return verifySourceEdit(source, index, draft.getAsJsonArray("entries"), source.text().getBytes(StandardCharsets.UTF_8),
                toDocument(decodeSource(source, index, provider), provider), updated, source.path(), provider);
    }

    public static Prepared confirmCustom(RecipeSource source, int index, ConversionPreview confirmed,
                                         net.minecraft.server.MinecraftServer server, HolderLookup.Provider provider) {
        if (!previewCustom(source, index, server, provider).equals(confirmed))
            throw new IllegalArgumentException("转换内容已变化，请重新查看表达式差异");
        var entry = source.entries().get(index);
        String updated = source.text().substring(0, entry.start()) + confirmed.replacement() + source.text().substring(entry.end());
        var previous = toDocument(decodeSource(source, index, provider), provider);
        return verifySourceEdit(source, index, previous.getAsJsonArray("entries"), source.text().getBytes(StandardCharsets.UTF_8),
                previous, updated, source.path(), provider);
    }

    private static SourceRecipe sourceRecipe(RecipeSource source, RecipeSource.Entry entry) {
        if (entry.receiver().isEmpty()) {
            var text = source.text();
            var row = new JsonObject();
            row.add("recipe", JsonParser.parseString(text.replaceFirst("^\ufeff", "")).getAsJsonObject());
            return new SourceRecipe(row, text.indexOf('{'), text.lastIndexOf('}') + 1);
        }
        String prefix = "ServerEvents.recipes(" + entry.receiver() + " => {\n";
        String call = source.text().substring(entry.operationStart(), entry.end());
        var statement = RecipeScriptDocument.inspect(prefix + call + "\n});", true).callbacks().getFirst().statements().getFirst();
        if (!statement.row().has("recipe")) throw new IllegalArgumentException("此操作没有配方产物");
        int shift = entry.operationStart() - prefix.length();
        return new SourceRecipe(statement.row(),
                statement.customStart() < 0 ? -1 : statement.customStart() + shift, statement.customEnd() + shift);
    }

    public static Prepared prepareSource(RecipeSource source, int index, JsonObject draft, HolderLookup.Provider provider) {
        var patch = RecipeSourcePatch.locate(source, index);
        var current = patch.entry();
        var originalSource = current.type().equals("remove") ? null : sourceRecipe(source, current);
        var decoded = decodeSource(source, index, provider, originalSource);
        var capabilities = RecipeCapabilities.resolve(current, Editing.of(decoded.getEntries().getFirst()), true);
        var previous = toDocument(decoded, provider, false);
        var original = previous.getAsJsonArray("entries").get(0).getAsJsonObject();
        var rows = draft.getAsJsonArray("entries");
        if (rows.size() > 1) throw new IllegalArgumentException("每次保存一条来源配方");
        var before = source.text().getBytes(StandardCharsets.UTF_8);
        boolean data = current.receiver().isEmpty();
        if (rows.isEmpty()) {
            byte[] after = data ? null : patch.delete().getBytes(StandardCharsets.UTF_8);
            if (!data && RecipeSource.parse(source.path(), new String(after, StandardCharsets.UTF_8)).entries().size() != source.entries().size() - 1)
                throw new IllegalArgumentException("删除后配方数量不一致");
            return new Prepared(before, after, previous, draft, Set.of());
        }
        var next = rows.get(0).getAsJsonObject();
        if (RecipeNumbers.same(original, next)) return new Prepared(before, before, previous, previous, Set.of());
        if (!data) RecipeNumbers.validate(next);
        if (current.type().equals("remove")) {
            if (!"REMOVE".equals(next.get("operation").getAsString())) throw new IllegalArgumentException("此语句是删除条件");
            String newline = source.text().contains("\r\n") ? "\r\n" : "\n";
            if (!current.standalone() && next.has("id")) throw new IllegalArgumentException("请直接编辑此处的源语句");
            String updated = RecipeScriptDocument.patchFilter(source.text(), current.operationStart(), current.end(),
                    current.receiver(), next, newline);
            return verifySourceEdit(source, index, rows, before, previous, updated, source.path(), provider);
        }
        if (!next.has("recipe") || !original.get("operation").equals(next.get("operation")))
            throw new IllegalArgumentException("请使用删除此配方移除来源定义");
        var nextId = ResourceLocation.parse(next.get("id").getAsString());
        boolean renamed = !original.get("id").equals(next.get("id"));
        if (renamed && !capabilities.rename()) throw new IllegalArgumentException("替换须继承原配方 ID");
        var updated = patch.update(originalSource, original, next, nextId, renamed);
        return verifySourceEdit(source, index, rows, before, previous, updated, data ? dataTarget(source.path(), nextId) : source.path(), provider);
    }

    private static Prepared verifySourceEdit(RecipeSource source, int index, JsonArray rows, byte[] before, JsonObject previous,
                                             String updated, Path target, HolderLookup.Provider provider) {
        var after = updated.getBytes(StandardCharsets.UTF_8);
        if (after.length > MAX_SCRIPT_BYTES) throw new IllegalArgumentException("配方文件超过 16 MiB");
        var reread = RecipeSource.parse(target, updated);
        if (reread.entries().size() != source.entries().size()) throw new IllegalArgumentException("写回后配方数量不一致");
        final JsonObject written;
        try {
            written = toDocument(decodeSource(reread, index, provider), provider);
        } catch (IllegalArgumentException failure) {
            var original = source.entries().get(index);
            if (original.shorthand() && original.standalone() && !original.id().isEmpty()
                    && reread.entries().get(index).shorthand() && !updated.equals(source.text()))
                throw new RecipeSource.UnsupportedShorthand(failure);
            throw failure;
        }
        if (!RecipeNumbers.same(written.getAsJsonArray("entries"), rows)) throw new IllegalArgumentException("写回后配方与画布不一致");
        return new Prepared(before, after, previous, written, Set.of());
    }

    private static Path dataTarget(Path original, ResourceLocation id) {
        var root = RecipeSource.dataRoot(original);
        return RecipeSource.dataTarget(root, root.relativize(original).getName(1).toString(), id);
    }

    public static Path sourceTarget(Path original, Prepared prepared) {
        if (!RecipeSource.dataRecipe(original) || prepared.after == null) return original;
        String id = prepared.written.getAsJsonArray("entries").get(0).getAsJsonObject().get("id").getAsString();
        return dataTarget(original, ResourceLocation.parse(id));
    }

    public static Map<String, byte[]> sourceWrites(Path path, Prepared prepared) {
        var writes = new LinkedHashMap<String, byte[]>();
        Path target = sourceTarget(path, prepared);
        if (target.equals(path) && Arrays.equals(prepared.before, prepared.after)) return writes;
        if (!target.equals(path)) writes.put(target.toString().replace('\\', '/'), prepared.after());
        writes.put(path.toString().replace('\\', '/'), target.equals(path) ? prepared.after() : null);
        return writes;
    }

    public static void checkSourceRename(Path game, List<Path> worldData, Path path, int index, Prepared prepared,
                                         java.util.function.Predicate<ResourceLocation> registered) throws IOException {
        var rows = prepared.written().getAsJsonArray("entries");
        if (rows.isEmpty()) return;
        if (!"ADD".equals(rows.get(0).getAsJsonObject().get("operation").getAsString())) return;
        String targetId = rows.get(0).getAsJsonObject().get("id").getAsString();
        if (targetId.equals(prepared.previous().getAsJsonArray("entries").get(0).getAsJsonObject().get("id").getAsString())) return;
        var location = ResourceLocation.parse(targetId);
        if (registered.test(location)) throw new IOException("目标配方 ID 已注册：" + location);
        for (var source : RecipeSource.scan(game, worldData)) {
            for (int offset = 0; offset < source.entries().size(); offset++) {
                if (source.path().equals(path) && offset == index) continue;
                var entry = source.entries().get(offset);
                if (entry.definesRecipe(targetId))
                    throw new IOException("目标配方 ID 已被使用：" + source.path() + ":" + entry.line());
            }
        }
    }

    static void mergeSource(JsonObject source, JsonObject before, JsonObject after) {
        var keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String key : keys) {
            if (RecipeNumbers.same(before.get(key), after.get(key))) continue;
            if (source.get(key) instanceof JsonObject original && before.get(key) instanceof JsonObject previous
                    && after.get(key) instanceof JsonObject next) mergeSource(original, previous, next);
            else if (after.has(key)) source.add(key, after.get(key).deepCopy());
            else source.remove(key);
        }
    }

    public static Prepared prepare(byte[] original, JsonObject draft, HolderLookup.Provider provider) throws IOException {
        return prepare(original, draft, provider, Map.of());
    }

    public static Prepared prepare(byte[] original, JsonObject draft, HolderLookup.Provider provider,
                                   Map<String, String> originals) throws IOException {
        if (original == null) return prepareNew(draft, Set.of());
        String source = sourceText(original);
        JsonObject previous = RecipeScriptDocument.parse(source);
        JsonObject baseline = toDocument(fromDocument(previous, provider), provider, false);
        String rewritten = RecipeScriptDocument.rewrite(source, baseline, draft, originals);
        var existing = new HashSet<>(originals.keySet());
        for (var row : previous.getAsJsonArray("entries")) existing.add(RecipeScriptDocument.rowKey(row.getAsJsonObject()));
        rewritten = RecipeScriptDocument.preferSchemaCalls(rewritten, existing, RegistryOps.create(JsonOps.INSTANCE, provider));
        byte[] after = rewritten.getBytes(StandardCharsets.UTF_8);
        if (after.length > MAX_SCRIPT_BYTES) throw new IOException("配方脚本超过 16 MiB");
        var parsed = RecipeScriptDocument.inspect(rewritten);
        var restored = toDocument(fromDocument(parsed.document(), provider), provider).getAsJsonArray("entries");
        var expected = draft.getAsJsonArray("entries");
        if (restored.size() != expected.size()) throw new IllegalArgumentException("写回后配方条目不一致");
        int index = 0;
        for (var callback : parsed.callbacks()) for (var statement : callback.statements()) {
            var row = expected.get(index).getAsJsonObject().deepCopy();
            if (statement.implicit()) row.addProperty("id", statement.key());
            if (row.get("operation").getAsString().equals("REMOVE")) row.add("type", restored.get(index).getAsJsonObject().get("type"));
            var actual = restored.get(index++).getAsJsonObject();
            if (!row.equals(actual) && (existing.contains(statement.key()) || !equivalentScriptRows(row, actual, provider)))
                throw new IllegalArgumentException("写回后配方内容不一致：" + statement.key());
        }
        return new Prepared(original, after, baseline, parsed.document(), parsed.addedIds());
    }

    public static Prepared prepareNew(JsonObject draft, Set<String> implicitIds) throws IOException {
        return prepareNew(draft, implicitIds, null);
    }

    public static Prepared prepareNew(JsonObject draft, Set<String> implicitIds, HolderLookup.Provider provider) throws IOException {
        String source = renderNewScript(draft, implicitIds, provider);
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
        var parsed = RecipeScriptDocument.inspect(sourceText(bytes));
        return new Prepared(null, bytes, new JsonObject(), parsed.document(), parsed.addedIds());
    }

    private static String renderNewScript(JsonObject draft, Set<String> implicitIds, HolderLookup.Provider provider) {
        String source = RecipeScriptDocument.render(draft, implicitIds);
        return provider == null ? source
                : RecipeScriptDocument.preferSchemaCalls(source, Set.of(), RegistryOps.create(JsonOps.INSTANCE, provider));
    }

    private static boolean equivalentScriptRows(JsonObject expected, JsonObject actual, HolderLookup.Provider provider) {
        if (!expected.has("recipe") || !actual.has("recipe")) return false;
        var left = expected.deepCopy();
        var right = actual.deepCopy();
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var original = left.remove("recipe");
        var restored = right.remove("recipe");
        if (!left.equals(right)) return false;
        return RecipeNumbers.same(encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, original).getOrThrow()),
                encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, restored).getOrThrow()));
    }

    public static Prepared prepareNewData(Path target, JsonObject draft, HolderLookup.Provider provider) throws IOException {
        var rows = draft.getAsJsonArray("entries");
        if (rows.size() != 1) throw new IOException("一个配方 JSON 只能保存一条配方");
        var row = rows.get(0).getAsJsonObject();
        if (!row.has("recipe") || row.has("filter")) throw new IOException("数据包 JSON 只能定义配方或用同一 ID 覆盖配方");
        if (!RecipeSource.dataRecipe(target) || !target.equals(dataTarget(target, ResourceLocation.parse(row.get("id").getAsString()))))
            throw new IOException("目标 JSON 路径与配方 ID 不一致");
        var recipe = row.getAsJsonObject("recipe");
        Recipe.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, provider), recipe).getOrThrow();
        String text = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(recipe) + "\n";
        var source = RecipeSource.parse(target, text);
        var written = toDocument(decodeSource(source, 0, provider), provider);
        var expected = row.deepCopy();
        expected.addProperty("operation", "ADD");
        if (!RecipeNumbers.same(expected, written.getAsJsonArray("entries").get(0))) throw new IOException("JSON 读回后配方与画布不一致");
        var bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_SCRIPT_BYTES) throw new IOException("配方 JSON 超过 16 MiB");
        return new Prepared(null, bytes, new JsonObject(), written, Set.of());
    }

    public static void validateScriptChanges(Prepared prepared, net.minecraft.server.MinecraftServer server,
                                             HolderLookup.Provider provider) {
        var previous = prepared.previous.getAsJsonArray("entries");
        var rows = prepared.written.getAsJsonArray("entries");
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        dev.latvian.mods.kubejs.recipe.RecipesKubeEvent event = null;
        for (var element : rows) {
            var row = element.getAsJsonObject();
            if (!row.has("recipe") || previous != null && previous.contains(row)) continue;
            var recipe = row.getAsJsonObject("recipe").deepCopy();
            recipe.remove("neoforge:conditions");
            String type = recipe.get("type").getAsString();
            if (event == null) event = RecipeScriptDocument.recipeEvent(server);
            var function = event == null ? null : event.getRecipeFunction(type);
            if (function == null)
                throw new IllegalArgumentException("当前 KubeJS 未提供配方类型 " + type + "，请使用原生数据包接口或安装该类型所需附属");
            dev.latvian.mods.kubejs.recipe.RecipeKey<?> resultKey = function.schemaType.schema.getOptionalKey("result");
            if (recipe.has("result") && resultKey != null
                    && resultKey.component instanceof dev.latvian.mods.kubejs.recipe.component.ItemStackComponent stack
                    && stack.codec() == net.minecraft.world.item.ItemStack.STRICT_CODEC) {
                var result = net.minecraft.world.item.ItemStack.CODEC.parse(ops, recipe.get("result")).result().orElse(null);
                if (result != null && result.getCount() > result.getMaxStackSize()) {
                    String item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem()).toString();
                    throw new IllegalArgumentException("KubeJS 的产物 " + item + " 单堆上限为 "
                            + result.getMaxStackSize() + "，当前数量为 " + result.getCount());
                }
            }
            try {
                var decoded = event.parseJson(recipe.deepCopy(), dev.latvian.mods.kubejs.script.SourceLine.UNKNOWN).getOrThrow();
                var roundTrip = decoded.serializeChanges().json.deepCopy();
                var before = encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, recipe).getOrThrow());
                var after = encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, roundTrip).getOrThrow());
                if (!RecipeNumbers.same(before, after)) throw new IllegalArgumentException("KubeJS 读回内容与原生配方不一致");
            } catch (RuntimeException invalid) {
                throw new IllegalArgumentException(type + " 无法通过当前 KubeJS 接口保存 · " + invalid.getMessage(), invalid);
            }
        }
    }

    public static void checkNewScriptIds(Path game, List<Path> worldRoots, Prepared prepared) throws IOException {
        checkNewScriptIds(game, worldRoots, prepared, id -> false);
    }

    public static void checkNewScriptIds(Path game, List<Path> worldRoots, Prepared prepared,
                                         java.util.function.Predicate<ResourceLocation> registered) throws IOException {
        var added = new HashSet<>(prepared.explicitIds());
        if (added.isEmpty()) return;
        if (prepared.previous.has("entries")) {
            for (var value : prepared.previous.getAsJsonArray("entries")) {
                var row = value.getAsJsonObject();
                if (row.has("id") && "ADD".equals(row.get("operation").getAsString())) added.remove(row.get("id").getAsString());
            }
        }
        var roots = new ArrayList<>(worldRoots);
        roots.add(RecipeSource.DATA);
        var store = new FileTransactions(game);
        for (String id : added) {
            var location = ResourceLocation.parse(id);
            for (var root : roots) for (String folder : List.of("recipe", "recipes")) {
                var path = root.resolve(location.getNamespace()).resolve(folder).resolve(location.getPath() + ".json");
                if (Files.exists(store.resolve(path.toString()), LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("数据包中已有配方 ID：" + id + "（" + path + "），请编辑原定义或明确替换");
            }
            if (registered.test(location)) throw new IOException("游戏中已有配方 ID：" + id + "，请编辑原定义或明确替换");
        }
    }

    public static Prepared prepareAppend(Path path, byte[] original, JsonObject draft) throws IOException {
        return prepareAppend(path, original, draft, Set.of());
    }

    public static Prepared prepareAppend(Path path, byte[] original, JsonObject draft, Set<String> implicitIds) throws IOException {
        return prepareAppend(path, original, draft, implicitIds, null);
    }

    public static Prepared prepareAppend(Path path, byte[] original, JsonObject draft, Set<String> implicitIds,
                                         HolderLookup.Provider provider) throws IOException {
        String source = sourceText(original);
        var existing = RecipeSource.parse(path, source);
        String rendered = renderNewScript(draft, implicitIds, provider);
        var addition = RecipeScriptDocument.inspect(rendered);
        for (String id : addition.explicitIds()) {
            if (existing.entries().stream().anyMatch(entry -> entry.definesRecipe(id)))
                throw new IOException("目标脚本已定义配方 ID：" + id);
        }
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        String block = rendered.replace("\n", newline);
        byte[] after = (source + newline + newline + block).getBytes(StandardCharsets.UTF_8);
        RecipeSource.parse(path, sourceText(after));
        return new Prepared(original, after, new JsonObject(), addition.document(), addition.addedIds());
    }

    public static void commitScript(FileTransactions files, Path root, RecipeChangeSet changes,
                                    Prepared prepared, String expected) throws IOException {
        if (changes.empty()) return;
        checkUnique(root, changes.original(), prepared.explicitIds());
        changes.commit(files, "kubejs-recipe-save", expected);
    }

    public record Move(String source, String target, byte[] before, byte[] after, byte[] targetBefore, byte[] targetAfter, Set<String> ids) {
        public Move {
            before = before.clone();
            after = after.clone();
            targetBefore = targetBefore == null ? null : targetBefore.clone();
            targetAfter = targetAfter.clone();
            ids = Set.copyOf(ids);
        }
        public byte[] before() { return before.clone(); }
        public byte[] after() { return after.clone(); }
        public byte[] targetBefore() { return targetBefore == null ? null : targetBefore.clone(); }
        public byte[] targetAfter() { return targetAfter.clone(); }
    }

    public static Move prepareMove(Path sourcePath, Path targetPath, String entryId, Prepared edited) throws IOException {
        return prepareMove(FMLPaths.GAMEDIR.get(), sourcePath, FileTransactions.digest(edited.before()), targetPath, entryId, edited.after());
    }

    static Move prepareMove(Path game, Path sourcePath, String hash, Path targetPath, String entryId, byte[] edited) throws IOException {
        String sourceFile = relative(game, sourcePath);
        String targetFile = relative(game, targetPath);
        if (sourceFile.equalsIgnoreCase(targetFile)) throw new IllegalArgumentException("请选择不同的目标路径");
        byte[] before = readScript(sourcePath);
        if (!FileTransactions.digest(before).equals(hash)) throw new IOException("来源已变化，请重新扫描");
        byte[] targetBefore = Files.exists(targetPath) ? readScript(targetPath) : null;
        var source = sourceText(edited);
        checkMoveDirectives(source);
        var indexed = RecipeSource.parse(Path.of(sourceFile), source);
        var matches = indexed.entries().stream().filter(entry -> entry.definesRecipe(entryId)).toList();
        if (matches.size() != 1) throw new IllegalArgumentException("配方无法唯一定位：" + entryId);
        var entry = matches.getFirst();
        if (!entry.standalone() || entry.dynamicContext())
            throw new IllegalArgumentException("此配方依赖动态上下文，请在脚本中移动定义");
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        int end = entry.end();
        if (end < source.length() && source.charAt(end) == ';') end++;
        String block = "ServerEvents.recipes(function (" + entry.receiver() + ") {" + newline + "  "
                + source.substring(entry.operationStart(), end) + newline + "});" + newline;
        var moved = RecipeScriptDocument.inspect(block);
        var statements = moved.callbacks().getFirst().statements();
        if (statements.size() != 1 || !statements.getFirst().key().equals(entryId))
            throw new IllegalArgumentException("只能转移可独立读取的显式配方定义");
        String targetSource = targetBefore == null ? "" : sourceText(targetBefore);
        checkMoveDirectives(targetSource);
        var targetIndex = RecipeSource.parse(Path.of(targetFile), targetSource);
        if (targetIndex.entries().stream().anyMatch(candidate -> candidate.definesRecipe(entryId)))
            throw new IllegalArgumentException("目标已有配方 ID：" + entryId);
        checkUnique(game, Set.of(sourceFile, targetFile), Set.of(entryId));
        String remainder = source.substring(0, entry.operationStart()) + source.substring(end);
        var remaining = RecipeSource.parse(Path.of(sourceFile), remainder);
        if (remaining.entries().size() != indexed.entries().size() - 1)
            throw new IllegalArgumentException("转移后无法保留来源文件的其余配方");
        boolean targetLater = sourceFile.compareToIgnoreCase(targetFile) < 0;
        boolean bom = targetSource.startsWith("\ufeff");
        String next = targetLater ? (bom ? "\ufeff" : "") + block + targetSource.substring(bom ? 1 : 0) : targetSource + newline + block;
        var restored = RecipeSource.parse(Path.of(targetFile), next);
        if (restored.entries().size() != targetIndex.entries().size() + 1
                || restored.entries().stream().noneMatch(candidate -> candidate.definesRecipe(entryId)))
            throw new IllegalArgumentException("目标配方校验失败");
        byte[] targetAfter = next.getBytes(StandardCharsets.UTF_8);
        if (targetAfter.length > MAX_SCRIPT_BYTES) throw new IOException("目标配方脚本超过 16 MiB");
        return new Move(sourceFile, targetFile, before, remainder.getBytes(StandardCharsets.UTF_8), targetBefore, targetAfter, Set.of(entryId));
    }

    private static void checkMoveDirectives(String source) {
        if (source.lines().map(String::stripLeading).anyMatch(line -> line.matches("//\\s*(?i:priority|ignored|packmode|requiredmods|requiredclient)\\b.*")))
            throw new IllegalArgumentException("脚本带加载指令，请在源码中确认加载顺序后移动");
    }

    public static void saveMove(Move move) throws IOException {
        synchronized (FileTransactions.class) {
            dev.recipecanvas.kubejs.WorkbenchReload.requireIdle();
            Path game = FMLPaths.GAMEDIR.get();
            checkUnique(game, Set.of(move.source(), move.target()), move.ids());
            Map<String, byte[]> writes = new LinkedHashMap<>();
            writes.put(move.target(), move.targetAfter()); writes.put(move.source(), move.after());
            var transaction = store().commit("kubejs-recipe-move", writes, Map.of(move.source(), FileTransactions.digest(move.before()),
                    move.target(), FileTransactions.digest(move.targetBefore())));
            WorkbenchRuntimeStatus.saved("配方转移", transaction, writes.keySet(), false);
        }
    }

    public static void checkUnique(Path root, String target, JsonObject candidate) throws IOException {
        Set<String> ids = new HashSet<>();
        for (var value : candidate.getAsJsonArray("entries")) {
            var row = value.getAsJsonObject();
            if ("ADD".equals(row.get("operation").getAsString())) ids.add(row.get("id").getAsString());
        }
        checkUnique(root, Set.of(target), ids);
    }

    private static void checkUnique(Path root, String target, Set<String> ids) throws IOException {
        checkUnique(root, Set.of(target), ids);
    }

    private static void checkUnique(Path root, Set<String> excluded, Set<String> ids) throws IOException {
        Path directory = root.resolve(RecipeAssetPaths.RECIPE_ROOT);
        if (ids.isEmpty() || !Files.exists(directory)) return;
        try (var walk = Files.walk(directory)) {
            for (Path path : walk.filter(path -> path.toString().endsWith(".js") && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                String other;
                Set<String> otherIds;
                try {
                    other = relative(root, path);
                    if (excluded.contains(other)) continue;
                    String source = sourceText(readScript(path));
                    try { otherIds = RecipeScriptDocument.inspect(source, false).definitionIds(); }
                    catch (IllegalArgumentException unsupported) {
                        otherIds = new HashSet<>();
                        for (var row : RecipeScriptDocument.locate(source))
                            if (!row.id().isEmpty() && !row.operation().equals("REMOVE")) otherIds.add(row.id());
                    }
                } catch (IllegalArgumentException | IOException unsupported) { continue; }
                for (String id : otherIds) {
                    if (ids.contains(id)) throw new IllegalArgumentException("其他 KubeJS 文件中已有配方 ID：" + id + "（" + other + "）");
                }
            }
        }
    }

    public static RecipeEntry importJson(ResourceLocation id, JsonObject json, HolderLookup.Provider provider) {
        if (!json.has("type")) throw new IllegalArgumentException("缺少原生配方类型，无法无损转换 KubeJS 专用 DSL");
        ResourceLocation type = ResourceLocation.parse(json.get("type").getAsString());
        if (type.getNamespace().equals("mmcr")) throw new IllegalArgumentException("通用配方画布未适配 机器 类型");
        if (json.has("neoforge:conditions")) throw new IllegalArgumentException("条件配方需保留原条件加载器，不自动转成无条件覆盖");
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        if (!net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.containsKey(type)) return rawRecipe(id, type, json);
        Recipe<?> recipe = Recipe.CODEC.parse(ops, json).getOrThrow();
        var sourceEditor = RecipeEditorTypes.get(type.withPrefix("workbench_source/"));
        if (sourceEditor.isPresent() && sourceEditor.get().dataSupplier().get() instanceof NativeRecipeData sourceData
                && sourceData.usesSourceDocumentValidation(type) && sourceData.canEditSource(json)) {
            var entry = RecipeImporter.baseEntry(id, sourceEditor.get().id()).setData(sourceData.sourceRegistry(provider).document(json));
            if (entry.compile().getSerializer() == recipe.getSerializer() && sourceData.documentForWrite().toString().equals(json.toString())) return entry;
        }
        var visual = RecipeImporter.importKnownHolder(new RecipeHolder<>(id, recipe), provider);
        if (visual.successful() && visual.entries().size() == 1) {
            try {
                if (visual.entry().getData() instanceof NativeRecipeData data && data.usesSourceDocumentValidation(type)) {
                    if (!data.canEditSource(json)) return rawRecipe(id, type, json);
                    data.document(json);
                    var compiled = visual.entry().compile();
                    if (compiled == null || compiled.getSerializer() != recipe.getSerializer()
                            || !data.documentForWrite().toString().equals(json.toString())) return rawRecipe(id, type, json);
                    return visual.entry();
                }
                JsonElement compiled = encodeNativeRecipe(ops, visual.entry().compile());
                JsonElement nativeJson = encodeNativeRecipe(ops, recipe);
                if (compiled.equals(nativeJson) || ("ars_nouveau:caster_tome".equals(type.toString())
                        && fixedTomeFields(compiled.getAsJsonObject()).equals(fixedTomeFields(nativeJson.getAsJsonObject())))) {
                    if (visual.entry().getData() instanceof dev.recipecanvas.recipe.data.StationRecipes.Document && type.getNamespace().equals("minecraft")
                            && !preservesSourceFields(json,nativeJson)) return rawRecipe(id,type,json);
                    if (visual.entry().getData() instanceof NativeRecipeData nativeData) {
                        if (nativeData instanceof dev.recipecanvas.recipe.data.StationRecipes.Document && type.getNamespace().equals("minecraft")) {
                            JsonObject canonical = json.deepCopy();
                            omitVanillaDefaults(canonical);
                            nativeData.document(canonical);
                        } else nativeData.document(json);
                        return visual.entry();
                    }
                    if (preservesSourceFields(json, nativeJson)
                            || preservesCodecAliases(type, json, nativeJson.getAsJsonObject())) {
                        if (visual.entry().getData() instanceof OmniSequenceRecipeData data) data.setRecipeJson(json.toString());
                        return visual.entry();
                    }
                }
            } catch (RuntimeException error) {
                return rawRecipe(id, type, json);
            }
        }
        return rawRecipe(id, type, json);
    }

    private static RecipeEntry rawRecipe(ResourceLocation id, ResourceLocation type, JsonObject json) {
        return new RecipeEntry().setRecipeId(id).setType(type).setData(new RawRecipeData().document(json));
    }

    private static boolean preservesCodecAliases(ResourceLocation type, JsonObject source, JsonObject canonical) {
        var normalized = source.deepCopy();
        switch (type.toString()) {
            case "advanced_ae:reaction" -> normalizeRows(normalized, canonical, "input_items", (row, encoded) -> omitDefault(row, encoded, "amount", 1));
            case "jdte:bio_growth" -> {
                omitDefault(normalized, canonical, "growth_ticks", 240);
                if (!canonical.has("dyed_wool") && new JsonPrimitive(false).equals(normalized.get("dyed_wool")))
                    normalized.remove("dyed_wool");
                if (!canonical.has("products") && normalized.get("products") instanceof JsonArray products && products.isEmpty())
                    normalized.remove("products");
                normalizeRows(normalized, canonical, "products", (row, encoded) -> omitDefault(row, encoded, "count", 1));
            }
            case "jdte:infusion" -> {
                if (normalized.get("input") instanceof JsonObject input && input.has("id") && !input.has("ingredient")) {
                    var ingredient = new JsonObject();
                    ingredient.add("item", input.remove("id"));
                    input.add("ingredient", ingredient);
                }
            }
            case "oritech:centrifuge_fluid" -> {
                if (normalized.get("fluidInput") instanceof JsonObject fluid && canonical.get("fluidInput") instanceof JsonObject encoded) {
                    omitDefault(fluid, encoded, "amount", 1000);
                }
                normalizeRows(normalized, canonical, "fluidOutputs", (row, encoded) -> omitDefault(row, encoded, "amount", 1000));
            }
            case "molecularmanipulator:matter_fabrication" -> {
                omitDefault(normalized, canonical, "processing_time", 400);
                omitDefault(normalized, canonical, "ae_per_tick", 64);
                normalizeRows(normalized, canonical, "ingredients", (row, encoded) -> omitDefault(row, encoded, "count", 1));
            }
            case "molecularmanipulator:matter_research" -> normalizeMatterResearch(normalized, canonical);
            case "molecularmanipulator:matter_machine_import" -> {
                omitDefault(normalized, canonical, "processing_time", 400);
                omitDefault(normalized, canonical, "ae_per_tick", 256);
                if (normalized.get("research") instanceof JsonObject research && canonical.get("research") instanceof JsonObject encoded) {
                    normalizeMatterResearch(research, encoded);
                }
            }
            default -> { return false; }
        }
        return preservesSourceFields(normalized, canonical);
    }

    private static void normalizeMatterResearch(JsonObject source, JsonObject canonical) {
        omitDefault(source, canonical, "duration", 1200);
        omitDefault(source, canonical, "stage", 1);
        omitDefault(source, canonical, "ae_per_tick", 256);
        normalizeRows(source, canonical, "ingredients", RecipeDocuments::normalizeResearchCost);
        normalizeRows(source, canonical, "depths", (row, encoded) -> {
            for (var field : List.of("material_multiplier", "parallel", "speed_multiplier")) {
                omitDefault(row, encoded, field, 1);
                normalizeResearchInteger(row, encoded, field);
            }
            omitDefault(row, encoded, "processing_ticks", 0);
            normalizeRows(row, encoded, "ingredients", RecipeDocuments::normalizeResearchCost);
        });
    }

    private static void normalizeResearchCost(JsonObject row, JsonObject encoded) {
        normalizeResearchInteger(row, encoded, "count");
    }

    private static void normalizeResearchInteger(JsonObject source, JsonObject canonical, String field) {
        if (!(source.get(field) instanceof JsonPrimitive before) || !(canonical.get(field) instanceof JsonPrimitive after)
                || before.isBoolean() || after.isBoolean() || before.isString() == after.isString()) return;
        try {
            long input = before.getAsBigDecimal().longValueExact();
            if (input == after.getAsBigDecimal().longValueExact()) source.add(field, after);
        } catch (NumberFormatException | ArithmeticException invalid) {
            // Leave values outside the native integer domain for the source-field check.
        }
    }

    private static void normalizeRows(JsonObject source, JsonObject canonical, String key,
                                      java.util.function.BiConsumer<JsonObject, JsonObject> normalize) {
        if (!(source.get(key) instanceof JsonArray rows) || !(canonical.get(key) instanceof JsonArray encodedRows)
                || rows.size() != encodedRows.size()) return;
        for (int index = 0; index < rows.size(); index++) {
            if (rows.get(index) instanceof JsonObject row && encodedRows.get(index) instanceof JsonObject encoded) normalize.accept(row, encoded);
        }
    }

    private static void omitDefault(JsonObject source, JsonObject canonical, String key, int defaultValue) {
        if (!canonical.has(key) && source.get(key) instanceof JsonPrimitive value
                && (value.isNumber() && value.getAsBigDecimal().compareTo(java.math.BigDecimal.valueOf(defaultValue)) == 0
                || value.isString() && value.getAsString().equals(Integer.toString(defaultValue)))) {
            source.remove(key);
        }
    }

    private static JsonObject fixedTomeFields(JsonObject document) {
        var fields = document.deepCopy();
        removeAnimatedTomeChannels(fields);
        if (fields.has("spellData")) removeAnimatedTomeChannels(fields.getAsJsonObject("spellData"));
        return fields;
    }

    private static void removeAnimatedTomeChannels(JsonObject spell) {
        if (!(spell.get("color") instanceof JsonObject color) || !new JsonPrimitive("ars_nouveau:rainbow").equals(color.get("id"))) return;
        color.remove("r");
        color.remove("g");
        color.remove("b");
    }

    /** Omitted native defaults may be filled in; unknown source fields must never be dropped. */
    private static boolean preservesSourceFields(JsonElement source, JsonElement encoded) {
        if (source.isJsonObject() && encoded.isJsonObject()) {
            for (var field : source.getAsJsonObject().entrySet()) {
                var target = encoded.getAsJsonObject().get(field.getKey());
                if (target == null || !preservesSourceFields(field.getValue(), target)
                        && !RecipeComponentJson.sameNbtComponent(field.getKey(), field.getValue(), target)) return false;
            }
            return true;
        }
        if (source.isJsonArray() && encoded.isJsonArray()) {
            if (source.getAsJsonArray().size() != encoded.getAsJsonArray().size()) return false;
            for (int i = 0; i < source.getAsJsonArray().size(); i++)
                if (!preservesSourceFields(source.getAsJsonArray().get(i), encoded.getAsJsonArray().get(i))) return false;
            return true;
        }
        if (source instanceof JsonPrimitive sourceValue && encoded instanceof JsonPrimitive encodedValue
                && sourceValue.isNumber() && encodedValue.isNumber()) {
            return sourceValue.getAsBigDecimal().compareTo(encodedValue.getAsBigDecimal()) == 0;
        }
        return source.equals(encoded);
    }
}
