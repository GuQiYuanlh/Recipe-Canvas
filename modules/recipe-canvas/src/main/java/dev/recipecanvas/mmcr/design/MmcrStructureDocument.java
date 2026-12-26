package dev.recipecanvas.mmcr.design;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Map.Entry;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import dev.recipecanvas.project.StructureGrid;

public final class MmcrStructureDocument {
   private JsonObject data;
   private final List<MmcrStructureDocument.State> history = new ArrayList<>();
   private int cursor;
   private int activeStage;
   private int[] selection = new int[]{0, 0, 0};
   private int[] corner;

   public MmcrStructureDocument(JsonObject data) {
      this.data = data.deepCopy();
      validate(this.data);
      this.remember();
   }

   public JsonObject data() {
      return this.data.deepCopy();
   }

   public JsonArray stages() {
      return this.data.getAsJsonArray("stages");
   }

   public void replace(JsonObject replacement) {
      mutate(() -> this.data = replacement.deepCopy());
   }

   public JsonObject stage(int stage) {
      return this.stages().get(stage).getAsJsonObject();
   }

   public int[] size(int stage) {
      JsonArray layers = this.stage(stage).getAsJsonArray("layers");
      return new int[]{layers.get(0).getAsJsonArray().get(0).getAsString().length(), layers.get(0).getAsJsonArray().size(), layers.size()};
   }

   public int[] anchor(int stage) {
      return MmcrStructureSource.anchor(this.stage(stage));
   }

   public String symbol(int stage, int x, int y, int z) {
      this.bounds(stage, x, y, z);
      return this.stage(stage).getAsJsonArray("layers").get(z).getAsJsonArray().get(y).getAsString().substring(x, x + 1);
   }

   private void set(int stage, int x, int y, int z, String value) {
      this.bounds(stage, x, y, z);
      JsonArray rows = this.stage(stage).getAsJsonArray("layers").get(z).getAsJsonArray();
      String row = rows.get(y).getAsString();
      rows.set(y, new JsonPrimitive(row.substring(0, x) + value + row.substring(x + 1)));
   }

   private void bounds(int stage, int x, int y, int z) {
      int[] size = this.size(stage);
      if (x < 0 || y < 0 || z < 0 || x >= size[0] || y >= size[1] || z >= size[2]) {
         throw new IllegalArgumentException("coordinate outside pattern: " + x + "," + y + "," + z);
      }
   }

   private void mutate(Runnable edit) {
      JsonObject before = this.data.deepCopy();
      int previousStage = this.activeStage;
      int[] previousSelection = (int[])this.selection.clone();
      int[] previousCorner = this.corner == null ? null : (int[])this.corner.clone();

      try {
         edit.run();
         validate(this.data);
      } catch (RuntimeException var7) {
         this.data = before;
         this.activeStage = previousStage;
         this.selection = previousSelection;
         this.corner = previousCorner;
         throw var7;
      }

      if (!this.data.equals(before)) {
         this.remember();
      }
   }

   private void remember() {
      if (!this.history.isEmpty()) {
         this.history.subList(this.cursor + 1, this.history.size()).clear();
      }

      this.history
         .add(
            new MmcrStructureDocument.State(
               this.data.deepCopy(), this.activeStage, (int[])this.selection.clone(), this.corner == null ? null : (int[])this.corner.clone()
            )
         );
      this.cursor = this.history.size() - 1;
   }

   private static int[] clamp(int[] value, int[] size) {
      return new int[]{
         Math.max(0, Math.min(size[0] - 1, value[0])), Math.max(0, Math.min(size[1] - 1, value[1])), Math.max(0, Math.min(size[2] - 1, value[2]))
      };
   }

   public void selectSafely(int stage, int[] point) {
      if (stage >= 0 && stage < this.stages().size()) {
         int[] next = clamp(point, this.size(stage));
         int[] nextCorner = this.corner == null ? null : clamp(this.corner, this.size(stage));
         this.select(stage, next, nextCorner);
      }
   }

