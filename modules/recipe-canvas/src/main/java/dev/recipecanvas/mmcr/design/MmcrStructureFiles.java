package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.BlockArray;
import cn.howxu.mmcr.api.machine.BlockPredicate;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition;
import cn.howxu.mmcr.api.machine.MachineStructureRequirements;
import cn.howxu.mmcr.api.machine.level.MachineLevel;
import cn.howxu.mmcr.api.machine.level.MachineLevelRegistry;
import cn.howxu.mmcr.api.machine.PortRequirementSpec;
import cn.howxu.mmcr.api.machine.PortTierRequirementSpec;
import cn.howxu.mmcr.api.machine.BlockPredicate.DeferredBlock;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition.Declaration;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition.Declaration.Kind;
import cn.howxu.mmcr.registry.ModBlocks;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class MmcrStructureFiles {
   private MmcrStructureFiles() {}

   public static MachineStructureDefinition definition(String machineId, JsonObject data) {
      return definition(machineId, data, -1);
   }

   public static MachineStructureDefinition definition(String machineId, JsonObject data, int onlyY) {
      return definition(machineId, data, onlyY, 0, Integer.MAX_VALUE);
   }

   public static MachineStructureDefinition definition(String machineId, JsonObject data, int onlyY, int offset, int length) {
      ResourceLocation id = ResourceLocation.parse(machineId);
      List<Declaration> declarations = new ArrayList<>();
      JsonArray stages = data.getAsJsonArray("stages");
      boolean stateSensitive = data.has("stateSensitive") && data.get("stateSensitive").getAsBoolean();

      for (int stageIndex = 0; stageIndex < stages.size(); stageIndex++) {
         JsonElement value = stages.get(stageIndex);
         JsonObject stage = value.getAsJsonObject();
         int[] anchor = MmcrStructureSource.anchor(stage);
         JsonArray layers = stage.getAsJsonArray("layers");
         JsonObject keys = stage.getAsJsonObject("keys");
         Map<BlockPos, BlockPredicate> pattern = new LinkedHashMap<>();
         Map<BlockPos, Character> symbols = new LinkedHashMap<>();
         Map<Character, ResourceLocation> levelSlots = new LinkedHashMap<>();

         int layerIndex = 0;
         for (int z = 0; z < layers.size(); z++) {
            JsonArray rows = layers.get(z).getAsJsonArray();

            for (int y = 0; y < rows.size(); y++) {
               if (onlyY >= 0 && y != onlyY && (y != anchor[1] || z != anchor[2])) continue;
               String row = rows.get(y).getAsString();

               for (int x = 0; x < row.length(); x++) {
                  char symbol = row.charAt(x);
                  if (symbol == ' ') continue;
                  boolean controller = x == anchor[0] && y == anchor[1] && z == anchor[2];
                  if (onlyY < 0 || controller || y == onlyY && layerIndex >= offset && layerIndex < (long)offset + length) {
                     BlockPos pos = new BlockPos(x - anchor[0], y - anchor[1], z - anchor[2]);
                     JsonObject key = keys.getAsJsonObject(String.valueOf(symbol));
                     BlockPredicate predicate;
                     if (pos.equals(BlockPos.ZERO)) predicate = new DeferredBlock(() -> previewController(id));
                     else if ("levelSlot".equals(key.get("type").getAsString())) {
                        var type = ResourceLocation.parse(key.get("id").getAsString());
                        var levels = MachineLevelRegistry.levelsForType(type);
                        if (levels.isEmpty()) predicate = new BlockPredicate.OfBlock(Blocks.STRUCTURE_VOID);
                        else {
                           predicate = new BlockPredicate.AnyOf(levels.stream().map(MachineLevel::statePredicate).toList());
                           levelSlots.put(symbol, type);
                        }
                     } else predicate = MmcrStructureEditor.decode(key, 0);
                     pattern.put(pos, predicate);
                     symbols.put(pos, symbol);
                  }
                  if (y == onlyY) layerIndex++;
               }
            }
         }

         var requirements = new MachineStructureRequirements.Builder();
         levelSlots.forEach(requirements::levelSlot);
         if (stage.has("symbolModifiers")) for (var row : stage.getAsJsonArray("symbolModifiers")) {
            var modifier = row.getAsJsonObject();
            char symbol = modifier.get("symbol").getAsString().charAt(0);
            if (symbols.containsValue(symbol)) requirements.modifier(symbol, ResourceLocation.parse(modifier.get("id").getAsString()),
               MmcrStructureEditor.decode(modifier.getAsJsonObject("predicate"), 0));
         }
         declarations.add(
            new Declaration(
               Kind.FULL,
               new BlockArray(pattern, Map.of(), symbols),
               PortRequirementSpec.none(),
               stage.has("portTierRequirements") ? MmcrStructureSource.portTiers(stage.getAsJsonArray("portTierRequirements")) : PortTierRequirementSpec.none(),
               List.of(),
               requirements.build(),
               stateSensitive
            )
         );
      }

      return new MachineStructureDefinition(id, declarations);
   }

   private static Block previewController(ResourceLocation id) {
      try {
         return (Block)ModBlocks.controllerFor(id).get();
      } catch (IllegalArgumentException var2) {
         return Blocks.STRUCTURE_BLOCK;
      }
   }
}
