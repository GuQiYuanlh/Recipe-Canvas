package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.BlockArray;
import cn.howxu.mmcr.api.machine.BlockPredicate;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition;
import cn.howxu.mmcr.api.machine.MachineStructureFamily;
import cn.howxu.mmcr.api.machine.MachineStructureRequirements;
import cn.howxu.mmcr.api.machine.PortTierRequirementSpec;
import cn.howxu.mmcr.api.machine.BlockPredicate.Air;
import cn.howxu.mmcr.api.machine.BlockPredicate.Any;
import cn.howxu.mmcr.api.machine.BlockPredicate.AnyOf;
import cn.howxu.mmcr.api.machine.BlockPredicate.DeferredBlock;
import cn.howxu.mmcr.api.machine.BlockPredicate.MachineCoupler;
import cn.howxu.mmcr.api.machine.BlockPredicate.OfBlock;
import cn.howxu.mmcr.api.machine.BlockPredicate.OfBlockState;
import cn.howxu.mmcr.api.machine.BlockPredicate.OfTag;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition.Declaration;
import cn.howxu.mmcr.api.machine.MachineStructureDefinition.Declaration.Kind;
import cn.howxu.mmcr.api.machine.PortTierRequirementSpec.PortCategory;
import cn.howxu.mmcr.api.machine.PortTierRequirementSpec.Requirement;
import cn.howxu.mmcr.api.machine.modifier.MachineModifier;
import cn.howxu.mmcr.api.machine.modifier.ModifierTarget;
import cn.howxu.mmcr.api.machine.modifier.MachineModifier.Numeric;
import cn.howxu.mmcr.api.machine.modifier.MachineModifier.Parallelized;
import cn.howxu.mmcr.api.recipe.modifier.SingleBlockModifierReplacement;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation;
import cn.howxu.mmcr.compat.kubejs.KubeJSApi;
import cn.howxu.mmcr.util.IOType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.Set;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

public final class MmcrStructureEditor {
   private MmcrStructureEditor() {
   }

