package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.MachineStructureDefinition;
import cn.howxu.mmcr.config.CommonConfig;
import cn.howxu.mmcr.config.ServerConfig;
import cn.howxu.mmcr.internal.sync.MachineStructureSyncCodec;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

public final class MmcrStructureLimits {
   // The native pattern is serialized as rows, including spaces. Bound its text size before allocating a grid.
   static final long MAX_PATTERN_TEXT = 850_000;
   public static final int MAX_VERTICAL_SPAN = 4096;

   private MmcrStructureLimits() {}

   public static int syncLimit() {
      return MachineStructureSyncCodec.maximumBlockPatternCount();
   }

   static int draftLimit() {
      try {
         return ServerConfig.SPEC.isLoaded() ? syncLimit() : Integer.MAX_VALUE;
      } catch (IllegalStateException unavailable) {
         return Integer.MAX_VALUE;
      }
   }

   public static int previewLimit() {
      return CommonConfig.valueOrDefault(CommonConfig.PREVIEW_MAX_ENTRIES, CommonConfig.DEFAULT_PREVIEW_MAX_ENTRIES);
   }

   static void dimensions(int width, int height, int depth) {
      if (width < 1 || height < 1 || depth < 1 || height > MAX_VERTICAL_SPAN) {
         throw new IllegalArgumentException("无效的结构尺寸。相对控制器的 Y 坐标范围为 -2048 至 2047。");
      }
      if ((long)width * height > MAX_PATTERN_TEXT || ((long)width + 3) * height * depth > MAX_PATTERN_TEXT) {
         throw new IllegalArgumentException("结构的矩形图案超过工作台脚本文本容量，请裁去空白边距。");
      }
   }

   static void coordinates(int x, int y, int z) {
      if (x < -33_554_432 || x > 33_554_431 || y < -2048 || y > 2047 || z < -33_554_432 || z > 33_554_431) {
         throw new IllegalArgumentException("结构坐标超出 机器 同步所用 BlockPos 坐标范围：" + x + ", " + y + ", " + z);
      }
   }

   public static long entries(JsonObject stage) {
      long count = 0;
      for (var plane : stage.getAsJsonArray("layers")) for (var row : plane.getAsJsonArray()) {
         var text = row.getAsString();
         for (int i = 0; i < text.length(); i++) if (text.charAt(i) != ' ') count++;
      }
      return count;
   }

   public static int layerEntries(JsonObject stage, int y) {
      int count = 0;
      for (var plane : stage.getAsJsonArray("layers")) {
         String row = plane.getAsJsonArray().get(y).getAsString();
         for (int x = 0; x < row.length(); x++) if (row.charAt(x) != ' ') count++;
      }
      return count;
   }

   public static long staticEntries(JsonArray stages) {
      long count = 0;
      for (var stage : stages) count += entries(stage.getAsJsonObject());
      return count;
   }

   static long dynamicEntries(MachineStructureDefinition definition) {
      long count = 0;
      for (var stage : definition.declarations()) for (var pattern : stage.dynamicPatterns()) {
         count += (long)pattern.startPattern().pattern().size() + pattern.endPattern().pattern().size();
      }
      return count;
   }

   static void validateCount(long count, int limit) {
      if (count > limit) throw new IllegalArgumentException("结构匹配条目 " + count + " 超过 机器 服务端同步上限 " + limit);
   }
}
