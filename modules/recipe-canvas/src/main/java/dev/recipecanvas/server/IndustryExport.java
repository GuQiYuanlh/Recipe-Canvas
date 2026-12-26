package dev.recipecanvas.server;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.fml.loading.FMLPaths;

final class IndustryExport {
    private IndustryExport() {}

    static int write(CommandSourceStack source) {
        var server = source.getServer();
        if (!server.isSingleplayer()) {
            source.sendFailure(Component.literal("工业数据导出仅限本地单人世界"));
            return 0;
        }
        var directory = FMLPaths.GAMEDIR.get().resolve("workbench");
        var target = directory.resolve("industry.jsonl");
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var gson = new Gson();
        int total = 0;
        int failed = 0;
        try {
            Files.createDirectories(directory);
            var temporary = Files.createTempFile(directory, "industry-", ".tmp");
            try {
                try (var writer = Files.newBufferedWriter(temporary)) {
                    for (var holder : server.getRecipeManager().getRecipes()) {
                        var row = new JsonObject();
                        row.addProperty("id", holder.id().toString());
                        try {
                            row.addProperty("type", String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType())));
                            row.add("recipe", Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow());
                        } catch (RuntimeException error) {
                            failed++;
                            row.addProperty("error", error.toString());
                        }
                        writer.write(gson.toJson(row));
                        writer.newLine();
                        total++;
                    }
                }
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            source.sendFailure(Component.literal("工业数据导出失败：" + error.getMessage()));
            return 0;
        }
        String message = "已导出 " + total + " 条配方记录，其中编码失败 " + failed + " 条。文件：workbench/industry.jsonl";
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }
}
