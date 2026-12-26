package dev.recipecanvas.client;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import dev.recipecanvas.recipe.data.RecipeEntry;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Read-only JEI reference, constructed only inside a separate dialog. */
public final class NativeJeiRecipeView extends UIElement {
    private final IRecipeLayoutDrawable<?> drawable;
    private final mezz.jei.api.runtime.IJeiRuntime runtime = dev.recipecanvas.recipe.compat.jei.JeiPickerBridge.getRuntime();
    public NativeJeiRecipeView(RecipeEntry entry, JsonObject recipe) {
        setId("native_jei_recipe_view");
        var serializer = net.minecraft.resources.ResourceLocation.parse(recipe.get("type").getAsString());
        var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        var compiled = net.minecraft.world.item.crafting.Recipe.CODEC.parse(ops, recipe).getOrThrow();
        drawable = NativeRecipeCatalog.layout(entry.getRecipeId(), serializer, compiled);
        if (drawable == null) addChild(label(Component.literal("此配方没有可重建的 配方侧栏原生预览；编辑数据保持不变。")));
        else layout(l -> l.width(drawable.getRect().getWidth()).height(drawable.getRect().getHeight()).flexShrink(0));
    }
    public boolean isAvailable() { return drawable != null; }
    @Override public void screenTick() { super.screenTick(); if (isAvailable() && runtime == dev.recipecanvas.recipe.compat.jei.JeiPickerBridge.getRuntime()) drawable.tick(); }
    @Override public void drawBackgroundAdditional(GUIContext context) { draw(context, false); }
    @Override public void drawBackgroundOverlay(GUIContext context) { draw(context, true); }
    private void draw(GUIContext context, boolean overlay) {
        if (drawable == null || runtime != dev.recipecanvas.recipe.compat.jei.JeiPickerBridge.getRuntime()) return;
        context.pose.pushPose();
        try {
            context.pose.translate(getPositionX(), getPositionY(), 0);
            int x = (int) (context.localMouseX - getPositionX()), y = (int) (context.localMouseY - getPositionY());
            if (overlay) drawable.drawOverlays(context.graphics, x, y); else drawable.drawRecipe(context.graphics, x, y);
        } finally { context.pose.popPose(); }
    }
    public static Button referenceButton(RecipeEntry entry, Supplier<JsonObject> source) {
        var button = WorkbenchTheme.button("查看 配方侧栏原配方", () -> {});
        button.setId("native_jei_reference");
        button.setOnClick(event -> {
            var dialog = new Dialog().setTitle("配方侧栏原配方 · 只读参考").darkenBackground().setClickOutsideClose(false);
            dialog.setId("native_jei_reference_dialog");
            dialog.overlay.layout(l -> l.widthPercent(65).heightPercent(65).minWidth(240).minHeight(150));
            dialog.contentContainer.layout(l -> l.flex(1).minHeight(0));
            dialog.addContent(label(Component.literal("预览当前草稿；关闭后返回统一编辑画布。")));
            var scroll = new ScrollerView(); scroll.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
            try {
                var view = new NativeJeiRecipeView(entry, source.get()); scroll.addScrollViewChild(view);
                if (view.isAvailable()) {
                    var window = net.minecraft.client.Minecraft.getInstance().getWindow();
                    int width = Math.min((int) (window.getGuiScaledWidth() * 0.85), Math.max(240, view.drawable.getRect().getWidth() + 28));
                    int height = Math.min((int) (window.getGuiScaledHeight() * 0.85), Math.max(150, view.drawable.getRect().getHeight() + 90));
                    dialog.overlay.layout(l -> l.width(width).height(height));
                }
            }
            catch (RuntimeException error) { scroll.addScrollViewChild(label(Component.literal("无法预览：" + error.getMessage()))); }
            dialog.addContent(scroll); dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
            dialog.show(button.getModularUI());
        });
        return button;
    }
}