   public static MachineStructureDefinition apply(MachineStructureDefinition original, JsonObject patch) {
      ArrayList<Declaration> declarations = new ArrayList<>(original.declarations());
      if (patch.has("stages")) {
         declarations.clear();

         for (JsonElement entry : patch.getAsJsonArray("stages")) {
            JsonObject stage = entry.getAsJsonObject();
            int source = stage.get("source").getAsInt();
            if (source < 0 || source >= original.declarations().size()) {
               throw new IllegalArgumentException("stage source out of range");
            }

            Declaration base = (Declaration)original.declarations().get(source);
            boolean replace = stage.has("replacePattern") && stage.get("replacePattern").getAsBoolean();
            if (replace) {
               BlockPredicate anchor = base.pattern().get(BlockPos.ZERO);
               if (!(anchor instanceof DeferredBlock)) {
                  throw new IllegalArgumentException("template has no deferred controller anchor");
               }

               base = new Declaration(
                  Kind.FULL,
                  new BlockArray(Map.of(BlockPos.ZERO, anchor), Map.of(), Map.of(BlockPos.ZERO, 'C')),
                  base.portRequirements(),
                  PortTierRequirementSpec.none(),
                  List.of(),
                  MachineStructureRequirements.EMPTY,
                  false
               );
            }

            Kind kind = stage.has("kind") ? Kind.valueOf(stage.get("kind").getAsString()) : base.kind();
            PortTierRequirementSpec tiers = stage.has("portTierRequirements")
               ? tiers(stage.getAsJsonArray("portTierRequirements"))
               : base.portTierRequirements();
            MachineStructureRequirements requirements = base.requirements();
            if (stage.has("levelSlots")) {
               Map<Character, ResourceLocation> levels = new LinkedHashMap<>();

               for (Entry<String, JsonElement> slot : stage.getAsJsonObject("levelSlots").entrySet()) {
                  if (slot.getKey().length() != 1) {
                     throw new IllegalArgumentException("level slot symbol must be one character");
                  }

                  levels.put(slot.getKey().charAt(0), ResourceLocation.parse(slot.getValue().getAsString()));
               }

               requirements = new MachineStructureRequirements(requirements.modifierReplacements(), levels);
            }

            if (stage.has("modifierReplacements")) {
               requirements = new MachineStructureRequirements(
                  replacements(stage.getAsJsonObject("modifierReplacements"), base.requirements()), requirements.levelSlots()
               );
            }

            declarations.add(
               new Declaration(
                  kind,
                  base.pattern(),
                  base.portRequirements(),
                  tiers,
                  base.dynamicPatterns(),
                  requirements,
                  stage.has("stateSensitive") ? stage.get("stateSensitive").getAsBoolean() : base.stateSensitive()
               )
            );
         }
      }

      if (!declarations.isEmpty() && declarations.size() <= 64) {
         if (patch.has("cells")) {
            for (JsonElement entry : patch.getAsJsonArray("cells")) {
               JsonObject cell = entry.getAsJsonObject();
               int stagex = cell.get("stage").getAsInt();
               if (stagex < 0 || stagex >= declarations.size()) {
                  throw new IllegalArgumentException("cell stage out of range");
               }

               int x = cell.get("x").getAsInt();
               int y = cell.get("y").getAsInt();
               int z = cell.get("z").getAsInt();
               MmcrStructureLimits.coordinates(x, y, z);
               BlockPos pos = new BlockPos(x, y, z);
               Declaration old = declarations.get(stagex);
               if (BlockPos.ZERO.equals(pos) && old.pattern().get(pos) instanceof DeferredBlock) {
                  throw new IllegalArgumentException("controller anchor cannot be replaced or removed");
               }

               Map<BlockPos, BlockPredicate> pattern = new LinkedHashMap<>(old.pattern().pattern());
               Map<BlockPos, List<String>> tags = new LinkedHashMap<>(old.pattern().tagsByPosition());
               Map<BlockPos, Character> symbols = new LinkedHashMap<>(old.pattern().symbolsByPosition());
               if (cell.has("remove") && cell.get("remove").getAsBoolean()) {
                  pattern.remove(pos);
                  tags.remove(pos);
                  symbols.remove(pos);
               } else {
                  pattern.put(pos, decode(cell.getAsJsonObject("predicate"), 0));
                  if (cell.has("tags")) {
                     tags.put(pos, MmcrStructureJson.strings(cell.getAsJsonArray("tags")));
                  }

                  if (cell.has("symbol")) {
                     String symbol = cell.get("symbol").getAsString();
                     if (symbol.length() != 1) {
                        throw new IllegalArgumentException("symbol must be one character");
                     }

                     symbols.put(pos, symbol.charAt(0));
                  }
               }

               declarations.set(
                  stagex,
                  new Declaration(
                     old.kind(),
                     new BlockArray(pattern, tags, symbols),
                     old.portRequirements(),
                     old.portTierRequirements(),
                     old.dynamicPatterns(),
                     old.requirements(),
                     old.stateSensitive()
                  )
               );
            }
         }

         MachineStructureDefinition result = new MachineStructureDefinition(original.machineId(), declarations);
         long staticEntries = declarations.stream().mapToLong(declaration -> declaration.pattern().pattern().size()).sum();
         MmcrStructureLimits.validateCount(staticEntries + MmcrStructureLimits.dynamicEntries(result), MmcrStructureLimits.syncLimit());
         declarations.forEach(declaration -> declaration.requirements().validate(declaration.pattern()));
         MachineStructureFamily.of(result);
         return result;
      } else {
         throw new IllegalArgumentException("structure requires 1..64 declarations");
      }
   }

