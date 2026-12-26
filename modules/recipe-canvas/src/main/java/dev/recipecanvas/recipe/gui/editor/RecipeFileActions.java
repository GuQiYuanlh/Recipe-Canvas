package dev.recipecanvas.recipe.gui.editor;

import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.files.FileTransactions;
import dev.recipecanvas.files.RecipeDocuments;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

record RecipeFileActions(RecipeEditor editor, RecipeProject project) {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private interface Action { void run() throws Exception; }

    private void checked(Action action) {
        try {
            editor.requireFileActionReady(project);
            action.run();
        } catch (Exception failure) {
            editor.notifyStatus(String.valueOf(failure.getMessage()), true);
        }
    }

    void convert() { convert(false, null); }

    void convert(boolean fromSave, Runnable onFinish) {
        try {
            var sequence = fromSave ? editor.closingSequence() : null;
            editor.requireConversionReady(project, sequence);
            RecipeEditorUi.validateSlotNumbers(project.getWorkbenchView());
            var conversion = RecipeProjectType.previewCustom(project);
            var preview = conversion.expressions();
            String title = fromSave ? "当前修改需转换为 custom" : "转换简写";
            WorkbenchDialogs.compare(editor, title + " · " + project.sourcePath.getFileName(), preview.original(), preview.replacement(),
                    "确认转换并保存", () -> {
                        try {
                            editor.requireConversionReady(project, sequence);
                            if (RecipeProjectType.confirmCustom(project, conversion) == RecipeProjectType.SaveResult.COMMITTED)
                                editor.notifySaved(false);
                            if (onFinish != null) onFinish.run();
                        } catch (Exception failure) { conversionError(failure); }
                    });
        } catch (Exception failure) { conversionError(failure); }
    }

    private void conversionError(Exception failure) {
        dev.recipecanvas.recipe.RecipeRuntime.LOGGER.warn("Recipe conversion failed for {}", project.sourcePath, failure);
        editor.notifyStatus("简写转换未完成 · " + failure.getMessage(), true);
    }

    void history() {
        checked(() -> {
            var records = RecipeDocuments.store().transactions().stream()
                    .filter(record -> record.requiresRecovery() || record.state().equals("completed"))
                    .sorted(Comparator.comparing(FileTransactions.Transaction::requiresRecovery).reversed()).toList();
            page(records, 0);
        });
    }

    private void page(List<FileTransactions.Transaction> records, int start) {
        var dialog = WorkbenchDialogs.list("文件历史 · " + records.size() + " 条");
        dialog.setId("workbench_history_list");
        var body = WorkbenchDialogs.scrollForm(dialog);
        if (records.isEmpty()) body.addChild(RecipeEditorUi.label(Component.literal("暂无保存记录")));
        int end = Math.min(records.size(), start + 20);
        for (var record : records.subList(start, end)) {
            String path = record.changes().getFirst().path();
            String filename = java.nio.file.Path.of(path).getFileName().toString();
            String title = (record.requiresRecovery() ? "中断 · " : "") + DATE.format(Instant.parse(record.time()))
                    + "  " + (record.changes().size() > 1 ? record.changes().size() + " 个文件 · " : "") + filename;
            body.addChild(WorkbenchDialogs.entry(title, record.kind() + "\n" + path, () -> checked(() -> {
                var recovery = RecipeProjectType.previewRecovery(project, record.id());
                dialog.close();
                review(recovery);
            })).setId("workbench_history_" + record.id()));
        }
        if (start > 0) dialog.addButton(WorkbenchTheme.button("上一页", () -> { dialog.close(); page(records, start - 20); }));
        if (end < records.size()) dialog.addButton(WorkbenchTheme.button("下一页", () -> { dialog.close(); page(records, end); }));
        dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
        dialog.show(editor.getModularUI());
    }

    private void review(RecipeProjectType.Recovery recovery) {
        var plan = recovery.plan();
        var changes = plan.transaction().changes();
        var dialog = WorkbenchDialogs.list(plan.transaction().requiresRecovery() ? "恢复中断的事务" : "恢复至本次保存前");
        dialog.setId("workbench_history_review");
        var body = WorkbenchDialogs.scrollForm(dialog);
        body.addChild(RecipeEditorUi.label(Component.literal("点击文件比较版本。确认后将一起恢复本次涉及的文件。")));
        for (int index = 0; index < changes.size(); index++) {
            int position = index;
            var change = changes.get(index);
            String current = plan.current().get(change.path());
            String action = current.equals(change.before()) ? "不变" : change.before().equals("missing") ? "删除" : current.equals("missing") ? "还原" : "替换";
            body.addChild(WorkbenchDialogs.entry(action + "  " + change.path(), change.path(), () -> checked(() -> {
                var text = RecipeDocuments.store().compareRecovery(plan, position);
                WorkbenchDialogs.compare(editor, text.path(), text.current(), text.restored(), "", null);
            })).setId("workbench_history_file_" + index));
        }
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("确认恢复", () -> checked(() -> {
            editor.requireRecoveryReady(recovery);
            RecipeProjectType.applyRecovery(project, recovery);
            dialog.close();
            editor.afterRecovery(recovery);
        })).setId("workbench_history_confirm"));
        dialog.show(editor.getModularUI());
    }
}
