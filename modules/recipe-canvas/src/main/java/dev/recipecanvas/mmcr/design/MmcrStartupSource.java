package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.MachineRole;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Node;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.ast.AstNode;
import dev.latvian.mods.rhino.ast.AstRoot;
import dev.latvian.mods.rhino.ast.EmptyStatement;
import dev.latvian.mods.rhino.ast.ExpressionStatement;
import dev.latvian.mods.rhino.ast.FunctionCall;
import dev.latvian.mods.rhino.ast.FunctionNode;
import dev.latvian.mods.rhino.ast.KeywordLiteral;
import dev.latvian.mods.rhino.ast.Name;
import dev.latvian.mods.rhino.ast.NumberLiteral;
import dev.latvian.mods.rhino.ast.PropertyGet;
import dev.latvian.mods.rhino.ast.StringLiteral;
import dev.latvian.mods.rhino.ast.UnaryExpression;
import dev.latvian.mods.rhino.ast.VariableDeclaration;
import net.minecraft.resources.ResourceLocation;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.stream.Collectors;

public final class MmcrStartupSource {
   private MmcrStartupSource() {
   }

   public static Map<String, MmcrStartupSource.Machine> parse(String source) {
      return inspect(source).machines();
   }

   private static MmcrStartupSource.Script inspect(String source) {
      if (source.length() > 1000000) {
         throw invalid("startup source exceeds 1 MB");
      } else {
         AstRoot root = new Parser(new Context(new ContextFactory())).parse(source, "mmcr-startup", 1);
         List<FunctionNode> callbacks = new ArrayList<>();

         for (Node node : root) {
            if (node instanceof ExpressionStatement) {
               ExpressionStatement statement = (ExpressionStatement)node;
               AstNode nodex = statement.getExpression();
               if (nodex instanceof FunctionCall) {
                  FunctionCall f = (FunctionCall)nodex;
                  nodex = f.getTarget();
                  if (nodex instanceof PropertyGet) {
                     PropertyGet p = (PropertyGet)nodex;
                     if (name(p.getTarget(), "MMCREvents") && p.getProperty().getIdentifier().equals("startup")) {
                        if (f.getArguments().size() != 1 || !(f.getArguments().getFirst() instanceof FunctionNode fn)) {
                           throw invalid("expected literal startup callback");
                        }

                        callbacks.add(fn);
                     }
                  }
               }
            }
         }

         if (callbacks.size() != 1) {
            throw invalid("expected one MMCREvents.startup callback");
         } else {
            FunctionNode fn = callbacks.getFirst();
            if (fn.getParams().size() == 1 && name((AstNode)fn.getParams().getFirst(), "event")) {
               Map<String, MmcrStartupSource.Machine> machines = new LinkedHashMap<>();
               Map<String, List<MmcrStartupSource.Call>> chains = new LinkedHashMap<>();
               List<MmcrStartupSource.Call> workstations = new ArrayList<>();
               List<Call> screenText = new ArrayList<>();

               for (Node nodex : fn.getBody()) {
                  if (!(nodex instanceof EmptyStatement) && !(nodex instanceof VariableDeclaration)) {
                     if (!(nodex instanceof ExpressionStatement statement)) {
                        throw invalid("dynamic startup statement requires external editing");
                     }

                     List<MmcrStartupSource.Call> calls = chain(statement.getExpression());
                     MmcrStartupSource.Call first = calls.getFirst();
                     if (first.name().equals("registerControllerScreenText") && calls.size() == 1 && first.args().size() == 2
                           && first.args().getFirst() instanceof StringLiteral) {
                        screenText.add(first);
                        continue;
                     }
                     if (Set.of("createLevelType", "createLevel", "registerModifier", "registerModifierItem", "limitModifierItems").contains(first.name())) continue;
                     if (!first.name().equals("addMachineWorkstation") && !first.name().equals("addRecipePoolWorkstation")) {
                        if (!first.name().equals("createMachine")
                           || first.args().size() != 1
                           || !calls.getLast().name().equals("register")
                           || !calls.getLast().args().isEmpty()) {
                           throw invalid("unsupported startup builder statement");
                        }

                        String id = id(literal(first.args().getFirst()));
                        List<String> pools = new ArrayList<>();
                        boolean safe = true;

                        for (MmcrStartupSource.Call c : calls.subList(1, calls.size() - 1)) {
                           if (c.name().equals("recipePool")) {
                              for (AstNode arg : c.args()) {
                                 pools.add(id(literal(arg)));
                              }
                            } else if (!literalMethods().contains(c.name())) {
                              safe = false;
                           }

                           if (c.args()
                              .stream()
                              .anyMatch(a -> !(a instanceof StringLiteral) && !(a instanceof NumberLiteral) && !(a instanceof KeywordLiteral))) {
                              safe = false;
                           }
                        }

                        int start = statement.getExpression().getAbsolutePosition();
                        int end = start + statement.getExpression().getLength();
                        String span = source.substring(start, end);
                        if (span.contains("//") || span.contains("/*")) {
                           safe = false;
                        }

                        if (machines.putIfAbsent(id, new MmcrStartupSource.Machine(start, end, List.copyOf(pools), safe)) != null) {
                           throw invalid("duplicate machine ID: " + id);
                        }

                        chains.put(id, calls);
                     } else {
                        if (calls.size() != 1 || first.args().size() != 2) {
                           throw invalid("dynamic workstation binding");
                        }

                        literal(first.args().getFirst());
                        literal(first.args().getLast());
                        workstations.add(first);
                     }
                  }
               }

               return new MmcrStartupSource.Script(fn, machines, chains, workstations, screenText);
            } else {
               throw invalid("nonstandard startup event variable requires external editing");
            }
         }
      }
   }

