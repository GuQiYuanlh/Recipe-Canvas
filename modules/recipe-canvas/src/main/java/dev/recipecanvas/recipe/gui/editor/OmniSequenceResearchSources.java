package dev.recipecanvas.recipe.gui.editor;

import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchTheme.Glyph;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.OmniSequenceResearchView.line;
import static dev.recipecanvas.recipe.gui.editor.OmniSequenceResearchView.title;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.column;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.row;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.sectionTitle;
import static dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.Node;

final class OmniSequenceResearchSources {
    private OmniSequenceResearchSources() {}

    static void show(RecipeEditor editor, List<Node> nodes, String unavailable, Consumer<Node> locate) {
        var names = new LinkedHashMap<String, String>();
        var byId = new LinkedHashMap<String, Node>();
        for (var node : nodes) {
            var generated = node.generated();
            if (generated == null) continue;
            String id = node.id().toString();
            byId.put(id, node);
            names.put(id, generated.machine() == null ? title(node) : title(node) + " · " + generated.machine());
        }
        var dialog = WorkbenchDialogs.list("联动研究");
        dialog.setId("workbench_research_integration_sources");
        var details = column().layout(layout -> layout.widthPercent(100).flexShrink(0).gapAll(4));
        if (byId.isEmpty()) {
            dialog.addContent(line(unavailable.isEmpty() ? "当前世界没有生成联动研究" : unavailable));
        } else {
            var selection = new LinkedHashSet<String>();
            var first = byId.firstEntry();
            selection.add(first.getKey());
            Consumer<String> select = id -> {
                selection.clear();
                selection.add(id);
                details.clearAllChildren();
                var node = byId.get(id);
                var generated = node.generated();
                details.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                        sectionTitle(title(node)).layout(layout -> layout.flex(1)),
                        WorkbenchTheme.icon(Glyph.COPY, "复制研究 ID", () -> Minecraft.getInstance().keyboardHandler.setClipboard(id))));
                details.addChild(line(id));
                if (generated.machine() != null) details.addChild(line("联动机器 · " + generated.machine()));
                if (!generated.serializers().isEmpty()) details.addChild(line("来源配方类型 · " + String.join("、", generated.serializers())));
                var unlocks = node.graph().unlocks();
                if (!unlocks.isEmpty()) {
                    details.addChild(WorkbenchTheme.button("查看解锁配方 (" + unlocks.size() + ")", () ->
                            OmniSequenceResearchTargets.browse(editor, unlocks)).setId("workbench_research_integration_unlocks"));
                }
                if (generated.ambiguous()) details.addChild(line("游戏中存在多个同 ID 定义"));
                if (generated.declarationId() == null) {
                    details.addChild(line(generated.machine() == null ? "由研究系统在运行时生成，来源文件未定位"
                            : "来源 · 研究系统内置机器联动规则"));
                } else {
                    details.addChild(line("机器配方联动 · " + generated.declarationId()));
                    var definitions = editor.recipeCatalog.definitions(generated.declarationId(), RecipeProjectType.mayWriteScripts());
                    if (definitions.isEmpty()) details.addChild(line("当前配方目录未定位到声明文件"));
                    for (var source : definitions) {
                        details.addChild(WorkbenchDialogs.entry(source.location(), source.location(), () ->
                                net.minecraft.Util.getPlatform().openFile(FMLPaths.GAMEDIR.get().resolve(source.source().path()).toFile())));
                    }
                    if (node.canEdit() && editor.recipeCatalogReady && editor.recipeScanError == null) {
                        details.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                                WorkbenchTheme.button("在树中定位", () -> { dialog.close(); locate.accept(node); }),
                                WorkbenchTheme.button("编辑原声明", () -> {
                                    dialog.close();
                                    editor.editResearchNode(node, false);
                                }).addClass("primary").setId("workbench_research_integration_edit")));
                    }
                }
                editor.applyWorkbenchTheme(details);
            };
            dialog.addContent(WorkbenchDialogs.choices(names, selection, select, "workbench_research_integration_result", true));
            WorkbenchDialogs.scrollForm(dialog).addChild(details);
            select.accept(first.getKey());
        }
        dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
        editor.prepareDialog(dialog);
        dialog.show(editor.getModularUI());
    }
}
