package dev.recipecanvas.recipe.data;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.kubejs.WorkbenchReload;
import dev.recipecanvas.project.RecipeNumbers;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Resolve safe starting data once per recipe reload. A missing example never produces an empty document. */
public final class RecipeTemplates {
    private RecipeTemplates() {}
    private static final JsonObject DEFAULTS = load();
    private static final Map<ResourceLocation, Optional<Template>> templates = new HashMap<>();
    private static final Map<String, List<RecipeHolder<?>>> candidates = new HashMap<>();
    private static MinecraftServer owner;
    private static long generation;
    private record Template(RecipeEntry entry, boolean example) {}

    private static JsonObject load() {
        try (var stream = RecipeTemplates.class.getResourceAsStream("/recipe_canvas/compat/recipe_templates.json");
             var reader = new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    public static synchronized void clear() {
        templates.clear();
        candidates.clear();
        owner = null;
    }

    private static boolean needsTemplate(RecipeEditorType type) {
        if (!type.creationPreset()) return true;
        if (type.dataClass() != StationRecipes.Document.class) return false;
        return switch (type.id().toString()) {
            case "minecraft:stonecutting", "minecraft:smelting", "minecraft:campfire_cooking",
                 "minecraft:smoking", "minecraft:blasting", "recipe_canvas:anvil", "recipe_canvas:brewing" -> false;
            default -> true;
        };
    }

    private static synchronized Optional<Template> template(RecipeEditorType type) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return Optional.empty();
        if (owner != server || generation != WorkbenchReload.version()) {
            clear();
            owner = server;
            generation = WorkbenchReload.version();
            for (var holder : server.getRecipeManager().getRecipes())
                candidates.computeIfAbsent(RecipeImporter.recipeTypeName(holder), k -> new ArrayList<>()).add(holder);
        }
        return templates.computeIfAbsent(type.id(), key -> resolve(type, server));
    }

    private static Optional<Template> resolve(RecipeEditorType type, MinecraftServer server) {
        var id = type.id();
        var provider = server.registryAccess();
        var codec = RecipeEditorTypes.serializerId(id);
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var preset = DEFAULTS.getAsJsonObject(id.toString());
        if (preset != null && NativeRecipeData.class.isAssignableFrom(type.dataClass())) {
            try {
                var body = (NativeRecipeData) type.dataSupplier().get();
                body.sourceRegistry(provider).document(preset);
                var row = new RecipeEntry().setType(id).setData(body);
                var compiled = row.compile();
                if (compiled != null && !row.model().fixedAlgorithm())
                    return Optional.of(new Template(row, false));
            } catch (RuntimeException unsupported) {
                dev.recipecanvas.recipe.RecipeRuntime.LOGGER.debug("Template unavailable for {}", id, unsupported);
            }
        }
        var recipes = candidates.get(codec.toString());
        if (recipes == null) return Optional.empty();
        recipes.sort(Comparator.comparing(holder -> holder.id().toString()));
        for (var holder : recipes) {
            try {
                RecipeEntry entry;
                if (type.dataClass() == StationRecipes.Document.class) {
                    if (id.getPath().equals("condensentrating") || id.getPath().equals("decondensentrating")) continue;
                    var body = new StationRecipes.Document().sourceRegistry(provider).document(RecipeImporter.encodeHolder(holder, provider));
                    entry = new RecipeEntry().setRecipeId(holder.id()).setType(id).setData(body);
                } else {
                    var result = RecipeImporter.importKnownHolder(holder, provider);
                    if (!result.successful() || !result.entry().getType().equals(id)) continue;
                    entry = result.entry();
                }
                if (entry.isRaw() || entry.model().fixedAlgorithm()) return Optional.empty();
                var original = RecipeImporter.encodeHolder(holder, provider);
                if (original.has("offer_id") || original.has("neoforge:conditions")) continue;
                var encoded = dev.recipecanvas.files.RecipeDocuments.encodeNativeRecipe(ops, entry.compile());
                if (RecipeNumbers.same(original, encoded)) return Optional.of(new Template(entry, true));
            } catch (RuntimeException unsupported) {
                // A codec may have other valid variants in the same world.
            }
        }
        return Optional.empty();
    }

    public static boolean available(RecipeEditorType type) {
        return RecipeEditorTypes.hasNativeSerializer(type.id()) && (!needsTemplate(type) || template(type).isPresent());
    }

    public static String mode(RecipeEditorType type) {
        if (!RecipeEditorTypes.hasNativeSerializer(type.id())) return "missing";
        if (!needsTemplate(type)) return "default";
        return template(type).map(value -> value.example ? "example" : "template").orElse("source");
    }

    static RecipeBody create(RecipeEditorType type) {
        if (!needsTemplate(type)) {
            var result = type.dataSupplier().get();
            result.applyDefaultData(type.id());
            return result;
        }
        var snapshot = template(type).orElseThrow(() -> new IllegalArgumentException("缺少可用模板，请从已有配方导入"));
        return snapshot.entry.copy().getData();
    }
}
