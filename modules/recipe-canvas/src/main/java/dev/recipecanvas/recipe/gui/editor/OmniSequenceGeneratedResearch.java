package dev.recipecanvas.recipe.gui.editor;

import com.atir.molecularmanipulator.crafting.MatterMachineImportRecipe;
import com.atir.molecularmanipulator.crafting.MatterRecipeBridge;
import com.atir.molecularmanipulator.crafting.MatterRecipeIndex;
import com.atir.molecularmanipulator.research.MachineResearchGate;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeFactory;
import dev.recipecanvas.kubejs.WorkbenchReload;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

final class OmniSequenceGeneratedResearch {
    record Fabrication(ResourceLocation id, ResourceLocation sourceId, ItemStack result) {}

    private record Snapshot(List<Generated> research, Map<ResourceLocation, Fabrication> fabrication) {
        private static final Snapshot EMPTY = new Snapshot(List.of(), Map.of());
    }

    record Generated(ResourceLocation id, ResourceLocation machine, ResourceLocation declarationId,
                     List<String> serializers, JsonObject declaration, JsonObject effective, boolean ambiguous) {
        ResearchGraph.Node graph() {
            return RecipeResearchCatalog.graph(id, RecipeResearchCatalog.MATTER, effective);
        }

        ResearchGraph.Node declaredLinks() {
            return RecipeResearchCatalog.graph(declarationId, RecipeResearchCatalog.IMPORT, declaration.getAsJsonObject("research"));
        }

        ResearchGraph.Node project(ResearchGraph.Node draft) {
            var current = graph();
            var prerequisites = new LinkedHashMap<>(draft.prerequisites());
            for (var gate : List.of(MachineResearchGate.SEQUENCE, MachineResearchGate.COMPUTATION)) {
                String required = current.prerequisites().get(gate.toString());
                if (required != null) prerequisites.putIfAbsent(gate.toString(), required);
            }
            return new ResearchGraph.Node(current.key(), prerequisites, draft.unlocks());
        }
    }

    private static WeakReference<MinecraftServer> lastServer = new WeakReference<>(null);
    private static long revision = -1;
    private static CompletableFuture<Snapshot> pending;

    private OmniSequenceGeneratedResearch() {}

    static CompletableFuture<List<Generated>> request(MinecraftServer server) {
        return requestSnapshot(server).thenApply(Snapshot::research);
    }

    private static synchronized CompletableFuture<Snapshot> requestSnapshot(MinecraftServer server) {
        long version = WorkbenchReload.version();
        if (lastServer.get() == server && revision == version && pending != null && !pending.isCompletedExceptionally())
            return pending;
        lastServer = new WeakReference<>(server);
        revision = version;
        pending = server.submit(() -> {
            WorkbenchReload.requireIdle();
            return read(server);
        });
        return pending;
    }

    static List<Generated> available(MinecraftServer server) {
        return availableSnapshot(server).research();
    }

    static Map<ResourceLocation, Fabrication> fabrication(MinecraftServer server) {
        return availableSnapshot(server).fabrication();
    }

    private static synchronized Snapshot availableSnapshot(MinecraftServer server) {
        if (lastServer.get() != server || revision != WorkbenchReload.version() || pending == null
                || !pending.isDone() || pending.isCompletedExceptionally()) return Snapshot.EMPTY;
        return pending.getNow(Snapshot.EMPTY);
    }

    private static Snapshot read(MinecraftServer server) {
        var level = server.overworld();
        var recipes = level.getRecipeManager().getRecipes();
        var index = MatterRecipeIndex.get(level);
        var declarations = new IdentityHashMap<MatterMachineImportRecipe, ResourceLocation>();
        for (var holder : recipes) {
            if (holder.value() instanceof MatterMachineImportRecipe declaration) declarations.put(declaration, holder.id());
        }
        var machines = new LinkedHashMap<ResourceLocation, MatterRecipeBridge.MachineSpec>();
        for (var machine : MatterRecipeBridge.machines(recipes)) {
            machines.put(RecipeResearchCatalog.MATTER.withPath("research/machine/" + machine.key()), machine);
        }
        var seen = new LinkedHashSet<ResourceLocation>();
        var duplicates = new HashSet<ResourceLocation>();
        for (var holder : index.research()) if (!seen.add(holder.id())) duplicates.add(holder.id());

        var generated = seen.stream().filter(id -> duplicates.contains(id) || level.getRecipeManager().byKey(id).isEmpty()).map(id -> {
            var machine = machines.get(id);
            var declaration = machine == null ? null : machine.declaration();
            var sourceId = declarations.get(declaration);
            return new Generated(id, machine == null ? null : machine.machineItem(), sourceId,
                    machine == null ? List.of() : machine.recipeTypes(), encode(declaration, server),
                    encode(index.research(id).value(), server), duplicates.contains(id));
        }).toList();
        var fabrication = new LinkedHashMap<ResourceLocation, Fabrication>();
        for (var holder : index.fabrication()) {
            var recipe = holder.value();
            fabrication.put(holder.id(), new Fabrication(holder.id(), recipe.sourceRecipeId(),
                    recipe.getResultItem(server.registryAccess()).copy()));
        }
        return new Snapshot(generated, Map.copyOf(fabrication));
    }

    private static JsonObject encode(Recipe<?> recipe, MinecraftServer server) {
        if (recipe == null) return null;
        return JsonParser.parseString(OmniSequenceRecipeFactory.encode(recipe, server.registryAccess())).getAsJsonObject();
    }
}
