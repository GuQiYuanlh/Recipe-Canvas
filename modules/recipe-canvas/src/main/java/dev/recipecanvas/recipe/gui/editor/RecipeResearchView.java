package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Set;

final class RecipeResearchView {
    private RecipeResearchView() {}

    static void show(RecipeEditor editor, RecipeProject project, RecipeEntry entry) {
        var node = entry.model().research();
        if (node == null) throw new IllegalArgumentException("当前配方没有研究定义");
        var dialog = WorkbenchDialogs.list("研究关系");
        dialog.setId("workbench_research_graph");
        var body = WorkbenchDialogs.scrollForm(dialog);
        var local = new LinkedHashMap<String, RecipeEntry>();
        for (var draft : project.getRecipeFile().getEntries()) {
            if (!draft.isImplicitId() && draft.getOperation() != dev.recipecanvas.recipe.data.RecipeOperation.REMOVE)
                local.put(draft.getRecipeId().toString(), draft);
        }
        body.addChild(RecipeEditorUi.sectionTitle("前置研究  ↓"));
        if (node.prerequisites().isEmpty()) body.addChild(RecipeEditorUi.label(Component.literal("无需前置")));
        node.prerequisites().forEach((target, level) -> link(body, editor, target, level, local.get(target), dialog::close));
        body.addChild(RecipeEditorUi.sectionTitle("当前研究 · " + node.key().id()));
        body.addChild(RecipeEditorUi.sectionTitle("↓  解锁目标"));
        if (node.unlocks().isEmpty()) body.addChild(RecipeEditorUi.label(Component.literal("无显式解锁目标")));
        node.unlocks().forEach(target -> link(body, editor, target, "", local.get(target), dialog::close));
        if (!editor.recipeCatalogReady || editor.recipeScanError != null) {
            body.addChild(RecipeEditorUi.label(Component.literal("目录尚未就绪，未检查跨文件关系")));
        } else {
            var related = local.values().stream().filter(RecipeEntry::supportsResearch)
                    .map(value -> value.model().research()).filter(java.util.Objects::nonNull).toList();
            var issues = editor.recipeCatalog.inspectResearch(related, Set.of(), target -> {
                var id = ResourceLocation.tryParse(target);
                return local.containsKey(target) || id != null && editor.recipeIdInUse(id);
            });
            if (!issues.isEmpty()) body.addChild(RecipeEditorUi.sectionTitle("当前文件 · 需要核对"));
            for (var issue : issues) body.addChild(RecipeEditorUi.label(Component.literal(issue.message()))
                    .textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP))
                    .layout(layout -> layout.widthPercent(100).minWidth(0)));
        }
        dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
        dialog.show(editor.getModularUI());
    }

    private static void link(UIElement body, RecipeEditor editor, String target, String level, RecipeEntry local, Runnable close) {
        var id = ResourceLocation.tryParse(target);
        boolean indexed = id != null && editor.recipeCatalog.defines(id);
        String source = local != null ? "当前文件" : indexed ? "打开来源" : id != null && editor.recipeIdInUse(id) ? "运行时" : "未定位";
        String title = (level.isBlank() ? "" : "等级 " + level + " · ") + target;
        if (local == null && !indexed) {
            body.addChild(RecipeEditorUi.label(Component.literal(source + "  " + title))
                    .textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP))
                    .layout(layout -> layout.widthPercent(100).minWidth(0)));
            return;
        }
        var row = WorkbenchDialogs.entry(source + "  " + title, title, () -> {
            close.run();
            if (local != null && editor.getCurrentProject() instanceof RecipeProject project) project.selectEntry(local);
            else if (indexed) editor.importJeiRecipe(id, false);
        });
        body.addChild(row);
    }
}
