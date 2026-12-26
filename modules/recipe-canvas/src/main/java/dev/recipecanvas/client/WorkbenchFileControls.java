package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import dev.vfyjxf.taffy.style.AlignItems;
import net.minecraft.network.chat.Component;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

public final class WorkbenchFileControls {
    public final UIElement actions = row(), source = row();
    public final Button reload;
    private final Button save, switchFile;

    public WorkbenchFileControls(Runnable saveAction, Runnable reloadAction, Runnable switchAction) {
        save = WorkbenchWorkspace.save(saveAction); save.setId("workbench_save");
        reload = WorkbenchTheme.icon(WorkbenchTheme.Glyph.RELOAD, "重载游戏数据", reloadAction); reload.setId("workbench_reload");
        actions.setId("workbench_file_actions").layout(layout -> layout.flexShrink(0).gapAll(4));
        actions.addChildren(save, reload);
        reload.style(style -> style.tooltips(Component.literal("重载已保存文件；保留未保存草稿，机器注册变更仍需重启")));
        source.setId("workbench_source_files").layout(layout -> layout.flex(1).minWidth(0).height(22)
                .alignItems(AlignItems.CENTER).justifyContent(dev.vfyjxf.taffy.style.AlignContent.FLEX_END));
        switchFile = WorkbenchTheme.icon(WorkbenchTheme.Glyph.FOLDER, "在资源管理器中打开目录", switchAction);
        switchFile.setId("workbench_switch_script");
        source.addChild(switchFile);
    }

    public void setSaveTarget(String section) {
        save.style(style -> style.tooltips(Component.literal("保存当前「" + section + "」页面（Ctrl+S）")));
    }

    public void update(boolean openFolder, boolean canSave, boolean canReload) {
        switchFile.setDisplay(openFolder);
        source.layout(layout -> layout.minWidth(openFolder ? 22 : 0));
        save.setActive(canSave);
        reload.setActive(canReload);
    }
}
