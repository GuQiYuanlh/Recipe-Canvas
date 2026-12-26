package dev.recipecanvas.files;

import com.google.gson.JsonObject;
import dev.recipecanvas.project.RecipeNumbers;
import net.minecraft.resources.ResourceLocation;
import java.util.Objects;
import static dev.recipecanvas.files.RecipeDocuments.mergeSource;

/** A single statement anchored in the exact source used to prepare the write. */
record RecipeSourcePatch(RecipeSource source, RecipeSource.Entry entry) {
    static RecipeSourcePatch locate(RecipeSource source, int index) {
        if (index < 0 || index >= source.entries().size()) throw new IllegalArgumentException("配方位置已变化，请刷新目录");
        var entry = source.entries().get(index);
        if (entry.dynamicContext()) throw new IllegalArgumentException("此配方由脚本动态生成，请编辑源语句");
        if (entry.operationStart() < 0 || entry.start() < entry.operationStart() ||
                entry.end() < entry.start() || entry.end() > source.text().length())
            throw new IllegalArgumentException("配方语句范围无效，请重新打开");
        return new RecipeSourcePatch(source, entry);
    }

    String delete() {
        String text = source.text();
        int start = text.lastIndexOf('\n', entry.operationStart() - 1) + 1;
        int end = text.indexOf('\n', entry.end());
        if (end < 0) end = text.length();
        String tail = text.substring(entry.end(), end).strip();
        if (entry.standalone() && text.substring(start, entry.operationStart()).isBlank() && (tail.isEmpty() || tail.equals(";")))
            return text.substring(0, start) + text.substring(Math.min(end + 1, text.length()));
        return text.substring(0, entry.operationStart()) + "void 0" + text.substring(entry.end());
    }

    String update(RecipeDocuments.SourceRecipe originalSource, JsonObject original, JsonObject next,
                  ResourceLocation nextId, boolean renamed) {
        var current = entry;
        boolean data = current.receiver().isEmpty();
        var changed = originalSource.recipe().deepCopy();
        if (!original.get("type").equals(next.get("type"))) {
            changed.keySet().removeIf(key -> !key.equals("neoforge:conditions"));
            mergeSource(changed, new JsonObject(), next.getAsJsonObject("recipe"));
        } else {
            mergeSource(changed, original.getAsJsonObject("recipe"), next.getAsJsonObject("recipe"));
            if ("jdte:infusion".equals(next.get("type").getAsString())
                    && changed.get("input") instanceof JsonObject input && input.has("id")
                    && !Objects.equals(original.getAsJsonObject("recipe").get("input"), next.getAsJsonObject("recipe").get("input"))) {
                changed.add("input", next.getAsJsonObject("recipe").get("input").deepCopy());
            }
        }
        String text = source.text();
        String updated;
        if (RecipeNumbers.same(changed, originalSource.recipe()) && !renamed) {
            updated = text;
        } else if (originalSource.start() < 0) {
            updated = RecipeSource.patchShorthand(text, current, originalSource.recipe(), changed, renamed ? nextId.toString() : null);
        } else {
            String withId = !data && renamed ? RecipeSource.patchCustomId(text, current, nextId.toString()) : text;
            updated = RecipeScriptDocument.patchRecipe(withId, originalSource.start(), originalSource.end(), originalSource.recipe(), changed);
        }
        if (!data && (!Objects.equals(original.get("filter"), next.get("filter"))
                || current.replacement() && text.startsWith(current.receiver() + ".addedRecipes",current.operationStart()))) {
            String newline = text.contains("\r\n") ? "\r\n" : "\n";
            updated = RecipeScriptDocument.patchFilter(updated, current.operationStart(), current.start(), current.receiver(), next, newline);
        }
        String prefix = text.substring(0, current.operationStart());
        String suffix = text.substring(current.end());
        if (!updated.startsWith(prefix) || !updated.endsWith(suffix) || updated.length() < prefix.length() + suffix.length())
            throw new IllegalArgumentException("变更超出目标配方范围，已取消保存");
        return updated;
    }
}