   public static JsonObject reorder(JsonObject patch, MachineStructureDefinition baseline, int from, int to, boolean copy) {
      JsonObject result = patch.deepCopy();
      JsonArray stages = result.has("stages") ? result.getAsJsonArray("stages") : snapshot(baseline).getAsJsonArray("stages");
      if (from < 0 || from >= stages.size() || to < 0 || to > (copy ? stages.size() : stages.size() - 1)) {
         throw new IllegalArgumentException("stage position out of range");
      } else if (copy && stages.size() >= 64) {
         throw new IllegalArgumentException("at most 64 stages");
      } else {
         List<JsonElement> ordered = new ArrayList<>();
         stages.forEach(valuex -> ordered.add(valuex.deepCopy()));
         JsonElement moved = ordered.get(from).deepCopy();
         if (!copy) {
            ordered.remove(from);
         }

         ordered.add(to, moved);
         JsonArray updated = new JsonArray();
         ordered.forEach(updated::add);
         result.add("stages", updated);
         if (result.has("cells")) {
            JsonArray cells = new JsonArray();

            for (JsonElement value : result.getAsJsonArray("cells")) {
               JsonObject cell = value.getAsJsonObject().deepCopy();
               int index = cell.get("stage").getAsInt();
               if (copy) {
                  if (index >= to) {
                     cell.addProperty("stage", index + 1);
                  }

                  cells.add(cell);
                  if (index == from) {
                     JsonObject duplicate = value.getAsJsonObject().deepCopy();
                     duplicate.addProperty("stage", to);
                     cells.add(duplicate);
                  }
               } else {
                  int next = index == from
                     ? to
                     : (from < to && index > from && index <= to ? index - 1 : (from > to && index >= to && index < from ? index + 1 : index));
                  cell.addProperty("stage", next);
                  cells.add(cell);
               }
            }

            result.add("cells", cells);
         }

         apply(baseline, result);
         return result;
      }
   }

   private static PortTierRequirementSpec tiers(JsonArray json) {
      if (json.size() > 64) {
         throw new IllegalArgumentException("too many port tier constraints");
      } else {
         List<Requirement> values = new ArrayList<>();
         Set<String> unique = new HashSet<>();

         for (JsonElement entry : json) {
            JsonObject value = entry.getAsJsonObject();
            PortCategory category = PortCategory.valueOf(value.get("category").getAsString());
            IOType io = IOType.valueOf(value.get("ioType").getAsString());
            if (!unique.add(category + ":" + io)) {
               throw new IllegalArgumentException("duplicate port tier category/direction");
            }

            values.add(new Requirement(category, io, value.get("minTier").getAsBigDecimal().intValueExact(), value.get("minTierId").getAsString()));
         }

         return new PortTierRequirementSpec(values);
      }
   }

   public static JsonObject stageSnapshot(Declaration declaration, int source) {
      JsonObject stage = new JsonObject();
      stage.addProperty("source", source);
      stage.addProperty("kind", declaration.kind().name());
      stage.addProperty("stateSensitive", declaration.stateSensitive());
      JsonArray tiers = new JsonArray();
      declaration.portTierRequirements().requirements().forEach(entry -> {
         JsonObject tier = new JsonObject();
         tier.addProperty("category", entry.category().name());
         tier.addProperty("ioType", entry.ioType().name());
         tier.addProperty("minTier", entry.minTier());
         tier.addProperty("minTierId", entry.minTierId());
         tiers.add(tier);
      });
      stage.add("portTierRequirements", tiers);
      JsonObject slots = new JsonObject();
      declaration.requirements()
         .levelSlots()
         .entrySet()
         .stream()
         .sorted(Entry.comparingByKey())
         .forEach(entry -> slots.addProperty(((Character)entry.getKey()).toString(), ((ResourceLocation)entry.getValue()).toString()));
      stage.add("levelSlots", slots);
      JsonObject replacements = new JsonObject();
      declaration.requirements().modifierReplacements().entrySet().stream().sorted(Entry.comparingByKey()).forEach(entry -> {
         JsonArray values = new JsonArray();

         for (int i = 0; i < ((List)entry.getValue()).size(); i++) {
            values.add(replacementSnapshot((SingleBlockModifierReplacement)((List)entry.getValue()).get(i), i));
         }

         replacements.add(((Character)entry.getKey()).toString(), values);
      });
      stage.add("modifierReplacements", replacements);
      return stage;
   }

