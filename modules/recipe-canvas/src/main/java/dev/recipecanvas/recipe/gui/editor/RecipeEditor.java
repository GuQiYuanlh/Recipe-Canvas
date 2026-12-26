package dev.recipecanvas.recipe.gui.editor;

import dev.recipecanvas.client.WorkbenchTheme.Glyph;
import dev.recipecanvas.client.WorkbenchWorkspace;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorActions;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.batch.UIDrawBatcher;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.RecipeCanvasMod;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.WorkbenchRuntimeStatus.SaveSequence;
import dev.vfyjxf.taffy.style.AlignItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;

public final class RecipeEditor extends UIElement {
    private static final String READING_RESEARCH_TARGETS = "正在更新解锁配方目录…";
    public abstract static class SectionView extends View {
        protected SectionView(String name) { super(name); }
        public abstract View directoryView();
        public abstract List<String> sourcePaths();
        public abstract void activate();
        public abstract void open(String id);
        public abstract void importRecipe(String id);
        public abstract void convertSmelting(ResourceLocation id, net.minecraft.world.item.crafting.SmeltingRecipe recipe, Runnable back);
        public abstract void save();
        public abstract void review();
        public abstract void focusDirectorySearch();
        public abstract void saveAll(Runnable onSuccess);
        public abstract boolean isBusy();
        public abstract void pollRequest();
        public abstract List<String> dirtySections();
        public abstract void refreshFromFiles();
        public abstract boolean canRevertDraft();
        public abstract void confirmRevertDraft();
        public abstract boolean isDirty();
    }

    private final dev.recipecanvas.client.WorkbenchTheme workbenchTheme = new dev.recipecanvas.client.WorkbenchTheme();
    private SectionView mmcr;
    private final com.lowdragmc.lowdraglib2.gui.ui.elements.Label fileStatus = RecipeEditorUi.label(Component.literal("配方画布"));
    private int statusTicks;
    private boolean activateMachinesOnFirstTick;
    private String saveStatus = "";
    private SaveSequence saveSequence;
    SaveSequence closingSequence() { return saveSequence; }
    private RecipeProject researchProject;
    private OmniSequenceResearchView researchTree;
    private OmniSequenceResearchEditor researchEditor;
    private boolean editingResearch;
    private final java.util.Map<String, com.lowdragmc.lowdraglib2.gui.ui.elements.Button> navigationButtons = new java.util.LinkedHashMap<>();
    private final RecipeEditorSession session = new RecipeEditorSession();
    java.util.List<dev.recipecanvas.files.RecipeSource> recipeSources = java.util.List.of();
    String recipeScanError, recipeCatalogQuery = "";
    private final java.util.Map<java.nio.file.Path, Integer> directoryLimits = new java.util.HashMap<>();

    int directoryLimit(java.nio.file.Path file) { return directoryLimits.getOrDefault(file, 60); }
    void rememberDirectoryLimit(java.nio.file.Path file, int limit) { directoryLimits.put(file, limit); }
    RecipeDocuments.SourceCatalog recipeCatalog = new RecipeDocuments.SourceCatalog(java.util.Map.of(), List.of());
    private ResourceLocation recipeCatalogWorkstation;
    boolean recipeCatalogReady;
    private boolean firstRecipeScan = true;
    private static final RecipeCatalogService catalogs = new RecipeCatalogService();
    private final RecipeCatalogSubscription catalogSubscription = new RecipeCatalogSubscription(catalogs, this);
    private boolean restoreRecipeScript = true;
    public record JeiSelection(dev.recipecanvas.recipe.data.RecipeOperation operation,
                               java.util.function.Consumer<ResourceLocation> selectId,
                               java.util.function.Consumer<Object> copyRecipe) {}
    private JeiSelection jeiSelection;
    private net.minecraft.client.gui.screens.Screen jeiSelectionScreen;
    private final Button revertDraft = WorkbenchWorkspace.undo(this::revertCurrentDraft);
    private final Button reviewDraft = WorkbenchWorkspace.review(this::reviewCurrentDraft);
    private final dev.recipecanvas.client.WorkbenchFileControls fileControls = new dev.recipecanvas.client.WorkbenchFileControls(
            this::saveCurrentProject, this::reloadCurrentSection, this::openRecipeFolder);
    public static final ResourceLocation WINDOW_ID = RecipeCanvasMod.UI_ID;
    private static RecipeEditor suspended;
    private static ClientPacketListener suspendedConnection;
    private final WorkbenchPreferences preferences = WorkbenchPreferences.load();
    private final boolean hasJei = RecipeCanvasMod.isJeiLoaded();
    private final UIElement workArea = RecipeEditorUi.column().setId("workbench_area");
    private final Button fileMenuButton = WorkbenchTheme.button("文件 ▾", () -> {});
    private final UIElement directory = RecipeEditorUi.column();
    private final UIElement main = RecipeEditorUi.column();
    private final Button directoryToggle = WorkbenchTheme.icon(Glyph.LEFT, "目录", this::toggleDirectory);
    private final Button inspectorToggle = WorkbenchTheme.icon(Glyph.RIGHT, "属性", () -> {
        if (isResearchSection()) researchTree.toggleInspector();
        else if (getCurrentProject() instanceof RecipeProject project) project.getWorkbenchView().toggleInspector();
    });
    private boolean recipeDirectoryCollapsed;
    private boolean researchDirectoryCollapsed;
    private boolean machineDirectoryCollapsed;
    private Menu<FileCommand, Runnable> fileMenu;
    private record FileCommand(String id, String title) {}
    private RecipeProject currentProject;
    private File currentProjectFile;
    private boolean sidebarReady;
    private Dialog ingredientDialog;
    private static boolean scaledEditorOpen;

