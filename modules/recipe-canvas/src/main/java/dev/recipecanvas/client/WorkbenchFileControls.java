package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.network.chat.Component;
import java.util.List;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

public final class WorkbenchFileControls {
    public final UIElement actions = row(), source = row();
    private final Label path = label(Component.empty());
    public final Button reload;
    private final Button save, switchFile;

    public WorkbenchFileControls(Runnable saveAction, Runnable reloadAction, Runnable switchAction) {
        save = WorkbenchWorkspace.save(saveAction); save.setId("workbench_save");
        reload = WorkbenchTheme.icon(WorkbenchTheme.Glyph.RELOAD, "重载游戏数据", reloadAction); reload.setId("workbench_reload");
        actions.setId("workbench_file_actions").layout(layout -> layout.flexShrink(0).gapAll(4));
        actions.addChildren(save, reload);
        reload.style(style -> style.tooltips(Component.literal("重载已保存文件；保留未保存草稿，机器注册变更仍需重启")));
        path.setId("workbench_script_path").layout(layout -> layout.flex(1).minWidth(0).height(20).paddingHorizontal(6));
        path.textStyle(style -> style.adaptiveWidth(false).textColor(WorkbenchTheme.MUTED));
        path.setOverflowVisible(false);
        source.setId("workbench_source_files").layout(layout -> layout.flex(1).minWidth(78).height(22).gapAll(4));
        switchFile = WorkbenchTheme.icon(WorkbenchTheme.Glyph.FOLDER, "在资源管理器中打开目录", switchAction); switchFile.setId("workbench_switch_script");
        source.addChildren(path, switchFile);
    }

    public void setSaveTarget(String section) {
        save.style(style -> style.tooltips(Component.literal("保存当前「" + section + "」页面（Ctrl+S）")));
    }

    public void update(List<String> paths, boolean recipes, boolean active) {
        update(paths, recipes ? "未保存的草稿" : "请选择机器或配方池", recipes, recipes, active, active);
    }

    public void update(List<String> paths, String placeholder, boolean scope, boolean openFolder, boolean canSave, boolean canReload) {
        String text = paths.isEmpty() ? placeholder : paths.getFirst();
        if (scope && !paths.isEmpty()) text = (text.startsWith("kubejs/") ? "跨存档  ·  " : "当前存档  ·  ") + text;
        if (paths.size() > 1) text += "  （共 " + paths.size() + " 个文件）";
        int width = (int) path.getContentWidth();
        var font = net.minecraft.client.Minecraft.getInstance().font;
        if (width > 24 && font.width(text) > width) {
            int prefix = (width - font.width("…")) / 3;
            text = font.plainSubstrByWidth(text, prefix) + "…" + font.plainSubstrByWidth(text, width - prefix - font.width("…"), true);
        }
        path.setText(Component.literal(text));
        path.style(style -> style.tooltips(Component.literal(String.join("\n", paths))));
        switchFile.setDisplay(openFolder); source.setDisplay(true);
        save.setActive(canSave); reload.setActive(canReload);
    }
}