   public void select(int stage, int[] point, int[] first) {
      if (stage >= 0 && stage < this.stages().size()) {
         this.bounds(stage, point[0], point[1], point[2]);
         if (stage != this.activeStage || !Arrays.equals(point, this.selection) || !Arrays.equals(first, this.corner)) {
            this.activeStage = stage;
            this.selection = (int[])point.clone();
            this.corner = first == null ? null : (int[])first.clone();
            this.remember();
         }
      } else {
         throw new IllegalArgumentException("stage outside range");
      }
   }

   public int activeStage() {
      return Math.min(this.activeStage, this.stages().size() - 1);
   }

   public int[] selection() {
      return (int[])this.selection.clone();
   }

   public int[] corner() {
      return this.corner == null ? null : (int[])this.corner.clone();
   }

   private void restore(int at) {
      MmcrStructureDocument.State state = this.history.get(at);
      this.data = state.data().deepCopy();
      this.activeStage = state.stage();
      this.selection = (int[])state.selection().clone();
      this.corner = state.corner() == null ? null : (int[])state.corner().clone();
      this.cursor = at;
   }

   public void restoreEdit(JsonObject target) {
      if (data.equals(target)) return;
      if (canUndo() && history.get(cursor - 1).data().equals(target)) undo();
      else if (canRedo() && history.get(cursor + 1).data().equals(target)) redo();
      else replace(target);
   }

   public boolean canUndo() {
      return this.cursor > 0;
   }

   public boolean canRedo() {
      return this.cursor + 1 < this.history.size();
   }

   public void undo() {
      if (this.canUndo()) {
         this.restore(this.cursor - 1);
      }
   }

   public void redo() {
      if (this.canRedo()) {
         this.restore(this.cursor + 1);
      }
   }

   public boolean stateSensitive() {
      return this.data.has("stateSensitive") && this.data.get("stateSensitive").getAsBoolean();
   }

   public void setStateSensitive(boolean enabled) {
      if (enabled != stateSensitive()) this.mutate(() -> this.data.addProperty("stateSensitive", enabled));
   }

   public void setStructureRules(int stage, String field, JsonArray entries) {
      boolean global = stage < 0;
      if (!field.equals("dynamicPatterns")) throw new IllegalArgumentException("未知结构规则");
      this.mutate(() -> {
         JsonObject owner = global ? this.data : this.stage(stage);
         if (entries.isEmpty()) {
            owner.remove(field);
            owner.remove("stageVariable");
         } else owner.add(field, entries.deepCopy());
      });
   }

   public void paint(int stage, int x, int y, int z, JsonObject predicate) {
      this.mutate(() -> this.paintInCurrentMutation(stage, x, y, z, predicate));
   }

   private String symbol(int stage, BlockPos position) {
      return symbol(stage, position.getX(), position.getY(), position.getZ());
   }

   public JsonObject predicate(int stage, BlockPos position) {
      var predicate = stage(stage).getAsJsonObject("keys").getAsJsonObject(symbol(stage, position));
      return predicate == null ? null : predicate.deepCopy();
   }

   public List<BlockPos> matchingCells(int stage, BlockPos sample) {
      return grid(stage).matching(sample);
   }

   private StructureGrid grid(int index) {
      var current = stage(index);
      return new StructureGrid(current.getAsJsonArray("layers"), current.getAsJsonObject("keys"), StructureGrid.Order.ZYX);
   }

   public java.util.Set<BlockPos> stageDifferences(int current, int other) {
      return grid(current).differences(grid(other));
   }