    private RecipeEditor(boolean machines) {
        setId("recipe_canvas");
        setFocusable(true);
        layout(layout -> layout.widthPercent(100).heightPercent(100));
        workArea.layout(layout -> layout.heightPercent(100).minWidth(0).paddingAll(4).gapAll(4));
        workArea.style(style -> style.backgroundTexture(WorkbenchTheme.PANEL));
        var header = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4)
                .alignItems(AlignItems.CENTER).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        fileMenuButton.setId("workbench_file_menu_button");
        fileMenuButton.layout(layout -> layout.flexShrink(0));
        fileMenuButton.setOnClick(event -> openFileMenu(event.currentElement));
        header.addChildren(fileMenuButton, fileControls.source,
                WorkbenchTheme.icon(Glyph.SETTINGS, "设置", this::openSettingsPanel).setId("workbench_settings"),
                WorkbenchTheme.icon(Glyph.MINIMIZE, "暂回游戏 · 保留工作台", this::suspendWorkbench).setId("workbench_suspend"),
                WorkbenchTheme.icon(Glyph.CLOSE, "关闭配方画布", this::exit).setId("workbench_close"));
        var toolbar = RecipeEditorUi.row().layout(layout -> layout.flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP)
                .gapAll(4).widthPercent(100));
        toolbar.addChildren(directoryToggle, navigation("配方", () -> {
            selectSection("配方");
            restoreRecipeScript();
        }));
        if (RecipeCanvasMod.isResearchLoaded()) {
            var research = navigation("研究", () -> selectSection("研究"));
            research.setText(Component.translatable("recipe_canvas.research.title"));
            toolbar.addChild(research.setId("workbench_open_research"));
        }
        if (RecipeCanvasMod.isMmcrLoaded()) toolbar.addChild(navigation("机器", () -> openMmcr("")));
        toolbar.layout(layout -> layout.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).paddingAll(3));
        toolbar.style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(WorkbenchTheme.EDITOR_COLOR)));
        inspectorToggle.setId("workbench_inspector_toggle");
        toolbar.addChildren(new UIElement().layout(layout -> layout.flexGrow(1).minWidth(0)),
                inspectorToggle, revertDraft.setId("workbench_revert_draft"),
                reviewDraft.setId("workbench_review_draft"), fileControls.actions);
        var body = RecipeEditorUi.row().layout(layout -> layout.flex(1).minHeight(0).widthPercent(100).gapAll(4));
        directory.layout(layout -> layout.maxWidth(184).heightPercent(100));
        main.layout(layout -> layout.flex(1).minWidth(0).minHeight(0).heightPercent(100));
        directoryToggle.setId("workbench_recipe_sidebar_toggle");
        body.addChildren(directory, main);
        fileStatus.layout(layout -> layout.height(15).flex(1).minWidth(0).paddingHorizontal(3));
        fileStatus.textStyle(style -> style.adaptiveWidth(false).textAlignVertical(Vertical.CENTER));
        fileStatus.setOverflowVisible(false);
        var footer = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChild(fileStatus);
        workArea.addChildren(header, toolbar, body, footer);
        addChild(workArea);
        addLocalStylesheet(dev.recipecanvas.client.WorkbenchStyles.SHEET);
        addEventListener(UIEvents.KEY_DOWN, event -> {
            var focus = focusedInput();
            if (!filteringDirectory() && currentProject != null && isRecipeSection() && activeDialog() == null) currentProject.input(focus);
            handleShortcut(event);
        }, true);
        addEventListener(UIEvents.MOUSE_UP, event -> {
            if (!filteringDirectory() && currentProject != null && isRecipeSection() && activeDialog() == null) currentProject.input(null);
        }, true);
        if (hasJei) {
            addEventListener("ghostIngredient", event -> {
                if (currentProject != null && isRecipeSection()) currentProject.input(null);
                dev.recipecanvas.recipe.compat.jei.BrowserIntegration.routeGhostIngredient(this, event);
            }, true);
        }
        loadNewProject(new RecipeProject(), null);
        if ((machines || preferences.mmcrPage) && RecipeCanvasMod.isMmcrLoaded()) prepareMachinePage();
        else selectSection("配方");
    }

    public IProject getCurrentProject() { return currentProject; }
    public File getCurrentProjectFile() { return currentProjectFile; }

    private void loadNewProject(RecipeProject project, File file) {
        currentProject = project;
        currentProjectFile = file;
        project.attach(this);
    }

    private void closeCurrentProject() {
        if (isRecipeSection()) cancelCatalogNavigation();
        if (currentProject != null) currentProject.detach();
        currentProject = null;
        currentProjectFile = null;
    }

    public int workAreaLeft(int screenWidth) {
        return sidebarReady && (directoryCollapsed() || ingredientDialog != null)
                ? Math.min(screenWidth / 4, Math.clamp(screenWidth / 6, 54, 104)) : 0;
    }

    private int workAreaRight(int screenWidth) {
        return sidebarReady ? Math.min(screenWidth / 3, Math.clamp(screenWidth / 5, 78, 168)) : 0;
    }

    public int workAreaWidth(int screenWidth) {
        return Math.max(1, screenWidth - workAreaRight(screenWidth) - workAreaLeft(screenWidth));
    }

    public UIElement workArea() { return workArea; }

    public boolean isRecipeSection() { return session.section().equals("配方"); }

    private boolean isResearchSection() { return session.section().equals("研究"); }

    private String sectionTitle() {
        return isResearchSection() ? Component.translatable("recipe_canvas.research.title").getString() : session.section();
    }

    void refreshResearchTargets(Runnable ready) {
        if (Minecraft.getInstance().getConnection() == null) return;
        if (researchProject == null || !editingResearch) return;
        catalogSubscription.afterScan(researchProject, ready);
        notifyStatus(READING_RESEARCH_TARGETS, false);
        startRecipeScan(true);
    }

    RecipeProject researchProject() { return researchProject; }
    boolean ownsNavigation(RecipeProject draft) {
        return isRecipeSection() && draft == currentProject || isResearchSection() && editingResearch && draft == researchProject;
    }
    private boolean filteringDirectory() {
        var focus = focusedInput();
        return focus != null && ("workbench_recipe_directory_search".equals(focus.getId())
                || "workbench_recipe_current_search".equals(focus.getId()));
    }

    private boolean directoryCollapsed() {
        return isRecipeSection() ? recipeDirectoryCollapsed
                : isResearchSection() ? researchDirectoryCollapsed : machineDirectoryCollapsed;
    }

    private void layoutWorkArea(int screenWidth) {
        sidebarReady = hasJei && MaterialPicker.isReady();
        int left = workAreaLeft(screenWidth);
        int right = workAreaRight(screenWidth);
        workArea.layout(layout -> layout.marginLeft(left).width(workAreaWidth(screenWidth)));
        if (ingredientDialog != null) {
            ingredientDialog.layout(layout -> layout.paddingLeft(left).paddingRight(right));
            // Use the measured screen width for this dialog so its columns fill the JEI-safe area.
            ingredientDialog.overlay.layout(layout -> layout.minWidth(0).width(Math.max(1, screenWidth - left - right - 16)));
        }
    }

    public void setIngredientDialog(Dialog dialog) {
        ingredientDialog = dialog;
        if (getModularUI() != null) layoutWorkArea(getModularUI().getScreenWidth());
    }

    private void toggleDirectory() {
        if (isRecipeSection()) recipeDirectoryCollapsed = !recipeDirectoryCollapsed;
        else if (isResearchSection()) researchDirectoryCollapsed = !researchDirectoryCollapsed;
        else machineDirectoryCollapsed = !machineDirectoryCollapsed;
        layoutWorkArea(getModularUI().getScreenWidth());
        refreshSidebarViews();
    }

    public Dialog activeDialog() {
        for (var element : getChildren().reversed()) {
            if (element instanceof Dialog dialog && dialog.isDisplayed() && dialog.isAllowHitTest()) return dialog;
        }
        return null;
    }

    UIElement focusedInput() {
        var focus = getModularUI() == null ? null : getModularUI().getFocusedElement();
        return focus instanceof TextField || focus instanceof TextArea ? focus : null;
    }

    private void flushField() {
        if (focusedInput() != null) getModularUI().requestFocus(this);
    }

    private List<String> dirtySections() {
        var changes = new java.util.ArrayList<String>();
        if (isCurrentProjectDirty()) changes.add("配方脚本");
        if (researchDirty()) changes.add("研究草稿");
        if (mmcr != null) changes.addAll(mmcr.dirtySections());
        return changes;
    }

    public void exit() {
        if (fileDialogOpen || saveSequence != null) return;
        flushField();
        if (mmcr != null && mmcr.isBusy()) {
            notifyStatus("请等待机器操作完成", true);
            return;
        }
        var changes = dirtySections();
        Runnable close = () -> {
            rememberView();
            closeCurrentProject();
            researchProject = null;
            closeScreen();
        };
        if (changes.isEmpty()) { close.run(); return; }
        if (preferences.keepDrafts) { suspendWorkbench(); return; }

        var dialog = dev.recipecanvas.client.WorkbenchDialogs.form("关闭配方画布");
        dialog.setId("workbench_close_drafts");
        var remember = new Switch();
        dialog.addContent(RecipeEditorUi.label(Component.literal("未保存：" + String.join("、", changes))));
        dialog.addContent(RecipeEditorUi.fieldGroup("以后关闭时保留草稿，不再询问", remember));
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("放弃修改", () -> { dialog.close(); close.run(); }));
        dialog.addButton(WorkbenchTheme.button("保留草稿并返回", () -> {
            if (remember.isOn()) preferences.keepDrafts = true;
            dialog.close();
            suspendWorkbench();
        }));
        dialog.addButton(WorkbenchTheme.button("保存并关闭", () -> {
            dialog.close();
            saveAndClose(changes, close);
        }).addClass("primary"));
        dialog.show(getModularUI());
    }

    private void saveAndClose(List<String> changes, Runnable close) {
        var sequence = new SaveSequence(changes);
        saveSequence = sequence;
        Runnable finish = () -> {
            if (saveSequence != sequence) return;
            saveSequence = null;
            var remaining = dirtySections();
            if (remaining.isEmpty()) close.run();
            else notifyStatus("仍有未保存的改动：" + String.join("、", remaining), true);
        };
        Runnable saveMmcr = () -> {
            if (saveSequence != sequence) return;
            if (mmcr == null) finish.run();
            else mmcr.saveAll(finish);
        };
        Runnable saveResearch = () -> {
            if (saveSequence != sequence) return;
            if (researchDirty()) saveResearchProject(researchProject, saveMmcr);
            else saveMmcr.run();
        };
        if (isCurrentProjectDirty()) saveProject(saveResearch);
        else saveResearch.run();
    }

    private void suspendWorkbench() {
        if (saveSequence != null || fileDialogOpen) return;
        flushField();
        rememberView();
        suspendedConnection = Minecraft.getInstance().getConnection();
        suspended = this;
        closeScreen();
    }

    private void closeScreen() {
        cancelCatalogNavigation();
        var player = Minecraft.getInstance().player;
        if (player != null) player.closeContainer();
    }

    private void rememberView() {
        preferences.mmcrPage = session.section().equals("机器");
        preferences.save();
    }

    private com.lowdragmc.lowdraglib2.gui.ui.elements.Button navigation(String title, Runnable action) {
        var button = WorkbenchTheme.button(title, action);
        button.layout(layout -> layout.height(22).minWidth(40).paddingHorizontal(7));
        navigationButtons.put(title, button);
        return button;
    }

    public void selectSection(String title) {
        if (!session.select(title, () -> {
            flushField();
            if (isRecipeSection() && currentProject != null) currentProject.finishInput();
            cancelCatalogNavigation();
        })) return;
        if (fileMenu != null) fileMenu.close();
        if (isResearchSection() && researchTree == null) {
            researchTree = new OmniSequenceResearchView(this);
            researchTree.refresh();
        }
        fileControls.setSaveTarget(sectionTitle());
        if (getModularUI() != null) layoutWorkArea(getModularUI().getScreenWidth());
        updateFileControls();
        navigationButtons.forEach((name, button) -> {
            if (name.equals(title)) button.addClass("selected"); else button.removeClass("selected");
        });
        refreshSidebarViews();
        navigationButtons.values().forEach(this::applyWorkbenchTheme);
    }

    public void refreshSidebarViews() {
        var machineView = currentMmcr();
        boolean researchSection = isResearchSection();
        UIElement left = machineView != null ? machineView.directoryView()
                : researchSection ? researchTree.directory : currentProject == null ? null : currentProject.getNavigationView();
        UIElement center = machineView != null ? machineView : researchSection
                ? (editingResearch ? researchEditor.content : researchTree.content)
                : currentProject == null ? null : currentProject.getWorkbenchView();
        showView(directory, left);
        showView(main, center);
        boolean collapsed = directoryCollapsed();
        directory.layout(layout -> layout.widthPercent(26).minWidth(84));
        directory.setDisplay(!collapsed);
        directoryToggle.setDisplay(researchSection || isRecipeSection() || machineView != null);
        if (collapsed) directoryToggle.removeClass("selected"); else directoryToggle.addClass("selected");
        directoryToggle.style(style -> style.tooltips(Component.literal(collapsed ? "展开目录 · Ctrl+F" : "收起目录")));
    }

    private void showView(UIElement container, UIElement view) {
        if (view != null && view.getParent() == container) return;
        container.clearAllChildren();
        if (view != null) {
            view.layout(layout -> layout.widthPercent(100).heightPercent(100).minHeight(0).minWidth(0));
            container.addChild(view);
            applyWorkbenchTheme(view);
        }
    }

    private void prepareMachinePage() {
        if (mmcr == null) mmcr = dev.recipecanvas.mmcr.client.MmcrEditorView.create(this);
        selectSection("机器");
        activateMachinesOnFirstTick = true;
    }

    public void openMmcr(String id) {
        if (!RecipeCanvasMod.isMmcrLoaded()) return;
        prepareMachinePage();
        activateMachinesOnFirstTick = false;
        mmcr.activate();
        if (!id.isBlank()) mmcr.open(id);
    }

    public void importJeiRecipe(ResourceLocation id, boolean machineRecipe) {
        if (machineRecipe && !RecipeCanvasMod.isMmcrLoaded()) return;
        if (machineRecipe) {
            openMmcr("");
            if (mmcr != null) mmcr.importRecipe(id.toString());
            return;
        }
        restoreRecipeScript = false;
        selectSection("配方");
        // A script may have moved or started overriding a JAR recipe without a data reload.
        catalogSubscription.afterScan(currentProject, () -> openJeiRecipeSource(id));
        startRecipeScan(true);
    }

    private void openJeiRecipeSource(ResourceLocation id) {
        if (recipeSources.isEmpty() && recipeScanError != null) {
            notifyStatus(recipeScanError + "，请重新读取后再导入", true);
            return;
        }
        var matches = recipeCatalog.definitions(id, RecipeProjectType.mayWriteScripts());
        if (matches.stream().anyMatch(source -> dev.recipecanvas.RecipeCanvasMod.isResearchType(ResourceLocation.tryParse(source.identity().editor())))) {
            showResearch(null);
            return;
        }
        if (matches.isEmpty()) {
            withRecipeScript(navigation -> navigation.importJeiRecipe(id));
        } else if (matches.size() == 1 && matches.getFirst().restriction().isEmpty()) {
            var match = matches.getFirst();
            RecipeDirectoryDialog.openEntry(this, match.source(), match.index());
        } else {
            RecipeDirectoryDialog.chooseDefinition(this, id, matches);
        }
    }

    public JeiSelection takeJeiSelection() {
        var selection = jeiSelection;
        jeiSelection = null;
        jeiSelectionScreen = null;
        return selection;
    }

    public void browseJeiRecipes(JeiSelection selection) {
        if (!hasJei) {
            notifyStatus("需要启用配方浏览器", true);
            return;
        }
        if (!dev.recipecanvas.recipe.gui.editor.MaterialPicker.isReady()) {
            notifyStatus("配方侧栏尚未就绪", true);
            return;
        }
        dev.recipecanvas.recipe.gui.editor.MaterialPicker.showItems(getModularUI(), stack -> {
            var minecraft = Minecraft.getInstance();
            var previous = minecraft.screen;
            dev.recipecanvas.recipe.gui.editor.MaterialPicker.showRecipes(stack);
            if (minecraft.screen != previous) {
                jeiSelection = selection;
                jeiSelectionScreen = minecraft.screen;
            }
        });
    }

    public void convertSelectedSmelting(dev.recipecanvas.recipe.data.RecipeEntry entry) {
        if (!RecipeCanvasMod.isMmcrLoaded()) return;
        try {
            if (!(getCurrentProject() instanceof RecipeProject project)) return;
            project.saveCurrentVisualState();
            if (!(entry.compile() instanceof net.minecraft.world.item.crafting.SmeltingRecipe smelting) || smelting.getExperience() != 0)
                throw new IllegalArgumentException("可转换范围为无经验奖励的熔炉配方");
            openMmcr("");
            if (mmcr != null) mmcr.convertSmelting(entry.getRecipeId(), smelting, project::showWorkbench);
        } catch (Exception failure) { notifyStatus(failure.getMessage(), true); }
    }

    public void openWorkbenchProject(RecipeProject project, File file) {
        askToSaveProject(() -> {
            try {
                var loaded = savedSinceRead(project)
                        ? RecipeProjectType.TYPE.loadProjectFromFile(file) : project;
                replaceWorkbenchProject(loaded, file);
                loaded.getNavigationView().showRecipeEntries();
                selectSection("配方");
                rememberRecipeScript();
            } catch (Exception error) {
                onProjectLoadFailure(file, error);
            }
        });
    }

    public void createRecipeDraft(RecipeEntry entry) {
        if (dev.recipecanvas.RecipeCanvasMod.isResearchType(entry.getType())) {
            createResearchDraft(entry, null, false);
            return;
        }
        askToSaveProject(() -> {
            var project = new RecipeProject();
            replaceWorkbenchProject(project, null);
            project.getNavigationView().showRecipeEntries();
            project.getNavigationView().addDraftEntry(entry);
        });
    }

    private void createResearchDraft(RecipeEntry entry, RecipeResearchCatalog.Node override, boolean showLinks) {
        askToSaveResearch(() -> {
            var project = new RecipeProject();
            if (override != null) project.builtInResearchOverride = entry.getRecipeId();
            project.getRecipeFile().getEntries().add(entry);
            openResearchEditor(project, entry, override, showLinks);
        });
    }

    private boolean researchDirty() { return researchProject != null && researchProject.dirty(true); }

    private void askToSaveResearch(Runnable continuation) {
        if (researchDirty()) confirmDraftReplacement("研究草稿", () -> saveResearchProject(researchProject, continuation), continuation);
        else continuation.run();
    }

    public boolean needsDataFor(ResourceLocation type) {
        return RecipeSaveTargets.needsData(type);
    }

    private void rememberRecipeScript() { RecipeEditorSession.remember(currentProject); }

    private void withRecipeScript(Consumer<NavigationView> action) {
        if (getCurrentProject() instanceof RecipeProject project && !project.isSingleEntry()) {
            project.showWorkbench();
            project.getNavigationView().showRecipeEntries();
            action.accept(project.getNavigationView());
        } else {
            askToSaveProject(() -> loadSessionRecipeScript(action));
        }
    }

    private void loadSessionRecipeScript(Consumer<NavigationView> action) {
        var file = RecipeEditorSession.current();
        RecipeProject project;
        try {
            project = file == null ? new RecipeProject() : RecipeProjectType.TYPE.loadProjectFromFile(file);
        } catch (Exception error) {
            notifyStatus("无法读取当前配方脚本 " + (file == null ? "" : file.getName()) + " · " + error.getMessage(), true);
            return;
        }
        replaceWorkbenchProject(project, file);
        project.getNavigationView().showRecipeEntries();
        action.accept(project.getNavigationView());
    }

    void openRecipeSource(RecipeProject source, File file, boolean delete) {
        openRecipeSource(source, file, () -> {
            if (delete) deleteSavedRecipe(source.getRecipeFile().getEntries().getFirst());
        });
    }

    private void openRecipeSource(RecipeProject source, File file, Runnable onOpen) {
        askToSaveProject(() -> {
            try {
                if (savedSinceRead(source)) {
                    startRecipeScan(false);
                    notifyStatus("来源文件已变化，未执行操作。请从刷新后的目录重新选择配方", true);
                    return;
                }
                replaceWorkbenchProject(source, file);
                onOpen.run();
            } catch (Exception error) {
                onProjectLoadFailure(file, error);
            }
        });
    }

    public void deleteSavedRecipe(RecipeEntry entry) {
        var project = currentProject;
        if (project == null) return;
        var file = getCurrentProjectFile();
        boolean preview = file != null && !isCurrentProjectDirty() && RecipeProjectType.mayWriteScripts();
        project.getNavigationView().removeEntry(entry);
        if (preview) previewRecipeSave(project, file, false, null);
    }

    public void showCurrentRecipeFile() {
        if (currentProject == null) return;
        if (currentProject.isDataSource()) {
            currentProject.getNavigationView().showRecipeEntries();
            return;
        }
        if (currentProject.isSingleEntry() && currentProject.getNavigationView().isReadingFiles()) {
            if (isCurrentProjectDirty()) openEditedRecipeFile();
            else loadSessionRecipeScript(navigation -> {});
        } else currentProject.getNavigationView().showRecipeEntries();
    }

    private void openEditedRecipeFile() {
        var preview = currentProject;
        if (preview == null || !preview.isSingleEntry() || preview.isDataSource() || !preview.getNavigationView().isReadingFiles()
                || activeDialog() != null) return;
        var file = preview.sourcePath.toFile();
        try {
            var full = RecipeProjectType.TYPE.loadProjectFromFile(file);
            if (!full.sourceHash.equals(preview.sourceHash)) throw new java.io.IOException("来源脚本已变化，请重新读取");
            if (!full.appendOnly) {
                var entries = full.getRecipeFile().getEntries();
                var original = preview.savedSourceEntry();
                int index = java.util.stream.IntStream.range(0, entries.size()).filter(i -> {
                    var candidate = entries.get(i);
                    return candidate.getOperation() == original.getOperation()
                            && (original.isImplicitId() ? candidate.isImplicitId() && i == preview.sourceEntryIndex
                            : candidate.getRecipeId().equals(original.getRecipeId())
                              && candidate.getRemovalMode() == original.getRemovalMode()
                              && candidate.removalTarget().equals(original.removalTarget()));
                }).findFirst().orElse(-1);
                if (index >= 0) {
                    var edited = preview.getRecipeFile().getEntries().stream().findFirst().orElse(null);
                    full.takePreviewEdit(index, edited);
                    replaceWorkbenchProject(full, file);
                    full.getNavigationView().showRecipeEntries();
                    full.selectEntry(edited);
                    rememberRecipeScript();
                    return;
                }
            }
            preview.getNavigationView().showRecipeEntries();
            preview.getNavigationView().refreshSourceDirectory();
            RecipeEditorSession.bind(file);
        } catch (Exception error) {
            preview.getNavigationView().showRecipeEntries();
            notifyStatus("无法读取完整来源文件 · " + error.getMessage(), true);
        }
    }

    RecipeEntry indexedRecipeDraft(dev.recipecanvas.files.RecipeSource source, int index) {
        if (!isSelectedRecipeSource(source, index)) return null;
        return currentProject.getRecipeFile().getEntries().stream().findFirst().orElse(null);
    }

    public String recipeSearch() { return recipeCatalogQuery; }
    public void setRecipeSearch(String query) {
        if (!recipeCatalogQuery.equals(query)) directoryLimits.clear();
        recipeCatalogQuery = query;
    }

    public void createIndexedRecipeDirectory(UIElement header, UIElement list, java.nio.file.Path file) {
        RecipeDirectoryDialog.directory(this, header, list, file);
    }

    private boolean savedSinceRead(RecipeProject source) throws java.io.IOException {
        if (source.sourcePath == null) return false;
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        return !source.sourceHash.equals(RecipeDocuments.store().hash(game.relativize(source.sourcePath).toString()));
    }

    private void replaceWorkbenchProject(RecipeProject project, File file) {
        restoreRecipeScript = false;
        var navigation = currentProject == null ? null : currentProject.getNavigationView();
        boolean readingFiles = navigation == null || navigation.isReadingFiles();
        float directoryScroll = navigation == null ? 0 : navigation.directoryScroll();
        float entryScroll = navigation == null ? 0 : navigation.entryScroll();
        if (getCurrentProject() != null) closeCurrentProject();
        loadNewProject(project, file);
        project.showWorkbench();
        project.getNavigationView().showReadingFiles(readingFiles);
        project.getNavigationView().restoreDirectoryScroll(directoryScroll);
        project.getNavigationView().restoreEntryScroll(entryScroll);
    }

    private void onProjectLoadFailure(File file, Exception error) {
        String name = file == null ? "" : " " + file.getName();
        Dialog.showNotification("无法打开配方来源" + name + "：" + error.getMessage(), 6).show(getModularUI());
    }

    private SectionView currentMmcr() {
        return session.section().equals("机器") ? mmcr : null;
    }

    private boolean saveCurrentProject() {
        if (saveSequence != null || fileDialogOpen) return true;
        flushField();
        var view = currentMmcr();
        if (view != null) { view.save(); return true; }
        if (isResearchSection()) {
            if (researchDirty()) saveResearchProject(researchProject, null);
            return true;
        }
        if (isCurrentProjectDirty()) saveProject(null);
        return true;
    }

    public void bindModalActions(Dialog dialog, Runnable save, Runnable undo) {
        dialog.addEventListener(UIEvents.KEY_DOWN, event -> {
            if (activeDialog() != dialog) return;
            if (event.keyCode == GLFW.GLFW_KEY_Z && event.modifiers == GLFW.GLFW_MOD_CONTROL) {
                var focus = getModularUI().getFocusedElement();
                if (focus instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextField
                        || focus instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea) return;
                event.stopPropagation();
                undo.run();
                return;
            }
            var chord = KeyChord.of(event.keyCode,
                    KeyState.isCtrlDown() || (event.modifiers & GLFW.GLFW_MOD_CONTROL) != 0,
                    KeyState.isShiftDown() || (event.modifiers & GLFW.GLFW_MOD_SHIFT) != 0,
                    KeyState.isAltDown() || (event.modifiers & GLFW.GLFW_MOD_ALT) != 0);
            if (!preferences.matches(EditorActions.SAVE, chord)) return;
            event.stopPropagation();
            save.run();
        }, true);
    }

    public void saveProject(Runnable onFinish) {
        var file = getCurrentProjectFile();
        if (!(getCurrentProject() instanceof RecipeProject project)) return;
        if (file != null) planRecipeSave(project, file, false, onFinish, onFinish == null);
        else saveAsProject(onFinish);
    }

    void saveResearchProject(RecipeProject project, Runnable onFinish) {
        if (project == null || project != researchProject) return;
        if (!validateResearchDraft()) return;
        if (project.sourcePath == null) saveAsProject(project, new File("research.js"), onFinish);
        else planRecipeSave(project, project.sourcePath.toFile(), false, onFinish, false);
    }

    private boolean validateResearchDraft() {
        try {
            researchEditor.validate();
            return true;
        } catch (RuntimeException failure) {
            notifyStatus("研究校验失败：" + failure.getMessage(), true);
            return false;
        }
    }

    private void saveResearchOverride(RecipeProject project, Runnable onFinish) {
        var entries = project.getRecipeFile().getEntries();
        if (entries.size() != 1 || !project.builtInResearchOverride.equals(entries.getFirst().getRecipeId())
                || entries.getFirst().getOperation() != RecipeOperation.REPLACE) {
            notifyStatus("内置研究覆盖需保留原研究 ID。请通过研究树新建独立节点。", true);
            return;
        }
        saveDataPackRecipe(project, project.builtInResearchOverride, dev.recipecanvas.files.RecipeSource.DATA, onFinish);
    }

    private void reviewCurrentDraft() {
        if (getModularUI() != null) getModularUI().requestFocus(this);
        var view = currentMmcr();
        if (view != null) { view.review(); return; }
        var project = isResearchSection() ? researchProject : currentProject;
        if (project == null) return;
        if (isResearchSection() && !validateResearchDraft()) return;
        var file = project.sourcePath == null ? null : project.sourcePath.toFile();
        if (file != null) previewRecipeSave(project, file, false, null);
        else {
            try {
                var draft = RecipeProjectType.draft(project);
                var empty = draft.deepCopy();
                empty.add("entries", new com.google.gson.JsonArray());
                var changes = dev.recipecanvas.client.WorkbenchSavePreview.recipes(empty, draft);
                dev.recipecanvas.client.WorkbenchSavePreview.show(this, changes, new com.google.gson.JsonObject(), null);
            } catch (Exception error) { notifyStatus("无法查看改动：" + error.getMessage(), true); }
        }
    }

    public void saveAsProject(Runnable onFinish) {
        flushField();
        saveAsProject(new File("recipes.js"), onFinish);
    }

    public void saveAsProject(File defaultFile, Runnable onFinish) {
        if (!(getCurrentProject() instanceof RecipeProject project)) return;
        saveAsProject(project, defaultFile, onFinish);
    }

    private void saveAsProject(RecipeProject project, File defaultFile, Runnable onFinish) {
        if (project.sourcePath == null && project.builtInResearchOverride != null) {
            saveResearchOverride(project, onFinish);
            return;
        }
        try {
            RecipeSaveTargets.validateScript(project);
        } catch (java.io.IOException | RuntimeException failure) {
            notifyStatus("无法保存配方脚本：" + failure.getMessage(), true);
            return;
        }
        Runnable create = () -> chooseScript("新建 KubeJS 配方脚本", defaultFile.getName(), target ->
                previewRecipeSave(project, target, false, onFinish));
        if (project.sourcePath != null) {
            create.run();
            return;
        }
        var dialog = WorkbenchDialogs.form("保存配方");
        dialog.setId("workbench_recipe_save_target");
        var options = WorkbenchDialogs.scrollForm(dialog);
        options.addChild(WorkbenchDialogs.entry("新建脚本", "创建一个 KubeJS 配方脚本", () -> {
            dialog.close();
            create.run();
        }).setId("workbench_recipe_save_new").addClass("primary"));
        options.addChild(WorkbenchDialogs.entry("追加到现有脚本", "将配方添加到所选 KubeJS 脚本", () -> {
            dialog.close();
            chooseScript("选择目标 KubeJS 配方脚本", null, target -> previewRecipeSave(project, target, true, onFinish));
        }).setId("workbench_recipe_save_append"));
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.show(getModularUI());
    }

    private void saveDataPackRecipe(RecipeProject project, ResourceLocation id, java.nio.file.Path root, Runnable onFinish) {
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        try {
            var target = game.resolve(dev.recipecanvas.files.RecipeSource.dataTarget(root, id));
            previewRecipeSave(project, target.toFile(), false, onFinish);
        } catch (IllegalArgumentException failure) { notifyStatus(failure.getMessage(), true); }
    }

    private void revertCurrentDraft() {
        var mmcrView = currentMmcr();
        if (mmcrView != null) { mmcrView.confirmRevertDraft(); return; }
        var project = isResearchSection() ? researchProject : currentProject;
        if (project == null) return;
        try {
            project.captureUndo();
            if (!project.undoLastEdit()) return;
            if (isResearchSection()) {
                cancelCatalogNavigation();
                researchEditor = researchEditor.afterUndo();
                researchTree.refresh();
                refreshSidebarViews();
                updateFileControls();
                notifyStatus("已撤回上一次研究修改", false);
            } else notifyStatus("已撤回上一次配方修改", false);
        } catch (RuntimeException failure) { notifyStatus(failure.getMessage(), true); }
    }

    private void previewRecipeSave(RecipeProject project, File target, boolean append, Runnable onFinish) {
        planRecipeSave(project, target, append, onFinish, false);
    }

    private void planRecipeSave(RecipeProject project, File target, boolean append, Runnable onFinish, boolean allowDirect) {
        boolean research = project == researchProject;
        if (!research && getCurrentProject() != project) {
            notifyStatus("草稿已变化，请重新预览", true);
            return;
        }
        try {
            if (!research) RecipeEditorUi.validateSlotNumbers(project.getWorkbenchView());
            var plan = RecipeProjectType.plan(project, target, append);
            Runnable commit = () -> {
                boolean committed = false;
                try {
                    if ((research ? researchProject : currentProject) != project)
                        throw new IllegalStateException("草稿已变化，请重新预览");
                    if (RecipeProjectType.save(project, plan) == RecipeProjectType.SaveResult.COMMITTED) {
                        committed = true;
                        if (research) {
                            startRecipeScan(false);
                            if (researchTree != null) researchTree.refresh();
                            updateFileControls();
                        }
                        else {
                            currentProjectFile = project.sourcePath.toFile();
                            rememberRecipeScript();
                        }
                    }
                    clearSaveStatus();
                    if (onFinish != null) onFinish.run();
                } catch (RecipeProjectType.RefreshFailure error) {
                    notifyStatus(error.getMessage(), true);
                } catch (Exception error) {
                    notifyStatus((committed ? "文件已保存，后续操作失败：" : "保存未完成：") + error.getMessage(), true);
                }
            };
            if (plan.changes().empty() || allowDirect && plan.direct()) commit.run();
            else {
                var changes = dev.recipecanvas.client.WorkbenchSavePreview.recipes(plan.content().previous(), plan.draft(), project.savedImplicitIds, project.originalEntryIds());
                dev.recipecanvas.client.WorkbenchSavePreview.show(this, changes, plan.preview(), commit,
                        project.canUndoEdit() && !research && isRecipeSection() ? this::revertCurrentDraft : null);
            }
        } catch (Exception error) {
            if (!research && error instanceof dev.recipecanvas.files.RecipeSource.UnsupportedShorthand && project.isSingleEntry()
                    && target.toPath().toAbsolutePath().normalize().equals(project.sourcePath)) {
                if (error.getCause() != null)
                    dev.recipecanvas.recipe.RecipeRuntime.LOGGER.debug("Cannot read edited KubeJS shorthand for {}", target, error);
                new RecipeFileActions(this, project).convert(true, onFinish);
                return;
            }
            dev.recipecanvas.recipe.RecipeRuntime.LOGGER.warn("Recipe validation failed for {} (entry {})", target, project.sourceEntryIndex, error);
            notifyStatus("保存前校验失败：" + java.util.Objects.toString(error.getMessage(), error.getClass().getSimpleName()), true);
        }
    }

    private boolean fileDialogOpen;

    private void chooseScript(String title, @javax.annotation.Nullable String suggestedName, Consumer<File> selected) {
        if (fileDialogOpen) return;
        final File directory;
        try {
            var root = RecipeProjectType.TYPE.getRootSavePath(getCurrentProject(), null);
            directory = suggestedName == null ? root : new File(root, RecipeCanvasMod.ID);
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IllegalStateException("无法创建配方画布脚本目录：" + directory);
        } catch (RuntimeException failure) {
            notifyStatus(failure.getMessage(), true);
            return;
        }
        fileDialogOpen = true;
        var minecraft = Minecraft.getInstance();
        var screen = minecraft.screen;
        var connection = minecraft.getConnection();
        Thread.ofPlatform().name("Workbench file dialog").daemon().start(() -> {
            File target = null;
            String error = null;
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var patterns = stack.pointers(stack.UTF8("*.js"));
                var initialPath = directory.getAbsolutePath() + File.separator + (suggestedName == null ? "" : suggestedName);
                String path = suggestedName == null
                        ? org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, initialPath, patterns, "KubeJS (*.js)", false)
                        : org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_saveFileDialog(title, initialPath, patterns, "KubeJS (*.js)");
                if (path != null) {
                    if (suggestedName != null && !path.endsWith(".js")) path += ".js";
                    target = new File(path);
                }
            } catch (RuntimeException | LinkageError failure) {
                error = "无法打开系统文件窗口：" + failure.getMessage();
            }
            File chosen = target;
            String message = error;
            minecraft.execute(() -> {
                fileDialogOpen = false;
                if (minecraft.screen != screen || minecraft.getConnection() != connection) return;
                if (message != null) notifyStatus(message, true);
                else if (chosen != null) selected.accept(chosen);
            });
        });
    }

    private void openCurrentHistory() {
        if (currentProject != null) new RecipeFileActions(this, currentProject).history();
    }

    private void openRecipeScript() {
        chooseScript("打开 KubeJS 配方脚本", null, file -> {
            try {
                openWorkbenchProject(RecipeProjectType.TYPE.loadProjectFromFile(file), file);
            } catch (Exception failure) {
                onProjectLoadFailure(file, failure);
            }
        });
    }

    private void openRecipeFolder() {
        try {
            var path = activeSourcePath();
            var file = path == null ? null : path.toFile();
            var directory = file == null ? RecipeProjectType.TYPE.getRootSavePath(getCurrentProject(), null)
                    : file.getAbsoluteFile().getParentFile();
            if (!directory.isDirectory()) throw new IllegalStateException("配方来源目录已不存在：" + directory);
            net.minecraft.Util.getPlatform().openFile(directory);
        } catch (RuntimeException failure) {
            notifyStatus(failure.getMessage(), true);
        }
    }

    public void showResearch(RecipeEntry entry) {
        if (!RecipeCanvasMod.isResearchLoaded()) return;
        try {
            if (currentProject != null) currentProject.saveCurrentVisualState();
            if (entry == null || RecipeResearchCatalog.MATTER_FAMILY.equals(entry.getType().getNamespace())
                    && dev.recipecanvas.RecipeCanvasMod.isResearchType(entry.getType())) {
                showResearchTree(entry);
            }
            else RecipeResearchView.show(this, currentProject, entry);
        } catch (RuntimeException failure) { notifyStatus("无法读取研究关系：" + failure.getMessage(), true); }
    }

    void showResearchTree(RecipeEntry entry) {
        if (!RecipeCanvasMod.isResearchLoaded()) return;
        cancelCatalogNavigation();
        editingResearch = false;
        selectSection("研究");
        if (entry != null) researchTree.focus(entry);
    }

    private void openResearchEditor(RecipeProject project, RecipeEntry entry, RecipeResearchCatalog.Node origin, boolean showLinks) {
        if (project != researchProject || researchEditor == null || !researchEditor.edits(entry)) {
            cancelCatalogNavigation();
            var replacement = new OmniSequenceResearchEditor(this, project, entry, origin, showLinks);
            project.captureUndo();
            researchProject = project;
            researchEditor = replacement;
        } else if (showLinks) researchEditor.openLinks();
        editingResearch = true;
        selectSection("研究");
    }

    void editResearchNode(RecipeResearchCatalog.Node node, boolean showLinks) {
        if (node.generated() != null) {
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server == null || !recipeCatalogReady || recipeScanError != null || !RecipeProjectType.mayWriteScripts()
                    || !OmniSequenceGeneratedResearch.available(server).contains(node.generated())) {
                notifyStatus("联动研究或来源已变化，请重新打开研究树", true);
                return;
            }
            var definitions = RecipeResearchCatalog.generatedSources(node.generated(), this, true);
            if (definitions.size() != 1) {
                notifyStatus("没有可安全回写的机器配方联动声明", true);
                return;
            }
            if (node.local() != null && researchProject != null && researchProject.getRecipeFile().getEntries().contains(node.local())) {
                openResearchEditor(researchProject, node.local(), node, showLinks);
            } else {
                openResearchSource(definitions.getFirst(), node, showLinks);
            }
            return;
        }
        if (node.local() != null && researchProject != null && researchProject.getRecipeFile().getEntries().contains(node.local())) {
            openResearchEditor(researchProject, node.local(), node, showLinks);
            return;
        }
        if (!recipeCatalogReady || recipeScanError != null || !RecipeProjectType.mayWriteScripts()) {
            notifyStatus("配方来源尚未就绪，或当前世界没有写入权限", true);
            return;
        }
        var definitions = recipeCatalog.definitions(node.id(), true);
        if (!definitions.isEmpty()) {
            var writable = definitions.stream().filter(RecipeResearchCatalog::editableSource).toList();
            if (writable.isEmpty()) {
                notifyStatus("没有可编辑的研究来源", true);
                return;
            }
            if (writable.size() == 1) openResearchSource(writable.getFirst(), node, showLinks);
            else {
                var choices = WorkbenchDialogs.list("选择研究来源");
                var body = WorkbenchDialogs.scrollForm(choices);
                for (var source : writable) {
                    body.addChild(WorkbenchDialogs.entry(source.location(), source.location(), () -> {
                        choices.close();
                        openResearchSource(source, node, showLinks);
                    }));
                }
                choices.addButton(WorkbenchTheme.button("关闭", choices::close));
                prepareDialog(choices);
                choices.show(getModularUI());
            }
            return;
        }
        try {
            var draft = node.overrideDraft();
            createResearchDraft(draft, node, showLinks);
        } catch (java.io.IOException | RuntimeException failure) { notifyStatus(failure.getMessage(), true); }
    }

    private void openResearchSource(RecipeDocuments.RecipeSourceDescriptor definition, RecipeResearchCatalog.Node node, boolean showLinks) {
        try {
            var source = definition.source();
            if (!recipeSources.contains(source)) throw new java.io.IOException("研究来源已刷新，请重新选择");
            var copy = recipeCatalog.entry(source.path(), definition.index()).orElseThrow().copyEntry();
            if (!copy.supportsResearch() || !dev.recipecanvas.RecipeCanvasMod.isResearchType(copy.getType()))
                throw new java.io.IOException("该来源无法逐字段编辑研究，请打开原定义确认");
            var project = RecipeProjectType.TYPE.loadSource(source, definition.index(), copy);
            askToSaveResearch(() -> {
                try {
                    if (savedSinceRead(project)) throw new java.io.IOException("研究来源已改变，请从目录重新选择");
                    openResearchEditor(project, project.getRecipeFile().getEntries().getFirst(), node, showLinks);
                } catch (java.io.IOException | RuntimeException failure) { notifyStatus(failure.getMessage(), true); }
            });
        } catch (java.io.IOException | RuntimeException failure) { notifyStatus(failure.getMessage(), true); }
    }

    public boolean recipeIdInUse(ResourceLocation id) {
        var minecraft = Minecraft.getInstance();
        var server = minecraft.getSingleplayerServer();
        if (server != null && server.getRecipeManager().byKey(id).isPresent()) return true;
        if (minecraft.level != null && minecraft.level.getRecipeManager().byKey(id).isPresent()) return true;
        return recipeCatalog.defines(id);
    }

    public void clearSaveStatus() {
        saveStatus = "";
    }

    void rebindRecipeFile(java.io.File file) { currentProjectFile = file; }

    public void notifyStatus(String message, boolean error) {
        if (error) {
            if (saveSequence != null) message = finishSequence(message);
            clearSaveStatus();
            Dialog.showNotification(message, 6).show(getModularUI());
        } else saveStatus = message;
    }

    private String finishSequence(String reason) {
        var sequence = saveSequence;
        saveSequence = null;
        return sequence.report(dirtySections(), reason);
    }

    public void reloadCurrentSection() {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) connection.sendCommand("recipecanvas reload");
    }

    private void refreshCurrentSection() {
        if (isResearchSection()) {
            askToSaveResearch(() -> {
                researchProject = null;
                researchEditor = null;
                showResearchTree(null);
                startRecipeScan(false);
                researchTree.refresh();
            });
            return;
        }
        var view = currentMmcr();
        if (view == null && !session.section().equals("配方")) return;
        Runnable refresh = () -> {
            if (view != null) view.refreshFromFiles();
            else try {
                startRecipeScan(false);
                var file = getCurrentProjectFile();
                var replacement = file == null || getCurrentProject() instanceof RecipeProject deleted && deleted.isSingleEntry()
                        && deleted.getRecipeFile().getEntries().isEmpty() && !isCurrentProjectDirty()
                        ? new RecipeProject() : getCurrentProject() instanceof RecipeProject recipe && recipe.isSingleEntry()
                        ? RecipeProjectType.TYPE.reloadSource(recipe)
                        : RecipeProjectType.TYPE.loadProjectFromFile(file);
                replaceWorkbenchProject(replacement, file);
                selectSection("配方");
            } catch (Exception error) {
                onProjectLoadFailure(getCurrentProjectFile(), error);
            }
        };
        if (view == null && isCurrentProjectDirty())
            askToSaveProject(refresh);
        else refresh.run();
    }

    private void handleShortcut(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent event) {
        var chord = KeyChord.of(event.keyCode, (event.modifiers & GLFW.GLFW_MOD_CONTROL) != 0,
                (event.modifiers & GLFW.GLFW_MOD_SHIFT) != 0, (event.modifiers & GLFW.GLFW_MOD_ALT) != 0);
        var dialog = activeDialog();
        if (dialog != null) {
            if (event.keyCode == GLFW.GLFW_KEY_ESCAPE && escapeDialog(dialog)) event.stopPropagation();
            return;
        }
        if (fileMenu != null && event.keyCode == GLFW.GLFW_KEY_ESCAPE) {
            fileMenu.close();
            event.stopPropagation();
            return;
        }
        if (hasJei
                && dev.recipecanvas.recipe.gui.editor.MaterialPicker.hasSearchFocus()) return;
        boolean typing = focusedInput() != null;
        if (typing && event.keyCode == GLFW.GLFW_KEY_ESCAPE) return;
        if (!typing && event.keyCode == GLFW.GLFW_KEY_Z && event.modifiers == GLFW.GLFW_MOD_CONTROL) {
            if (saveSequence == null && (currentMmcr() == null || currentMmcr().canRevertDraft())) revertCurrentDraft();
        } else if (!typing && event.keyCode == GLFW.GLFW_KEY_ESCAPE && isRecipeSection() && currentProject != null
                && currentProject.getWorkbenchView().dismissInspector()) {
            event.stopPropagation();
            return;
        } else if (event.keyCode == GLFW.GLFW_KEY_F && event.modifiers == GLFW.GLFW_MOD_CONTROL) {
            if (fileMenu != null) fileMenu.close();
            if (directoryCollapsed()) toggleDirectory();
            if (currentMmcr() != null) currentMmcr().focusDirectorySearch();
            else if (isResearchSection()) researchTree.focusSearch();
            else if (currentProject != null) currentProject.getNavigationView().focusDirectorySearch();
        } else if (preferences.matches(EditorActions.CLOSE_EDITOR, chord)) exit();
        else if (preferences.matches(EditorActions.SAVE, chord)) saveCurrentProject();
        else if (canSaveAs() && preferences.matches(EditorActions.SAVE_AS, chord)) saveAsProject(null);
        else return;
        event.stopPropagation();
    }

    private boolean escapeDialog(Dialog dialog) {
        if (mmcr != null && mmcr.isBusy()) return false;
        if (getModularUI().getFocusedElement() instanceof com.lowdragmc.lowdraglib2.editor.keymap.ui.KeyChordField field
                && field.isCapturing()) return false;
        dialog.close();
        return true;
    }

    public void openSettingsPanel() {
        var dialog = dev.recipecanvas.client.WorkbenchDialogs.form("editor.settings");
        dialog.setId("workbench_settings_dialog");
        dialog.contentContainer.layout(layout -> layout.flex(1).minHeight(0));
        var body = WorkbenchDialogs.scrollForm(dialog);
        var updated = preferences.copy();
        int availableScale = viewportScale(Minecraft.getInstance().getWindow());
        var scales = java.util.stream.IntStream.rangeClosed(-1, Math.max(availableScale, 3)).boxed()
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        if (!scales.contains(updated.screenScale)) scales.add(updated.screenScale);
        var scale = RecipeEditorUi.selector(scales, updated.screenScale, value -> Component.literal(switch (value) {
            case -1 -> "跟随游戏";
            case 0 -> "自动";
            default -> value + "×";
        }), value -> updated.screenScale = value);
        scale.setId("workbench_settings_scale").style(style -> style.tooltips(Component.literal("窗口较小时会降低倍率，保留编辑空间。")));
        var drafts = new Switch().setOn(updated.keepDrafts, false).setOnSwitchChanged(value -> updated.keepDrafts = value);
        drafts.setId("workbench_settings_drafts").style(style -> style.tooltips(Component.literal("关闭时保留未保存的草稿，不再询问")));
        body.addChildren(settingsRow("界面缩放", scale), settingsRow("保留草稿", RecipeEditorUi.row().addChild(drafts)),
                RecipeEditorUi.sectionTitle("快捷键"),
                updated.shortcutField("关闭工作台", EditorActions.CLOSE_EDITOR),
                updated.shortcutField("保存", EditorActions.SAVE),
                updated.shortcutField("另存为", EditorActions.SAVE_AS));
        var error = RecipeEditorUi.label(Component.empty());
        body.addChild(error.setDisplay(false));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("gui.cancel"), dialog::close));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("gui.done"), () -> {
            if (updated.hasShortcutConflict()) {
                error.setText(Component.literal(hasJei ? "快捷键重复，或占用了配方侧栏的 Ctrl+O" : "快捷键重复")).setDisplay(true);
                return;
            }
            preferences.apply(updated);
            preferences.save();
            dialog.close();
        }).addClass("primary"));
        prepareDialog(dialog);
        dev.recipecanvas.client.WorkbenchDialogs.fitContent(dialog, 300);
        dialog.show(getModularUI());
    }

    static UIElement settingsRow(String name, UIElement control) {
        var label = RecipeEditorUi.label(Component.literal(name)).layout(layout -> layout.width(52));
        control.layout(layout -> layout.flex(1).minWidth(0).widthAuto());
        var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).minHeight(20).gapAll(5)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChildren(label, control);
        row.addEventListener(UIEvents.LAYOUT_CHANGED, event -> {
            boolean stacked = row.getSizeWidth() < 152;
            if (stacked == (row.getLayout().getFlexDirection() == dev.vfyjxf.taffy.style.FlexDirection.COLUMN)) return;
            row.layout(layout -> layout.flexDirection(stacked ? dev.vfyjxf.taffy.style.FlexDirection.COLUMN
                            : dev.vfyjxf.taffy.style.FlexDirection.ROW)
                    .alignItems(stacked ? dev.vfyjxf.taffy.style.AlignItems.STRETCH : dev.vfyjxf.taffy.style.AlignItems.CENTER)
                    .gapAll(stacked ? 2 : 5));
            control.layout(layout -> {
                if (stacked) layout.flexGrow(0).flexShrink(0).flexBasisAuto();
                else layout.flex(1);
            });
        });
        return row;
    }

    private static int viewportScale(com.mojang.blaze3d.platform.Window window) {
        // Reserve enough logical space for the editor and the native ingredient list.
        return Math.max(1, Math.min(window.getWidth() / 560, window.getHeight() / 310));
    }

    private double editorScale(Minecraft client) {
        int available = viewportScale(client.getWindow());
        return switch (preferences.screenScale) {
            case -1 -> Math.min(available, gameScale(client));
            case 0 -> available;
            default -> Math.min(available, preferences.screenScale);
        };
    }

    private static double gameScale(Minecraft client) {
        return client.getWindow().calculateScale(client.options.guiScale().get(), client.isEnforceUnicode());
    }

    private static final class WorkbenchScreen extends com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen {
        private WorkbenchScreen(com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen original) {
            super(original.getMenu(), Minecraft.getInstance().player.getInventory(), original.getTitle());
        }

        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // LDLib2's batch planner can lose sync when flushing text in this screen.
            UIDrawBatcher.suspend();
            try {
                super.render(graphics, mouseX, mouseY, partialTick);
            } finally {
                UIDrawBatcher.resume();
            }
        }
    }

    public static Class<? extends com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen> screenType() {
        return WorkbenchScreen.class;
    }

    @Override public void initScreen(int width, int height) {
        restoreRecipeScript();
        workbenchTheme.apply(this);
        super.initScreen(width, height);
        layoutWorkArea(width);
        if (getModularUI().getFocusedElement() == null) getModularUI().requestFocus(this);
    }

    @Override public void screenTick() {
        super.screenTick();
        if (sidebarReady != (hasJei && MaterialPicker.isReady())) layoutWorkArea(getModularUI().getScreenWidth());
        if (getModularUI().getFocusedElement() == null) getModularUI().requestFocus(this);
        if (jeiSelection != null && Minecraft.getInstance().screen != jeiSelectionScreen) takeJeiSelection();
        restoreRecipeScript();
        if (activateMachinesOnFirstTick && currentMmcr() != null) {
            activateMachinesOnFirstTick = false;
            mmcr.activate();
        }
        if (firstRecipeScan && Minecraft.getInstance().level != null) startRecipeScan(true);
        if (!firstRecipeScan && dev.recipecanvas.kubejs.WorkbenchReload.current().state().equals("ready")
                && catalogs.outdated()) startRecipeScan(true);
        workbenchTheme.apply(this);
        // 机器 can finish a save while another workspace owns the visible UI.
        if (mmcr != null && mmcr.isBusy()) mmcr.pollRequest();
        if (saveSequence != null && !fileDialogOpen && activeDialog() == null && (mmcr == null || !mmcr.isBusy()))
            saveStatus = finishSequence("连续保存已停止");
        if (isRecipeSection() && currentProject != null && activeDialog() == null && !filteringDirectory()) currentProject.observeInput();
        if (++statusTicks % 10 != 0) return;
        if (isResearchSection()) researchTree.tick();
        updateFileControls();
        try {
            boolean recipesDirty = currentProject != null && currentProject.dirty(false);
            boolean machinesDirty = mmcr != null && mmcr.isDirty();
            boolean researchDraft = researchProject != null && researchProject.dirty(false);
            var drafts = new java.util.ArrayList<String>();
            if (recipesDirty) drafts.add("配方");
            if (researchDraft) drafts.add(Component.translatable("recipe_canvas.research.title").getString());
            if (machinesDirty) drafts.add("机器");
            String draftStatus = drafts.isEmpty() ? "无未保存的改动" : "待保存 · " + String.join("、", drafts);
            String runtimeStatus = dev.recipecanvas.files.WorkbenchRuntimeStatus.current().message();
            fileStatus.setText(Component.literal(draftStatus
                    + (saveStatus.isBlank() ? "" : "  |  " + saveStatus)
                    + (runtimeStatus.isBlank() ? "" : "  |  " + runtimeStatus)));
        } catch (Exception error) { fileStatus.setText(Component.literal("草稿尚未通过校验：" + error.getMessage())); }
    }

    private boolean canMoveRecipe() {
        return isRecipeSection() && getCurrentProject() instanceof RecipeProject project
                && !project.getNavigationView().isReadingFiles() && project.sourcePath != null && project.sourcePath.toString().endsWith(".js")
                && project.getNavigationView().getSelectedEntry() != null
                && project.getNavigationView().getSelectedEntry().getOperation() != dev.recipecanvas.recipe.data.RecipeOperation.REMOVE
                && !project.getNavigationView().getSelectedEntry().isImplicitId()
                && RecipeProjectType.mayWriteScripts();
    }

    private void restoreRecipeScript() {
        if (!restoreRecipeScript || !isRecipeSection() || Minecraft.getInstance().getConnection() == null) return;
        restoreRecipeScript = false;
        if (RecipeEditorSession.current() != null) loadSessionRecipeScript(navigation -> {});
    }

    private void updateFileControls() {
        boolean idle = saveSequence == null && !fileDialogOpen && (mmcr == null || !mmcr.isBusy());
        fileMenuButton.setActive(idle);
        if (isResearchSection()) {
            boolean dirty = researchProject != null && researchProject.dirty(false);
            boolean hasDraft = researchEditor != null && (editingResearch || dirty);
            inspectorToggle.setDisplay(!editingResearch && researchTree.hasSelection());
            if (researchTree.inspectorVisible()) inspectorToggle.addClass("selected"); else inspectorToggle.removeClass("selected");
            inspectorToggle.style(style -> style.tooltips(Component.literal(researchTree.inspectorVisible() ? "收起属性" : "展开属性")));
            reviewDraft.setDisplay(hasDraft).setActive(hasDraft);
            revertDraft.setDisplay(hasDraft).setActive(hasDraft && researchProject.canUndoEdit());
            var paths = hasDraft ? sourcePaths(activeSourcePath()) : List.<String>of();
            updateSourceTooltip(paths);
            fileControls.update(!paths.isEmpty(), RecipeProjectType.mayWriteScripts() && dirty, true);
            return;
        }
        var view = currentMmcr();
        reviewDraft.setDisplay(isRecipeSection() || view != null).setActive(view == null || !view.isBusy());
        var entry = isRecipeSection() && currentProject != null && currentProject.getNavigationView() != null
                ? currentProject.getNavigationView().getSelectedEntry() : null;
        inspectorToggle.setDisplay(entry != null && entry.getOperation() != RecipeOperation.REMOVE);
        if (entry != null && currentProject.getWorkbenchView() != null) {
            boolean visible = currentProject.getWorkbenchView().inspectorVisible();
            if (visible) inspectorToggle.addClass("selected"); else inspectorToggle.removeClass("selected");
            inspectorToggle.style(style -> style.tooltips(Component.literal(visible ? "收起属性" : "展开属性")));
        }
        if (view != null) {
            revertDraft.setDisplay(true).setActive(view.canRevertDraft());
            updateSourceTooltip(view.sourcePaths());
            fileControls.update(false, !view.isBusy(), !view.isBusy());
            return;
        }
        revertDraft.setDisplay(isRecipeSection()).setActive(currentProject != null && currentProject.canUndoEdit());
        updateSourceTooltip(sourcePaths(activeSourcePath()));
        fileControls.update(true, true, true);
    }

    private void updateSourceTooltip(List<String> paths) {
        var hints = paths.stream().map(Component::literal).toArray(Component[]::new);
        fileMenuButton.style(style -> style.tooltips(hints));
    }

    private java.nio.file.Path activeSourcePath() {
        if (isResearchSection()) return researchProject == null ? null : researchProject.sourcePath;
        return currentProjectFile == null ? null : currentProjectFile.toPath();
    }

    private static List<String> sourcePaths(java.nio.file.Path path) {
        var root = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var target = path == null ? null : path.toAbsolutePath().normalize();
        return target == null ? List.of() : List.of(target.startsWith(root)
                ? root.relativize(target).toString().replace('\\', '/') : "文件不在整合包目录中");
    }

    public boolean isCurrentProjectDirty() {
        return currentProject != null && currentProject.dirty(true);
    }

    public void askToSaveProject(Runnable continuation) {
        if (!isCurrentProjectDirty()) {
            if (continuation != null) continuation.run();
            return;
        }
        confirmDraftReplacement("配方草稿", () -> saveProject(continuation), continuation);
    }

    public void confirmDraftReplacement(String target, Runnable save, Runnable discard) {
        var dialog = dev.recipecanvas.client.WorkbenchDialogs.form("未保存的修改");
        dialog.setId("workbench_replace_draft");
        dialog.addContent(RecipeEditorUi.label(Component.literal("未保存：" + target)));
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("放弃修改", () -> {
            dialog.close();
            if (discard != null) discard.run();
        }));
        dialog.addButton(WorkbenchTheme.button("保存后继续", () -> {
            dialog.close();
            save.run();
        }).addClass("primary"));
        dialog.show(getModularUI());
    }

    public void prepareDialog(com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog dialog) {
        applyWorkbenchTheme(dialog);
    }

    public void applyWorkbenchTheme(com.lowdragmc.lowdraglib2.gui.ui.UIElement subtree) {
        workbenchTheme.apply(subtree);
    }

    public static ModularUI createUI() { return createUI(false); }
    public static ModularUI createUI(boolean machines) {
        var connection = Minecraft.getInstance().getConnection();
        RecipeEditor root;
        if (suspended != null && connection == suspendedConnection) {
            root = suspended;
            if (machines && RecipeCanvasMod.isMmcrLoaded()) root.prepareMachinePage();
        } else root = new RecipeEditor(machines);
        suspended = null;
        suspendedConnection = null;
        return new ModularUI(UI.of(root, available -> available)) {
            @Override public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas() {
                // The root handles keyboard focus across the whole screen. Its work area is the JEI boundary.
                return List.of(new net.minecraft.client.renderer.Rect2i(root.workAreaLeft(getScreenWidth()), 0,
                        root.workAreaWidth(getScreenWidth()), getScreenHeight()));
            }
        }.shouldCloseOnEsc(false).shouldCloseOnKeyInventory(false);
    }

    public static RecipeEditor current(net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen menuScreen
                && menuScreen.getMenu().getModularUI().ui.rootElement instanceof RecipeEditor editor ? editor : null;
    }

    public static void registerClientEvents() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.RecipesUpdatedEvent event) -> dev.recipecanvas.recipe.data.RecipeTemplates.clear());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
                (net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) -> {
                    if (event.getKeyCode() != GLFW.GLFW_KEY_ESCAPE) return;
                    var editor = current(event.getScreen());
                    if (editor == null) return;
                    var dialog = editor.activeDialog();
                    if (dialog != null && editor.escapeDialog(dialog)) event.setCanceled(true);
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,
                (net.neoforged.neoforge.client.event.ScreenEvent.Opening event) -> {
                    var target = event.getNewScreen();
                    if (target instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen screen
                            && !(screen instanceof WorkbenchScreen)) {
                        var editor = current(screen);
                        if (editor == null) return;
                        var client = Minecraft.getInstance();
                        client.getWindow().setGuiScale(editor.editorScale(client));
                        scaledEditorOpen = true;
                        event.setNewScreen(new WorkbenchScreen(screen));
                    }
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
                    var client = Minecraft.getInstance();
                    var screen = client.screen;
                    var editor = current(screen);
                    if (editor == null && (!scaledEditorOpen || MaterialPicker.isRecipeScreen(screen))) return;
                    scaledEditorOpen = editor != null;
                    var window = client.getWindow();
                    double scale = editor == null ? gameScale(client) : editor.editorScale(client);
                    if (window.getGuiScale() == scale) return;
                    window.setGuiScale(scale);
                    if (screen != null) screen.resize(client, window.getGuiScaledWidth(), window.getGuiScaledHeight());
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) -> {
                    catalogs.clear();
                    dev.recipecanvas.recipe.data.RecipeTemplates.clear();
                    if (RecipeCanvasMod.isMmcrLoaded()) dev.recipecanvas.mmcr.network.MmcrNetwork.clearRequests();
                    RecipeEditorSession.bind(null);
                    suspended = null;
                    suspendedConnection = null;
                });
    }

    private boolean canSaveAs() {
        return isRecipeSection() && currentProject != null && !currentProject.isSingleEntry()
                && saveSequence == null && !fileDialogOpen;
    }

    private void openFileMenu(UIElement anchor) {
        if (fileMenu != null) {
            fileMenu.close();
            return;
        }
        var items = TreeBuilder.<FileCommand, Runnable>start(null);
        items.leaf(new FileCommand("workbench_new_file", Component.translatable("recipe_canvas.files.new").getString()),
                () -> openWorkbenchProject(new RecipeProject(), null));
        items.leaf(new FileCommand("workbench_open_file", Component.translatable("recipe_canvas.files.open").getString()),
                this::openRecipeScript);
        boolean historyAvailable = currentProject != null && RecipeProjectType.mayWriteScripts();
        items.leaf(new FileCommand("workbench_history", Component.translatable("recipe_canvas.files.history").getString()),
                historyAvailable ? this::openCurrentHistory : TreeBuilder.Menu.DISABLED);
        items.leaf(new FileCommand("workbench_refresh", Component.translatable("recipe_canvas.files.reread").getString()),
                this::refreshCurrentSection);
        if (isRecipeSection()) {
            if (currentProject != null && currentProject.isSingleEntry() && !currentProject.isDataSource()
                    && recipeSources.stream().anyMatch(source -> currentProject.sourceEntryIndex >= 0
                    && currentProject.sourceEntryIndex < source.entries().size() && isSelectedRecipeSource(source, currentProject.sourceEntryIndex)
                    && source.entries().get(currentProject.sourceEntryIndex).shorthand()))
                items.leaf(new FileCommand("workbench_convert_custom", "转换为 custom…"), () -> new RecipeFileActions(this, currentProject).convert());
            if (canMoveRecipe()) items.leaf(new FileCommand("workbench_move_recipe", "转移配方到文件"), this::moveSelectedRecipe);
            if (canSaveAs())
                items.leaf(new FileCommand("workbench_save_as", "另存为"), () -> saveAsProject(null));
        }
        showCommandMenu(anchor, items, "workbench_file_menu");
    }

    public void openCreationMenu(UIElement anchor, Runnable copy, Runnable replace, Runnable remove) {
        if (fileMenu != null) {
            fileMenu.close();
            return;
        }
        var items = TreeBuilder.<FileCommand, Runnable>start(null);
        if (hasJei)
            items.leaf(new FileCommand("workbench_recipe_copy_jei", "从侧栏复制配方"), copy);
        items.leaf(new FileCommand("workbench_recipe_replace", "替换已有配方"), replace);
        items.leaf(new FileCommand("workbench_recipe_remove", "新建移除规则"), remove);
        showCommandMenu(anchor, items, "workbench_creation_menu");
    }

    void openRecipeMenu(UIElement anchor, RecipeOperation operation, Runnable duplicate, Runnable delete) {
        if (fileMenu != null) {
            fileMenu.close();
            return;
        }
        var items = TreeBuilder.<FileCommand, Runnable>start(null);
        if (duplicate != null) items.leaf(new FileCommand("workbench_recipe_duplicate", "复制为新配方"), duplicate);
        var title = switch (operation) {
            case REMOVE -> "删除移除规则";
            case REPLACE -> "删除替换定义";
            case ADD -> "删除配方定义";
        };
        items.leaf(new FileCommand("workbench_recipe_delete", title), delete);
        showCommandMenu(anchor, items, "workbench_recipe_menu");
    }

    private void showCommandMenu(UIElement anchor, TreeBuilder<FileCommand, Runnable> items, String id) {
        var font = Minecraft.getInstance().font;
        var commands = items.build();
        int captionWidth = commands.getChildren().stream()
                .mapToInt(node -> font.width(node.getKey().title()) + 14).max().orElse(94);
        int rowWidth = Math.max(94, captionWidth);
        var menu = new Menu<>(commands, command -> {
            var caption = RecipeEditorUi.label(Component.literal(command.title()));
            caption.textStyle(style -> style.textWrap(TextWrap.NONE).textAlignVertical(Vertical.CENTER));
            caption.setId(command.id()).layout(layout -> layout.width(rowWidth).height(20)
                    .flexShrink(0).paddingHorizontal(7));
            return caption;
        }) {
            @Override protected void onBlur(UIEvent event) {
                if (!anchor.isSelfOrChildHover()) super.onBlur(event);
            }
        };
        menu.setId(id);
        float top = anchor.getPositionY() - getPositionY();
        float below = top + anchor.getSizeHeight() + 1;
        float height = commands.getChildren().size() * 22f + 4;
        float right = workArea.getPositionX() - getPositionX() + workArea.getSizeWidth();
        float left = Math.max(0, Math.min(anchor.getPositionX() - getPositionX(), right - rowWidth - 20));
        menu.layout(layout -> layout.positionType(dev.vfyjxf.taffy.style.TaffyPosition.ABSOLUTE)
                .left(left)
                .top(below + height > getSizeHeight() ? Math.max(0, top - height) : below));
        boolean selected = anchor.hasClass("selected");
        menu.setOnClose(() -> {
            fileMenu = null;
            if (!selected) anchor.removeClass("selected");
        });
        menu.setCloseOnClick(false).setOnNodeClicked(item -> {
            menu.close();
            item.getContent().run();
        });
        fileMenu = menu;
        anchor.addClass("selected");
        addChild(menu);
        applyWorkbenchTheme(menu);
        menu.style(style -> style.backgroundTexture(WorkbenchTheme.DIALOG_SURFACE));
    }

    public void createRecipeSourceDirectory(UIElement header, UIElement list) {
        RecipeDirectoryDialog.directory(this, header, list, null);
    }

    boolean isSelectedRecipeSource(dev.recipecanvas.files.RecipeSource source, int index) {
        return getCurrentProject() instanceof RecipeProject project && project.sourceEntryIndex == index
                && source.hash().equals(project.sourceHash)
                && FMLPaths.GAMEDIR.get().resolve(source.path()).toAbsolutePath().normalize().equals(project.sourcePath)
                && !project.getRecipeFile().getEntries().isEmpty();
    }

    public void duplicateRecipeSource(RecipeEntry original) {
        var snapshot = original.copy();
        withRecipeScript(navigation -> navigation.duplicateEntry(snapshot));
    }

    public ResourceLocation getRecipeCatalogWorkstation() {
        return recipeCatalogWorkstation;
    }

    public void setRecipeCatalogWorkstation(ResourceLocation workstation) {
        if (java.util.Objects.equals(recipeCatalogWorkstation, workstation)) return;
        recipeCatalogWorkstation = workstation;
        directoryLimits.clear();
        refreshRecipeSourceDirectory();
    }

    private void refreshRecipeSourceDirectory() {
        if (getCurrentProject() instanceof RecipeProject project && project.getNavigationView() != null) {
            var navigation = project.getNavigationView();
            float directory = navigation.directoryScroll(), entries = navigation.entryScroll();
            navigation.refreshSourceDirectory();
            navigation.refreshEntries();
            navigation.restoreDirectoryScroll(directory);
            navigation.restoreEntryScroll(entries);
        }
    }

    void cancelCatalogNavigation() {
        catalogSubscription.cancelNavigation();
        if (saveStatus.equals(READING_RESEARCH_TARGETS)) saveStatus = "";
    }

    void startRecipeScan(boolean reuseSession) {
        if (Minecraft.getInstance().getConnection() == null) return;
        firstRecipeScan = false;
        if (!reuseSession) cancelCatalogNavigation();
        catalogSubscription.scan(reuseSession);
    }

    void acceptRecipeScan(RecipeCatalogService.Result result, Throwable error) {
        recipeCatalogReady = true;
        if (error == null) {
            recipeSources = result.sources();
            recipeCatalog = result.catalog();
            recipeScanError = null;
        } else {
            recipeScanError = "无法读取配方文件 · " + error.getMessage();
            recipeSources = List.of();
            recipeCatalog = new RecipeDocuments.SourceCatalog(java.util.Map.of(), List.of());
        }
        if (saveStatus.equals(READING_RESEARCH_TARGETS)) saveStatus = "";
        refreshRecipeSourceDirectory();
    }

    void requireFileActionReady(RecipeProject project) throws java.io.IOException {
        requireConversionReady(project, null);
        requireRecipeMoveReady();
    }

    void requireConversionReady(RecipeProject project, SaveSequence expected) throws java.io.IOException {
        if (project != currentProject || saveSequence != expected) throw new java.io.IOException("当前项目已变化，请重新打开");
        if (mmcr != null && (mmcr.isBusy() || expected == null && mmcr.isDirty()))
            throw new java.io.IOException("请先完成机器操作并处理草稿");
    }

    private boolean restoresResearch(RecipeProjectType.Recovery recovery) {
        if (researchProject == null || researchProject.sourcePath == null) return false;
        var root = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        return recovery.plan().transaction().changes().stream().anyMatch(change ->
                root.resolve(change.path()).normalize().equals(researchProject.sourcePath)
                        && !change.before().equals(recovery.plan().current().get(change.path())));
    }

    void requireRecoveryReady(RecipeProjectType.Recovery recovery) throws java.io.IOException {
        if (restoresResearch(recovery) && researchDirty()) throw new java.io.IOException("请先处理同一来源的研究草稿");
    }

    void afterRecovery(RecipeProjectType.Recovery recovery) {
        var root = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        if (currentProject.sourcePath != null && recovery.plan().current().keySet().stream()
                .anyMatch(name -> root.resolve(name).normalize().equals(currentProject.sourcePath))) {
            replaceWorkbenchProject(new RecipeProject(), null);
            rememberRecipeScript();
        }
        if (restoresResearch(recovery)) {
            cancelCatalogNavigation();
            editingResearch = false;
            researchProject = null;
            researchEditor = null;
            if (researchTree != null) researchTree.refresh();
        }
        if (mmcr != null) mmcr.refreshFromFiles();
        clearSaveStatus();
    }

    void requireRecipeMoveReady() throws java.io.IOException {
        if (!RecipeProjectType.mayWriteScripts()) throw new java.io.IOException("文件写入仅限有权限的本地单人世界");
        if (isCurrentProjectDirty()) throw new java.io.IOException("请先处理当前配方草稿");
    }

    private void moveSelectedRecipe() {
        if (getCurrentProject() instanceof RecipeProject project && project.sourcePath != null) {
            var entry = project.getNavigationView().getSelectedEntry();
            if (entry != null) askToSaveProject(() -> {
                if (getCurrentProject() != project || isCurrentProjectDirty()) {
                    notifyStatus("请先保存当前文件，再转移配方", true);
                    return;
                }
                String id = entry.getRecipeId().toString();
                RecipeDirectoryDialog.chooseMoveTarget(this, project, id, () -> chooseScript("选择移动目标 KubeJS 脚本", null,
                        target -> RecipeDirectoryDialog.move(this, project, id, target.toPath())));
            });
        }
    }

    void recipeMoved(java.nio.file.Path target, String id) {
        try {
            var full = RecipeProjectType.TYPE.loadProjectFromFile(target.toFile());
            var moved = full.appendOnly ? RecipeProjectType.TYPE.loadIndexedEntry(target.toFile(), id) : full;
            replaceWorkbenchProject(moved, target.toFile());
            moved.getNavigationView().showRecipeEntries();
            moved.selectEntry(moved.getRecipeFile().getEntries().stream().filter(entry -> !entry.hasIngredientFilter()
                    && entry.getOperation() != RecipeOperation.REMOVE && entry.getRecipeId().toString().equals(id)).findFirst().orElse(null));
            rememberRecipeScript();
            startRecipeScan(false);
            selectSection("配方");
            clearSaveStatus();
        } catch (Exception failure) { notifyStatus("配方已移动，重新打开失败 · " + failure.getMessage(), true); }
    }
}