   public static String create(String source, String machineId, String template, String title, String pool) {
      id(machineId);
      if (!pool.isBlank()) {
         id(pool);
      }

      if (!title.isBlank() && title.length() <= 160) {
         MmcrStartupSource.Script script = inspect(source);
         if (script.machines().containsKey(machineId)) {
            throw invalid("machine already exists: " + machineId);
         } else {
            String builder;
            if (MmcrStructureDocument.isPreset(template)) {
               builder = "event.createMachine("
                  + quote(machineId)
                  + ")"
                  + (pool.isBlank() ? "" : ".recipePool(" + quote(pool) + ")")
                  + ".localizedName("
                  + quote(title)
                  + ").factoryThreads(1)"
                  + (template.equals(MmcrStructureDocument.EXPANDABLE) ? ".expandableStructure(true)" : "")
                  + ".register()";
            } else {
               MmcrStartupSource.Machine original = script.machines().get(template);
               if (original == null || !original.safeClone()) {
                  throw invalid("template has unaudited callbacks or nonliteral settings; use the standard template");
               }

               List<MmcrStartupSource.Edit> edits = new ArrayList<>();
               List<MmcrStartupSource.Call> chain = script.chains().get(template);
               AstNode firstId = chain.getFirst().args().getFirst();
               edits.add(edit(firstId, quote(machineId)));
               boolean titled = false;

               for (MmcrStartupSource.Call call : chain) {
                  if (call.name().equals("recipePool")) {
                     edits.add(pool.isBlank() ? removeCall(source, call) : arguments(call, quote(pool)));
                  }

                  if (isDisplayNameMethod(call.name())) {
                     PropertyGet target = (PropertyGet)call.node().getTarget();
                     edits.add(edit(target.getProperty(), "localizedName"));
                     edits.add(arguments(call, quote(title)));
                     titled = true;
                  }
               }

               if (!titled) {
                  int position = chain.getLast().node().getTarget().getAbsolutePosition();
                  PropertyGet register = (PropertyGet)chain.getLast().node().getTarget();
                  position = register.getTarget().getAbsolutePosition() + register.getTarget().getLength();
                  edits.add(new MmcrStartupSource.Edit(position, position, ".localizedName(" + quote(title) + ")"));
               }

               builder = apply(source, edits)
                  .substring(original.start(), original.end() + edits.stream().mapToInt(e -> e.value().length() - (e.end() - e.start())).sum());
            }

            int end = script.callback().getBody().getAbsolutePosition() + script.callback().getBody().getLength() - 1;
            String newline = source.contains("\r\n") ? "\r\n" : "\n";
            String result = source.substring(0, end)
               + newline
               + "    "
               + builder
               + ";"
               + newline
               + (pool.isBlank() ? "" : "    event.addMachineWorkstation(" + quote(machineId) + ", " + quote(pool) + ");" + newline)
               + source.substring(end);
            return formatProperties(result, machineId);
         }
      } else {
         throw invalid("machine name requires 1..160 characters");
      }
   }

   public static String bind(String source, JsonObject bindings) {
      MmcrStartupSource.Script script = inspect(source);
      List<MmcrStartupSource.Edit> edits = new ArrayList<>();
      String statementBreak = ";" + (source.contains("\r\n") ? "\r\n" : "\n") + "    ";

      for (Entry<String, JsonElement> entry : bindings.entrySet()) {
         List<MmcrStartupSource.Call> chain = script.chains().get(entry.getKey());
         if (chain == null) {
            throw invalid("machine not found: " + entry.getKey());
         }

         List<String> pools = new ArrayList<>();

         for (JsonElement p : entry.getValue().getAsJsonArray()) {
            pools.add(id(p.getAsString()));
         }

         if (pools.size() > 64 || new HashSet<>(pools).size() != pools.size()) {
            throw invalid("select 0..64 distinct pools");
         }

         List<MmcrStartupSource.Call> calls = chain.stream().filter(c -> c.name().equals("recipePool")).toList();
         if (calls.size() > 1) {
            throw invalid("binding requires at most one literal recipePool call");
         }

         String args = String.join(", ", pools.stream().map(MmcrStartupSource::quote).toList());
         if (calls.isEmpty() && !pools.isEmpty()) {
            PropertyGet register = (PropertyGet)chain.getLast().node().getTarget();
            int end = register.getTarget().getAbsolutePosition() + register.getTarget().getLength();
            edits.add(new MmcrStartupSource.Edit(end, end, ".recipePool(" + args + ")"));
         } else if (!calls.isEmpty() && !script.machines().get(entry.getKey()).pools().equals(pools)) {
            edits.add(pools.isEmpty() ? removeCall(source, calls.getFirst()) : arguments(calls.getFirst(), args));
         }

         List<MmcrStartupSource.Call> workstations = script.workstations()
            .stream()
            .filter(workstation -> workstation.name().equals("addMachineWorkstation") && literal(workstation.args().getFirst()).equals(entry.getKey()))
            .toList();
         String replacement = pools.stream()
            .map(p -> "event.addMachineWorkstation(" + quote(entry.getKey()) + "," + quote(p) + ")")
            .collect(Collectors.joining(statementBreak));
         List<String> stations = workstations.stream().map(w -> literal(w.args().getLast())).toList();
         if (!stations.equals(pools)) {
            if (workstations.isEmpty()) {
               int end = chain.getLast().node().getAbsolutePosition() + chain.getLast().node().getLength();
               edits.add(new MmcrStartupSource.Edit(end, end, statementBreak + replacement));
            } else {
               edits.add(edit(workstations.getFirst().node(), replacement));

               for (int i = 1; i < workstations.size(); i++) {
                  edits.add(edit(workstations.get(i).node(), ""));
               }
            }
         }
      }

      String result = apply(source, edits);
      var updated = inspect(result);
      List<Edit> formatting = new ArrayList<>();
      for (String id : bindings.keySet()) lineBreakCalls(result, updated.chains().get(id), formatting);
      return apply(result, formatting);
   }

   private static List<MmcrStartupSource.Call> chain(AstNode node) {
      List<MmcrStartupSource.Call> result = new ArrayList<>();

      while (!name(node, "event")) {
         if (!(node instanceof FunctionCall f) || !(f.getTarget() instanceof PropertyGet p)) {
            throw invalid("dynamic startup expression");
         }

         result.addFirst(new MmcrStartupSource.Call(f, p.getProperty().getIdentifier(), f.getArguments()));
         node = p.getTarget();
      }

      return result;
   }

   private static MmcrStartupSource.Edit arguments(MmcrStartupSource.Call c, String value) {
      if (c.args().isEmpty()) {
         int end = c.node().getAbsolutePosition() + c.node().getLength() - 1;
         return new MmcrStartupSource.Edit(end, end, value);
      } else {
         AstNode first = c.args().getFirst();
         AstNode last = c.args().getLast();
         int end = last instanceof FunctionNode ? c.node().getAbsolutePosition() + c.node().getRp()
            : last.getAbsolutePosition() + last.getLength();
         return new MmcrStartupSource.Edit(first.getAbsolutePosition(), end, value);
      }
   }

   private static MmcrStartupSource.Edit removeCall(String source, MmcrStartupSource.Call c) {
      PropertyGet target = (PropertyGet)c.node().getTarget();
      int start = target.getProperty().getAbsolutePosition() - 1;
      if (start >= 0 && source.charAt(start) == '.') {
         return new MmcrStartupSource.Edit(start, c.node().getAbsolutePosition() + c.node().getLength(), "");
      } else {
         throw invalid("cannot remove recipePool call");
      }
   }

   private static MmcrStartupSource.Edit edit(AstNode n, String v) {
      return new MmcrStartupSource.Edit(n.getAbsolutePosition(), n.getAbsolutePosition() + n.getLength(), v);
   }

