package dev.recipecanvas.recipe.gui.editor;

import com.atir.molecularmanipulator.crafting.MatterMachineImportRecipe;
import com.atir.molecularmanipulator.research.MatterResearchRecipe;
import com.atir.molecularmanipulator.starcomputation.StarResearchNodeRecipe;
import com.atir.molecularmanipulator.starcomputation.StarResearchNodes;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeEditorTypes;
import dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeFactory;
import dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.files.RecipeDocuments.RecipeSourceDescriptor;
import dev.recipecanvas.files.RecipeDocuments.Editing;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeEditorTypes.id;

public final class RecipeResearchCatalog {
    static final ResourceLocation MATTER = id("matter_research");
    static final ResourceLocation STAR = id("star_research");
    static final ResourceLocation IMPORT = id("matter_machine_import");
    static final String MATTER_FAMILY = OmniSequenceRecipeEditorTypes.MOD_ID;
    static final String STAR_FAMILY = OmniSequenceRecipeData.STAR_RESEARCH_FAMILY;

    record Node(ResourceLocation id, ResourceLocation type, ResearchGraph.Node graph, String title, int order,
                RecipeEntry local, List<RecipeSourceDescriptor> sources, JsonObject effective,
                Resource original, boolean builtInFallback, OmniSequenceGeneratedResearch.Generated generated) {
        boolean canOverride() { return generated == null && (original != null || builtInFallback); }
        boolean canEdit() {
            return local != null || sources.stream().anyMatch(RecipeResearchCatalog::editableSource) || canOverride();
        }

        ResearchGraph.Node editableLinks() {
            if (generated == null) return graph;
            if (local != null) return RecipeResearchCatalog.graph(local.getRecipeId(), IMPORT, json(local).getAsJsonObject("research"));
            return generated.declaredLinks();
        }

        RecipeEntry overrideDraft() throws IOException {
            if (!canOverride() || !sources.isEmpty()) throw new IOException("请从可定位的原定义编辑研究");
            if (original != null && !matchesPackage(original, effective))
                throw new IOException("运行时研究与包内定义不一致，请先定位覆盖来源");
            return entry(id, type, effective).setOperation(RecipeOperation.REPLACE);
        }
    }

    private RecipeResearchCatalog() {}

    static boolean editableSource(RecipeSourceDescriptor source) {
        return source.restriction().isEmpty() && source.capabilities().editing() == Editing.VISUAL
                && source.model().research() != null && supports(ResourceLocation.tryParse(source.identity().editor()));
    }

