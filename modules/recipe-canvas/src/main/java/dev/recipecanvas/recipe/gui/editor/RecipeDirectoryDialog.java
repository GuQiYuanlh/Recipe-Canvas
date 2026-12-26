package dev.recipecanvas.recipe.gui.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchSavePreview;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import dev.recipecanvas.client.WorkbenchSearch;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class RecipeDirectoryDialog {
    private RecipeDirectoryDialog() {}

    static void directory(RecipeEditor editor, UIElement header, UIElement list, Path onlyFile) {
        list.layout(layout -> layout.widthPercent(100).gapAll(3));
        var search = textField(editor.recipeCatalogQuery, ignored -> {});
        search.setId("workbench_recipe_directory_search");
        search.textFieldStyle(style -> style.placeholder(Component.literal("搜索配方")));
        search.style(style -> style.tooltips(Component.literal("名称、拼音、ID 或 @模组")));
        Runnable refresh = () -> {
            list.clearAllChildren();
            var matches = new java.util.ArrayList<Runnable>();
            if (!editor.recipeCatalogReady) {
                list.addChild(wrapped("正在读取配方文件…"));
                return;
            }
            String query = search.getText().strip();
            var workstation = editor.getRecipeCatalogWorkstation();
            for (var source : editor.recipeSources) {
                if (onlyFile != null && !FMLPaths.GAMEDIR.get().resolve(source.path()).toAbsolutePath().normalize().equals(onlyFile)) continue;
                for (var candidate : editor.recipeCatalog.entries().getOrDefault(source.path(), List.of())) {
                    if (dev.recipecanvas.RecipeCanvasMod.isResearchType(candidate.type())) continue;
                    boolean removal = candidate.entry().getOperation() == RecipeOperation.REMOVE;
                    if (workstation != null && (removal || !RecipeEditorTypes.isInCategory(candidate.type(), workstation))) continue;
                    var visible = editor.indexedRecipeDraft(source, candidate.index());
                    if (visible != null) candidate = candidate.withDraft(visible);
                    var entry = source.entries().get(candidate.index());
                    int sourceIndex = candidate.index();
                    if (!matches(display(source), entry, candidate, query)) continue;
                    var row = candidate;
                    matches.add(() -> addRow(editor, list, source, sourceIndex, row));
                }
            }
            if (matches.isEmpty()) list.addChild(wrapped(query.isEmpty() && workstation == null
                    ? "未读取到可操作的配方" : "没有匹配配方"));
            appendRows(editor, list, matches, onlyFile, 0, editor.directoryLimit(onlyFile));
        };
        search.setTextResponder(query -> { editor.setRecipeSearch(query); refresh.run(); });
        refresh.run();
        header.addChild(search);
        editor.applyWorkbenchTheme(header);
    }

    private static void appendRows(RecipeEditor editor, UIElement list, List<Runnable> rows, Path file, int start, int limit) {
        int end = Math.min(limit, rows.size());
        for (int index = start; index < end; index++) rows.get(index).run();
        if (end < rows.size()) {
            var more = WorkbenchTheme.button("显示更多 · " + end + "/" + rows.size(), () -> {
                list.removeChild(list.getChildren().getLast());
                editor.rememberDirectoryLimit(file, end + 60);
                appendRows(editor, list, rows, file, end, end + 60);
            });
            list.addChild(more.setId("workbench_directory_more"));
        }
        editor.applyWorkbenchTheme(list);
    }

    private static void addRow(RecipeEditor editor, UIElement list, RecipeSource source, int index, RecipeDocuments.CatalogEntry row) {
        var entry = source.entries().get(index);
        boolean removal = row.entry().getOperation() == RecipeOperation.REMOVE;
        var type = removal ? null : RecipeEditorTypes.displayType(row.type());
        String subject = removal ? row.entry().getRemovalMode().label() + " · " + removalName(row.entry()).getString()
                : entry.product() + " · " + type;
        var tooltip = Component.literal(display(source) + ":" + entry.line() + " · " + subject);
        var details = removal || row.hasCanvas() ? new Component[0]
                : new Component[]{Component.translatable("recipe_canvas.editor.canvas.unavailable")};
        var icon = removal ? removalIcon(row.entry()) : productIcon(row.result(), entry.product());
        var button = recipeRow(productName(entry, row), icon, type, tooltip, () -> openEntry(editor, source, index), details);
        button.setId("workbench_recipe_directory_entry");
        if (editor.isSelectedRecipeSource(source, index)) button.addClass("selected");
        list.addChild(recipeRowActions(editor, button, row.entry().getOperation(),
                removal ? null : () -> openEntry(editor, source, index, true, false),
                () -> openEntry(editor, source, index, false, true)));
    }

    private static Component typeName(ResourceLocation type) {
        return RecipeEditorTypes.displayName(type);
    }

    private static boolean matches(String file, RecipeSource.Entry entry, RecipeDocuments.CatalogEntry candidate, String query) {
        if (query.isEmpty()) return true;
        if (candidate.entry().getOperation() == RecipeOperation.REMOVE)
            return WorkbenchSearch.matchesQuery(file + ' ' + candidate.entry().getRemovalMode().label() + ' ' + candidate.entry().removalTarget()
                    + ' ' + productName(entry, candidate).getString(), query);
        var result = candidate.result();
        String resultId = result.isEmpty() ? "" : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem()).toString();
        var station = RecipeEditorTypes.get(candidate.type()).map(value -> RecipeEditorTypes.requireCategory(value.category()).displayName().getString()).orElse("");
        return WorkbenchSearch.matchesQuery(file + ' ' + RecipeEditorTypes.displayType(candidate.type()) + ' ' + typeName(candidate.type()).getString()
                + ' ' + entry.id() + ' ' + entry.product() + ' ' + resultId + ' ' + station + ' ' + productName(entry, candidate).getString(), query);
    }

    private static Component productName(RecipeSource.Entry entry, RecipeDocuments.CatalogEntry candidate) {
        if (candidate.entry().getOperation() == RecipeOperation.REMOVE) return removalName(candidate.entry());
        return sourceProductName(entry, candidate);
    }

    private static Component sourceProductName(RecipeSource.Entry entry, RecipeDocuments.CatalogEntry candidate) {
        if (candidate.type().toString().equals("ad_astra:space_station_recipe") && !entry.product().isEmpty()) {
            var dimension = ResourceLocation.parse(entry.product());
            return Component.translatableWithFallback(dimension.toLanguageKey("dimension"), dimension.toString());
        }
        if (!candidate.result().isEmpty() || !entry.product().isEmpty())
            return RecipeEditorUi.productName(candidate.result(), entry.product());
        return Component.literal(!entry.id().isEmpty() ? entry.id() : "第 " + entry.line() + " 行");
    }

    static void openEntry(RecipeEditor editor, RecipeSource source, int index) {
        openEntry(editor, source, index, false, false);
    }

    static void chooseDefinition(RecipeEditor editor, ResourceLocation id, List<RecipeDocuments.RecipeSourceDescriptor> matches) {
        var dialog = WorkbenchDialogs.list(matches.size() == 1 ? "配方来源 · 只读" : "选择配方定义");
        dialog.setId("workbench_recipe_definitions");
        var results = WorkbenchDialogs.scrollForm(dialog);
        results.addChild(wrapped(id.toString()));
        for (var match : matches) {
            if (!match.restriction().isEmpty()) {
                results.addChild(wrapped(match.location() + " · " + match.restriction()));
                continue;
            }
            var button = textButton(Component.literal(match.location()), null, event -> {
                dialog.close();
                if (editor.recipeSources.contains(match.source())) openEntry(editor, match.source(), match.index());
                else editor.notifyStatus("来源已变化，请重新选择", true);
            });
            button.text.textStyle(style -> style.adaptiveWidth(false));
            button.text.layout(layout -> layout.flex(1).minWidth(0));
            button.text.setOverflowVisible(false);
            button.style(style -> style.tooltips(Component.literal(match.location())));
            button.layout(layout -> layout.widthPercent(100).minWidth(0).height(22).paddingHorizontal(5));
            results.addChild(button);
        }
        dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
        dialog.show(editor.getModularUI());
    }

    private static void openEntry(RecipeEditor editor, RecipeSource source, int index, boolean duplicate, boolean delete) {
        if (!editor.recipeCatalogReady || !editor.recipeSources.contains(source)) {
            editor.notifyStatus("目录正在刷新或来源已失效，请重新选择", true);
            return;
        }
        var row = editor.recipeCatalog.entry(source.path(), index).orElse(null);
        if (row != null && dev.recipecanvas.RecipeCanvasMod.isResearchType(row.type())) {
            editor.showResearch(row.entry());
            return;
        }
        var capabilities = editor.recipeCatalog.describe(source, index, RecipeProjectType.mayWriteScripts()).capabilities();
        if (delete && !capabilities.delete() || duplicate && !capabilities.copy()
                || capabilities.editing() == RecipeDocuments.Editing.LOCATION_ONLY) {
            editor.notifyStatus(capabilities.restriction().isBlank() ? "此来源不支持该操作" : capabilities.restriction(), true);
            return;
        }
        try {
            if (!source.hash().equals(RecipeDocuments.store().hash(source.path().toString()))) {
                editor.startRecipeScan(false);
                editor.notifyStatus("来源文件已变化，正在刷新目录。当前草稿已保留，请重新选择", true);
                return;
            }
        } catch (java.io.IOException failure) {
            editor.notifyStatus("无法读取配方来源 · " + failure.getMessage(), true);
            return;
        }
        if (editor.isSelectedRecipeSource(source, index)) {
            if (duplicate && editor.getCurrentProject() instanceof RecipeProject current) {
                current.saveCurrentVisualState();
                editor.duplicateRecipeSource(current.getRecipeFile().getEntries().getFirst());
                return;
            }
            if (!delete) return;
        }
        RecipeProject project;
        try {
            var cached = editor.recipeCatalog.entry(source.path(), index).orElseThrow();
            project = RecipeProjectType.TYPE.loadSource(source, index, cached.copyEntry());
        } catch (RuntimeException failure) {
            editor.notifyStatus("无法打开配方 · " + failure.getMessage(), true);
            return;
        }
        if (duplicate) editor.duplicateRecipeSource(project.getRecipeFile().getEntries().getFirst());
        else editor.openRecipeSource(project, FMLPaths.GAMEDIR.get().resolve(source.path()).toFile(), delete);
    }

    private static ScrollerView scroller(UIElement content) {
        var scroll = new ScrollerView();
        scroll.layout(layout -> layout.widthPercent(100).flex(1).minHeight(0));
        scroll.horizontalScroller.setDisplay(false);
        scroll.addScrollViewChild(content);
        return scroll;
    }

    static void chooseMoveTarget(RecipeEditor editor, RecipeProject project, String id, Runnable browse) {
        var dialog = WorkbenchDialogs.list("转移配方到文件");
        dialog.setId("workbench_recipe_move_targets");
        var results = WorkbenchDialogs.scrollForm(dialog);
        var root = FMLPaths.GAMEDIR.get();
        var files = editor.recipeSources.stream().filter(source -> source.path().startsWith(RecipeSource.SCRIPTS))
                .filter(source -> !root.resolve(source.path()).toAbsolutePath().normalize().equals(project.sourcePath)).toList();
        java.util.function.Consumer<String> render = query -> {
            results.clearAllChildren();
            for (var source : files) {
                var name = display(source);
                if (!query.isBlank() && !WorkbenchSearch.matchesQuery(name, query)) continue;
                var target = WorkbenchTheme.button(name, () -> {
                    dialog.close();
                    move(editor, project, id, root.resolve(source.path()));
                });
                target.setId("workbench_recipe_move_target");
                target.text.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).adaptiveWidth(false));
                target.layout(layout -> layout.widthPercent(100).minWidth(0));
                results.addChild(target);
            }
            if (results.getChildren().isEmpty()) results.addChild(wrapped("没有匹配的脚本"));
            editor.applyWorkbenchTheme(results);
        };
        var search = textField("", render);
        search.textFieldStyle(style -> style.placeholder(Component.literal("搜索 KubeJS 脚本")));
        dialog.contentContainer.addChildAt(search, 0);
        render.accept("");
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("浏览其他脚本", () -> { dialog.close(); browse.run(); }));
        dialog.show(editor.getModularUI());
    }

    static void move(RecipeEditor editor, RecipeProject project, String id, Path target) {
        try {
            editor.requireRecipeMoveReady();
            var plan = RecipeProjectType.planMove(project, id, target);
            var move = plan.move();
            var changes = new java.util.ArrayList<>(WorkbenchSavePreview.recipes(plan.prepared().previous(), plan.draft()));
            changes.add(new WorkbenchSavePreview.Change(id, "定义所在文件", new JsonPrimitive(move.source()), new JsonPrimitive(move.target()), false));
            var files = new JsonObject();
            files.addProperty(move.source(), "移出配方");
            files.addProperty(move.target(), "写入配方");
            var raw = new JsonObject();
            raw.add("files", files);
            var warnings = new com.google.gson.JsonArray();
            warnings.add("转移后，配方按目标脚本的加载顺序执行。");
            raw.add("warnings", warnings);
            WorkbenchSavePreview.show(editor, changes, raw, () -> {
                try {
                    editor.requireRecipeMoveReady();
                    if (editor.getCurrentProject() != project) throw new IOException("草稿已变化，请重新预览");
                    RecipeProjectType.saveMove(project, plan);
                    editor.recipeMoved(target, id);
                } catch (Exception failure) { editor.notifyStatus("移动失败 · " + failure.getMessage(), true); }
            });
        } catch (Exception failure) { editor.notifyStatus("无法移动 · " + failure.getMessage(), true); }
    }

    private static String display(RecipeSource source) {
        return source.path().toString().replace('\\', '/');
    }

    private static Label wrapped(String text) {
        var result = label(Component.literal(text));
        result.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveWidth(false));
        return result;
    }
}