   public void replaceCells(int stage, List<BlockPos> positions, UnaryOperator<JsonObject> replacement, boolean enableStateSensitivity) {
      mutate(() -> {
         var current = stage(stage);
         var keys = current.getAsJsonObject("keys");
         var controller = current.get("controller").getAsString();
         var targets = new LinkedHashMap<String, List<BlockPos>>();
         for (var position : positions) {
            String old = symbol(stage, position);
            if (old.equals(controller)) throw new IllegalArgumentException("请使用移动控制器操作");
            targets.computeIfAbsent(old, ignored -> new ArrayList<>()).add(position);
         }
         for (var entry : targets.entrySet()) {
            String old = entry.getKey();
            var previous = keys.getAsJsonObject(old);
            var next = replacement.apply(previous == null ? null : previous.deepCopy());
            if (Objects.equals(previous, next)) continue;
            var first = entry.getValue().getFirst();
            if (next != null && MmcrStructureSource.modifiedSymbol(current, old)) {
               int count = current.getAsJsonArray("layers").asList().stream().flatMap(slice -> slice.getAsJsonArray().asList().stream())
                  .mapToInt(row -> (int) row.getAsString().chars().filter(character -> character == old.charAt(0)).count()).sum();
               if (count == entry.getValue().size()) {
                  keys.add(old, next.deepCopy());
               } else {
                  String symbol = newSymbol(current, next);
                  var modifiers = current.getAsJsonArray("symbolModifiers");
                  for (var value : List.copyOf(modifiers.asList())) {
                     var modifier = value.getAsJsonObject();
                     if (old.equals(modifier.get("symbol").getAsString())) {
                        var copy = modifier.deepCopy();
                        copy.addProperty("symbol", symbol);
                        modifiers.add(copy);
                     }
                  }
                  for (var position : entry.getValue()) set(stage, position.getX(), position.getY(), position.getZ(), symbol);
               }
            } else {
               paintInCurrentMutation(stage, first.getX(), first.getY(), first.getZ(), next);
               String symbol = symbol(stage, first);
               for (var position : entry.getValue()) set(stage, position.getX(), position.getY(), position.getZ(), symbol);
            }
            if (enableStateSensitivity) data.addProperty("stateSensitive", true);
         }
      });
   }

   public void paintAdjacent(int stage, int x, int y, int z, JsonObject predicate) {
      paintAdjacent(stage, x, y, z, predicate, false);
   }

   public void paintAdjacent(int stage, int x, int y, int z, JsonObject predicate, boolean enableStateSensitivity) {
      this.mutate(() -> {
         int[] old = this.size(stage);
         if (x >= -1 && y >= -1 && z >= -1 && x <= old[0] && y <= old[1] && z <= old[2]) {
            int outside = (x >= 0 && x != old[0] ? 0 : 1) + (y >= 0 && y != old[1] ? 0 : 1) + (z >= 0 && z != old[2] ? 0 : 1);
            if (outside > 1) {
               throw new IllegalArgumentException("target must share a face with the structure");
            } else {
               int dx = x < 0 ? 1 : 0;
               int dy = y < 0 ? 1 : 0;
               int dz = z < 0 ? 1 : 0;
               int width = Math.max(old[0], x + 1) + dx;
               int height = Math.max(old[1], y + 1) + dy;
               int depth = Math.max(old[2], z + 1) + dz;
               dimensions(width, height, depth);
               if (outside != 0) {
                  this.resizeData(stage, width, height, depth, dx, dy, dz);
                  if (this.activeStage == stage) {
                     this.selection = new int[]{this.selection[0] + dx, this.selection[1] + dy, this.selection[2] + dz};
                     if (this.corner != null) {
                        this.corner = new int[]{this.corner[0] + dx, this.corner[1] + dy, this.corner[2] + dz};
                     }
                  }
               }

               this.paintInCurrentMutation(stage, x + dx, y + dy, z + dz, predicate);
               if (enableStateSensitivity) data.addProperty("stateSensitive", true);
            }
         } else {
            throw new IllegalArgumentException("target is not adjacent to the current structure");
         }
      });
   }

   private void paintInCurrentMutation(int stage, int x, int y, int z, JsonObject predicate) {
      if (this.symbol(stage, x, y, z).equals(this.stage(stage).get("controller").getAsString())) {
         throw new IllegalArgumentException("use Move controller for this cell");
      } else if (predicate == null) {
         this.set(stage, x, y, z, " ");
      } else {
         JsonObject keys = this.stage(stage).getAsJsonObject("keys");
         String symbol = keys.entrySet().stream().filter(k -> k.getValue().equals(predicate) && !MmcrStructureSource.modifiedSymbol(this.stage(stage), k.getKey()))
            .map(Entry::getKey).findFirst().orElse(null);
         this.set(stage, x, y, z, symbol == null ? newSymbol(this.stage(stage), predicate) : symbol);
      }
   }

