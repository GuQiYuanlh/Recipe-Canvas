package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchTheme.Glyph;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.recipecanvas.recipe.gui.editor.OmniSequenceResearchView.line;
import static dev.recipecanvas.recipe.gui.editor.OmniSequenceResearchView.title;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;
import static dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.IMPORT;
import static dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.Node;
import static dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.STAR;

final class OmniSequenceResearchLinks {
    private final RecipeEditor editor;
    private final Node node;
    private final List<Node> tree;
    private final RecipeEntry draft;
    private final Runnable update;
    private final LinkedHashMap<String, String> dependencies;
    private final ArrayList<String> unlocks;
    private final List<String> automaticUnlocks;
    private final UIElement rows = column().layout(layout -> layout.widthPercent(100).gapAll(4));
    private int rowsVersion;

    OmniSequenceResearchLinks(RecipeEditor editor, Node node, List<Node> tree, RecipeEntry draft, Runnable update) {
        this.editor = editor;
        this.node = node;
        this.tree = tree;
        this.draft = draft;
        this.update = update;
        dependencies = new LinkedHashMap<>(node.editableLinks().prerequisites());
        unlocks = new ArrayList<>(node.editableLinks().unlocks());
        automaticUnlocks = node.generated() == null ? List.of() : node.graph().unlocks().stream()
                .filter(id -> !unlocks.contains(id)).distinct().toList();
    }

    void display(UIElement body) {
        body.setId("workbench_research_links_editor");
        if (node.generated() != null) body.addChild(line("模组会在重载时补充联动门槛和自动解锁。"));
        body.addChild(rows);
        rebuild();
    }

    void validate() {
        RecipeEditorUi.validateSlotNumbers(rows);
        var original = node.editableLinks();
        var changed = new ResearchGraph.Node(original.key(), dependencies, unlocks);
        if (node.generated() != null) changed = node.generated().project(changed);
        var issues = new ResearchGraph(tree.stream().map(Node::graph).toList()).inspect(List.of(changed), target -> true);
        var cycle = issues.stream().filter(issue -> issue.problem() == ResearchGraph.Problem.CYCLE).findFirst();
        if (cycle.isPresent()) throw new IllegalArgumentException(cycle.get().message());
    }

    private void changed() {
        RecipeResearchCatalog.setLinks(draft, dependencies, unlocks);
        update.run();
    }

    private void rebuild() {
        int version = ++rowsVersion;
        rows.clearAllChildren();
        rows.addChild(sectionTitle("前置研究"));
        dependencies.forEach((id, level) -> {
            var entry = row().layout(layout -> layout.widthPercent(100).gapAll(4));
            entry.addChild(line(id).layout(layout -> layout.flex(1)));
            if (!node.type().equals(STAR)) {
                int count = level.equals("max") ? -1 : level.isBlank() ? 0 : Integer.parseInt(level);
                var input = intField(count, -1, Integer.MAX_VALUE, value -> {
                    if (version != rowsVersion) return;
                    dependencies.put(id, value == -1 ? "max" : value == 0 ? "" : Integer.toString(value));
                    changed();
                });
                input.layout(layout -> layout.width(43).flexShrink(0));
                entry.addChild(input);
            }
            entry.addChild(WorkbenchTheme.icon(Glyph.DELETE, "移除前置研究", () -> {
                if (version != rowsVersion) return;
                dependencies.remove(id);
                changed();
                rebuild();
            }));
            rows.addChild(entry);
        });
        if (!node.type().equals(STAR) && !dependencies.isEmpty()) rows.addChild(line("0 为首次完成，-1 为研究上限"));
        var candidates = new LinkedHashMap<String, String>();
        for (var candidate : tree) {
            if (candidate.id().equals(node.id()) || candidate.type().equals(IMPORT) || dependencies.containsKey(candidate.id().toString())) continue;
            candidates.put(candidate.id().toString(), title(candidate) + " · " + candidate.id());
        }
        rows.addChild(WorkbenchTheme.button("选择前置研究", () -> WorkbenchDialogs.choose(rows, "workbench_research_choose_dependency",
                "前置研究", "recipe_canvas.machine.action.confirm", "", candidates, null, id -> {
                    if (version != rowsVersion) return;
                    dependencies.putIfAbsent(id, "");
                    changed();
                    rebuild();
                })).setActive(!candidates.isEmpty()).setId("workbench_research_add_dependency"));
        if (!node.type().equals(STAR)) unlockRows(version);
        editor.applyWorkbenchTheme(rows);
    }

    private void unlockRows(int version) {
        var targets = OmniSequenceResearchTargets.read(editor);
        rows.addChild(sectionTitle("解锁目标"));
        for (int index = 0; index < unlocks.size(); index++) {
            int position = index;
            var target = OmniSequenceResearchTargets.target(targets, unlocks.get(index));
            rows.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                    WorkbenchDialogs.entry(target.label(), target.id(), () -> OmniSequenceResearchTargets.inspect(editor, target))
                            .addPreIcon(target.icon()).layout(layout -> layout.widthAuto().flex(1)),
                    WorkbenchTheme.icon(Glyph.DELETE, "移除解锁目标", () -> {
                        if (version != rowsVersion) return;
                        unlocks.remove(position);
                        changed();
                        rebuild();
                    })));
        }
        rows.addChild(WorkbenchTheme.button("选择解锁配方", () -> editor.refreshResearchTargets(() -> {
            if (version != rowsVersion || editor.activeDialog() != null || !visibleInWorkspace()) return;
            var available = OmniSequenceResearchTargets.read(editor).values().stream()
                    .filter(target -> !unlocks.contains(target.id()) && !automaticUnlocks.contains(target.id())).toList();
            OmniSequenceResearchTargets.choose(editor, "选择解锁配方", available, target -> addUnlock(version, target.id()));
        }))
                .setId("workbench_research_choose_unlock"));
        rows.addChild(WorkbenchTheme.button("输入配方 ID", () -> enterUnlockId(version)));
        if (!automaticUnlocks.isEmpty()) {
            rows.addChild(WorkbenchTheme.button("查看自动解锁配方 (" + automaticUnlocks.size() + ")", () ->
                    OmniSequenceResearchTargets.browse(editor, automaticUnlocks)));
        }
    }

    private boolean visibleInWorkspace() {
        for (var element = rows; element != null; element = element.getParent()) {
            if (!element.isDisplayed()) return false;
            if (element == editor.workArea()) return true;
        }
        return false;
    }

    private void enterUnlockId(int version) {
        var dialog = WorkbenchDialogs.form("输入解锁配方 ID");
        var field = textField("", ignored -> {});
        field.setId("workbench_research_unlock_id");
        field.textFieldStyle(style -> style.placeholder(Component.literal("配方 ID")));
        var error = line("");
        WorkbenchDialogs.scrollForm(dialog).addChildren(field, error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("添加", () -> {
            var target = field.getText().strip();
            if (!WorkbenchDialogs.validId(target) || unlocks.contains(target) || automaticUnlocks.contains(target)) {
                error.setText(Component.literal("请输入尚未绑定的配方 ID"));
                return;
            }
            dialog.close();
            addUnlock(version, target);
        }).setId("workbench_research_add_unlock").addClass("primary"));
        editor.prepareDialog(dialog);
        dialog.show(editor.getModularUI());
    }

    private void addUnlock(int version, String target) {
        if (version != rowsVersion || unlocks.contains(target) || automaticUnlocks.contains(target)) return;
        unlocks.add(target);
        changed();
        rebuild();
    }
}
