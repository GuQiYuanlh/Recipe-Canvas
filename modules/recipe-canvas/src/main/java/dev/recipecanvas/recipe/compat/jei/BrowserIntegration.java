package dev.recipecanvas.recipe.compat.jei;

import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.recipecanvas.recipe.RecipeRuntime;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.RecipeCanvasMod;
import dev.recipecanvas.client.WorkbenchTheme;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

@JeiPlugin
public final class BrowserIntegration implements IModPlugin {
    private dev.recipecanvas.mmcr.client.MmcrJeiMobJars mmcrMobJars;

    @Override
    public void registerAdvanced(mezz.jei.api.registration.IAdvancedRegistration registration) {
        if (RecipeCanvasMod.isMmcrLoaded()) dev.recipecanvas.mmcr.client.MmcrJeiInformation.register(registration);
    }

    @Override
    public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration registration) {
        registration.addGuiScreenHandler(dev.recipecanvas.recipe.gui.editor.RecipeEditor.screenType(), screen -> {
            var editor = dev.recipecanvas.recipe.gui.editor.RecipeEditor.current(screen);
            // JEI also queries the screen before Minecraft assigns its dimensions.
            if (editor == null || screen.width <= 1 || screen.height <= 1) return null;
            return new WorkbenchGuiProperties(screen.getClass(), editor.workAreaLeft(screen.width), 0,
                    editor.workAreaWidth(screen.width), screen.height, screen.width, screen.height);
        });
    }

    public static void routeGhostIngredient(dev.recipecanvas.recipe.gui.editor.RecipeEditor editor,
            com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent event) {
        var dialog = editor.activeDialog();
        event.stopPropagation();
        var scoped = com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent.create(event.type);
        var project = editor.getCurrentProject();
        scoped.target = dialog != null ? dialog.contentContainer
                : editor.isRecipeSection() && project instanceof dev.recipecanvas.recipe.gui.editor.RecipeProject recipe
                    ? recipe.getWorkbenchView() : editor.workArea();
        scoped.customData = event.customData;
        com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher.dispatchAllChildren(scoped);
        if (event.customData instanceof com.lowdragmc.lowdraglib2.integration.xei.jei.handler.JEITargetsTypedHandler<?> targets)
            restrictGhostTargets(editor, dialog, targets);
    }

    private static <I> void restrictGhostTargets(dev.recipecanvas.recipe.gui.editor.RecipeEditor editor, Dialog dialog,
            com.lowdragmc.lowdraglib2.integration.xei.jei.handler.JEITargetsTypedHandler<I> targets) {
        targets.targets.replaceAll(target -> new mezz.jei.api.gui.handlers.IGhostIngredientHandler.Target<>() {
            @Override public void accept(I value) {
                if (dev.recipecanvas.recipe.gui.editor.RecipeEditor.current(Minecraft.getInstance().screen) == editor
                        && editor.activeDialog() == dialog) target.accept(value);
            }
            @Override public net.minecraft.client.renderer.Rect2i getArea() { return target.getArea(); }
        });
    }

    private record WorkbenchGuiProperties(Class<? extends net.minecraft.client.gui.screens.Screen> screenClass,
                                          int guiLeft, int guiTop, int guiXSize, int guiYSize, int screenWidth, int screenHeight)
            implements mezz.jei.api.gui.handlers.IGuiProperties {}

    @Override
    public void registerRecipeTransferHandlers(mezz.jei.api.registration.IRecipeTransferRegistration registration) {
        var errors = registration.getTransferHelper();
        registration.addUniversalRecipeTransferHandler(new mezz.jei.api.recipe.transfer.IUniversalRecipeTransferHandler<com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu>() {
            @Override public Class<com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu> getContainerClass() { return com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu.class; }
            @Override public java.util.Optional<net.minecraft.world.inventory.MenuType<com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu>> getMenuType() { return java.util.Optional.empty(); }
            @Override public mezz.jei.api.recipe.transfer.IRecipeTransferError transferRecipe(com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu menu,
                    Object recipe, mezz.jei.api.gui.ingredient.IRecipeSlotsView slots, net.minecraft.world.entity.player.Player player, boolean max, boolean transfer) {
                var editor = findEditor(menu.getModularUI().ui.rootElement);
                if (editor == null) return errors.createInternalError();
                if (transfer) {
                    var selection = editor.takeJeiSelection();
                    if (selection != null && selection.operation() == RecipeOperation.ADD) {
                        Minecraft.getInstance().execute(() -> selection.copyRecipe().accept(recipe));
                        return null;
                    }
                    var mmcrId = RecipeCanvasMod.isMmcrLoaded() ? MmcrRecipes.id(recipe instanceof RecipeHolder<?> holder ? holder.value() : recipe) : null;
                    if (mmcrId != null && selection == null) {
                        Minecraft.getInstance().execute(() -> editor.importJeiRecipe(mmcrId, true));
                        return null;
                    }
                    var id = mmcrId == null ? recipeId(recipe) : mmcrId;
                    var ids = id == null ? sourceRecipeIds(recipe) : List.of(id);
                    java.util.function.Consumer<ResourceLocation> selectId = selection == null
                            ? sourceId -> editor.importJeiRecipe(sourceId, false) : selection.selectId();
                    if (ids.isEmpty()) {
                        String message = "此 配方侧栏展示没有可编辑的配方预设，已记录兼容备忘";
                        try { dev.recipecanvas.recipe.gui.views.NavigationView.recordUnsupportedImport("JEI display", recipe.getClass().getName()); }
                        catch (java.io.IOException error) { message = "配方不受支持；兼容备忘写入失败：" + error.getMessage(); }
                        Dialog.showNotification(message, 5).show(menu.getModularUI());
                    } else if (ids.size() == 1) {
                        Minecraft.getInstance().execute(() -> selectId.accept(ids.getFirst()));
                    } else {
                        Minecraft.getInstance().execute(() -> {
                            var dialog = dev.recipecanvas.client.WorkbenchDialogs.list("选择源配方");
                            var sources = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(2));
                            for (var sourceId : ids) sources.addChild(WorkbenchTheme.button(sourceId.toString(), () -> {
                                dialog.close();
                                selectId.accept(sourceId);
                            }));
                            var scroll = new ScrollerView();
                            scroll.layout(layout -> layout.widthPercent(100).height(Math.min(144, ids.size() * 20)));
                            scroll.horizontalScroller.setDisplay(false);
                            scroll.addScrollViewChild(sources);
                            dialog.addContent(scroll);
                            dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
                            dialog.show(menu.getModularUI());
                        });
                    }
                }
                return null;
            }
        });
    }

    public static ResourceLocation recipeId(Object recipe) {
        if (recipe instanceof RecipeHolder<?> holder && hasRecipe(holder.id())) return holder.id();
        if (RecipeCanvasMod.isMmcrLoaded()) {
            var id = MmcrRecipes.id(recipe);
            if (id != null) return id;
        }
        var level = Minecraft.getInstance().level;
        if (level != null) for (var holder : level.getRecipeManager().getRecipes()) if (holder.value() == recipe) return holder.id();
        return null;
    }

    private static boolean hasRecipe(ResourceLocation id) {
        var minecraft = Minecraft.getInstance();
        var server = minecraft.getSingleplayerServer();
        if (server != null && server.getRecipeManager().byKey(id).isPresent()) return true;
        return minecraft.level != null && minecraft.level.getRecipeManager().byKey(id).isPresent();
    }

    private static List<ResourceLocation> sourceRecipeIds(Object recipe) {
        var runtime = JeiPickerBridge.getRuntime();
        if (runtime == null) return List.of();
        var manager = runtime.getRecipeManager();
        return manager.createRecipeCategoryLookup().get()
                .filter(category -> containsRecipe(manager, category, recipe))
                .flatMap(category -> declaredSourceIds(category, recipe).stream())
                .filter(BrowserIntegration::hasRecipe).distinct().sorted().toList();
    }

    private static <T> boolean containsRecipe(IRecipeManager manager, IRecipeCategory<T> category, Object recipe) {
        var type = category.getRecipeType();
        return type.getRecipeClass().isInstance(recipe) && manager.createRecipeLookup(type).get().anyMatch(candidate -> candidate == recipe);
    }

    private static <T> List<ResourceLocation> declaredSourceIds(IRecipeCategory<T> category, Object recipe) {
        try {
            return category.getSourceRecipeIds(category.getRecipeType().getRecipeClass().cast(recipe));
        } catch (RuntimeException error) {
            RecipeRuntime.LOGGER.debug("Unable to read JEI recipe sources from {}", category.getRecipeType().getUid(), error);
            return List.of();
        }
    }

    private static final class MmcrRecipes {
        private static ResourceLocation id(Object recipe) {
            if (recipe instanceof cn.howxu.mmcr.compat.jei.MachineRecipeDisplay display) return display.recipeId();
            if (recipe instanceof cn.howxu.mmcr.api.recipe.MachineRecipe machine) return machine.id();
            return null;
        }
    }

    private static dev.recipecanvas.recipe.gui.editor.RecipeEditor findEditor(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        if (element instanceof dev.recipecanvas.recipe.gui.editor.RecipeEditor editor) return editor;
        for (var child : element.getChildren()) { var editor = findEditor(child); if (editor != null) return editor; }
        return null;
    }

    @Override public ResourceLocation getPluginUid() { return RecipeRuntime.id("browser"); }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        JeiPickerBridge.setRuntime(jeiRuntime);
        if (RecipeCanvasMod.isMmcrLoaded() && RecipeRuntime.isModLoaded("ars_nouveau")) {
            mmcrMobJars = new dev.recipecanvas.mmcr.client.MmcrJeiMobJars(jeiRuntime.getRecipeManager());
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(mmcrMobJars);
        }
    }

    @Override
    public void onRuntimeUnavailable() {
        JeiPickerBridge.setRuntime(null);
        if (mmcrMobJars != null) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(mmcrMobJars);
            mmcrMobJars = null;
        }
    }

}