   private static String newSymbol(JsonObject stage, JsonObject predicate) {
      var keys = stage.getAsJsonObject("keys");
      String controller = stage.get("controller").getAsString();
      for (char character : "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!$%&*+,-./:;<=>?@^_|~".toCharArray()) {
         String symbol = Character.toString(character);
         if (!keys.has(symbol) && !controller.equals(symbol)) {
            keys.add(symbol, predicate.deepCopy());
            return symbol;
         }
      }
      throw new IllegalArgumentException("no unused pattern symbol");
   }

   void applyLayout(int stage, JsonObject replacement) {
      mutate(() -> {
         data = replacement.deepCopy();
         activeStage = stage;
         selection = anchor(stage);
         corner = null;
      });
   }

   public void resize(int stage, int width, int height, int depth) {
      dimensions(width, height, depth);
      this.mutate(() -> {
         this.resizeData(stage, width, height, depth);
         this.selection = clamp(this.selection, this.size(stage));
         if (this.corner != null) {
            this.corner = clamp(this.corner, this.size(stage));
         }
      });
   }

   private void resizeData(int stage, int width, int height, int depth) {
      this.resizeData(stage, width, height, depth, 0, 0, 0);
   }

   private void resizeData(int stage, int width, int height, int depth, int dx, int dy, int dz) {
      int[] old = this.size(stage);
      int[] anchor = this.anchor(stage);
      if (anchor[0] < width && anchor[1] < height && anchor[2] < depth) {
         JsonArray layers = new JsonArray();

         for (int z = 0; z < depth; z++) {
            JsonArray rows = new JsonArray();

            for (int y = 0; y < height; y++) {
               String previous = z >= dz && y >= dy && z - dz < old[2] && y - dy < old[1]
                  ? " ".repeat(dx) + this.stage(stage).getAsJsonArray("layers").get(z - dz).getAsJsonArray().get(y - dy).getAsString()
                  : "";
               rows.add((previous + " ".repeat(width)).substring(0, width));
            }

            layers.add(rows);
         }

         this.stage(stage).add("layers", layers);
      } else {
         throw new IllegalArgumentException("resize would remove the controller; move it first");
      }
   }

   public void controller(int stage, int x, int y, int z) {
      this.mutate(() -> {
         this.bounds(stage, x, y, z);
         int[] old = this.anchor(stage);
         if (old[0] != x || old[1] != y || old[2] != z) {
            this.set(stage, old[0], old[1], old[2], " ");
            this.set(stage, x, y, z, this.stage(stage).get("controller").getAsString());
         }
      });
   }

   public void addStage(int after, boolean copy) {
      this.mutate(() -> {
         if (this.stages().size() >= 64) {
            throw new IllegalArgumentException("at most 64 stages");
         } else {
            JsonArray next = new JsonArray();

            for (int i = 0; i < this.stages().size(); i++) {
               next.add(this.stages().get(i));
               if (i == after) {
                  next.add((JsonElement)(copy ? this.stage(i).deepCopy() : placeholder().getAsJsonArray("stages").get(0)));
               }
            }

            this.data.add("stages", next);
            this.activeStage = after + 1;
            this.selection = this.anchor(this.activeStage);
            this.corner = null;
         }
      });
   }

   public void removeStage(int stage) {
      this.mutate(() -> {
         if (this.stages().size() == 1) {
            throw new IllegalArgumentException("at least one stage is required");
         } else {
            this.stages().remove(stage);
            this.activeStage = Math.min(stage, this.stages().size() - 1);
            this.selection = this.anchor(this.activeStage);
            this.corner = null;
         }
      });
   }