   private static JsonObject replacementSnapshot(SingleBlockModifierReplacement value, int sourceIndex) {
      JsonObject json = new JsonObject();
      json.addProperty("sourceIndex", sourceIndex);
      json.addProperty("id", value.getModifierId().toString());
      json.add("predicate", encode(value.getReplacement()));
      JsonArray modifiers = new JsonArray();

      for (MachineModifier modifier : value.getModifiers()) {
         JsonObject encoded = new JsonObject();
         if (modifier instanceof Numeric n) {
            encoded.addProperty("type", "numeric");
            encoded.addProperty("target", n.target().name());
            encoded.addProperty("value", n.value());
            encoded.addProperty("operation", n.operation().name());
            encoded.addProperty("affectsChance", n.affectsChance());
         } else if (modifier instanceof Parallelized p) {
            encoded.addProperty("type", "parallelized");
            encoded.addProperty("value", p.value());
         } else {
            encoded.addProperty("type", "opaque");
            encoded.addProperty("javaType", modifier.getClass().getName());
         }

         modifiers.add(encoded);
      }

      json.add("modifiers", modifiers);
      return json;
   }

   private static Map<Character, List<SingleBlockModifierReplacement>> replacements(JsonObject json, MachineStructureRequirements original) {
      if (json.size() > 128) {
         throw new IllegalArgumentException("too many modifier symbols");
      } else {
         Map<Character, List<SingleBlockModifierReplacement>> result = new LinkedHashMap<>();

         for (Entry<String, JsonElement> entry : json.entrySet()) {
            if (entry.getKey().length() != 1) {
               throw new IllegalArgumentException("modifier symbol must be one character");
            }

            char symbol = entry.getKey().charAt(0);
            List<SingleBlockModifierReplacement> values = new ArrayList<>();
            List<SingleBlockModifierReplacement> baseline = original.modifierReplacements().getOrDefault(symbol, List.of());
            if (entry.getValue().getAsJsonArray().size() > 64) {
               throw new IllegalArgumentException("too many modifier replacements");
            }

            for (JsonElement value : entry.getValue().getAsJsonArray()) {
               JsonObject row = value.getAsJsonObject();
               int source = row.has("sourceIndex") ? row.get("sourceIndex").getAsBigDecimal().intValueExact() : -1;
               SingleBlockModifierReplacement old = source >= 0 && source < baseline.size() ? baseline.get(source) : null;
               if (old != null && (row.size() == 1 || row.equals(replacementSnapshot(old, source)))) {
                  values.add(old);
               } else {
                  List<MachineModifier> modifiers = new ArrayList<>();
                  if (!row.has("modifiers") && old != null) {
                     modifiers.addAll(old.getModifiers());
                  } else {
                     for (JsonElement encoded : row.getAsJsonArray("modifiers")) {
                        JsonObject m = encoded.getAsJsonObject();
                        String type = m.get("type").getAsString();
                        if (type.equals("numeric")) {
                           double amount = m.get("value").getAsDouble();
                           if (!Double.isFinite(amount)) {
                              throw new IllegalArgumentException("modifier value must be finite");
                           }

                           modifiers.add(
                              new Numeric(
                                 ModifierTarget.valueOf(m.get("target").getAsString()),
                                 amount,
                                 Operation.valueOf(m.get("operation").getAsString()),
                                 m.get("affectsChance").getAsBoolean()
                              )
                           );
                        } else {
                           if (!type.equals("parallelized")) {
                              throw new IllegalArgumentException("custom modifier is read-only; retain its source entry unchanged");
                           }

                           modifiers.add(new Parallelized(m.get("value").getAsBoolean()));
                        }
                     }
                  }

                  if (modifiers.size() > 64) {
                     throw new IllegalArgumentException("too many modifiers");
                  }

                  BlockPredicate predicate = row.has("predicate")
                     ? decode(row.getAsJsonObject("predicate"), 0)
                     : Objects.requireNonNull(old, "replacement predicate required").getReplacement();
                  String id = row.has("id")
                     ? ResourceLocation.parse(row.get("id").getAsString()).toString()
                     : Objects.requireNonNull(old, "modifier ID required").getModifierId().toString();
                  values.add(new SingleBlockModifierReplacement(id, predicate, modifiers, old == null ? ItemStack.EMPTY : old.getDescriptiveStack()));
               }
            }

            result.put(symbol, List.copyOf(values));
         }

         return result;
      }
   }



