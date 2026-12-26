package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.PortTierRequirementSpec;
import cn.howxu.mmcr.compat.kubejs.KubeJSApi;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Node;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.ast.ArrayLiteral;
import dev.latvian.mods.rhino.ast.AstNode;
import dev.latvian.mods.rhino.ast.AstRoot;
import dev.latvian.mods.rhino.ast.EmptyStatement;
import dev.latvian.mods.rhino.ast.ExpressionStatement;
import dev.latvian.mods.rhino.ast.FunctionCall;
import dev.latvian.mods.rhino.ast.FunctionNode;
import dev.latvian.mods.rhino.ast.Name;
import dev.latvian.mods.rhino.ast.NumberLiteral;
import dev.latvian.mods.rhino.ast.ObjectLiteral;
import dev.latvian.mods.rhino.ast.PropertyGet;
import dev.latvian.mods.rhino.ast.StringLiteral;
import dev.latvian.mods.rhino.ast.VariableDeclaration;
import dev.latvian.mods.rhino.ast.VariableInitializer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MmcrStructureSource {
   private MmcrStructureSource() {
   }

   public static Map<String, MmcrStructureSource.Machine> parse(String source) {
      if (source.length() > 1000000) {
         throw new IllegalArgumentException("structure script exceeds 1 MB");
      } else {
         try {
            AstRoot root = new Parser(new Context(new ContextFactory())).parse(source, "mmcr-structures", 1);
            List<AstNode> top = statements(root);
            FunctionNode function = callback(root);
            String event = parameter(function);
            if (!event.equals("event")) {
               throw invalid("nonstandard event variable requires external editing");
            } else {
               String api = null;
               Map<String, MmcrStructureSource.Machine> result = new LinkedHashMap<>();
               Iterator var7 = statements(function.getBody()).iterator();

               while (true) {
                  AstNode node;
                  List<MmcrStructureSource.Call> chain;
                  while (true) {
                     if (!var7.hasNext()) {
                        return result;
                     }

                     AstNode statement = (AstNode)var7.next();
                     if (statement instanceof VariableDeclaration variables && variables.getVariables().size() == 1 && api == null) {
                        VariableInitializer variable = (VariableInitializer)variables.getVariables().getFirst();
                        if (variable.getInitializer() instanceof FunctionCall) {
                           MmcrStructureSource.Call get;
                           try {
                              get = call(variable.getInitializer());
                           } catch (IllegalArgumentException var16) {
                              continue;
                           }

                           if (variable.getTarget() instanceof Name n && name(get.receiver(), event) && get.name().equals("getAPI") && get.args().isEmpty()) {
                              api = n.getIdentifier();
                              if (!api.equals("api")) {
                                 throw invalid("nonstandard API variable requires external editing");
                              }
                           }
                        }
                     } else if (statement instanceof ExpressionStatement) {
                        node = expression(statement);

                        try {
                           chain = chain(node, event);
                           break;
                        } catch (IllegalArgumentException var17) {
                        }
                     }
                  }

                  if (!chain.isEmpty() && chain.getFirst().name().equals("createStructure")) {
                     String id = literal(one(chain.getFirst()));
                     if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                        throw invalid("invalid machine ID");
                     }

                     int start = node.getAbsolutePosition();
                     int end = start + node.getLength();

                     JsonObject data;
                     try {
                        if (api == null || !chain.getLast().name().equals("build") || !chain.getLast().args().isEmpty()) {
                           throw invalid("incomplete or dynamic builder");
                        }

                        if (source.substring(start, end).contains("//") || source.substring(start, end).contains("/*")) {
                           throw invalid("comments inside a builder require source editing");
                        }

                        data = machine(source, chain, api);
                     } catch (IllegalArgumentException var18) {
                        data = new JsonObject();
                        data.addProperty("readOnlyReason", var18.getMessage());
                     }

                     if (result.putIfAbsent(id, new MmcrStructureSource.Machine(start, end, data)) != null) {
                        throw invalid("duplicate machine ID " + id);
                     }
                  }
               }
            }
         } catch (IllegalArgumentException var19) {
            throw var19;
         } catch (RuntimeException var20) {
            throw invalid("unsupported structure syntax: " + var20.getMessage());
         }
      }
   }

   private static FunctionNode callback(AstRoot root) {
      FunctionNode result = null;

      for (AstNode statement : statements(root)) {
         if (statement instanceof ExpressionStatement) {
            ExpressionStatement s = (ExpressionStatement)statement;
            AstNode var7 = s.getExpression();
            if (var7 instanceof FunctionCall) {
               FunctionCall f = (FunctionCall)var7;
               var7 = f.getTarget();
               if (var7 instanceof PropertyGet) {
                  PropertyGet p = (PropertyGet)var7;
                  if (name(p.getTarget(), "MMCREvents") && p.getProperty().getIdentifier().equals("server")) {
                     if (result != null || f.getArguments().size() != 1) {
                        throw invalid("expected one MMCREvents.server callback");
                     }

                     result = function((AstNode)f.getArguments().getFirst());
                  }
               }
            }
         }
      }

      if (result == null) {
         throw invalid("expected one MMCREvents.server callback");
      } else {
         return result;
      }
   }

   private static JsonObject machine(String source, List<MmcrStructureSource.Call> chain, String api) {
      JsonArray stages = new JsonArray();
      JsonObject direct = stage();
      JsonArray dynamic = new JsonArray();
      Boolean stateSensitive = null;

      for (int i = 1; i < chain.size() - 1; i++) {
         MmcrStructureSource.Call c = chain.get(i);
         if (c.name().equals("stateSensitive") || c.name().equals("stateInsensitive")) {
            if (!c.args().isEmpty()) throw invalid("unexpected arguments to " + c.name());
            stateSensitive = c.name().equals("stateSensitive");
         } else if (c.name().equals("dynamicPattern")) {
            one(c);
            dynamic.add(MmcrScriptSyntax.lastArgument(source, c.node()));
         } else if (!c.name().equals("mainStructure") && !c.name().equals("expandStructure")) {
            if (!stages.isEmpty()) {
               throw invalid("cannot mix staged and direct patterns");
            }

            add(source, direct, c, api);
         } else {
            if (direct.size() != 2 || !direct.getAsJsonArray("layers").isEmpty() || !direct.getAsJsonObject("keys").isEmpty()
                  || c.name().equals("mainStructure") != stages.isEmpty()) {
               throw invalid("invalid stage order");
            }

            FunctionNode fn = function(one(c));
            String arg = parameter(fn);
            JsonObject value = stage();

            for (AstNode line : statements(fn.getBody())) {
               for (MmcrStructureSource.Call stageCall : chain(expression(line), arg)) {
                  add(source, value, stageCall, api);
               }
            }

            if (value.has("dynamicPatterns") && !arg.equals("stage")) value.addProperty("stageVariable", arg);
            validate(value);
            stages.add(value);
         }
      }

      if (stages.isEmpty()) {
         validate(direct);
         stages.add(direct);
      }

      if (stages.size() > 64) {
         throw invalid("too many stages");
      } else {
         JsonObject data = new JsonObject();
         data.add("stages", stages);
         if (!dynamic.isEmpty()) data.add("dynamicPatterns", dynamic);
         if (stateSensitive != null) data.addProperty("stateSensitive", stateSensitive);
         return data;
      }
   }

   private static JsonObject stage() {
      JsonObject stage = new JsonObject();
      stage.add("layers", new JsonArray());
      stage.add("keys", new JsonObject());
      return stage;
   }

   private static void add(String source, JsonObject stage, MmcrStructureSource.Call call, String api) {
      String var3 = call.name();
      switch (var3) {
         case "patternAll":
            if (!(one(call) instanceof ArrayLiteral slices) || slices.getElements().isEmpty()) {
               throw invalid("patternAll requires a literal array of slices");
            }
            for (AstNode slice : slices.getElements()) {
               if (!(slice instanceof ArrayLiteral array)) throw invalid("patternAll requires literal rows");
               JsonArray layer = new JsonArray();
               for (AstNode row : array.getElements()) layer.add(literal(row));
               stage.getAsJsonArray("layers").add(layer);
            }
            break;
         case "pattern":
            JsonArray rows = new JsonArray();
            if (call.args().size() == 1 && one(call) instanceof ArrayLiteral a) {
               for (AstNode row : a.getElements()) {
                  rows.add(literal(row));
               }
            } else {
               for (AstNode row : call.args()) {
                  rows.add(literal(row));
               }
            }

            stage.getAsJsonArray("layers").add(rows);
            break;
         case "set":
            if (call.args().size() != 2) {
               throw invalid("set requires symbol and predicate");
            }

            String symbol = literal(call.args().getFirst());
            if (symbol.length() != 1 || symbol.equals(" ") || stage.getAsJsonObject("keys").has(symbol)) {
               throw invalid("invalid/duplicate symbol");
            }

            stage.getAsJsonObject("keys").add(symbol, predicate(call.args().get(1), api, 0));
            break;
         case "controller":
            String controllerSymbol = literal(one(call));
            if (controllerSymbol.length() != 1 || controllerSymbol.equals(" ") || stage.has("controller")) {
               throw invalid("invalid controller");
            }

            stage.addProperty("controller", controllerSymbol);
            break;
         case "portRequirements":
            var requirements = call(one(call));
            if (stage.has("portRequirements") || !name(requirements.receiver(), api) || !requirements.name().equals("portRequirements")
                  || !(one(requirements) instanceof ObjectLiteral entries)) {
               throw invalid("expected one literal api.portRequirements object per stage");
            }
            var ranges = new JsonObject();
            for (var entry : entries.getElements()) {
               String key = entry.getLeft() instanceof Name identifier ? identifier.getIdentifier() : literal(entry.getLeft());
               if (ranges.has(key)) throw invalid("duplicate port ID: " + key);
               var range = new JsonObject();
               if (entry.getRight() instanceof ArrayLiteral interval && interval.getElements().size() == 2) {
                  range.addProperty("min", portCount(interval.getElements().get(0)));
                  range.addProperty("max", portCount(interval.getElements().get(1)));
               } else {
                  range.addProperty("min", portCount(entry.getRight()));
               }
               ranges.add(key, range);
            }
            stage.add("portRequirements", ranges);
            break;
         case "portTierRequirements":
            var tiers = call(one(call));
            if (stage.has("portTierRequirements") || !name(tiers.receiver(), api) || !tiers.name().equals("portTierRequirements")
                  || !(one(tiers) instanceof ArrayLiteral entries)) {
               throw invalid("expected one literal api.portTierRequirements array per stage");
            }
            var minimums = new JsonArray();
            for (var entry : entries.getElements()) minimums.add(literal(entry));
            stage.add("portTierRequirements", minimums);
            break;
         case "modifier":
            if (call.args().size() != 2) throw invalid("modifier requires a symbol and api.modifierUse");
            var use = call(call.args().get(1));
            if (!name(use.receiver(), api) || !use.name().equals("modifierUse") || use.args().size() != 2)
               throw invalid("expected literal api.modifierUse(ID, predicate)");
            var modifier = new JsonObject();
            modifier.addProperty("symbol", literal(call.args().getFirst()));
            modifier.addProperty("id", literal(use.args().getFirst()));
            modifier.add("predicate", predicate(use.args().get(1), api, 0));
            list(stage, "symbolModifiers").add(modifier);
            break;
         case "dynamicPattern":
            one(call);
            list(stage, "dynamicPatterns").add(MmcrScriptSyntax.lastArgument(source, call.node()));
            break;
         default:
            throw invalid("unsupported builder method: " + call.name());
      }
   }

   private static int portCount(AstNode node) {
      if (!(node instanceof NumberLiteral number) || number.getNumber() < 0 || number.getNumber() > Integer.MAX_VALUE
            || number.getNumber() != (int)number.getNumber()) throw invalid("expected nonnegative integer port count");
      return (int)number.getNumber();
   }

   private static JsonObject renderPortRequirements(JsonObject ranges) {
      // Existing literal constraints travel with the stage when the workbench rewrites its structure.
      if (ranges.size() > 128) throw invalid("too many port count constraints");
      var result = new JsonObject();
      new java.util.TreeMap<>(ranges.asMap()).forEach((key, value) -> {
         if (key.isBlank() || key.length() > 128) throw invalid("invalid port count ID");
         try {
            var range = value.getAsJsonObject();
            int min = range.get("min").getAsBigDecimal().intValueExact();
            if (min < 0) throw invalid("negative minimum");
            var upper = range.get("max");
            if (upper == null || upper.isJsonNull() || upper.getAsString().isBlank()) {
               result.addProperty(key, min);
            } else {
               int max = upper.getAsBigDecimal().intValueExact();
               if (max < min) throw invalid("maximum below minimum");
               var interval = new JsonArray();
               interval.add(min);
               interval.add(max);
               result.add(key, interval);
            }
         } catch (RuntimeException error) {
            throw invalid("invalid port count range: " + key);
         }
      });
      return result;
   }

   private static JsonObject predicate(AstNode node, String api, int depth) {
      if (depth > 12) {
         throw invalid("predicate nesting exceeds 12");
      } else {
         MmcrStructureSource.Call c = call(node);
         if (!name(c.receiver(), api)) {
            throw invalid("dynamic predicate");
         } else {
            JsonObject value = new JsonObject();
            value.addProperty("type", c.name());
            String var5 = c.name();
            switch (var5) {
               case "block":
               case "tag":
                  value.addProperty("id", literal(one(c)));
                  break;
               case "levelSlot":
                  if (depth != 0) throw invalid("level slots must be assigned directly to a pattern symbol");
                  value.addProperty("id", literal(one(c)));
                  break;
               case "state":
                  String state = literal(one(c));
                  if (state.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                     value.addProperty("id", state);
                     value.add("properties", new JsonObject());
                     break;
                  }
                  Matcher match = Pattern.compile("([a-z0-9_.-]+:[a-z0-9_./-]+)\\[([a-z0-9_]+=[a-z0-9_]+(?:,[a-z0-9_]+=[a-z0-9_]+)*)\\]").matcher(state);
                  if (!match.matches()) {
                     throw invalid("invalid block state");
                  }

                  value.addProperty("id", match.group(1));
                  JsonObject properties = new JsonObject();

                  for (String pair : match.group(2).split(",")) {
                     String[] parts = pair.split("=", 2);
                     if (properties.has(parts[0])) {
                        throw invalid("duplicate state property");
                     }

                     properties.addProperty(parts[0], parts[1]);
                  }

                  value.add("properties", properties);
                  break;
               case "air":
               case "any":
               case "coupler":
                  if (!c.args().isEmpty()) {
                     throw invalid("unexpected predicate arguments");
                  }
                  break;
               case "anyOf":
                  if (c.args().isEmpty() || c.args().size() > 64) {
                     throw invalid("anyOf requires 1..64 predicates");
                  }

                  JsonArray children = new JsonArray();

                  for (AstNode child : c.args()) {
                     children.add(predicate(child, api, depth + 1));
                  }

                  value.add("children", children);
                  break;
               default:
                  if (!MmcrStructureEditor.BUILTIN_PREDICATES.containsKey(c.name()) || !c.args().isEmpty())
                     throw invalid("unsupported predicate: " + c.name());
            }

            return value;
         }
      }
   }

   static int[] anchor(JsonObject stage) {
      JsonArray layers = stage.getAsJsonArray("layers");
      String controller = stage.get("controller").getAsString();
      int[] anchor = null;

      for (int z = 0; z < layers.size(); z++) {
         JsonArray rows = layers.get(z).getAsJsonArray();

         for (int y = 0; y < rows.size(); y++) {
            String row = rows.get(y).getAsString();

            for (int x = 0; x < row.length(); x++) {
               if (row.substring(x, x + 1).equals(controller)) {
                  if (anchor != null) {
                     throw invalid("multiple controllers");
                  }

                  anchor = new int[]{x, y, z};
               }
            }
         }
      }

      if (anchor == null) {
         throw invalid("missing controller");
      } else {
         return anchor;
      }
   }

   static PortTierRequirementSpec portTiers(JsonArray minimums) {
      if (minimums.size() > 32) throw invalid("too many port tier constraints");
      var entries = new ArrayList<String>();
      for (var minimum : minimums) {
         if (!minimum.isJsonPrimitive() || !minimum.getAsJsonPrimitive().isString() || minimum.getAsString().length() > 128)
            throw invalid("expected a port tier rule in MMCR format");
         entries.add(minimum.getAsString());
      }
      var result = new KubeJSApi().portTierRequirements(entries);
      var kinds = new HashSet<String>();
      for (var requirement : result.requirements()) {
         if (!kinds.add(requirement.category() + ":" + requirement.ioType())) throw invalid("duplicate port tier category/direction");
      }
      return result;
   }

   private static Set<String> validate(JsonObject stage) {
      fields(stage, Set.of("layers", "keys", "controller", "portRequirements", "portTierRequirements", "symbolModifiers", "dynamicPatterns", "stageVariable"));
      if (stage.has("portRequirements")) renderPortRequirements(stage.getAsJsonObject("portRequirements"));
      if (stage.has("portTierRequirements")) portTiers(stage.getAsJsonArray("portTierRequirements"));
      JsonArray layers = stage.getAsJsonArray("layers");
      if (!stage.has("controller") || layers.isEmpty()) throw invalid("missing pattern or controller");
      JsonArray first = layers.get(0).getAsJsonArray();
      if (first.isEmpty()) throw invalid("empty layer");
      int width = first.get(0).getAsString().length();
      int height = first.size();
      MmcrStructureLimits.dimensions(width, height, layers.size());
      String controller = stage.get("controller").getAsString();
      if (controller.length() != 1 || controller.equals(" ")) throw invalid("invalid controller symbol");
      var keys = stage.getAsJsonObject("keys");
      for (String key : keys.keySet()) {
         if (key.length() != 1 || key.equals(" ")) throw invalid("invalid predicate symbol");
      }
      if (keys.has(controller)) throw invalid("controller cannot have another predicate");
      Set<String> usedSymbols = new HashSet<>();
      int minY = height, maxY = -1;
      for (JsonElement layer : layers) {
         var rows = layer.getAsJsonArray();
         if (rows.size() != height) throw invalid("nonrectangular layer");
         for (int y = 0; y < height; y++) {
            String text = rows.get(y).getAsString();
            if (text.length() != width) throw invalid("nonrectangular row");
            for (int x = 0; x < width; x++) {
               char ch = text.charAt(x);
               if (ch == ' ') continue;
               minY = Math.min(minY, y);
               maxY = Math.max(maxY, y);
               if (ch == controller.charAt(0)) continue;
               String symbol = String.valueOf(ch);
               if (usedSymbols.add(symbol) && !keys.has(symbol)) throw invalid("undefined symbol " + symbol);
            }
         }
      }
      int y = anchor(stage)[1];
      MmcrStructureLimits.coordinates(0, minY - y, 0);
      MmcrStructureLimits.coordinates(0, maxY - y, 0);
      validateSymbolModifiers(stage, usedSymbols);
      return usedSymbols;
   }

   public static String replace(String source, String id, JsonObject patch) {
      MmcrStructureSource.Machine machine = parse(source).get(id);
      if (machine == null) {
         throw invalid("machine not found: " + id);
      } else if (machine.data().has("readOnlyReason")) {
         throw invalid(machine.data().get("readOnlyReason").getAsString());
      } else if (patch.has("replacement")) {
         if (patch.size() != 1) {
            throw invalid("replacement cannot be mixed with cell edits");
         } else {
            String result = source.substring(0, machine.start())
               + render(id, patch.getAsJsonObject("replacement"), source.contains("\r\n") ? "\r\n" : "\n")
               + source.substring(machine.end());
            parse(result);
            return result;
         }
      } else {
         for (String field : patch.keySet()) {
            if (!field.equals("cells")) {
               throw invalid("stage metadata requires external editing");
            }
         }

         JsonObject data = machine.data().deepCopy();
         if (patch.has("cells")) {
            for (JsonElement e : patch.getAsJsonArray("cells")) {
               JsonObject cell = e.getAsJsonObject();
               int stageIndex = integer(cell, "stage");
               JsonArray stages = data.getAsJsonArray("stages");
               if (stageIndex < 0 || stageIndex >= stages.size()) {
                  throw invalid("stage out of range");
               }

               JsonObject stage = stages.get(stageIndex).getAsJsonObject();
               JsonArray layers = stage.getAsJsonArray("layers");
               int[] a = anchor(stage);
               int x = integer(cell, "x") + a[0];
               int y = integer(cell, "y") + a[1];
               int z = integer(cell, "z") + a[2];
               if (x == a[0] && y == a[1] && z == a[2]) {
                  throw invalid("controller is fixed");
               }

               if (z < 0
                  || z >= layers.size()
                  || y < 0
                  || y >= layers.get(0).getAsJsonArray().size()
                  || x < 0
                  || x >= layers.get(0).getAsJsonArray().get(0).getAsString().length()) {
                  throw invalid("outside source bounds; resize the literal pattern externally");
               }

               JsonObject keys = stage.getAsJsonObject("keys");
               String symbol = " ";
               if (!cell.has("remove") || !cell.get("remove").getAsBoolean()) {
                  JsonObject p = cell.getAsJsonObject("predicate");
                  renderPredicate(p, 0);
                  symbol = keys.entrySet().stream().filter(k -> k.getValue().equals(p) && !modifiedSymbol(stage, k.getKey()))
                     .map(Entry::getKey).findFirst().orElse("");
                  if (symbol.isEmpty()) {
                     for (char c : "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray()) {
                        if (!keys.has(String.valueOf(c)) && !stage.get("controller").getAsString().equals(String.valueOf(c))) {
                           symbol = String.valueOf(c);
                           keys.add(symbol, p.deepCopy());
                           break;
                        }
                     }

                     if (symbol.isEmpty()) {
                        throw invalid("no free pattern symbol");
                     }
                  }
               }

               JsonArray rows = layers.get(z).getAsJsonArray();
               String row = rows.get(y).getAsString();
               rows.set(y, new JsonPrimitive(row.substring(0, x) + symbol + row.substring(x + 1)));
            }
         }

         String result = source.substring(0, machine.start()) + render(id, data, source.contains("\r\n") ? "\r\n" : "\n") + source.substring(machine.end());
         parse(result);
         return result;
      }
   }

   static String rename(String source, String previous, String next) {
      var machines = parse(source);
      if (machines.containsKey(next)) throw invalid("structure already exists: " + next);
      var machine = machines.get(previous);
      if (machine == null) return source;
      var declaration = Pattern.compile("\\Aevent\\s*\\.\\s*createStructure\\s*\\(\\s*(['\"])([^'\"]+)\\1")
         .matcher(source.substring(machine.start(), machine.end()));
      if (!declaration.find() || !declaration.group(2).equals(previous)) throw invalid("structure ID requires source editing");
      return source.substring(0, machine.start() + declaration.start(2)) + next
         + source.substring(machine.start() + declaration.end(2));
   }

   public static String append(String source, String id, JsonObject data) {
      if (parse(source).containsKey(id)) {
         throw invalid("machine already has a structure: " + id);
      } else {
         AstRoot root = new Parser(new Context(new ContextFactory())).parse(source, "mmcr-structures", 1);
         FunctionNode fn = callback(root);
         int end = fn.getBody().getAbsolutePosition() + fn.getBody().getLength() - 1;
         String newline = source.contains("\r\n") ? "\r\n" : "\n";
         String result = source.substring(0, end) + newline + "    " + render(id, data, newline) + ";" + newline + source.substring(end);
         parse(result);
         return result;
      }
   }

   public static String render(String id, JsonObject data, String newline) {
      fields(data, Set.of("stages", "id", "before", "hash", "stateSensitive", "dynamicPatterns"));
      if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
         throw invalid("invalid machine ID");
      } else {
         StringBuilder rendered = new StringBuilder("event.createStructure(").append(quote(id)).append(")");
         JsonArray stages = data.getAsJsonArray("stages");
         if (!stages.isEmpty() && stages.size() <= 64) {
            boolean staged = stages.size() > 1 || stages.get(0).getAsJsonObject().has("dynamicPatterns");
            for (int i = 0; i < stages.size(); i++) {
               JsonObject stage = stages.get(i).getAsJsonObject();
               Set<String> usedSymbols = validate(stage);
               String indent = "        ";
               String stageVariable = stage.has("stageVariable") ? stage.get("stageVariable").getAsString() : "stage";
               if (!stageVariable.matches("[A-Za-z_$][A-Za-z0-9_$]*")) throw invalid("invalid stage variable");
               if (staged) {
                  rendered.append(newline).append(indent).append(i == 0 ? ".mainStructure" : ".expandStructure")
                     .append('(').append(stageVariable).append(" => {");
               }

               String prefix = staged ? "            " + stageVariable : "        ";

               var layers = stage.getAsJsonArray("layers");
               if (layers.size() > 64) rendered.append(newline).append(prefix).append(".patternAll(").append(layers).append(')');
               else for (JsonElement layer : layers) {
                  rendered.append(newline).append(prefix).append(".pattern(").append(layer).append(')');
               }

               for (Entry<String, JsonElement> key : stage.getAsJsonObject("keys").entrySet()) {
                  if (!usedSymbols.contains(key.getKey())) continue;
                  rendered.append(newline)
                     .append(prefix)
                     .append(".set(")
                     .append(quote(key.getKey()))
                     .append(", ")
                     .append(renderPredicate(key.getValue().getAsJsonObject(), 0))
                     .append(")");
               }

               rendered.append(newline).append(prefix).append(".controller(").append(quote(stage.get("controller").getAsString())).append(")");
               if (stage.has("portRequirements")) {
                  rendered.append(newline).append(prefix).append(".portRequirements(api.portRequirements(")
                     .append(renderPortRequirements(stage.getAsJsonObject("portRequirements"))).append("))");
               }
               if (stage.has("portTierRequirements")) {
                  rendered.append(newline).append(prefix).append(".portTierRequirements(api.portTierRequirements(")
                     .append(stage.getAsJsonArray("portTierRequirements")).append("))");
               }
               if (stage.has("symbolModifiers")) for (var row : stage.getAsJsonArray("symbolModifiers")) {
                  var modifier = row.getAsJsonObject();
                  rendered.append(newline).append(prefix).append(".modifier(").append(modifier.get("symbol"))
                     .append(", api.modifierUse(").append(modifier.get("id")).append(", ")
                     .append(renderPredicate(modifier.getAsJsonObject("predicate"), 0)).append("))");
               }
               renderDynamicPatterns(rendered, stage, prefix, newline);
               if (staged) {
                  rendered.append(newline).append(indent).append("})");
               }
            }

            renderDynamicPatterns(rendered, data, "        ", newline);
            if (data.has("stateSensitive")) {
               var setting = data.get("stateSensitive");
               if (!setting.isJsonPrimitive() || !setting.getAsJsonPrimitive().isBoolean())
                  throw invalid("stateSensitive must be a boolean");
               rendered.append(newline).append(setting.getAsBoolean() ? "        .stateSensitive()" : "        .stateInsensitive()");
            }
            rendered.append(newline).append("        .build()");
            return rendered.toString();
         } else {
            throw invalid("invalid stages");
         }
      }
   }

   private static JsonArray list(JsonObject owner, String name) {
      if (!owner.has(name)) owner.add(name, new JsonArray());
      return owner.getAsJsonArray(name);
   }

   private static void validateSymbolModifiers(JsonObject stage, Set<String> usedSymbols) {
      if (!stage.has("symbolModifiers")) return;
      var entries = stage.getAsJsonArray("symbolModifiers");
      if (entries.size() > 256) throw invalid("符号修饰规则最多 256 条");
      for (var entry : entries) {
         if (!entry.isJsonObject()) throw invalid("符号修饰规则需要一个对象");
         var modifier = entry.getAsJsonObject();
         fields(modifier, Set.of("symbol", "id", "predicate"));
         if (!modifier.has("symbol") || !modifier.has("id") || !modifier.has("predicate"))
            throw invalid("符号修饰规则需要 symbol、id 和 predicate");
         String symbol = modifier.get("symbol").getAsString();
         if (!usedSymbols.contains(symbol)) throw invalid("请先移除未使用符号的修饰规则：" + symbol);
         if (!modifier.get("id").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw invalid("无效的修饰符 ID");
         renderPredicate(modifier.getAsJsonObject("predicate"), 0);
      }
   }

   private static void renderDynamicPatterns(StringBuilder output, JsonObject owner, String prefix, String newline) {
      if (!owner.has("dynamicPatterns")) return;
      var entries = owner.getAsJsonArray("dynamicPatterns");
      if (entries.size() > 64) throw invalid("动态结构最多 64 条");
      for (var entry : entries) {
         if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString() || !MmcrScriptSyntax.argument(entry.getAsString(), false))
            throw invalid("动态结构需要一个 DynamicPatternSpec 表达式");
         output.append(newline).append(prefix).append(".dynamicPattern(").append(entry.getAsString()).append(newline).append("        )");
      }
   }

   static boolean modifiedSymbol(JsonObject stage, String symbol) {
      return stage.has("symbolModifiers") && stage.getAsJsonArray("symbolModifiers").asList().stream()
         .anyMatch(modifier -> modifier.getAsJsonObject().get("symbol").getAsString().equals(symbol));
   }

   public static JsonObject fromExport(JsonObject patch) {
      JsonArray cells = patch.getAsJsonArray("cells");
      int minX = 0;
      int minY = 0;
      int minZ = 0;
      int maxX = 0;
      int maxY = 0;
      int maxZ = 0;

      for (JsonElement element : cells) {
         JsonObject c = element.getAsJsonObject();
         if (integer(c, "stage") != 0) {
            throw invalid("export must contain one stage");
         }

         MmcrStructureLimits.coordinates(integer(c, "x"), integer(c, "y"), integer(c, "z"));
         minX = Math.min(minX, integer(c, "x"));
         maxX = Math.max(maxX, integer(c, "x"));
         minY = Math.min(minY, integer(c, "y"));
         maxY = Math.max(maxY, integer(c, "y"));
         minZ = Math.min(minZ, integer(c, "z"));
         maxZ = Math.max(maxZ, integer(c, "z"));
      }

      int width = maxX - minX + 1;
      int height = maxY - minY + 1;
      int depth = maxZ - minZ + 1;
      MmcrStructureLimits.validateCount(cells.size() + 1L, MmcrStructureLimits.syncLimit());
      MmcrStructureLimits.dimensions(width, height, depth);
      char[][][] grid = new char[depth][height][width];

      for (char[][] slice : grid) {
         for (char[] row : slice) {
            Arrays.fill(row, ' ');
         }
      }

      grid[-minZ][-minY][-minX] = 'C';
      JsonObject keys = new JsonObject();

      for (JsonElement element : cells) {
         JsonObject c = element.getAsJsonObject();
         JsonObject predicate = c.getAsJsonObject("predicate");
         int x = integer(c, "x") - minX;
         int y = integer(c, "y") - minY;
         int z = integer(c, "z") - minZ;
         if (grid[z][y][x] != ' ') {
            throw invalid("duplicate export coordinate or controller");
         }

         String symbol = keys.entrySet().stream().filter(e -> ((JsonElement)e.getValue()).equals(predicate)).map(Entry::getKey).findFirst().orElse("");
         if (symbol.isEmpty()) {
            for (char ch : "abcdefghijklmnopqrstuvwxyzABDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray()) {
               if (!keys.has(String.valueOf(ch))) {
                  symbol = String.valueOf(ch);
                  break;
               }
            }

            if (symbol.isEmpty()) {
               throw invalid("too many different export predicates");
            }

            renderPredicate(predicate, 0);
            keys.add(symbol, predicate.deepCopy());
         }

         grid[z][y][x] = symbol.charAt(0);
      }

      JsonObject stage = stage();
      stage.addProperty("controller", "C");
      stage.add("keys", keys);

      for (char[][] slice : grid) {
         JsonArray rows = new JsonArray();

         for (char[] row : slice) {
            rows.add(new String(row));
         }

         stage.getAsJsonArray("layers").add(rows);
      }

      validate(stage);
      JsonArray stages = new JsonArray();
      stages.add(stage);
      JsonObject result = new JsonObject();
      result.add("stages", stages);
      return result;
   }

   static String renderPredicate(JsonObject p, int depth) {
      if (depth > 12) {
         throw invalid("predicate nesting exceeds 12");
      } else {
         String type = p.get("type").getAsString();

         fields(p, switch (type) {
            case "block", "tag", "levelSlot" -> Set.of("type", "id");
            case "state" -> Set.of("type", "id", "properties");
            case "anyOf" -> Set.of("type", "children");
            default -> Set.of("type");
         });

         return switch (type) {
            case "block", "tag", "levelSlot" -> {
               if (type.equals("levelSlot") && depth != 0) throw invalid("level slots must be assigned directly to a pattern symbol");
               String id = p.get("id").getAsString();
               if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                  throw invalid("invalid predicate ID");
               }

               yield "api." + type + "(" + quote(id) + ")";
            }
            case "state" -> {
               String id = p.get("id").getAsString();
               if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                  throw invalid("invalid state ID");
               }

               List<String> properties = new ArrayList<>();

               for (Entry<String, JsonElement> entry : p.getAsJsonObject("properties").entrySet()) {
                  String value = entry.getValue().getAsString();
                  if (!entry.getKey().matches("[a-z0-9_]+") || !value.matches("[a-z0-9_]+")) {
                     throw invalid("invalid state property");
                  }

                  properties.add(entry.getKey() + "=" + value);
               }

               String state = properties.isEmpty() ? id : id + "[" + String.join(",", properties) + "]";
               yield "api.state(" + quote(state) + ")";
            }
            case "air", "any", "coupler" -> "api." + type + "()";
            case "anyOf" -> {
               JsonArray children = p.getAsJsonArray("children");
               if (children.isEmpty() || children.size() > 64) {
                  throw invalid("invalid anyOf");
               }

               List<String> parts = new ArrayList<>();

               for (JsonElement child : children) {
                  parts.add(renderPredicate(child.getAsJsonObject(), depth + 1));
               }

               yield "api.anyOf(" + String.join(", ", parts) + ")";
            }
            default -> {
               if (!MmcrStructureEditor.BUILTIN_PREDICATES.containsKey(type)) throw invalid("unsupported predicate " + type);
               yield "api." + type + "()";
            }
         };
      }
   }

   private static int integer(JsonObject o, String key) {
      try {
         return o.get(key).getAsBigDecimal().intValueExact();
      } catch (RuntimeException var3) {
         throw invalid("expected integer " + key);
      }
   }

   private static String quote(String text) {
      return new JsonPrimitive(text).toString();
   }

   private static void fields(JsonObject value, Set<String> allowed) {
      for (String field : value.keySet()) {
         if (!allowed.contains(field)) {
            throw invalid("unsupported metadata is read-only: " + field);
         }
      }
   }

   private static FunctionNode function(AstNode node) {
      if (node instanceof FunctionNode) {
         return (FunctionNode)node;
      } else {
         throw invalid("expected callback");
      }
   }

   private static String parameter(FunctionNode function) {
      if (function.getParams().size() == 1 && function.getParams().getFirst() instanceof Name n) {
         return n.getIdentifier();
      } else {
         throw invalid("expected single callback parameter");
      }
   }

   private static String literal(AstNode node) {
      if (node instanceof StringLiteral s) {
         return s.getValue();
      } else {
         throw invalid("expected string literal");
      }
   }

   private static boolean name(AstNode node, String text) {
      if (node instanceof Name n && n.getIdentifier().equals(text)) {
         return true;
      }

      return false;
   }

   private static AstNode one(MmcrStructureSource.Call call) {
      if (call.args().size() != 1) {
         throw invalid("expected one argument");
      } else {
         return call.args().getFirst();
      }
   }

   private static MmcrStructureSource.Call call(AstNode node) {
      if (node instanceof FunctionCall f && f.getTarget() instanceof PropertyGet p) {
         return new MmcrStructureSource.Call(p.getTarget(), p.getProperty().getIdentifier(), f.getArguments(), f);
      }

      throw invalid("expected literal builder call");
   }

   private static List<MmcrStructureSource.Call> chain(AstNode node, String receiver) {
      List<MmcrStructureSource.Call> chain = new ArrayList<>();

      while (!name(node, receiver)) {
         MmcrStructureSource.Call c = call(node);
         chain.addFirst(c);
         node = c.receiver();
      }

      return chain;
   }

   private static AstNode expression(AstNode node) {
      if (node instanceof ExpressionStatement s) {
         return s.getExpression();
      } else {
         throw invalid("unsupported statement");
      }
   }

   private static List<AstNode> statements(AstNode parent) {
      List<AstNode> children = new ArrayList<>();

      for (Node node : parent) {
         if (node instanceof AstNode) {
            AstNode a = (AstNode)node;
            if (!(a instanceof EmptyStatement)) {
               children.add(a);
            }
         }
      }

      return children;
   }

   private static IllegalArgumentException invalid(String message) {
      return new IllegalArgumentException(message);
   }

   private static record Call(AstNode receiver, String name, List<AstNode> args, FunctionCall node) {
   }

   public static record Machine(int start, int end, JsonObject data) {
   }
}
