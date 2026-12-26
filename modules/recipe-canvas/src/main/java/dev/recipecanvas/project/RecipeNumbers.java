package dev.recipecanvas.project;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.math.BigDecimal;

public final class RecipeNumbers {
   private static final BigDecimal MAX_SAFE_INTEGER = BigDecimal.valueOf(9007199254740991L);
   private RecipeNumbers() {
   }

   public static void validate(JsonElement value) {
      validate(value, "$");
   }

   private static void validate(JsonElement value, String path) {
      if (value.isJsonObject()) {
         value.getAsJsonObject().entrySet().forEach(entry -> validate(entry.getValue(), path + "." + entry.getKey()));
      } else if (value.isJsonArray()) {
         var values = value.getAsJsonArray();
         for (int index = 0; index < values.size(); index++) validate(values.get(index), path + "[" + index + "]");
      } else if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
         BigDecimal number = new BigDecimal(value.getAsString());
         if (number.stripTrailingZeros().scale() <= 0 && number.abs().compareTo(MAX_SAFE_INTEGER) > 0)
            throw new IllegalArgumentException(path + " 超出 JavaScript 安全整数范围（±9007199254740991），请使用数据包 JSON");
         double exported = number.doubleValue();
         if (!Double.isFinite(exported) || BigDecimal.valueOf(exported).compareTo(number) != 0)
            throw new IllegalArgumentException(path + " 无法无损写入 JavaScript 数字，请使用数据包 JSON");
      }
   }

   public static boolean same(JsonElement left, JsonElement right) {
      if (left == right) return true;
      if (left == null || right == null) return false;
      if (left instanceof JsonObject first && right instanceof JsonObject second) {
         if (first.size() != second.size()) return false;
         for (var field : first.entrySet()) if (!same(field.getValue(), second.get(field.getKey()))) return false;
         return true;
      }
      if (left instanceof JsonArray first && right instanceof JsonArray second) {
         if (first.size() != second.size()) return false;
         for (int index = 0; index < first.size(); index++) if (!same(first.get(index), second.get(index))) return false;
         return true;
      }
      if (left instanceof JsonPrimitive first && right instanceof JsonPrimitive second && first.isNumber() && second.isNumber())
         return first.getAsBigDecimal().compareTo(second.getAsBigDecimal()) == 0;
      return left.equals(right);
   }
}