   static final Map<String, java.util.function.Function<KubeJSApi, BlockPredicate>> BUILTIN_PREDICATES = Map.ofEntries(
      Map.entry("ports", KubeJSApi::ports), Map.entry("smartInterface", KubeJSApi::smartInterface),
      Map.entry("smartInterfaceBlock", KubeJSApi::smartInterface), Map.entry("networkInterface", KubeJSApi::networkInterface),
      Map.entry("anyOfUpgradeBus", KubeJSApi::anyOfUpgradeBus), Map.entry("parallelControllers", KubeJSApi::parallelControllers),
      Map.entry("factoryController", KubeJSApi::factoryController), Map.entry("dataStorage", KubeJSApi::dataStorage),
      Map.entry("anyOfItemInput", KubeJSApi::anyOfItemInput), Map.entry("anyOfItemOutput", KubeJSApi::anyOfItemOutput),
      Map.entry("anyOfFluidInput", KubeJSApi::anyOfFluidInput), Map.entry("anyOfFluidOutput", KubeJSApi::anyOfFluidOutput),
      Map.entry("anyOfEnergyInput", KubeJSApi::anyOfEnergyInput), Map.entry("anyOfEnergyOutput", KubeJSApi::anyOfEnergyOutput),
      Map.entry("anyOfItemPorts", KubeJSApi::anyOfItemPorts), Map.entry("anyOfFluidPorts", KubeJSApi::anyOfFluidPorts),
      Map.entry("anyOfEnergyPorts", KubeJSApi::anyOfEnergyPorts), Map.entry("anyOfChemicalPorts", KubeJSApi::anyOfChemicalPorts),
      Map.entry("anyOfRadioactiveChemicalPorts", KubeJSApi::anyOfRadioactiveChemicalPorts), Map.entry("anyOfHeatPorts", KubeJSApi::anyOfHeatPorts),
      Map.entry("anyOfSourceInput", KubeJSApi::anyOfSourceInput), Map.entry("anyOfSourceOutput", KubeJSApi::anyOfSourceOutput),
      Map.entry("anyOfManaInput", KubeJSApi::anyOfManaInput), Map.entry("anyOfManaOutput", KubeJSApi::anyOfManaOutput),
      Map.entry("anyOfStressInput", KubeJSApi::anyOfStressInput), Map.entry("anyOfStressOutput", KubeJSApi::anyOfStressOutput),
      Map.entry("anyOfSourcePorts", KubeJSApi::anyOfSourcePorts), Map.entry("anyOfManaPorts", KubeJSApi::anyOfManaPorts),
      Map.entry("anyOfStressPorts", KubeJSApi::anyOfStressPorts));