   public void moveStage(int from, int to) {
      this.mutate(() -> {
         if (to >= 0 && to < this.stages().size()) {
            JsonElement a = this.stages().get(from);
            JsonElement b = this.stages().get(to);
            this.stages().set(from, b);
            this.stages().set(to, a);
            this.activeStage = to;
            this.selection = this.anchor(this.activeStage);
            this.corner = null;
         } else {
            throw new IllegalArgumentException("stage outside range");
         }
      });
   }

   public JsonObject copy(int stage, int[] a, int[] b) {
      JsonArray cells = new JsonArray();
      int[] min = new int[3];
      int[] max = new int[3];

      for (int i = 0; i < 3; i++) {
         min[i] = Math.min(a[i], b[i]);
         max[i] = Math.max(a[i], b[i]);
      }

      this.bounds(stage, min[0], min[1], min[2]);
      this.bounds(stage, max[0], max[1], max[2]);

      for (int z = min[2]; z <= max[2]; z++) {
         for (int y = min[1]; y <= max[1]; y++) {
            for (int x = min[0]; x <= max[0]; x++) {
               String symbol = this.symbol(stage, x, y, z);
               if (!symbol.equals(this.stage(stage).get("controller").getAsString())) {
                  JsonObject c = new JsonObject();
                  c.addProperty("x", x - min[0]);
                  c.addProperty("y", y - min[1]);
                  c.addProperty("z", z - min[2]);
                  c.addProperty("symbol", symbol);
                  if (!symbol.equals(" ")) {
                     c.add("predicate", this.stage(stage).getAsJsonObject("keys").get(symbol).deepCopy());
                  }

                  cells.add(c);
               }
            }
         }
      }

      JsonObject result = new JsonObject();
      result.add("cells", cells);
      return result;
   }

   public void paste(int stage, int[] target, JsonObject copy) {
      this.mutate(() -> {
         for (JsonElement e : copy.getAsJsonArray("cells")) {
            JsonObject c = e.getAsJsonObject();
            int x = target[0] + c.get("x").getAsInt();
            int y = target[1] + c.get("y").getAsInt();
            int z = target[2] + c.get("z").getAsInt();
            if (this.symbol(stage, x, y, z).equals(this.stage(stage).get("controller").getAsString())) {
               throw new IllegalArgumentException("paste would replace controller");
            }

            String value = c.get("symbol").getAsString();
            if (!value.equals(" ") && !Objects.equals(this.stage(stage).getAsJsonObject("keys").get(value), c.get("predicate"))) {
               throw new IllegalArgumentException("clipboard predicate changed; copy the selection again");
            }

            this.set(stage, x, y, z, value);
         }
      });
   }

   public static void dimensions(int width, int height, int depth) {
      MmcrStructureLimits.dimensions(width, height, depth);
   }

   public static void validate(JsonObject data) {
      MmcrStructureLimits.validateCount(MmcrStructureLimits.staticEntries(data.getAsJsonArray("stages")), MmcrStructureLimits.draftLimit());
      String builder = MmcrStructureSource.render("recipe_canvas:machines/validation", data, "\n");
      Map<String, MmcrStructureSource.Machine> parsed = MmcrStructureSource.parse("MMCREvents.server(event=>{var api=event.getAPI();" + builder + ";})");
      if (parsed.get("recipe_canvas:machines/validation").data().has("readOnlyReason")) {
         throw new IllegalArgumentException(parsed.get("recipe_canvas:machines/validation").data().get("readOnlyReason").getAsString());
      }
   }

   public static JsonArray levelTypes(JsonObject data) {
      var ids = new java.util.TreeSet<String>();
      for (var value : data.getAsJsonArray("stages")) {
         var stage = value.getAsJsonObject();
         for (var key : stage.getAsJsonObject("keys").entrySet()) {
            var predicate = key.getValue().getAsJsonObject();
            if ("levelSlot".equals(predicate.get("type").getAsString()) && stage.getAsJsonArray("layers").asList().stream()
                  .flatMap(layer -> layer.getAsJsonArray().asList().stream()).anyMatch(row -> row.getAsString().contains(key.getKey())))
               ids.add(predicate.get("id").getAsString());
         }
      }
      var result = new JsonArray();
      ids.forEach(result::add);
      return result;
   }

