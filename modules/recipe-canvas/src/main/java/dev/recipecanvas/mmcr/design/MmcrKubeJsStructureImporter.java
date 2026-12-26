package dev.recipecanvas.mmcr.design;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceLocation;

public final class MmcrKubeJsStructureImporter {
   private static final int MAX_SOURCE_LENGTH = 1000000;
   private static final String EXPORT_DIRECTORY = "mmcr_structure_export";
   private static final Pattern EXPORT_FILE_NAME = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}_.-]{0,179}\\.(?:js|java)");
   private static final Pattern WRAPPER = Pattern.compile(
      "\\AMMCREvents\\.server\\(event => \\{\\s*const api = event\\.getAPI\\(\\)\\s*const structure = event\\.createStructure\\(\"[a-z0-9_.-]+:[a-z0-9_./-]+\"\\)\\s*(.*?)\\s*}\\)\\s*\\z",
      32
   );
   private static final Pattern SET = Pattern.compile("\\.set\\('([^'\\\\])', api\\.(block|state)\\('([^'\\\\]*)'\\)\\)");
   private static final Pattern PREDICATE = Pattern.compile("([a-z0-9_.-]+:[a-z0-9_./-]+)(?:\\[([a-z0-9_]+=[a-z0-9_]+(?:,[a-z0-9_]+=[a-z0-9_]+)*)\\])?");

   private MmcrKubeJsStructureImporter() {
   }

   public static String validateFileName(String name) {
      if (name != null && EXPORT_FILE_NAME.matcher(name).matches()) {
         return name;
      } else {
         throw new IllegalArgumentException("Choose an exporter .js or .java file from mmcr_structure_export");
      }
   }

   public static JsonObject parse(String source) {
      if (source != null && source.length() <= 1000000) {
         Matcher wrapper = WRAPPER.matcher(source);
         if (!wrapper.matches()) {
            throw new IllegalArgumentException("Unsupported MMCR KubeJS exporter syntax");
         } else {
            String body = wrapper.group(1);
            List<List<String>> layers = new ArrayList<>();
            Map<Character, JsonObject> predicates = new LinkedHashMap<>();
            int cursor = 0;
            boolean controllerDeclared = false;
            boolean predicatesStarted = false;
            boolean built = false;

            while (cursor < body.length()) {
               cursor = skipWhitespace(body, cursor);
               if (cursor != body.length()) {
                  if (built) {
                     throw new IllegalArgumentException("Unsupported syntax after build()");
                  }

                  if (body.startsWith(".pattern(", cursor) && !predicatesStarted && !controllerDeclared) {
                     MmcrKubeJsStructureImporter.ParsedPattern parsed = pattern(body, cursor);
                     layers.add(parsed.rows());
                     cursor = parsed.end();
                     continue;
                  } else if (body.startsWith(".set(", cursor) && !controllerDeclared) {
                     predicatesStarted = true;
                     Matcher set = SET.matcher(body);
                     set.region(cursor, body.length());
                     if (!set.lookingAt()) {
                        throw new IllegalArgumentException("Unsupported symbol predicate syntax");
                     }

                     char symbol = set.group(1).charAt(0);
                     if (symbol != 'C' && !predicates.containsKey(symbol)) {
                        predicates.put(symbol, predicate(set.group(2), set.group(3)));
                        cursor = set.end();
                        continue;
                     }

                     throw new IllegalArgumentException("Duplicate or reserved pattern symbol " + symbol);
                  } else if (body.startsWith(".controller('C')", cursor) && !controllerDeclared) {
                     controllerDeclared = true;
                     cursor += ".controller('C')".length();
                     continue;
                  } else {
                     if (body.startsWith(".build()", cursor) && controllerDeclared && !built) {
                        built = true;
                        cursor += ".build()".length();
                        continue;
                     }

                     throw new IllegalArgumentException("Unsupported MMCR KubeJS exporter syntax");
                  }
               }
               break;
            }

            if (!layers.isEmpty() && controllerDeclared && built) {
               int width = layers.getFirst().getFirst().length();
               int height = layers.getFirst().size();
               MmcrStructureLimits.dimensions(width, height, layers.size());

               for (List<String> layer : layers) {
                  if (layer.size() != height || layer.stream().anyMatch(rowx -> rowx.length() != width)) {
                     throw new IllegalArgumentException("Export layers must have equal rectangular dimensions");
                  }
               }

               int controllerX = -1;
               int controllerY = -1;
               int controllerZ = -1;
               int controllers = 0;

               for (int z = 0; z < layers.size(); z++) {
                  List<String> rows = layers.get(z);

                  for (int y = 0; y < rows.size(); y++) {
                     String row = rows.get(y);

                     for (int x = 0; x < row.length(); x++) {
                        char symbol = row.charAt(x);
                        if (symbol == 'C') {
                           controllerX = x;
                           controllerY = y;
                           controllerZ = z;
                           controllers++;
                        } else if (symbol != ' ' && !predicates.containsKey(symbol)) {
                           throw new IllegalArgumentException("Pattern symbol has no predicate: " + symbol);
                        }
                     }
                  }
               }

               if (controllers != 1) {
                  throw new IllegalArgumentException("Export must contain exactly one controller anchor");
               } else {
                  JsonArray stages = new JsonArray();
                  JsonObject stage = new JsonObject();
                  stage.addProperty("source", 0);
                  stage.addProperty("kind", "FULL");
                  stage.addProperty("replacePattern", true);
                  stages.add(stage);
                  JsonArray cells = new JsonArray();

                  for (int z = 0; z < layers.size(); z++) {
                     List<String> rows = layers.get(z);

                     for (int y = 0; y < rows.size(); y++) {
                        String row = rows.get(y);

                        for (int xx = 0; xx < row.length(); xx++) {
                           char symbol = row.charAt(xx);
                           if (symbol != ' ' && symbol != 'C') {
                              MmcrStructureLimits.validateCount(cells.size() + 2L, MmcrStructureLimits.syncLimit());
                              MmcrStructureLimits.coordinates(xx - controllerX, y - controllerY, z - controllerZ);
                              JsonObject cell = new JsonObject();
                              cell.addProperty("stage", 0);
                              cell.addProperty("x", xx - controllerX);
                              cell.addProperty("y", y - controllerY);
                              cell.addProperty("z", z - controllerZ);
                              cell.addProperty("symbol", String.valueOf(symbol));
                              cell.add("predicate", predicates.get(symbol));
                              cells.add(cell);
                           }
                        }
                     }
                  }

                  if (cells.isEmpty()) {
                     throw new IllegalArgumentException("Export contains no non-controller blocks");
                  }
                  JsonObject result = new JsonObject();
                  result.add("stages", stages);
                  result.add("cells", cells);
                  return result;
               }
            } else {
               throw new IllegalArgumentException("Export is missing pattern, controller, or build");
            }
         }
      } else {
         throw new IllegalArgumentException("KubeJS export is empty or too large");
      }
   }

   public static JsonObject parseExport(String source) {
      return source != null && source.contains("public static void register(RegisterMachineStructuresEvent event)") ? parseJavaExport(source) : parse(source);
   }

   private static JsonObject parseJavaExport(String source) {
      if (source.length() > 1000000) {
         throw new IllegalArgumentException("Java export is too large");
      } else {
         String compact = compactJava(source);
         // MMCR exports the selected controller's real ID, rather than the old example ID.
         compact = compact.replaceFirst("ResourceLocation\\.parse\\(\"[a-z0-9_.-]+:[a-z0-9_./-]+\"\\)", "ResourceLocation.parse(\"mmcr:exported_structure\")");
         String prefix = "importcn.howxu.mmcr.publicapi.Structures;importcn.howxu.mmcr.publicapi.event.RegisterMachineStructuresEvent;importcn.howxu.mmcr.publicapi.structure.BlockConditions;importnet.minecraft.core.registries.BuiltInRegistries;importnet.minecraft.resources.ResourceLocation;importnet.minecraft.world.level.block.state.properties.Property;publicclassExportedStructure{publicstaticvoidregister(RegisterMachineStructuresEventevent){varid=ResourceLocation.parse(\"mmcr:exported_structure\");varstructure=Structures.structure().fullStructure(s->s.pattern(p->p";
         String suffix = ")).build(id);event.registrar().registerStructure(structure);}}";
         if (compact.startsWith(prefix) && compact.endsWith(suffix)) {
            String chain = compact.substring(prefix.length(), compact.length() - suffix.length());
            StringBuilder body = new StringBuilder();
            int cursor = 0;
            boolean predicatesStarted = false;

            while (chain.startsWith(".layer(", cursor) && !predicatesStarted) {
               MmcrKubeJsStructureImporter.ParsedPattern layer = pattern(chain, cursor);
               body.append(".pattern(").append(chain, cursor + ".layer(".length(), layer.end());
               cursor = layer.end();
            }

            while (chain.startsWith(".where(", cursor)) {
               predicatesStarted = true;
               int end = expressionEnd(chain, cursor + ".where".length());
               Matcher where = Pattern.compile("\\.where\\('([^'\\\\])',BlockConditions\\.(block|blockState)\\((.*)\\)\\)", 32)
                  .matcher(chain.substring(cursor, end));
               if (!where.matches()) {
                  throw new IllegalArgumentException("Unsupported Java predicate at offset " + cursor);
               }

               String expression = where.group(3);
               Matcher id = Pattern.compile("BuiltInRegistries\\.BLOCK\\.get\\(ResourceLocation\\.parse\\(\"([a-z0-9_.-]+:[a-z0-9_./-]+)\"\\)\\)")
                  .matcher(expression);
               if (!id.lookingAt()) {
                  throw new IllegalArgumentException("Java predicate requires a literal block at offset " + cursor);
               }

               String block = id.group();
               String blockId = id.group(1);
               String tail = expression.substring(id.end());
               StringBuilder properties = new StringBuilder();
               if (where.group(2).equals("blockState")) {
                  if (!tail.startsWith(".defaultBlockState()")) {
                     throw new IllegalArgumentException("Unsupported Java block state");
                  }

                  tail = tail.substring(".defaultBlockState()".length());
                  String property = "\\(\\(Property\\)" + Pattern.quote(block) + "\\.getStateDefinition\\(\\)\\.getProperty\\(\"%s\"\\)\\)";
                  Pattern set = Pattern.compile(
                     "\\.setValue\\("
                        + property.formatted("([a-z0-9_]+)")
                        + ","
                        + property.formatted("\\1")
                        + "\\.getValue\\(\"([a-z0-9_]+)\"\\)\\.orElseThrow\\(\\)\\)"
                  );

                  while (!tail.isEmpty()) {
                     Matcher value = set.matcher(tail);
                     if (!value.lookingAt()) {
                        throw new IllegalArgumentException("Unsupported Java state property at offset " + cursor);
                     }

                     if (!properties.isEmpty()) {
                        properties.append(',');
                     }

                     properties.append(value.group(1)).append('=').append(value.group(2));
                     tail = tail.substring(value.end());
                  }
               } else if (!tail.isEmpty()) {
                  throw new IllegalArgumentException("Unsupported Java block expression");
               }

               body.append(".set('")
                  .append(where.group(1))
                  .append("', api.")
                  .append(where.group(2).equals("block") ? "block" : "state")
                  .append("('")
                  .append(blockId);
               if (!properties.isEmpty()) {
                  body.append('[').append((CharSequence)properties).append(']');
               }

               body.append("'))");
               cursor = end;
            }

            if (!chain.substring(cursor).equals(".controller('C')")) {
               throw new IllegalArgumentException("Expected controller('C') at Java offset " + cursor);
            } else {
               return parse(
                  "MMCREvents.server(event => { const api = event.getAPI() const structure = event.createStructure(\"mmcr_kubejs:exported_structure\") "
                     + body
                     + ".controller('C').build() })"
               );
            }
         } else {
            throw new IllegalArgumentException("Unsupported Java exporter wrapper");
         }
      }
   }

   private static String compactJava(String source) {
      StringBuilder result = new StringBuilder();
      char quote = 0;

      for (int i = 0; i < source.length(); i++) {
         char c = source.charAt(i);
         if (quote != 0) {
            if (c == '\\' || c == '\r' || c == '\n') {
               throw new IllegalArgumentException("Unsupported Java literal at offset " + i);
            }

            result.append(c);
            if (c == quote) {
               quote = 0;
            }
         } else if (c == '"' || c == '\'') {
            quote = c;
            result.append(c);
         } else if (!Character.isWhitespace(c)) {
            result.append(c);
         }
      }

      if (quote != 0) {
         throw new IllegalArgumentException("Unterminated Java literal");
      } else {
         return result.toString();
      }
   }

   private static int expressionEnd(String source, int start) {
      int depth = 0;
      char quote = 0;

      for (int i = start; i < source.length(); i++) {
         char c = source.charAt(i);
         if (quote != 0) {
            if (c == quote) {
               quote = 0;
            }
         } else if (c == '"' || c == '\'') {
            quote = c;
         } else if (c == '(') {
            depth++;
         } else if (c == ')') {
            if (--depth == 0) {
               return i + 1;
            }
         }
      }

      throw new IllegalArgumentException("Unclosed Java expression at offset " + start);
   }

   private static JsonObject predicate(String type, String text) {
      Matcher match = PREDICATE.matcher(text);
      if (!match.matches()) {
         throw new IllegalArgumentException("Invalid exported block state: " + text);
      } else {
         ResourceLocation id = ResourceLocation.tryParse(match.group(1));
         if (id == null) {
            throw new IllegalArgumentException("Invalid exported block ID: " + match.group(1));
         } else {
            JsonObject result = new JsonObject();
            if (type.equals("block") && match.group(2) != null) {
               throw new IllegalArgumentException("Block predicate cannot contain state properties");
            } else {
               result.addProperty("type", type);
               result.addProperty("id", id.toString());
               if (type.equals("state")) {
                  JsonObject properties = new JsonObject();

                  for (String property : match.group(2) == null ? new String[0] : match.group(2).split(",")) {
                     String[] pair = property.split("=", 2);
                     if (properties.has(pair[0])) {
                        throw new IllegalArgumentException("Duplicate state property " + pair[0]);
                     }

                     properties.addProperty(pair[0], pair[1]);
                  }

                  result.add("properties", properties);
               }

               return result;
            }
         }
      }
   }

   private static MmcrKubeJsStructureImporter.ParsedPattern pattern(String body, int start) {
      int cursor = body.indexOf(40, start) + 1;
      List<String> rows = new ArrayList<>();

      while (true) {
         cursor = skipWhitespace(body, cursor);
         if (cursor < body.length() && body.charAt(cursor) == '"') {
            int end = body.indexOf(34, cursor + 1);
            if (end < 0) {
               throw new IllegalArgumentException("Unterminated pattern row");
            }

            String row = body.substring(cursor + 1, end);
            if (row.isEmpty() || row.chars().anyMatch(c -> c == 92 || c == 34 || c == 13 || c == 10)) {
               throw new IllegalArgumentException("Invalid pattern row");
            }

            rows.add(row);
            cursor = skipWhitespace(body, end + 1);
            if (cursor < body.length() && body.charAt(cursor) == ',') {
               cursor++;
               continue;
            }

            if (cursor < body.length() && body.charAt(cursor) == ')') {
               if (rows.isEmpty()) {
                  throw new IllegalArgumentException("Pattern layer is empty");
               }

               return new MmcrKubeJsStructureImporter.ParsedPattern(List.copyOf(rows), cursor + 1);
            }
         }

         throw new IllegalArgumentException("Malformed MMCR pattern layer");
      }
   }

   private static int skipWhitespace(String value, int cursor) {
      while (cursor < value.length() && Character.isWhitespace(value.charAt(cursor))) {
         cursor++;
      }

      return cursor;
   }

   public static List<String> listFiles(Path gameRoot) throws IOException {
      Path directory = gameRoot.toAbsolutePath().normalize().resolve(EXPORT_DIRECTORY);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
      try (Stream<Path> files = Files.list(directory)) {
         return files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            .map(path -> path.getFileName().toString())
            .filter(name -> EXPORT_FILE_NAME.matcher(name).matches())
            .sorted()
            .limit(200L)
            .toList();
      }
   }

   public static JsonObject preview(Path gameRoot, String fileName) throws IOException {
      return parseExport(readExport(gameRoot, fileName));
   }

   public static String readExport(Path gameRoot, String fileName) throws IOException {
      Path directory = gameRoot.toAbsolutePath().normalize().resolve(EXPORT_DIRECTORY);
      Path file = directory.resolve(validateFileName(fileName));
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
         || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         throw new IllegalArgumentException("export file is missing or unsafe");
      }
      try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
         byte[] bytes = input.readNBytes(MAX_SOURCE_LENGTH + 1);
         if (bytes.length > MAX_SOURCE_LENGTH) throw new IllegalArgumentException("export file exceeds size limit");
         return new String(bytes, StandardCharsets.UTF_8);
      }
   }

   private static record ParsedPattern(List<String> rows, int end) {
   }
}