   public static BlockPredicate decode(JsonObject json, int depth) {
      if (depth > 8) {
         throw new IllegalArgumentException("predicate nesting exceeds 8");
      } else {
         String type = json.get("type").getAsString();
         var builtin = BUILTIN_PREDICATES.get(type);
         if (builtin != null) return builtin.apply(new KubeJSApi());

         return (BlockPredicate)(switch (type) {
            case "air" -> new Air();
            case "any" -> new Any();
            case "coupler" -> BlockPredicate.machineCoupler();
            case "block", "state" -> {
               ResourceLocation id = ResourceLocation.parse(json.get("id").getAsString());
               if (!BuiltInRegistries.BLOCK.containsKey(id)) {
                  throw new IllegalArgumentException("unknown block " + id);
               }

               Block block = (Block)BuiltInRegistries.BLOCK.get(id);
               if (type.equals("block")) {
                  yield new OfBlock(block);
               } else {
                  BlockState state = block.defaultBlockState();

                  for (Entry<String, JsonElement> p : MmcrStructureJson.object(json, "properties").entrySet()) {
                     Property<?> property = block.getStateDefinition().getProperty(p.getKey());
                     if (property == null) {
                        throw new IllegalArgumentException("unknown state property " + p.getKey());
                     }

                     state = set(state, property, p.getValue().getAsString());
                  }

                  yield new OfBlockState(state);
               }
            }
            case "tag" -> new OfTag(TagKey.create(Registries.BLOCK, ResourceLocation.parse(json.get("id").getAsString())));
            case "anyOf" -> {
               List<BlockPredicate> list = new ArrayList<>();

               for (JsonElement e : json.getAsJsonArray("children")) {
                  list.add(decode(e.getAsJsonObject(), depth + 1));
               }

               if (list.isEmpty() || list.size() > 64) {
                  throw new IllegalArgumentException("anyOf requires 1..64 children");
               }

               yield new AnyOf(list);
            }
            default -> throw new IllegalArgumentException("unsupported predicate " + type);
         });
      }
   }

   private static <T extends Comparable<T>> BlockState set(BlockState state, Property<T> p, String value) {
      T propertyValue = p.getValue(value).orElseThrow(() -> new IllegalArgumentException("invalid " + p.getName() + "=" + value));
      return state.setValue(p, propertyValue);
   }

   public record OptionalParts(JsonObject base, List<JsonObject> parts) {}

   public static OptionalParts optionalParts(JsonObject predicate, Predicate<JsonObject> isLiteralPart) {
      if (predicate == null || !"anyOf".equals(predicate.get("type").getAsString())) return null;
      JsonObject base = null;
      var parts = new ArrayList<JsonObject>();
      for (var element : predicate.getAsJsonArray("children")) {
         var child = element.getAsJsonObject();
         String type = child.get("type").getAsString();
         boolean literal = type.equals("block") || type.equals("state");
         if (BUILTIN_PREDICATES.containsKey(type) || type.equals("coupler") || literal && isLiteralPart.test(child)) {
            parts.add(child);
         } else if (base == null && literal) {
            base = child;
         } else {
            return null;
         }
      }
      return base == null || parts.isEmpty() ? null : new OptionalParts(base, List.copyOf(parts));
   }