   public List<String> warnings() {
      List<String> result = new ArrayList<>();
      if (!stateSensitive() && hasPredicate(predicate -> "state".equals(predicate.get("type").getAsString())
         && !"mmcr:smart_interface".equals(predicate.get("id").getAsString())))
         result.add("结构含有指定方块状态的格子。未启用方块状态敏感时，机器 仅检查这些格子的方块种类。");

      for (int s = 0; s < this.stages().size(); s++) {
         int[] size = this.size(s);
         Set<Integer> unseen = new HashSet<>();
         boolean ports = false;

         for (Entry<String, JsonElement> predicate : this.stage(s).getAsJsonObject("keys").entrySet()) {
            if (predicate.getValue().toString().contains("\"ports\"")) {
               ports = true;
            }
         }

         var layers = this.stage(s).getAsJsonArray("layers");
         var keys = this.stage(s).getAsJsonObject("keys");
         Set<Character> ignored = new HashSet<>(Set.of(' '));
         keys.entrySet().forEach(key -> {
            if (Set.of("air", "any").contains(key.getValue().getAsJsonObject().get("type").getAsString())) ignored.add(key.getKey().charAt(0));
         });
         for (int z = 0; z < size[2]; z++) {
            var rows = layers.get(z).getAsJsonArray();
            for (int y = 0; y < size[1]; y++) {
               String row = rows.get(y).getAsString();
               for (int x = 0; x < size[0]; x++) if (!ignored.contains(row.charAt(x))) unseen.add((z * size[1] + y) * size[0] + x);
            }
         }

         int parts = 0;

         int[][] neighbors = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
         while (!unseen.isEmpty()) {
            parts++;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            int start = unseen.iterator().next();
            unseen.remove(start);
            queue.add(start);

            while (!queue.isEmpty()) {
               int p = queue.remove();
               int xx = p % size[0];
               int y = p / size[0] % size[1];
               int z = p / (size[0] * size[1]);

               for (int[] d : neighbors) {
                  int nx = xx + d[0];
                  int ny = y + d[1];
                  int nz = z + d[2];
                  if (nx >= 0 && ny >= 0 && nz >= 0 && nx < size[0] && ny < size[1] && nz < size[2]) {
                     int next = (nz * size[1] + ny) * size[0] + nx;
                     if (unseen.remove(next)) {
                        queue.add(next);
                     }
                  }
               }
            }
         }

         if (parts > 1) {
            result.add("Stage " + (s + 1) + ": " + parts + " disconnected groups; check floating blocks.");
         }

         if (!ports) {
            result.add("Stage " + (s + 1) + ": no generic ports predicate; check recipe I/O and interaction access.");
         }
      }

      result.add("Controller facing and port interaction must be checked in-world; the builder stores no facing field.");
      return result;
   }

   public static final String STANDARD = "recipe_canvas:machines/standard";
   public static final String ITEM_PROCESSING = "recipe_canvas:machines/item_processing";
   public static final String EXPANDABLE = "recipe_canvas:machines/expandable";

   static boolean isPreset(String template) {
      return STANDARD.equals(template) || ITEM_PROCESSING.equals(template) || EXPANDABLE.equals(template);
   }

   public static JsonObject placeholder() {
      return JsonParser.parseString(
            "{\"stages\":[{\"layers\":[[\"XXX\",\"X#X\",\"XXX\"],[\"XXX\",\"XAX\",\"XXX\"],[\"XXX\",\"XXX\",\"XXX\"]],\"controller\":\"#\",\"keys\":{\"X\":{\"type\":\"block\",\"id\":\"mmcr:basic_casing\"},\"A\":{\"type\":\"air\"}}}]}"
         )
         .getAsJsonObject();
   }