   private static String apply(String source, List<MmcrStartupSource.Edit> edits) {
      edits.sort(Comparator.comparingInt(MmcrStartupSource.Edit::start).reversed());
      StringBuilder result = new StringBuilder(source);
      int previous = source.length();

      for (MmcrStartupSource.Edit e : edits) {
         if (e.end() > previous) {
            throw invalid("overlapping source edits");
         }

         result.replace(e.start(), e.end(), e.value());
         previous = e.start();
      }

      return result.toString();
   }

   private static boolean name(AstNode n, String value) {
      if (n instanceof Name a && a.getIdentifier().equals(value)) {
         return true;
      }

      return false;
   }

   private static String literal(AstNode n) {
      if (n instanceof StringLiteral s) {
         return s.getValue();
      } else {
         throw invalid("expected string literal");
      }
   }

   private static String quote(String v) {
      return new JsonPrimitive(v).toString();
   }

   private static String id(String v) {
      if (!v.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
         throw invalid("invalid ID: " + v);
      } else {
         return v;
      }
   }

   private static IllegalArgumentException invalid(String v) {
      return new IllegalArgumentException(v);
   }

   public static JsonArray declarations(String source, String id) {
      return declarations(source, id, inspect(source));
   }

   static void addOpenMetadata(JsonObject result, String source, String id) {
      var script = inspect(source);
      result.add("properties", declarations(source, id, script));
      result.add("screenText", screenText(source, id, script));
      result.add("smartModifiers", smartModifiers(source, script.chains().get(id)));
      result.addProperty("sourceOwnedBehavior", !script.machines().get(id).safeClone());
   }

   private static JsonArray declarations(String source, String id, Script script) {
      List<MmcrStartupSource.Call> calls = script.chains().get(id);
      if (calls == null) {
         throw invalid("machine not found: " + id);
      } else {
         JsonArray result = new JsonArray();

         for (int i = 1; i < calls.size() - 1; i++) {
            MmcrStartupSource.Call c = calls.get(i);
            if (retiredProperty(c.name())) continue;
            JsonObject row = new JsonObject();
            row.addProperty("index", i);
            row.addProperty("method", c.name());
            row.addProperty("group", group(c.name()));
            JsonArray args = new JsonArray();
            boolean editable = true;

            for (int argument = 0; argument < c.args().size(); argument++) {
               JsonElement value = argumentValue(source, c.name(), argument, c.args().get(argument));
               if (value == null) {
                  editable = false;
                  break;
               }

               args.add(value);
            }

            boolean verified = true;

            try {
               validateArguments(c.name(), args, false);
            } catch (IllegalArgumentException var13) {
               verified = false;
            }

            row.addProperty("editable", editable && verified && !c.name().equals("recipePool"));
            if (editable) {
               row.add("args", args);
            }

            int start = c.args().isEmpty() ? c.node().getAbsolutePosition() + c.node().getLength() - 1 : c.args().getFirst().getAbsolutePosition();
            int end = c.args().isEmpty() ? start : c.args().getLast() instanceof FunctionNode
               ? c.node().getAbsolutePosition() + c.node().getRp() : c.args().getLast().getAbsolutePosition() + c.args().getLast().getLength();
            row.addProperty("source", source.substring(start, end));
            result.add(row);
         }

         return result;
      }
   }