    private static boolean matchesPackage(Resource original, JsonObject effective) {
        try (var reader = original.openAsReader()) {
            var source = JsonParser.parseReader(reader).getAsJsonObject();
            var loaded = OmniSequenceRecipeFactory.decode(Recipe.CODEC, effective);
            var packaged = OmniSequenceRecipeFactory.decode(Recipe.CODEC, source);
            var registry = com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry();
            return OmniSequenceRecipeFactory.encode(loaded, registry).equals(OmniSequenceRecipeFactory.encode(packaged, registry));
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    static List<Node> read(RecipeEditor editor, RecipeProject project, List<OmniSequenceGeneratedResearch.Generated> generated) {
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        Level level = server == null ? client.level : server.overworld();
        var nodes = new LinkedHashMap<ResourceLocation, Node>();
        boolean writable = RecipeProjectType.mayWriteScripts();
        if (level != null) {
            for (var holder : runtime(level)) {
                var type = OmniSequenceRecipeFactory.type(holder.value());
                var json = JsonParser.parseString(OmniSequenceRecipeFactory.encode(holder.value(), level.registryAccess())).getAsJsonObject();
                var indexed = editor.recipeCatalog.definitions(holder.id(), writable);
                Resource original = null;
                if (writable && indexed.isEmpty() && server != null) {
                    var path = holder.id().withPath(value -> "recipe/" + value + ".json");
                    original = server.getResourceManager().getResource(path)
                            .filter(resource -> resource.sourcePackId().equals("mod/" + MATTER_FAMILY)
                                    || resource.sourcePackId().equals(MATTER_FAMILY))
                            .filter(resource -> matchesPackage(resource, json)).orElse(null);
                }
                boolean fallback = type.equals(STAR) && level.getRecipeManager().byKey(holder.id()).isEmpty();
                nodes.put(holder.id(), node(holder.id(), type, json, null, indexed, original, fallback));
            }
        }
        editor.recipeCatalog.entries().values().forEach(rows -> rows.forEach(row -> {
            if (row.model().research() == null || !supports(row.type()) || row.entry().isImplicitId()) return;
            var id = row.entry().getRecipeId();
            nodes.computeIfAbsent(id, key -> node(id, row.type(), json(row.entry()), null,
                    editor.recipeCatalog.definitions(id, writable), null, false));
        }));
        if (project != null) for (var entry : project.getRecipeFile().getEntries()) {
            if (!entry.supportsResearch() || !supports(entry.getType()) || entry.isImplicitId()) continue;
            var id = entry.getRecipeId();
            var original = nodes.get(id);
            nodes.put(id, node(id, entry.getType(), json(entry), entry, editor.recipeCatalog.definitions(id, writable),
                    original == null ? null : original.original(), original != null && original.builtInFallback()));
        }
        for (var integration : generated) {
            var declared = nodes.get(integration.declarationId());
            var sources = generatedSources(integration, editor, writable);
            RecipeEntry local = null;
            if (!integration.ambiguous() && declared != null && declared.type().equals(IMPORT) && sources.size() == 1
                    && project != null && declared.local() != null && project.sourceEntryIndex == sources.getFirst().index()
                    && sourcePath(sources.getFirst()).equals(project.sourcePath)
                    && declared.local().getOperation() != RecipeOperation.REMOVE) local = declared.local();
            var published = node(integration.id(), MATTER, integration.effective(), null, List.of(), null, false);
            nodes.put(integration.id(), new Node(published.id(), MATTER, published.graph(), published.title(), published.order(),
                    local, sources, published.effective(), null, false, integration));
            if (declared != null && declared.type().equals(IMPORT)) nodes.remove(integration.declarationId());
        }
        return List.copyOf(nodes.values());
    }

    private static java.nio.file.Path sourcePath(RecipeSourceDescriptor source) {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().toAbsolutePath().normalize().resolve(source.source().path());
    }

    static List<RecipeSourceDescriptor> generatedSources(OmniSequenceGeneratedResearch.Generated generated, RecipeEditor editor, boolean writable) {
        if (generated.ambiguous() || generated.declarationId() == null) return List.of();
        var definitions = editor.recipeCatalog.definitions(generated.declarationId(), writable);
        if (definitions.size() != 1 || !editableSource(definitions.getFirst())) return List.of();
        var definition = definitions.getFirst();
        var row = editor.recipeCatalog.entry(definition.source().path(), definition.index()).orElse(null);
        if (row == null || !row.type().equals(IMPORT)) return List.of();
        try {
            var registry = com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry();
            var canonical = JsonParser.parseString(OmniSequenceRecipeFactory.encode(row.entry().compile(), registry));
            if (Objects.equals(generated.declaration(), canonical)) return definitions;
        } catch (RuntimeException unavailable) {
            // A declaration that cannot round-trip through the native codec is read-only.
        }
        return List.of();
    }

    static List<ResearchGraph.Node> runtimeGraph(Level level) {
        return runtime(level).stream().map(holder -> {
            var type = OmniSequenceRecipeFactory.type(holder.value());
            var json = JsonParser.parseString(OmniSequenceRecipeFactory.encode(holder.value(), level.registryAccess())).getAsJsonObject();
            return graph(holder.id(), type, research(type, json));
        }).toList();
    }

    private static List<RecipeHolder<?>> runtime(Level level) {
        var loaded = new LinkedHashMap<ResourceLocation, RecipeHolder<?>>();
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (holder.value() instanceof MatterResearchRecipe || holder.value() instanceof StarResearchNodeRecipe
                    || holder.value() instanceof MatterMachineImportRecipe) loaded.put(holder.id(), holder);
        }
        StarResearchNodes.nodes(level).forEach((id, node) -> loaded.putIfAbsent(id, new RecipeHolder<>(id, node)));
        return new ArrayList<>(loaded.values());
    }

    public static boolean supports(ResourceLocation type) { return MATTER.equals(type) || STAR.equals(type) || IMPORT.equals(type); }

    static RecipeEntry create(ResourceLocation id, ResourceLocation type, Node parent) {
        var draft = RecipeImporter.baseEntry(id, type).setOperation(RecipeOperation.ADD);
        draft.applyDefaultData();
        if (parent != null) setLinks(draft, Map.of(parent.graph().key().id(), ""), List.of());
        return draft;
    }

    static void setLinks(RecipeEntry entry, Map<String, String> links, List<String> unlocks) {
        var root = json(entry);
        var data = research(entry.getType(), root);
        var previous = graph(entry.getRecipeId(), entry.getType(), data);
        if (!previous.prerequisites().equals(links)) {
            var prerequisites = data.has("prerequisites") ? data.getAsJsonArray("prerequisites") : new JsonArray();
            var levels = data.has("prerequisite_levels") ? data.getAsJsonObject("prerequisite_levels") : new JsonObject();
            var changed = new java.util.LinkedHashSet<>(previous.prerequisites().keySet());
            changed.addAll(links.keySet());
            changed.removeIf(target -> java.util.Objects.equals(previous.prerequisites().get(target), links.get(target)));
            prerequisites.asList().removeIf(value -> changed.contains(value.getAsString()));
            for (var target : changed) {
                levels.remove(target);
                String level = links.get(target);
                if (level == null) continue;
                if (level.isEmpty() || entry.isType(STAR)) prerequisites.add(target);
                else if (level.equals("max")) levels.addProperty(target, level);
                else levels.addProperty(target, Integer.parseInt(level));
            }
            writeArray(data, "prerequisites", prerequisites);
            if (data.has("prerequisite_levels") || !levels.isEmpty()) data.add("prerequisite_levels", levels);
        }
        if (!entry.isType(STAR) && !previous.unlocks().equals(unlocks)) {
            var targets = new JsonArray();
            unlocks.forEach(targets::add);
            writeArray(data, "unlocks", targets);
        }
        entry.<OmniSequenceRecipeData>getData().setRecipeJson(root.toString());
    }

    private static void writeArray(JsonObject data, String field, JsonArray values) {
        if (data.has(field) || !values.isEmpty()) data.add(field, values);
    }

    private static Node node(ResourceLocation id, ResourceLocation type, JsonObject json, RecipeEntry local,
                             List<RecipeSourceDescriptor> sources, Resource original, boolean fallback) {
        var research = research(type, json);
        var title = research.has("title") ? research.get("title").getAsString() : id.toString();
        String field = type.equals(STAR) ? "required_level" : "sort_order";
        int order = research.has(field) ? research.get(field).getAsInt() : 0;
        return new Node(id, type, graph(id, type, research), title, order, local, sources, json, original, fallback, null);
    }

    static Node forDraft(RecipeEntry entry, Node origin) {
        if (origin != null && origin.generated() != null)
            return new Node(origin.id(), origin.type(), origin.graph(), origin.title(), origin.order(),
                    entry, origin.sources(), origin.effective(), null, false, origin.generated());
        return node(entry.getRecipeId(), entry.getType(), json(entry), entry, List.of(), null, false);
    }

    static ResearchGraph.Node graph(ResourceLocation id, ResourceLocation type, JsonObject data) {
        return ResearchGraph.Node.read(type.equals(STAR) ? STAR_FAMILY : MATTER_FAMILY,
                type.equals(IMPORT) ? "<import:" + id + ">" : id.toString(), data, "prerequisites",
                type.equals(STAR) ? null : "prerequisite_levels", type.equals(STAR) ? null : "unlocks");
    }

    private static JsonObject json(RecipeEntry entry) {
        return JsonParser.parseString(entry.<OmniSequenceRecipeData>getData().getRecipeJson()).getAsJsonObject();
    }

    private static JsonObject research(ResourceLocation type, JsonObject root) {
        return type.equals(IMPORT) ? root.getAsJsonObject("research") : root;
    }

    private static RecipeEntry entry(ResourceLocation id, ResourceLocation type, JsonObject document) {
        return RecipeImporter.baseEntry(id, type).setData(new OmniSequenceRecipeData().setRecipeJson(document.toString()));
    }
}