   public static Predicate<JsonObject> literalParts() {
      var isPart = functionalParts();
      return predicate -> BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(predicate.get("id").getAsString()))
         && isPart.test(decode(predicate, 0));
   }

   public static Predicate<BlockPredicate> functionalParts() {
      var api = new KubeJSApi();
      var parts = List.of(api.ports(), api.smartInterface(), api.dataStorage(), api.networkInterface(),
         api.anyOfUpgradeBus(), api.parallelControllers(), api.factoryController(), BlockPredicate.machineCoupler());
      return predicate -> isFunctionalPart(predicate, parts);
   }

   private static boolean isFunctionalPart(BlockPredicate predicate, List<BlockPredicate> parts) {
      if (predicate instanceof MachineCoupler) return true;
      if (predicate instanceof AnyOf any) return !any.children().isEmpty()
         && any.children().stream().allMatch(child -> isFunctionalPart(child, parts));
      var state = explicitState(predicate);
      return state != null && parts.stream().anyMatch(part -> part.matches(state));
   }

   public static BlockState explicitState(BlockPredicate predicate) {
      if (predicate instanceof OfBlock block) return block.block().defaultBlockState();
      if (predicate instanceof OfBlockState state) return state.state();
      if (predicate instanceof DeferredBlock deferred) return deferred.supplier().get().defaultBlockState();
      return null;
   }

   public static BlockState registeredBase(BlockPredicate predicate, Predicate<BlockPredicate> isPart) {
      if (!(predicate instanceof AnyOf any) || any.children().size() < 2) return null;
      BlockState base = null;
      for (var child : any.children()) {
         if (isPart.test(child)) continue;
         if (base != null) return null;
         base = explicitState(child);
         if (base == null || base.isAir()) return null;
      }
      return base;
   }

   public static JsonObject withOptionalParts(JsonObject base, List<JsonObject> parts) {
      if (parts.isEmpty()) return base.deepCopy();
      var predicate = new JsonObject();
      predicate.addProperty("type", "anyOf");
      var children = new JsonArray();
      children.add(base.deepCopy());
      parts.forEach(part -> children.add(part.deepCopy()));
      predicate.add("children", children);
      return predicate;
   }

   public static JsonObject encode(BlockPredicate p) {
      JsonObject j = new JsonObject();
      if (p instanceof OfBlock b) {
         j.addProperty("type", "block");
         j.addProperty("id", BuiltInRegistries.BLOCK.getKey(b.block()).toString());
      } else if (p instanceof OfBlockState b) {
         j.addProperty("type", "state");
         j.addProperty("id", BuiltInRegistries.BLOCK.getKey(b.state().getBlock()).toString());
         JsonObject properties = new JsonObject();
         b.state().getValues().forEach((key, value) -> properties.addProperty(key.getName(), value.toString().toLowerCase(Locale.ROOT)));
         j.add("properties", properties);
      } else if (p instanceof OfTag t) {
         j.addProperty("type", "tag");
         j.addProperty("id", t.tag().location().toString());
      } else if (p instanceof Air) {
         j.addProperty("type", "air");
      } else if (p instanceof Any) {
         j.addProperty("type", "any");
      } else if (p instanceof MachineCoupler) {
         j.addProperty("type", "coupler");
      } else if (p instanceof AnyOf any) {
         j.addProperty("type", "anyOf");
         JsonArray a = new JsonArray();
         any.children().forEach(v -> a.add(encode(v)));
         j.add("children", a);
      } else {
         j.addProperty("type", "opaque");
         j.addProperty("javaType", p.getClass().getName());
      }

      return j;
   }

   public static JsonObject snapshot(MachineStructureDefinition structure) {
      JsonObject result = new JsonObject();
      JsonArray cells = new JsonArray();
      JsonArray stages = new JsonArray();
      int index = 0;

      for (Declaration declaration : structure.declarations()) {
         stages.add(stageSnapshot(declaration, index));
         int ordinal = index++;
         declaration.pattern()
            .pattern()
            .entrySet()
            .stream()
            .sorted(
               Comparator.<Entry>comparingInt(e -> ((BlockPos)e.getKey()).getY())
                  .thenComparingInt(e -> ((BlockPos)e.getKey()).getZ())
                  .thenComparingInt(e -> ((BlockPos)e.getKey()).getX())
            )
            .forEach(entry -> {
               BlockPos pos = (BlockPos)entry.getKey();
               BlockPredicate predicate = (BlockPredicate)entry.getValue();
               JsonObject cell = new JsonObject();
               cell.addProperty("stage", ordinal);
               cell.addProperty("x", pos.getX());
               cell.addProperty("y", pos.getY());
               cell.addProperty("z", pos.getZ());
               cell.add("predicate", encode(predicate));
               cells.add(cell);
               cell.add("tags", MmcrStructureJson.array(declaration.pattern().tagsAt(pos)));
               if (declaration.pattern().symbolsByPosition().containsKey(pos)) {
                  cell.addProperty("symbol", ((Character)declaration.pattern().symbolsByPosition().get(pos)).toString());
               }
            });
      }

      result.add("stages", stages);
      result.add("cells", cells);
      return result;
   }
}
