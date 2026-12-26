package dev.recipecanvas.mmcr.design;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;

public final class MmcrRecipeInformation {
    public static final String PATH = "kubejs/client_scripts/recipe_canvas/machines/recipe_information.js";
    private static final String HEADER = "// Recipe Canvas MMCR recipe information.\nMMCREvents.client(event => {\n    const information = ";
    private static final String FOOTER = """

                for (const [id, lines] of Object.entries(information.recipes || {})) {
                    for (const line of lines) event.addRecipeInfo(id, '%s', line)
                }
                for (const [id, lines] of Object.entries(information.pools || {})) {
                    for (const line of lines) event.addRecipePoolInfo(id, '%s', line)
                }
            })
            """;

    private MmcrRecipeInformation() {}

    public static JsonObject read(String source) {
        if (source.isEmpty()) return new JsonObject();
        String normalized = source.replace("\r\n", "\n");
        if (!normalized.startsWith(HEADER) || !normalized.endsWith(FOOTER)) {
            throw new IllegalArgumentException("配方信息脚本包含工作台表单无法编辑的内容：" + PATH);
        }
        var information = JsonParser.parseString(normalized.substring(HEADER.length(), normalized.length() - FOOTER.length())).getAsJsonObject();
        for (String scope : List.of("recipes", "pools")) {
            if (!information.has(scope)) continue;
            for (var entry : information.getAsJsonObject(scope).entrySet()) {
                for (var line : entry.getValue().getAsJsonArray()) {
                    if (!line.isJsonPrimitive() || !line.getAsJsonPrimitive().isString()) {
                        throw new IllegalArgumentException("配方信息必须是文本：" + entry.getKey());
                    }
                }
            }
        }
        return information;
    }

    static String write(JsonObject information) {
        return HEADER + new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(information) + FOOTER;
    }
}
