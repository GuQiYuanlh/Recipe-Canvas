package dev.recipecanvas.mmcr.network;

import cn.howxu.mmcr.api.machine.MachineDefinitions;
import cn.howxu.mmcr.api.machine.MachineRegistry;
import cn.howxu.mmcr.api.recipe.MachineRecipe;
import cn.howxu.mmcr.api.recipe.MachineRecipeJson;
import cn.howxu.mmcr.api.recipe.RecipeRegistry;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.recipecanvas.mmcr.design.MmcrKubeJsStructureImporter;
import dev.recipecanvas.mmcr.design.MmcrSourceFiles;
import dev.recipecanvas.kubejs.WorkbenchReload;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class MmcrNetwork {
   private static final MmcrRequests REQUESTS = new MmcrRequests();
   private static final Map<MinecraftServer, Map<ResourceLocation, MachineRecipe>> DELETED_SOURCE_RECIPES = new WeakHashMap<>();

   private MmcrNetwork() {
   }

   public static void register(RegisterPayloadHandlersEvent event) {
      PayloadRegistrar registrar = event.registrar("5");
      registrar.playToServer(MmcrSavePayload.TYPE, MmcrSavePayload.CODEC, (payload, context) -> context.enqueueWork(() -> handle(payload, context)));
      registrar.playToClient(MmcrResultPayload.TYPE, MmcrResultPayload.CODEC,
            (payload, context) -> context.enqueueWork(() -> REQUESTS.receive(payload, false)));
   }

   public static MmcrResultPayload take(long request) {
      return REQUESTS.take(request, System.nanoTime());
   }

   public static void clearRequests() { REQUESTS.clear(); }

   private static void handle(MmcrSavePayload payload, IPayloadContext context) {
      MinecraftServer server = context.player().getServer();
      Consumer<MmcrResultPayload> reply = result -> {
         var response = new MmcrResultPayload(result.success(), result.message(), result.design(), payload.requestId());
         if (payload.action().equals("source-save") && server != null && server.isSingleplayerOwner(context.player().getGameProfile()))
            REQUESTS.receive(response, true);
         context.reply(response);
      };

      try {
         if (server == null) {
            throw new IllegalStateException("Server unavailable");
         }

         boolean read = Set.of("file-open", "source-catalog", "structure-exports", "structure-import").contains(payload.action());
         if (!read && (!server.isSingleplayer() || !context.player().hasPermissions(2))) {
            throw new IllegalArgumentException("Local single-player and permission level 2 required");
         }

         if (!read) {
            WorkbenchReload.requireIdle();
         }

         MmcrSourceFiles files = new MmcrSourceFiles(server.getServerDirectory());
         JsonObject request = payload.json().isBlank() ? new JsonObject() : JsonParser.parseString(payload.json()).getAsJsonObject();
         JsonObject result = switch (payload.action()) {
            case "source-catalog" -> {
               JsonObject catalog = files.catalog(request.has("refresh") && request.get("refresh").getAsBoolean());
               Set<String> sourceIds = new HashSet<>();

               for (JsonElement row : catalog.getAsJsonArray("machines")) {
                  sourceIds.add(row.getAsJsonObject().get("id").getAsString());
               }

               for (ResourceLocation id : MachineRegistry.effectiveSnapshot().keySet()) {
                  if (!sourceIds.contains(id.toString())) {
                     JsonObject row = new JsonObject();
                     row.addProperty("id", id.toString());
                     row.addProperty("stages", 0);
                     row.addProperty("editable", false);
                     row.addProperty("readOnlyReason", "Runtime registration has no safely editable static source");
                     catalog.getAsJsonArray("machines").add(row);
                  }

                  if (!catalog.getAsJsonObject("bindings").has(id.toString())) {
                     JsonArray pools = new JsonArray();
                     MachineRegistry.recipePoolsForMachine(id).stream()
                        .filter(pool -> !catalog.getAsJsonObject("deletedPools").has(pool.toString())).forEach(pool -> pools.add(pool.toString()));
                     catalog.getAsJsonObject("bindings").add(id.toString(), pools);
                  }
               }

               for (JsonElement value : catalog.getAsJsonArray("machines")) {
                  var row = value.getAsJsonObject();
                  if (row.has("upgradeEffects") && !row.has("upgradeBindingsUnknown")) continue;
                  var registration = MachineDefinitions.getRegistration(ResourceLocation.parse(row.get("id").getAsString()));
                  if (registration == null) {
                     row.addProperty("upgradeBindingsUnknown", true);
                     continue;
                  }
                  var effects = row.has("upgradeEffects") ? row.getAsJsonArray("upgradeEffects") : new JsonArray();
                  registration.allowedModifierIds().stream().sorted().map(ResourceLocation::toString).forEach(id -> {
                     var effect = new com.google.gson.JsonPrimitive(id);
                     if (!effects.contains(effect)) effects.add(effect);
                  });
                  row.add("upgradeEffects", effects);
               }

               // MMCR owns this registry; its runtime entries do not all belong to RecipeManager.
               var runtime = RecipeRegistry.effectiveSnapshot();
               var deletedSources = DELETED_SOURCE_RECIPES.get(server);
               if (deletedSources != null) {
                  deletedSources.entrySet().removeIf(entry -> runtime.get(entry.getKey()) != entry.getValue());
                  if (deletedSources.isEmpty()) DELETED_SOURCE_RECIPES.remove(server);
               }
               for (var recipe : runtime.values()) {
                  String id = recipe.id().toString();
                  if (catalog.getAsJsonObject("recipes").has(id) || catalog.getAsJsonObject("deletedRecipes").has(id)) continue;
                  if (deletedSources != null && deletedSources.get(recipe.id()) == recipe) continue;
                  try {
                     JsonObject wrapper = new JsonObject(), origin = new JsonObject();
                     origin.addProperty("id", id); origin.addProperty("layer", "static");
                     wrapper.addProperty("id", id); wrapper.add("source", origin);
                     var json = dev.recipecanvas.mmcr.design.MmcrDesignService.recipeJson(recipe, server.registryAccess());
                     if (catalog.getAsJsonObject("deletedPools").has(json.get("recipe_pool").getAsString())) continue;
                     wrapper.add("recipe", json);
                     catalog.getAsJsonObject("recipes").add(id, wrapper);
                  } catch (RuntimeException error) {
                     catalog.getAsJsonArray("problems").add("无法无损导入运行时 机器配方 " + id + ": " + error.getMessage());
                  }
               }

               yield catalog;
            }
            case "file-open" -> {
               try {
                  yield request.has("language") ? files.open(payload.machineId(), request.get("language").getAsString())
                        : files.open(payload.machineId());
               } catch (IllegalArgumentException error) {
                  if (!MachineRegistry.effectiveSnapshot().containsKey(ResourceLocation.parse(payload.machineId()))) {
                     throw error;
                  }

                  JsonObject machine = new JsonObject();
                  machine.addProperty("id", payload.machineId());
                  machine.addProperty("readOnlyReason", error.getMessage());
                  JsonObject view = new JsonObject();
                  view.add("machine", machine);
                  view.add("properties", new JsonArray());
                  view.addProperty("readOnlyReason", error.getMessage());
                  yield view;
               }
            }
            case "source-machine-preview" -> {
               validateMachineId(request);
               yield files.previewMachine(payload.machineId(), request);
            }
            case "source-upgrade-preview" -> files.previewUpgrades(request);
            case "recipe-information-preview" -> files.previewRecipeInformation(request);
            case "source-delete-preview" -> files.previewDelete(payload.machineId(), request);
            case "source-create-preview" -> {
               validateMachineId(request, "id");
               yield files.previewCreation(request);
            }
            case "source-pool-preview" -> {
               validateRecipes(request, server);
               yield files.previewPool(request);
            }
            case "structure-exports" -> {
               JsonObject exports = new JsonObject();
               JsonArray names = new JsonArray();
               MmcrKubeJsStructureImporter.listFiles(exportRoot(server)).forEach(names::add);
               exports.add("files", names);
               yield exports;
            }
            case "structure-import" -> {
               String code = request.has("file")
                  ? MmcrKubeJsStructureImporter.readExport(exportRoot(server), request.get("file").getAsString())
                  : request.get("source").getAsString();
               yield dev.recipecanvas.mmcr.design.MmcrStructureSource.fromExport(MmcrKubeJsStructureImporter.parseExport(code));
            }
            case "source-save" -> {
               if (request.get("kind").getAsString().equals("pools")) {
                  validateRecipes(request.getAsJsonObject("draft"), server);
               } else if (request.get("kind").getAsString().equals("creation")) {
                  validateMachineId(request.getAsJsonObject("draft"), "id");
               } else if (request.get("kind").getAsString().equals("machine")) {
                  validateMachineId(request.getAsJsonObject("draft"));
               }

               if (server.isSingleplayerOwner(context.player().getGameProfile())
                     && !REQUESTS.beginCommit(payload.requestId(), System.nanoTime()))
                  throw new IllegalStateException("保存请求已过期或已有事务在提交，请核对来源后重新预览");
               var resultOfSave = files.save(request);
               if (resultOfSave.has("operation") && request.get("kind").getAsString().equals("pools"))
                  rememberDeletedSources(server, request.getAsJsonObject("draft").getAsJsonObject("recipes"));
               yield resultOfSave;
            }
            default -> throw new IllegalArgumentException("Unsupported workbench action: " + payload.action());
         };
         if (!server.isSingleplayer() || !context.player().hasPermissions(2)) {
            result.addProperty("readOnlyReason", "Remote server: source editing is read-only");
         }

         reply.accept(new MmcrResultPayload(true, "", result.toString()));
      } catch (Exception error) {
         reply.accept(new MmcrResultPayload(false, Objects.toString(error.getMessage(), error.toString()), ""));
      }
   }

   private static void rememberDeletedSources(MinecraftServer server, JsonObject recipes) {
      var runtime = RecipeRegistry.effectiveSnapshot();
      var scriptRecipes = RecipeRegistry.kubeJSSnapshot();
      var dataRecipes = RecipeRegistry.dataPackSnapshot();
      for (var entry : recipes.entrySet()) {
         var wrapper = entry.getValue().getAsJsonObject();
         var source = wrapper.getAsJsonObject("source");
         if (source == null || !source.get("layer").getAsString().equals("local")
               || !wrapper.has("deleted") || !wrapper.get("deleted").getAsBoolean()) continue;
         var id = ResourceLocation.parse(entry.getKey());
         var previous = runtime.get(id);
         if (previous != null && (previous == scriptRecipes.get(id) || previous == dataRecipes.get(id)))
            DELETED_SOURCE_RECIPES.computeIfAbsent(server, ignored -> new HashMap<>()).put(id, previous);
      }
   }

   private static Path exportRoot(MinecraftServer server) {
      return server.isSingleplayer() ? FMLPaths.GAMEDIR.get() : server.getServerDirectory();
   }

   private static void validateMachineId(JsonObject draft) {
      validateMachineId(draft, "newId");
   }

   private static void validateMachineId(JsonObject draft, String field) {
      if (!draft.has(field)) return;
      var id = ResourceLocation.parse(draft.get(field).getAsString());
      if (MachineRegistry.effectiveSnapshot().containsKey(id)) throw new IllegalArgumentException("机器 ID 已存在：" + id);
   }

   private static void validateRecipes(JsonObject draft, MinecraftServer server) throws java.io.IOException {
      Set<String> declaredPools = new HashSet<>();
      var catalog = new MmcrSourceFiles(server.getServerDirectory()).catalog();
      declaredPools.addAll(catalog.getAsJsonObject("poolNames").keySet());
      declaredPools.addAll(draft.getAsJsonObject("pools").keySet());
      for (var pools : catalog.getAsJsonObject("bindings").entrySet())
         for (var pool : pools.getValue().getAsJsonArray()) declaredPools.add(pool.getAsString());
      for (var pools : draft.getAsJsonObject("bindings").entrySet())
         for (var pool : pools.getValue().getAsJsonArray()) declaredPools.add(pool.getAsString());
      for (Entry<String, JsonElement> entry : draft.getAsJsonObject("recipes").entrySet()) {
         ResourceLocation id = ResourceLocation.parse(entry.getKey());
         JsonObject wrapper = entry.getValue().getAsJsonObject();
         if (!wrapper.has("deleted") || !wrapper.get("deleted").getAsBoolean()) {
            if (wrapper.has("new") && wrapper.get("new").getAsBoolean()
                  && !catalog.getAsJsonObject("deletedRecipes").has(id.toString())
                  && RecipeRegistry.recipes().stream().anyMatch(r -> r.id().equals(id))) {
               throw new IllegalArgumentException("recipe ID already exists: " + id);
            }

            var recipe = MachineRecipeJson.parse(
               id,
               wrapper.getAsJsonObject("recipe"),
               server.registryAccess(),
               pool -> declaredPools.contains(pool.toString()) || MachineRegistry.containsRecipePool(pool)
            );
            RecipeRegistry.validateDataPackCandidate(Map.of(id, recipe));
         }
      }
   }

   public static long action(String id, String json, String action) {
      boolean save = action.equals("source-save");
      long request = REQUESTS.start(save, System.nanoTime());
      if (save) {
         String restriction = REQUESTS.saveRestriction();
         if (!restriction.isEmpty()) {
            REQUESTS.receive(new MmcrResultPayload(false, restriction, "", request), false);
            return request;
         }
      }
      try {
         PacketDistributor.sendToServer(new MmcrSavePayload(id, json, action, request));
      } catch (RuntimeException error) {
         REQUESTS.receive(new MmcrResultPayload(false, Objects.toString(error.getMessage(), error.toString()), "", request), false);
      }
      return request;
   }

}