   public static Map<String, JsonObject> searchMetadata(String source) {
      var result = new java.util.LinkedHashMap<String, JsonObject>();
      inspect(source).chains().forEach((id, calls) -> {
         var metadata = new JsonObject();
         try {
            var role = validateRole(calls, id);
            if (role != null) metadata.addProperty("role", role.name());
         } catch (IllegalArgumentException invalidRole) {
            metadata.addProperty("roleError", invalidRole.getMessage());
         }
         metadata.addProperty("displayNameKey", "");
         var upgradeEffects = new JsonArray();
         metadata.add("upgradeEffects", upgradeEffects);
         for (var call : calls) {
            var value = call.args().isEmpty() ? null : literalValue(call.args().getFirst());
            if (call.name().equals("allowModifier")) {
               if (call.args().size() == 1 && call.args().getFirst() instanceof StringLiteral name) upgradeEffects.add(name.getValue());
               else metadata.addProperty("upgradeBindingsUnknown", true);
            }
            if (isDisplayNameMethod(call.name())) {
               metadata.remove("displayNameKey");
               if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                  metadata.add("displayNameKey", value);
               }
            }
         }
         result.put(id, metadata);
      });
      return result;
   }

   private static JsonElement literalValue(AstNode node) {
      if (node instanceof StringLiteral s) {
         return new JsonPrimitive(s.getValue());
      } else if (node instanceof NumberLiteral n) {
         return new JsonPrimitive(new BigDecimal(n.getValue()));
      } else if (node instanceof KeywordLiteral k) {
         return (JsonElement)(switch (k.getType()) {
            case 42 -> JsonNull.INSTANCE;
            default -> null;
            case 44 -> new JsonPrimitive(false);
            case 45 -> new JsonPrimitive(true);
         });
      } else {
         if (node instanceof UnaryExpression u && u.getOperator() == 29 && u.getOperand() instanceof NumberLiteral n) {
            return new JsonPrimitive(new BigDecimal(n.getValue()).negate());
         }

         return null;
      }
   }

   private static JsonElement argumentValue(String source, String method, int index, AstNode node) {
      if (scriptArgument(method, index)) {
         return new JsonPrimitive(MmcrScriptSyntax.lastArgument(source, (FunctionCall) node.getParent()));
      }
      return literalValue(node);
   }

   public static boolean isDisplayNameMethod(String method) {
      return method.equals("localizedName") || method.equals("displayNameKey");
   }

   public static String group(String method) {
      if (isDisplayNameMethod(method)) {
         return "identity";
      } else if (!Set.of("controllerSpec", "allowVerticalFacing", "requireVerticalFacing", "fullyRotationallySymmetric").contains(method)
         && !method.startsWith("controller")) {
         if (Set.of("appearance", "machineBasicBlock", "formedPortBaseTexture").contains(method)) {
            return "appearance";
         } else if (method.equals("runningSound") || method.equals("finishSound")) {
            return "sounds";
         } else if (method.equals("recipePool")) {
            return "workstations";
         } else if (Set.of("role", "host", "module").contains(method)) {
            return "modules";
         } else {
            return Set.of("factoryThreads", "allowModifier", "allowModifiers", "allowMultithreading", "allowParallelism", "maxParallelAmount", "maxParallelism", "expandableStructure")
                  .contains(method)
               ? "runtime"
               : "advanced";
         }
      } else {
         return "controller";
      }
   }

   public static JsonArray editableProperties(JsonArray declarations) {
      JsonArray result = new JsonArray();

      for (JsonElement element : declarations) {
         JsonObject row = element.getAsJsonObject();
         if (!row.has("editable") || row.get("editable").getAsBoolean()) {
            JsonObject value = new JsonObject();
            value.add("method", row.get("method"));
            value.add("args", row.getAsJsonArray("args").deepCopy());
            result.add(value);
         }
      }

      return result;
   }

   static String renameMachine(String source, String previous, String next) {
      id(next);
      var script = inspect(source);
      if (script.machines().containsKey(next)) throw invalid("machine ID already exists: " + next);
      List<Edit> edits = new ArrayList<>();
      var chain = script.chains().get(previous);
      if (chain != null) edits.add(edit(chain.getFirst().args().getFirst(), quote(next)));
      for (var calls : script.chains().values()) {
         for (var call : calls) {
            if (Set.of("host", "allowNetworkMachine").contains(call.name())) {
               for (var arg : call.args()) {
                  if (arg instanceof StringLiteral text && text.getValue().equals(previous)) edits.add(edit(arg, quote(next)));
               }
            }
         }
      }
      for (var station : script.workstations()) {
         if (station.name().equals("addMachineWorkstation") && literal(station.args().getFirst()).equals(previous)) {
            edits.add(edit(station.args().getFirst(), quote(next)));
         }
      }
      for (var handler : script.screenText()) {
         if (literal(handler.args().getFirst()).equals(previous)) edits.add(edit(handler.args().getFirst(), quote(next)));
      }
      return apply(source, edits);
   }

   static String renamePoolWorkstations(String source, JsonObject names) {
      List<Edit> edits = new ArrayList<>();
      for (var station : inspect(source).workstations()) {
         var arg = station.args().getLast();
         String pool = literal(arg);
         if (names.has(pool)) edits.add(edit(arg, quote(id(names.get(pool).getAsString()))));
      }
      return apply(source, edits);
   }

   public static JsonArray propertyChanges(JsonArray declarations, JsonArray desired) {
      Map<String, List<JsonObject>> remaining = new LinkedHashMap<>();

      for (JsonElement e : declarations) {
         JsonObject row = e.getAsJsonObject();
         if (row.get("editable").getAsBoolean()) {
            remaining.computeIfAbsent(row.get("method").getAsString(), ignored -> new ArrayList<>()).add(row);
         }
      }

      JsonArray result = new JsonArray();

      for (JsonElement ex : desired) {
         JsonObject wanted = ex.getAsJsonObject();
         List<JsonObject> candidates = remaining.get(wanted.get("method").getAsString());
         if (candidates != null && !candidates.isEmpty()) {
            JsonObject current = candidates.removeFirst();
            if (!current.getAsJsonArray("args").equals(wanted.getAsJsonArray("args"))) {
               JsonObject change = current.deepCopy();
               change.add("args", wanted.get("args").deepCopy());
               result.add(change);
            }
         } else {
            result.add(wanted.deepCopy());
         }
      }

      remaining.values().forEach(rows -> rows.forEach(row -> {
            JsonObject changex = row.deepCopy();
            changex.addProperty("remove", true);
            result.add(changex);
         }));
      return result;
   }

   public static String properties(String source, String id, JsonArray changes) {
      MmcrStartupSource.Script script = inspect(source);
      List<MmcrStartupSource.Call> calls = script.chains().get(id);
      if (calls == null) {
         throw invalid("machine not found");
      } else {
         List<MmcrStartupSource.Edit> edits = new ArrayList<>();
         StringBuilder additions = new StringBuilder();
         Set<Integer> changed = new HashSet<>();

         for (JsonElement e : changes) {
            JsonObject row = e.getAsJsonObject();
            String method = row.get("method").getAsString();
            if (retiredProperty(method)) throw invalid("此声明由来源脚本维护：" + method);
            if (method.matches("[A-Za-z][A-Za-z0-9]*") && !Set.of("createMachine", "register", "recipePool").contains(method)) {
               JsonArray args = row.getAsJsonArray("args");
               List<String> values = new ArrayList<>();

               for (int argument = 0; argument < args.size(); argument++) {
                  JsonElement value = args.get(argument);
                  if (!value.isJsonPrimitive() && !value.isJsonNull()) {
                     throw invalid("only literal arguments are editable");
                  }

                  values.add(scriptArgument(method, argument) ? value.getAsString() + "\n"
                     : value.toString());
               }

               String arguments = String.join(", ", values);
               int index = row.has("index") ? row.get("index").getAsInt() : -1;
               validateArguments(method, args, index < 0);
               if (index < 0) {
                  additions.append('.').append(method).append('(').append(arguments).append(')');
                  continue;
               }

               if (index != 0 && index < calls.size() - 1 && changed.add(index)) {
                  MmcrStartupSource.Call c = calls.get(index);
                  if (c.name().equals(method) && java.util.stream.IntStream.range(0, c.args().size())
                        .allMatch(i -> argumentValue(source, method, i, c.args().get(i)) != null)) {
                     if (row.has("remove") && row.get("remove").getAsBoolean()) {
                        PropertyGet get = (PropertyGet)c.node().getTarget();
                        int end = c.node().getAbsolutePosition() + c.node().getLength();

                        edits.add(new MmcrStartupSource.Edit(get.getTarget().getAbsolutePosition() + get.getTarget().getLength(), end, ""));
                        continue;
                     }

                     edits.add(arguments(c, arguments));
                     continue;
                  }

                  throw invalid("dynamic declaration is read-only");
               }

               throw invalid("invalid declaration index");
            }

            throw invalid("use pool bindings for recipePool");
         }

         if (!additions.isEmpty()) {
            PropertyGet register = (PropertyGet)calls.getLast().node().getTarget();
            int end = register.getTarget().getAbsolutePosition() + register.getTarget().getLength();
            edits.add(new MmcrStartupSource.Edit(end, end, additions.toString()));
         }
         return formatProperties(apply(source, edits), id);
      }
   }

   private record SmartParameter(JsonObject data, List<Call> calls) {}

   public static JsonArray smartModifiers(String source, String id) {
      return smartModifiers(source, inspect(source).chains().get(id));
   }

   private static JsonArray smartModifiers(String source, List<Call> calls) {
      var rows = new JsonArray();
      smartParameters(source, calls).forEach(parameter -> rows.add(parameter.data()));
      return rows;
   }

   private static List<SmartParameter> smartParameters(String source, List<Call> calls) {
      var parameters = new ArrayList<SmartParameter>();
      for (int index = 1; index < calls.size() - 1; index++) {
         Call start = calls.get(index);
         if (!start.name().equals("smartInterface")) continue;
         int end = index + 1;
         while (end < calls.size() - 1 && Set.of("priority", "valueType").contains(calls.get(end).name())) end++;
         if (calls.get(end).name().equals("end")) end++;
         var spans = new ArrayList<>(calls.subList(index, end));
         var data = new JsonObject();
         data.addProperty("index", index);
         var effects = new JsonArray();
         data.add("effects", effects);
         try {
            var args = start.args();
            String key = literal(args.getFirst());
            data.addProperty("name", key);
            data.addProperty("min", literalValue(args.get(1)).getAsFloat());
            data.addProperty("max", args.size() == 2 ? Float.MAX_VALUE : literalValue(args.get(2)).getAsFloat());
            data.addProperty("type", "FLOAT");
            data.addProperty("priority", 0);
            boolean editable = Set.of(2, 3).contains(args.size()) && spans.getLast().name().equals("end") && spans.getLast().args().isEmpty();
            for (var option : spans.subList(1, spans.size())) {
               if (option.name().equals("valueType")) {
                  String type = literal(option.args().getFirst()).toUpperCase(java.util.Locale.ROOT);
                  data.addProperty("type", type.equals("INT") ? "INTEGER" : type);
               } else if (option.name().equals("priority")) {
                  data.addProperty("priority", literalValue(option.args().getFirst()).getAsBigDecimal().intValueExact());
               }
            }
            for (var mapping : calls) {
               if (!mapping.name().endsWith("ByInterface") || mapping.args().isEmpty()) continue;
               if (!(mapping.args().getFirst() instanceof StringLiteral name)) {
                  editable = false;
                  continue;
               }
               if (!key.equals(name.getValue())) continue;
               spans.add(mapping);
               var effect = smartEffect(source, mapping);
               if (effect == null) editable = false;
               else effects.add(effect);
            }
            if (editable) smartDeclaration(data, "");
            else data.addProperty("readOnly", true);
         } catch (RuntimeException unsupported) {
            data.addProperty("readOnly", true);
         }
         data.addProperty("source", spans.stream().map(call -> callText(source, call)).collect(Collectors.joining("\n")));
         if (data.get("source").getAsString().matches("(?s).*(//|/\\*).*")) data.addProperty("readOnly", true);
         parameters.add(new SmartParameter(data, spans));
         index = end - 1;
      }
      var duplicates = parameters.stream().filter(row -> row.data().has("name"))
         .collect(Collectors.groupingBy(row -> row.data().get("name").getAsString(), Collectors.counting()));
      parameters.forEach(row -> {
         if (row.data().has("name") && duplicates.get(row.data().get("name").getAsString()) > 1) row.data().addProperty("readOnly", true);
      });
      return parameters;
   }

   private static String callText(String source, Call call) {
      int start = ((PropertyGet) call.node().getTarget()).getProperty().getAbsolutePosition();
      return source.substring(start, call.node().getAbsolutePosition() + call.node().getLength());
   }

   private static JsonObject smartEffect(String source, Call mapping) {
      String method = mapping.name();
      var target = MmcrModifierEffect.targets(MmcrModifierEffect.Context.SMART).stream()
         .filter(candidate -> new MmcrModifierEffect(candidate.key(), candidate.direction(),
            cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation.MULTIPLY, 0, method.contains("Chance")).smartMethod().equals(method)
            || candidate.key().equals("output") && method.matches("(fluid|chemical|heat)Output(Chance)?ByInterface"))
         .findFirst().orElse(null);
      if (target == null || !Set.of(2, 3).contains(mapping.args().size())) return null;
      var name = mapping.args().getFirst();
      int start = name.getAbsolutePosition() + name.getLength();
      int end = mapping.args().size() == 3 ? mapping.args().getLast().getAbsolutePosition()
         : mapping.node().getAbsolutePosition() + mapping.node().getRp();
      String lambda = source.substring(start, end).replaceAll("\\s+", "").replaceAll("^,|,$", "");
      if (!(mapping.args().get(1) instanceof FunctionNode function) || function.getParams().size() != 1
            || !(function.getParams().getFirst() instanceof Name parameter)) return null;
      String argumentName = parameter.getIdentifier();
      if (!Set.of(argumentName + "=>" + argumentName, "(" + argumentName + ")=>" + argumentName,
         argumentName + "=>1/" + argumentName, "(" + argumentName + ")=>1/" + argumentName).contains(lambda)) return null;
      String operation = "MULTIPLY";
      if (mapping.args().size() == 3) {
         var argument = mapping.args().getLast();
         String token = source.substring(argument.getAbsolutePosition(), argument.getAbsolutePosition() + argument.getLength()).replaceAll("\\s+", "");
         if (!token.matches("(?:MMCR\\.getAPI\\(\\)|event\\.getAPI\\(\\))\\.modifierOperation\\(\\)\\.[A-Z_]+")) return null;
         operation = token.substring(token.lastIndexOf('.') + 1);
      }
      boolean speed = lambda.endsWith("=>1/" + argumentName);
      if (speed && (!target.key().equals("duration") || !operation.equals("MULTIPLY"))) return null;
      var effect = new MmcrModifierEffect(target.key(), target.direction(),
         cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.Operation.valueOf(operation), 1, method.contains("Chance"));
      effect.validate(MmcrModifierEffect.Context.SMART);
      var row = effect.json();
      row.addProperty("speed", speed);
      return row;
   }

   private static String smartDeclaration(JsonObject row, String indent) {
      String name = row.get("name").getAsString();
      String type = row.get("type").getAsString();
      float min = row.get("min").getAsFloat(), max = row.get("max").getAsFloat();
      int priority = row.has("priority") ? row.get("priority").getAsBigDecimal().intValueExact() : 0;
      if (name.isBlank() || name.length() > 120 || !Set.of("FLOAT", "INTEGER").contains(type))
         throw invalid("请填写有效的参数名称和类型");
      new cn.howxu.mmcr.api.machine.SmartInterfaceType(name, min, max, priority,
         cn.howxu.mmcr.api.machine.SmartInterfaceType.ValueType.valueOf(type));
      var script = new StringBuilder(indent).append(".smartInterface(").append(quote(name)).append(", ")
         .append(min).append(", ").append(max).append(").valueType(").append(quote(type)).append(")");
      if (priority != 0) script.append(".priority(").append(priority).append(")");
      script.append(".end()");
      for (var value : row.getAsJsonArray("effects")) {
         var entry = value.getAsJsonObject();
         var effect = MmcrModifierEffect.read(entry);
         effect.validate(MmcrModifierEffect.Context.SMART);
         boolean speed = entry.has("speed") && entry.get("speed").getAsBoolean();
         if (speed && (!effect.target().equals("duration") || !effect.operation().name().equals("MULTIPLY") || min <= 0 || !Float.isFinite(1 / min))
               || effect.operation().name().equals("DIVIDE") && min <= 0 && max >= 0) {
            throw invalid("处理速度范围必须为正数，除法范围不能包含零");
         }
         script.append(indent).append('.').append(effect.smartMethod()).append('(').append(quote(name)).append(", ")
            .append(speed ? "value => 1 / value" : "value => value");
         if (!effect.operation().name().equals("MULTIPLY")) script.append(", event.getAPI().modifierOperation().").append(effect.operation().name());
         script.append(')');
      }
      return script.toString();
   }

   static String smartModifiers(String source, String id, JsonArray changes) {
      var calls = inspect(source).chains().get(id);
      var parameters = smartParameters(source, calls);
      var names = new HashSet<String>();
      boolean dynamicName = false;
      for (var parameter : parameters) {
         if (parameter.data().has("name")) names.add(parameter.data().get("name").getAsString());
         else dynamicName = true;
      }
      var edits = new ArrayList<Edit>();
      var matched = new HashSet<String>();
      String indent = (source.contains("\r\n") ? "\r\n" : "\n") + "        ";
      var added = new StringBuilder();
      for (var value : changes) {
         var row = value.getAsJsonObject();
         boolean remove = row.has("remove") && row.get("remove").getAsBoolean();
         if (row.has("index")) {
            String name = row.get("name").getAsString();
            var previous = parameters.stream().filter(parameter -> row.get("name").equals(parameter.data().get("name"))).findFirst()
               .orElseThrow(() -> invalid("智能参数来源已变化"));
            if (!matched.add(name) || previous.data().has("readOnly"))
               throw invalid("该智能参数由来源脚本维护");
            for (var call : previous.calls()) {
               var property = (PropertyGet) call.node().getTarget();
               var receiver = property.getTarget();
               int start = receiver.getAbsolutePosition() + receiver.getLength();
               int end = call.node().getAbsolutePosition() + call.node().getLength();
               String prefix = source.substring(start, property.getProperty().getAbsolutePosition());
               if (!prefix.matches("\\s*\\.\\s*")) throw invalid("智能参数含有需要保留的来源注释");
               edits.add(new Edit(start, end, ""));
            }
         } else if (remove || dynamicName || !names.add(row.get("name").getAsString())) {
            throw invalid("智能参数名称重复或由来源脚本决定");
         }
         if (!remove) added.append(smartDeclaration(row, indent));
      }
      if (!added.isEmpty()) {
         var receiver = ((PropertyGet) calls.getLast().node().getTarget()).getTarget();
         int end = receiver.getAbsolutePosition() + receiver.getLength();
         edits.add(new Edit(end, end, added.toString()));
      }
      String next = apply(source, edits);
      inspect(next);
      return next;
   }

   static String upgradeAllowlist(String source, String id, JsonObject changes) {
      var calls = inspect(source).chains().get(id);
      var edits = new ArrayList<Edit>();
      var added = new StringBuilder();
      String indent = (source.contains("\r\n") ? "\r\n" : "\n") + "        ";
      for (var change : changes.entrySet()) {
         String effect = id(change.getKey());
         var matching = calls.stream().filter(call -> call.name().equals("allowModifier") && call.args().size() == 1
            && call.args().getFirst() instanceof StringLiteral name && name.getValue().equals(effect)).toList();
         if (change.getValue().getAsBoolean()) {
            if (matching.isEmpty()) added.append(indent).append(".allowModifier(").append(quote(effect)).append(')');
         } else for (var call : matching) {
            edits.add(removeCall(source, call));
         }
      }
      if (!added.isEmpty()) {
         var receiver = ((PropertyGet) calls.getLast().node().getTarget()).getTarget();
         int end = receiver.getAbsolutePosition() + receiver.getLength();
         edits.add(new Edit(end, end, added.toString()));
      }
      String next = apply(source, edits);
      inspect(next);
      return next;
   }

   public static boolean retiredProperty(String method) {
      return Set.of("networkInterface", "allowNetworkMachine", "smartInterface", "shareSmartInterface", "priority", "valueType", "end",
         "requestProcess", "requestFailed")
         .contains(method) || method.endsWith("ByInterface");
   }

   static List<String> hostsAccepting(String source, String id) {
      if (source.isBlank()) return List.of();
      var hosts = new ArrayList<String>();
      inspect(source).chains().forEach((machine, calls) -> {
         if (calls.stream().filter(call -> call.name().equals("host")).flatMap(call -> call.args().stream())
               .anyMatch(arg -> arg instanceof StringLiteral literal && literal.getValue().equals(id))) hosts.add(machine);
      });
      return hosts;
   }

   private static String formatProperties(String source, String id) {
      var calls = inspect(source).chains().get(id);
      validateRole(calls, id);
      var methods = calls.stream().map(Call::name).collect(java.util.stream.Collectors.toSet());
      if (methods.stream().anyMatch(method -> behaviorConflict(method, methods)))
         throw invalid("Tick 行为与配方行为及其服务端 Tick 前后回调互斥：" + id);
      List<Edit> edits = new ArrayList<>();
      lineBreakCalls(source, calls, edits);
      return apply(source, edits);
   }

   private static void lineBreakCalls(String source, List<Call> calls, List<Edit> edits) {
      String continuation = (source.contains("\r\n") ? "\r\n" : "\n") + "        .";
      for (var call : calls.subList(1, calls.size())) {
         if (retiredProperty(call.name())) continue;
         var property = (PropertyGet)call.node().getTarget();
         var receiver = property.getTarget();
         int start = receiver.getAbsolutePosition() + receiver.getLength();
         int end = property.getProperty().getAbsolutePosition();
         if (source.substring(start, end).matches("\\h*\\.\\h*")) {
            edits.add(new Edit(start, end, continuation));
         }
      }
   }

   static MachineRole staticRole(String source, String id) {
      var calls = inspect(source).chains().get(id);
      return calls == null ? null : validateRole(calls, id);
   }

   static boolean expandable(String source, String id) {
      return inspect(source).chains().get(id).stream().filter(call -> call.name().equals("expandableStructure"))
         .reduce((first, last) -> last).map(call -> call.args().isEmpty()
            || !new JsonPrimitive(false).equals(literalValue(call.args().getFirst()))).orElse(false);
   }

   private static MachineRole validateRole(List<MmcrStartupSource.Call> calls, String id) {
      MachineRole role = null;
      boolean host = false;
      boolean module = false;
      for (var call : calls) {
         var args = call.args();
         switch (call.name()) {
            case "role" -> {
               if (args.size() != 1 || !(args.getFirst() instanceof StringLiteral value)) return null;
               role = MachineRole.valueOf(value.getValue().toUpperCase(java.util.Locale.ROOT));
            }
            case "host" -> {
               for (var arg : args) {
                  if (arg instanceof StringLiteral) host = true;
                  else if (literalValue(arg) != JsonNull.INSTANCE) return null;
               }
            }
            case "module" -> {
               var value = args.isEmpty() ? new JsonPrimitive(true) : literalValue(args.getFirst());
               if (args.size() > 1 || !(value instanceof JsonPrimitive flag) || !flag.isBoolean()) return null;
               module = flag.getAsBoolean();
            }
         }
      }
      if ((role == MachineRole.NORMAL && (host || module)) || (host && (module || role == MachineRole.MODULE))
            || (role == MachineRole.HOST && module)) {
         throw invalid("Machine roles are mutually exclusive for " + id + ": choose one of NORMAL, HOST or MODULE");
      }
      if (role == MachineRole.HOST && !host) {
         throw invalid("HOST role for " + id + " requires at least one accepted module ID in host(...)");
      }
      return role != null ? role : module ? MachineRole.MODULE : host ? MachineRole.HOST : MachineRole.NORMAL;
   }

   public static List<String> literalMethods() {
      return List.of(
         "factoryThreads",
         "allowModifier",
         "allowMultithreading",
         "allowParallelism",
         "maxParallelAmount",
         "expandableStructure",
         "role",
         "host",
         "module",
         "localizedName",
         "displayNameKey",
         "appearance",
         "machineBasicBlock",
         "controllerBaseTexture",
         "controllerIdleOverlayTexture",
         "controllerActiveOverlayTexture",
         "formedPortBaseTexture",
         "controllerTooltip",
         "allowVerticalFacing",
         "requireVerticalFacing",
         "fullyRotationallySymmetric",
         "runningSound",
         "finishSound"
      );
   }

   public static JsonArray newArguments(String method) {
      JsonArray args = new JsonArray();
      String types = argumentTypes(method, args, true);
      args = new JsonArray();

      for (char type : types.toCharArray()) {
         if (type == 's') {
            args.add("");
         } else if (type == 'b') {
            args.add(false);
         } else {
            args.add(1);
         }
      }

      return args;
   }

   private static String argumentTypes(String method, JsonArray args, boolean adding) {
      return switch (method) {
         case "preServerTick", "postServerTick", "tickBehavior", "recipeBehavior" -> "c";
         case "controllerSpec" -> "x";
         case "localizedName", "displayNameKey", "role", "allowModifier", "runningSound", "finishSound", "controllerBaseTexture", "formedPortBaseTexture", "controllerIdleOverlayTexture", "controllerActiveOverlayTexture", "appearance", "machineBasicBlock" -> "s";
         case "allowModifiers" -> {
            if (adding) throw invalid("请用 allowModifier(ID) 配置修饰符");
            yield args.isEmpty() ? "" : "b";
         }
         case "allowMultithreading", "allowParallelism", "allowVerticalFacing", "requireVerticalFacing", "fullyRotationallySymmetric" ->
            !adding && args.isEmpty() ? "" : "b";
         case "module", "expandableStructure" -> args.isEmpty() ? "" : "b";
         case "factoryThreads", "maxParallelAmount", "maxParallelism" -> "i";
         case "host", "controllerTooltip" -> "s".repeat(args.size());
         default -> throw invalid("complex or unverified declaration requires definition source: " + method);
      };
   }

   public static void validateArguments(String method, JsonArray args, boolean adding) {
      String types = argumentTypes(method, args, adding);
      if (args.size() == types.length() && args.size() <= 64) {
         for (int i = 0; i < args.size(); i++) {
            JsonElement value = args.get(i);
            if (!value.isJsonPrimitive()) {
               throw invalid("literal value required for " + method);
            }

            JsonPrimitive p = value.getAsJsonPrimitive();

            boolean var10000 = switch (types.charAt(i)) {
               case 'b' -> {
                  boolean var16 = p.isBoolean();
                  yield var16;
               }
               case 'i' -> {
                  boolean var15;
                  try {
                     p.getAsBigDecimal().longValueExact();
                     var15 = p.isNumber();
                  } catch (RuntimeException var11) {
                     var15 = false;
                     yield var15;
                  }

                  yield var15;
               }
               case 's' -> p.isString();
               case 'c', 'x' -> p.isString() && MmcrScriptSyntax.argument(p.getAsString(), types.charAt(i) == 'c');
               default -> {
                  boolean e = false;
                  yield e;
               }
            };

            boolean valid = var10000;
            if (!valid) {
               throw invalid("invalid argument " + (i + 1) + " for " + method);
            }
            if (i == 0 && method.equals("allowModifier")) id(p.getAsString());
            if (method.equals("role") && !Set.of("NORMAL", "HOST", "MODULE").contains(p.getAsString().toUpperCase(java.util.Locale.ROOT)))
               throw invalid("role must be NORMAL, HOST or MODULE");

            if (types.charAt(i) == 'i' && !Set.of("maxParallelAmount", "maxParallelism").contains(method)) {
               try {
                  p.getAsBigDecimal().intValueExact();
               } catch (ArithmeticException var10) {
                  throw invalid("integer overflow for " + method);
               }
            }
         }
      } else {
         throw invalid("invalid argument count for " + method);
      }
   }

   public static String delete(String source, String id) {
      MmcrStartupSource.Script script = inspect(source);
      MmcrStartupSource.Machine machine = script.machines().get(id);
      if (machine == null) {
         throw invalid("machine not found");
      } else {
         List<MmcrStartupSource.Edit> edits = new ArrayList<>();
         edits.add(new MmcrStartupSource.Edit(machine.start(), machine.end(), ""));

         for (MmcrStartupSource.Call c : script.workstations()) {
            if (c.name().equals("addMachineWorkstation") && literal(c.args().getFirst()).equals(id)) {
               edits.add(edit(c.node(), ""));
            }
         }
         for (Call handler : script.screenText()) {
            if (literal(handler.args().getFirst()).equals(id)) edits.add(edit(handler.node(), ""));
         }

         String result = apply(source, edits);
         inspect(result);
         return result;
      }
   }

   public static boolean hasSourceOwnedBehavior(String source, String id) {
      MmcrStartupSource.Script script = inspect(source);
      MmcrStartupSource.Machine machine = script.machines().get(id);
      if (machine == null) {
         throw invalid("machine not found: " + id);
      } else {
         return !machine.safeClone();
      }
   }

   public static boolean scriptMethod(String method) {
      return Set.of("preServerTick", "postServerTick", "tickBehavior", "recipeBehavior", "controllerSpec").contains(method);
   }

   private static boolean behaviorConflict(String method, Set<String> configured) {
      var recipe = Set.of("recipeBehavior", "preServerTick", "postServerTick");
      return method.equals("tickBehavior") ? !java.util.Collections.disjoint(recipe, configured)
         : recipe.contains(method) && configured.contains("tickBehavior");
   }

   private static boolean scriptArgument(String method, int index) {
      return index == 0 && scriptMethod(method);
   }

   public static JsonArray screenText(String source, String id) {
      return screenText(source, id, inspect(source));
   }

   private static JsonArray screenText(String source, String id, Script script) {
      var entries = new JsonArray();
      for (Call handler : script.screenText()) {
         if (literal(handler.args().getFirst()).equals(id)) entries.add(MmcrScriptSyntax.lastArgument(source, handler.node()));
      }
      return entries;
   }

   public static void validateScreenText(JsonArray entries) {
      if (entries.size() > 64) throw invalid("控制器文本回调最多 64 条");
      for (var entry : entries) {
         if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString() || !MmcrScriptSyntax.argument(entry.getAsString(), true))
            throw invalid("控制器文本需要一个函数或函数引用");
      }
   }

   static String screenText(String source, String id, JsonArray entries) {
      validateScreenText(entries);
      var script = inspect(source);
      var matches = script.screenText().stream().filter(handler -> literal(handler.args().getFirst()).equals(id)).toList();
      var edits = new ArrayList<Edit>();
      String newline = source.contains("\r\n") ? "\r\n" : "\n";
      for (int index = 0; index < matches.size(); index++) {
         var match = matches.get(index);
         if (index < entries.size()) edits.add(arguments(match, quote(id) + ", " + entries.get(index).getAsString() + newline));
         else edits.add(edit(match.node(), ""));
      }
      if (entries.size() > matches.size()) {
         int end = script.callback().getBody().getAbsolutePosition() + script.callback().getBody().getLength() - 1;
         var appended = new StringBuilder();
         for (int index = matches.size(); index < entries.size(); index++) {
            appended.append(newline).append("    event.registerControllerScreenText(").append(quote(id)).append(", ")
               .append(entries.get(index).getAsString()).append(newline).append("    );");
         }
         edits.add(new Edit(end, end, appended.append(newline).toString()));
      }
      String result = apply(source, edits);
      inspect(result);
      return result;
   }

   private static final Set<String> ADVANCED_REGISTRATIONS = Set.of(
      "createLevelType", "createLevel", "registerModifier", "registerModifierItem");

   private record Registration(JsonObject data, AstNode node) {}

   private static Map<String, Registration> advancedRegistrations(String source, Script script) {
      var result = new LinkedHashMap<String, Registration>();
      for (Node node : script.callback().getBody()) {
         if (!(node instanceof ExpressionStatement statement)) continue;
         var calls = chain(statement.getExpression());
         var first = calls.getFirst();
         String method = first.name();
         if (!ADVANCED_REGISTRATIONS.contains(method)) continue;
         try {
            String id = id(literal(first.args().getFirst()));
            var data = new JsonObject();
            data.addProperty("method", method);
            data.addProperty("id", id);
            if (method.startsWith("create")) {
               if (first.args().size() != 1 || !calls.getLast().name().equals("register")
                     || !calls.getLast().args().isEmpty()) continue;
               for (var call : calls.subList(1, calls.size() - 1)) {
                  if (call.args().size() != 1) throw invalid("complex registration");
                  var arg = call.args().getFirst();
                  if (call.name().equals("modifier")) data.addProperty("modifier", MmcrScriptSyntax.lastArgument(source, call.node()));
                  else if (Set.of("type", "displayName", "displayNameKey", "state", "priority").contains(call.name())) {
                     var value = literalValue(arg);
                     if (value == null) throw invalid("dynamic registration");
                     data.add(call.name(), value);
                  } else throw invalid("complex registration");
               }
            } else {
               if (first.args().size() != 2 || calls.size() != 1) continue;
               if (method.equals("registerModifier")) data.addProperty("definition", MmcrScriptSyntax.lastArgument(source, first.node()));
               else data.addProperty("modifier", id(literal(first.args().getLast())));
            }
            registrationSource(data);
            String key = method + " " + id;
            var previous = result.putIfAbsent(key, new Registration(data, statement.getExpression()));
            if (previous != null) previous.data().addProperty("ambiguous", true);
         } catch (RuntimeException unsupported) {
            // Dynamic declarations stay in their source, outside the literal editor.
         }
      }
      return result;
   }

   public static JsonArray advancedRegistrations(String source) {
      var rows = new JsonArray();
      advancedRegistrations(source, inspect(source)).values().forEach(row -> rows.add(row.data()));
      return rows;
   }

   static String advancedRegistrations(String source, JsonArray changes) {
      var script = inspect(source);
      var registrations = advancedRegistrations(source, script);
      var edits = new ArrayList<Edit>();
      var added = new StringBuilder();
      var keys = new HashSet<String>();
      String newline = source.contains("\r\n") ? "\r\n" : "\n";
      for (var value : changes) {
         var row = value.getAsJsonObject();
         String key = row.get("method").getAsString() + " " + row.get("id").getAsString();
         if (!keys.add(key)) throw invalid("重复修改注册项 " + key);
         String code = registrationSource(row);
         var existing = registrations.get(key);
         boolean replacing = row.has("hash");
         if (existing != null && existing.data().has("ambiguous")) throw invalid("注册项来源不唯一：" + key);
         if (existing != null && replacing) edits.add(edit(existing.node(), code));
         else if (existing == null && !replacing) added.append(newline).append("    ").append(code).append(';');
         else throw invalid("注册项已存在或来源已变更：" + key);
      }
      if (!added.isEmpty()) {
         int end = script.callback().getBody().getAbsolutePosition() + script.callback().getBody().getLength() - 1;
         edits.add(new Edit(end, end, added.append(newline).toString()));
      }
      String result = apply(source, edits);
      inspect(result);
      return result;
   }

   private static String registrationSource(JsonObject data) {
      String method = data.get("method").getAsString();
      String key = id(data.get("id").getAsString());
      String head = "event." + method + "(" + quote(key);
      return switch (method) {
         case "createLevelType" -> {
            String name = text(data, "displayName");
            String translation = text(data, "displayNameKey");
            yield head + ")" + (name.isBlank() ? "" : ".displayName(" + quote(name) + ")")
                  + (translation.isBlank() ? "" : ".displayNameKey(" + quote(translation) + ")") + ".register()";
         }
         case "createLevel" -> {
            String state = text(data, "state");
            if (state.isBlank() || state.length() > 1024) throw invalid("需要有效的等级方块状态");
            String type = id(text(data, "type"));
            int priority = data.has("priority") ? data.get("priority").getAsBigDecimal().intValueExact() : 0;
            String modifier = text(data, "modifier");
            yield head + ").type(" + quote(type) + ").priority(" + priority + ").state(" + quote(state) + ")"
               + (modifier.isBlank() ? "" : ".modifier(" + expression(modifier) + "\n)") + ".register()";
         }
         default -> throw invalid("不支持的 机器 注册项：" + method);
      };
   }

   private static String text(JsonObject row, String field) {
      return row.has(field) ? row.get(field).getAsString() : "";
   }

   private static String expression(String value) {
      if (!MmcrScriptSyntax.argument(value, false)) throw invalid("需要一个有效的 机器 表达式");
      return value;
   }

   private static record Call(FunctionCall node, String name, List<AstNode> args) {
   }

   private static record Edit(int start, int end, String value) {
   }

   public static record Machine(int start, int end, List<String> pools, boolean safeClone) {
   }

   private static record Script(
      FunctionNode callback,
      Map<String, MmcrStartupSource.Machine> machines,
      Map<String, List<MmcrStartupSource.Call>> chains,
      List<MmcrStartupSource.Call> workstations,
      List<Call> screenText
   ) {
   }
}
