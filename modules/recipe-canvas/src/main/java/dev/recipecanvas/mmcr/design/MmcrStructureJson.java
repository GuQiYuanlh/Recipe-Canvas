package dev.recipecanvas.mmcr.design;

import com.google.gson.*;
import java.util.Collection;
import java.util.List;
import java.util.stream.StreamSupport;

final class MmcrStructureJson {
   private MmcrStructureJson() {}
   public static JsonObject object(JsonObject value, String name) {
      return value.has(name) && value.get(name).isJsonObject() ? value.getAsJsonObject(name) : new JsonObject();
   }

   public static JsonArray array(Collection<?> values) {
      JsonArray a = new JsonArray();
      values.forEach(v -> a.add(v.toString()));
      return a;
   }

   public static List<String> strings(JsonArray a) {
      return StreamSupport.stream(a.spliterator(), false).<String>map(JsonElement::getAsString).toList();
   }

}