   static JsonObject preset(String template, boolean withCoupler) {
      var structure = new MmcrStructureDocument(placeholder());
      if (ITEM_PROCESSING.equals(template)) {
         var port = new JsonObject();
         port.addProperty("type", "block");
         port.addProperty("id", "mmcr:item_input_bus");
         structure.paint(0, 0, 1, 1, port);
         port.addProperty("id", "mmcr:item_output_bus");
         structure.paint(0, 2, 1, 1, port);
         port.addProperty("id", "mmcr:energy_input_hatch");
         structure.paint(0, 1, 1, 2, port);
      }
      if (withCoupler) {
         var coupler = new JsonObject();
         coupler.addProperty("type", "coupler");
         structure.paint(0, 1, 0, 2, coupler);
      }
      if (EXPANDABLE.equals(template)) {
         structure.addStage(0, true);
         structure.resize(1, 3, 4, 3);
         var casing = new JsonObject();
         casing.addProperty("type", "block");
         casing.addProperty("id", "mmcr:basic_casing");
         for (int depth = 0; depth < 3; depth++) for (int column = 0; column < 3; column++) {
            structure.paint(1, column, 3, depth, casing);
         }
      }
      return structure.data();
   }

   public static boolean hasPredicate(JsonObject data, String type) {
      return data.has("stages") && hasPredicate(data.getAsJsonArray("stages"), predicate -> type.equals(predicate.get("type").getAsString()));
   }

   public boolean hasPredicate(java.util.function.Predicate<JsonObject> match) {
      return hasPredicate(this.stages(), match);
   }

   public boolean hasPredicate(int stage, java.util.function.Predicate<JsonObject> match) {
      var selected = new JsonArray();
      selected.add(stage(stage));
      return hasPredicate(selected, match);
   }

   private static boolean hasPredicate(JsonArray stages, java.util.function.Predicate<JsonObject> match) {
      for (var stage : stages) {
         var current = stage.getAsJsonObject();
         var keys = current.getAsJsonObject("keys");
         var visited = new HashSet<String>();
         for (var layer : current.getAsJsonArray("layers")) for (var row : layer.getAsJsonArray()) {
            String symbols = row.getAsString();
            for (int index = 0; index < symbols.length(); index++) {
               String symbol = symbols.substring(index, index + 1);
               if (visited.add(symbol) && matchesPredicate(keys.getAsJsonObject(symbol), match)) return true;
            }
         }
      }
      return false;
   }

   public static boolean matchesPredicate(JsonObject predicate, java.util.function.Predicate<JsonObject> match) {
      if (predicate == null) return false;
      if (match.test(predicate)) return true;
      if (predicate.has("children")) for (var child : predicate.getAsJsonArray("children")) {
         if (matchesPredicate(child.getAsJsonObject(), match)) return true;
      }
      return false;
   }

   static void validateCouplers(JsonObject data, cn.howxu.mmcr.api.machine.MachineRole role) {
      if (role == null || data.has("readOnlyReason") || !data.has("stages")) return;
      var stage = data.getAsJsonArray("stages").get(0).getAsJsonObject();
      var keys = stage.getAsJsonObject("keys");
      int count = 0;
      for (var layer : stage.getAsJsonArray("layers")) for (var row : layer.getAsJsonArray()) {
         var symbols = row.getAsString();
         for (int index = 0; index < symbols.length(); index++) {
            count += countCouplers(keys.getAsJsonObject(symbols.substring(index, index + 1)));
         }
      }
      String requirement = switch (role) {
         case NORMAL -> count == 0 ? null : "普通机器不能有耦合器";
         case HOST -> count > 0 ? null : "模块主机至少需要一个耦合器";
         case MODULE -> count == 1 ? null : "模块需要且仅能有一个耦合器";
      };
      if (requirement != null) throw new IllegalArgumentException(requirement + "（第一阶段当前有 " + count + " 个）");
   }

   private static int countCouplers(JsonObject predicate) {
      if (predicate == null) return 0;
      return switch (predicate.get("type").getAsString()) {
         case "coupler" -> 1;
         case "anyOf" -> predicate.getAsJsonArray("children").asList().stream()
               .mapToInt(child -> countCouplers(child.getAsJsonObject())).sum();
         default -> 0;
      };
   }

   private static record State(JsonObject data, int stage, int[] selection, int[] corner) {
   }
}
