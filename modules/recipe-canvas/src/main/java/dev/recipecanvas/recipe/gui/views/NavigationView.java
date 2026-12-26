package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.ShapedCraftingRecipeData;
import dev.recipecanvas.recipe.data.vanilla.ShapelessCraftingRecipeData;
import dev.recipecanvas.recipe.gui.canvas.ShapedGridHelper;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeProject;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

public class NavigationView extends View {
    private static final RecipeEditorCategory ALL_WORKSTATIONS = RecipeEditorCategory.of(
            ResourceLocation.parse("recipe_canvas:all_workstations"), "全部工作站", "", null);
    @Getter
    private final RecipeProject project;
    @Getter @Nullable
    private RecipeEntry selectedEntry;
    @Getter
    private ResourceLocation selectedCategoryId = RecipeEditorTypes.CRAFTING_TABLE;
    @Getter
    private SlotSelection slotSelection = SlotSelection.RECIPE;
    private SlotSelection recipeSelection = SlotSelection.RECIPE;
    private final UIElement entryList = RecipeEditorUi.column();
    private final UIElement entryHeader = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
    private final UIElement indexedEntries = RecipeEditorUi.column();
    private final Map<RecipeEntry, Button> entryButtons = new IdentityHashMap<>();
    private List<RecipeEntry> displayedEntries = List.of();
    private final UIElement sourceDirectoryHeader = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3));
    private final UIElement sourceDirectory = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100));
    private Button recipeTab, filesTab;
    private UIElement recipesPane, filesPane;
    private ScrollerView entryScroller;
    private ScrollerView directoryScroller;
    private boolean readingFiles;
    private float pendingEntryScroll = Float.NaN;
    private float pendingDirectoryScroll = Float.NaN;
    public static final String SLOT_SELECTION_CHANGED="inspect", LOAD_CANVAS="display", SAVE_CANVAS="collect";
    private final Map<String,Runnable> handlers=new HashMap<>();
    private Button station;
    public NavigationView(RecipeProject draft) { this(draft,true); }
    private NavigationView(RecipeProject draft, boolean directory) {
        super("recipe_canvas.navigation",Icons.FILE);
        project=draft;
        if(directory) addChild(createRoot());
    }
    public void addListener(String event,Runnable fn) { handlers.put(event,fn); }
    private void fire(String event) { var listener=handlers.get(event); if(listener!=null) listener.run(); }
    public void saveCanvas() { fire(SAVE_CANVAS); }
    public void loadCanvas() {
        if (project.getEditor()==null) { fire(LOAD_CANVAS); return; }
        slotSelection=recipeSelection;
        fire(LOAD_CANVAS);
        refresh();
    }
    public void reloadCanvas() { saveCanvas(); loadCanvas(); }
    public void refreshPropertiesView() { fire(SLOT_SELECTION_CHANGED); }
    public void selectRecipe() { slotSelection=recipeSelection; refreshPropertiesView(); }
    public void inspectSlot(SlotSelection next) {
        slotSelection=next;
        project.getWorkbenchView().inspectSlot();
    }
    public void setSlotSelection(SlotSelection next) {
        if (next.kind()==SlotSelection.Kind.RECIPE || project.getWorkbenchView()==null) {
            slotSelection=next;
            refreshPropertiesView();
        } else project.getWorkbenchView().editSlot(next);
    }
    static NavigationView slotDraft(RecipeEntry entry, SlotSelection selection) {
        var project = new RecipeProject();
        project.getRecipeFile().getEntries().add(entry);
        var navigation = new NavigationView(project, false);
        navigation.selectedEntry = entry;
        navigation.slotSelection = selection;
        if (selection.kind() == SlotSelection.Kind.ADVANCED) navigation.recipeSelection = SlotSelection.ADVANCED;
        return navigation;
    }
    public void refreshSourceDirectory() {
        sourceDirectoryHeader.clearAllChildren();
        sourceDirectory.clearAllChildren();
        var editor = project.getEditor();
        if (editor != null)
            editor.createRecipeSourceDirectory(sourceDirectoryHeader, sourceDirectory);
    }

    public void refreshEntries() { refresh(); }

    public float directoryScroll() { return Float.isNaN(pendingDirectoryScroll) ? directoryScroller.verticalScroller.getValue() : pendingDirectoryScroll; }

    public void restoreDirectoryScroll(float value) { pendingDirectoryScroll = value; }

    public boolean isReadingFiles() { return readingFiles; }

    public void focusDirectorySearch() {
        var header = readingFiles ? sourceDirectoryHeader : entryHeader;
        for (var child : header.getChildren()) {
            if (child instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextField search) {
                getModularUI().requestFocus(search);
                return;
            }
        }
    }

    public float entryScroll() { return Float.isNaN(pendingEntryScroll) ? entryScroller.verticalScroller.getValue() : pendingEntryScroll; }

    public void restoreEntryScroll(float value) { pendingEntryScroll = value; }

    public void showRecipeEntries() { showReadingFiles(false); }

    public void showReadingFiles(boolean show) {
        readingFiles = show;
        if (show) refreshSourceDirectory();
        else refresh();
        recipesPane.setDisplay(!show);
        filesPane.setDisplay(show);
        setEntrySelected(recipeTab, show);
        setEntrySelected(filesTab, !show);
    }

    @Override public void screenTick() {
        super.screenTick();
        if (readingFiles && !Float.isNaN(pendingDirectoryScroll) && directoryScroller.getSizeHeight() > 0) {
            directoryScroller.verticalScroller.setValue(pendingDirectoryScroll);
            pendingDirectoryScroll = Float.NaN;
        }
        if (!readingFiles && !Float.isNaN(pendingEntryScroll) && entryScroller.getSizeHeight() > 0) {
            entryScroller.verticalScroller.setValue(pendingEntryScroll);
            pendingEntryScroll = Float.NaN;
        }
    }

    Component entryName(RecipeEntry entry) {
        return entryName(entry, entryResult(entry));
    }

    private Component entryName(RecipeEntry entry, ItemStack result) {
        if (entry.getOperation() == RecipeOperation.REMOVE)
            return RecipeEditorUi.removalName(entry);
        var name = RecipeEditorUi.productName(result, project.getSourceProduct());
        return name.getString().isEmpty() ? Component.literal(entry.displayId()) : name;
    }

    private ItemStack entryResult(RecipeEntry entry) {
        if (entry.getOperation() == RecipeOperation.REMOVE) return ItemStack.EMPTY;
        if (entry == selectedEntry) {
            var result = project.visibleResult();
            if (!result.isEmpty()) return result;
        }
        try {
            var recipe = entry.compile();
            if (recipe != null) return RecipeImporter.copyResult(recipe, com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
        } catch (RuntimeException invalidDraft) {
            return ItemStack.EMPTY;
        }
        return ItemStack.EMPTY;
    }

    private UIElement createRoot() {
        var root = RecipeEditorUi.panelRoot();
        recipeTab = WorkbenchTheme.button("本地定义", () -> showReadingFiles(true));
        recipeTab.style(style -> style.tooltips(Component.literal("可读取的脚本与数据包定义，不含全部游戏配方")));
        filesTab = WorkbenchTheme.button("当前文件", () -> project.getEditor().showCurrentRecipeFile());
        recipeTab.setId("workbench_recipe_entries_tab");
        filesTab.setId("workbench_recipe_files_tab");
        var tabs = dev.recipecanvas.client.WorkbenchWorkspace.tabs(recipeTab, filesTab);
        var workstation = createWorkstationSearch();
        workstation.style(style -> style.tooltips(Component.literal("按工作站筛选")));
        entryList.layout(layout -> layout.widthPercent(100));
        entryScroller = dev.recipecanvas.client.WorkbenchWorkspace.list(entryList);
        entryScroller.setId("workbench_recipe_entries_scroll");
        directoryScroller = dev.recipecanvas.client.WorkbenchWorkspace.list(sourceDirectory);
        directoryScroller.setId("workbench_recipe_directory_scroll");
        recipesPane = RecipeEditorUi.column().layout(layout -> layout.flex(1).minHeight(0).gapAll(4))
                .addChildren(entryHeader, entryScroller);
        filesPane = RecipeEditorUi.column().layout(layout -> layout.flex(1).minHeight(0).gapAll(4))
                .addChildren(sourceDirectoryHeader, directoryScroller);
        root.addChildren(
                tabs, workstation, createAddRow(), recipesPane, filesPane
        );
        showReadingFiles(true);
        return root;
    }
    private Button createWorkstationSearch() {
        station=WorkbenchTheme.button(getCatalogWorkstation().displayName(),this::pickStation);
        station.setId("workbench_workstation_search");
        station.layout(spec->spec.widthPercent(100).height(20));
        return station;
    }
    private void pickStation() {
        var choices = new ArrayList<RecipeEditorCategory>();
        choices.add(ALL_WORKSTATIONS);
        RecipeEditorTypes.allCategories().stream().filter(cat->RecipeEditorTypes.all().stream().anyMatch(type->
                cat.id().equals(type.category()) && !dev.recipecanvas.RecipeCanvasMod.isResearchType(type.id()))).forEach(choices::add);
        dev.recipecanvas.recipe.gui.editor.MaterialPicker.showChoices(getModularUI(),"筛选工作站",choices,
                RecipeEditorCategory::displayName, cat->cat.displayName().getString()+" "+cat.id()+" "+cat.ownerModId(),
                cat->new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(cat.workstationStack()),this::setSelectedCategoryId);
    }
    public void setSelectedCategoryId(RecipeEditorCategory next) {
        boolean any=next==ALL_WORKSTATIONS;
        selectedCategoryId=any ? RecipeEditorTypes.CRAFTING_TABLE : next.id();
        project.getEditor().setRecipeCatalogWorkstation(any ? null : selectedCategoryId);
        refreshWorkstationSearch();
    }
    private void refreshWorkstationSearch() {
        if(station!=null) station.setText(getCatalogWorkstation().displayName());
    }
    public RecipeFile getRecipeFile() { return project.getRecipeFile(); }
    public RecipeEditorCategory getSelectedCategory() { return RecipeEditorTypes.requireCategory(selectedCategoryId); }
    private RecipeEditorCategory getCatalogWorkstation() {
        var editor = project.getEditor();
        if (editor != null) {
            var workstation = editor.getRecipeCatalogWorkstation();
            return workstation == null ? ALL_WORKSTATIONS : RecipeEditorTypes.requireCategory(workstation);
        }
        return getSelectedCategory();
    }

    private enum Creation {
        ADD("仅新增配方", false, RecipeRemovalMode.ID),
        REPLACE("替换旧配方并继承 ID", true, RecipeRemovalMode.ID),
        ID_ADD("按配方 ID 删除后新增配方", false, RecipeRemovalMode.ID),
        OUTPUT_ADD("删除产物后新增配方", false, RecipeRemovalMode.OUTPUT),
        OUTPUT_REPLACE("删除产物后替换并继承 ID", true, RecipeRemovalMode.OUTPUT),
        INPUT_ADD("删除输入后新增配方", false, RecipeRemovalMode.INPUT),
        INPUT_REPLACE("删除输入后替换并继承 ID", true, RecipeRemovalMode.INPUT);

        final String label;
        final boolean replaces;
        final RecipeRemovalMode removal;

        Creation(String label, boolean replaces, RecipeRemovalMode removal) {
            this.label = label;
            this.replaces = replaces;
            this.removal = removal;
        }
    }

    public void addEntry() {
        addEntry(Creation.ADD);
    }

    private void copyFromJei() {
        var editor = project.getEditor();
        editor.browseJeiRecipes(new RecipeEditor.JeiSelection(RecipeOperation.ADD, null, selected -> {
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            var result = RecipeImporter.copyRecipe(selected, level.registryAccess());
            if (!result.successful() || result.entry() == null) editor.notifyStatus(result.message().getString(), true);
            else duplicateEntry(result.entry());
        }));
    }

    private void addEntry(Creation initial) {
        var editor = project.getEditor();
        var filterType = editor == null ? null : editor.getRecipeCatalogWorkstation();
        var dialog = dev.recipecanvas.client.WorkbenchDialogs.form("新增或替换配方");
        dialog.setId("workbench_recipe_addition");
        var id = RecipeEditorUi.textField("", ignored -> {});
        id.setId("workbench_recipe_addition_id");
        id.textFieldStyle(style -> style.placeholder(Component.literal("recipe_canvas:recipe_name")));
        var originalId = RecipeEditorUi.textField("", ignored -> {});
        originalId.setId("workbench_recipe_original_id");
        var target = RecipeEditorUi.textField("", ignored -> {});
        target.setId("workbench_recipe_addition_target");
        var item = PropertiesView.createItemStackConfigurator("选择物品", () -> RecipeEditorUi.removalItem(target.getText()), stack -> {
            if (!stack.isEmpty()) target.setText(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), true);
        });
        target.setTextResponder(text -> item.setItem(RecipeEditorUi.removalItem(text.strip()), false));
        var preferredType = RecipeEditorTypes.require(filterType == null ? RecipeEditorTypes.CRAFTING_SHAPED
                : RecipeEditorTypes.defaultTypeForCategory(filterType));
        var defaultType = dev.recipecanvas.RecipeCanvasMod.isResearchType(preferredType.id())
                ? RecipeEditorTypes.require(RecipeEditorTypes.CRAFTING_SHAPED) : preferredType;
        RecipeEntry[] copied = {null};
        RecipeEditorType[] selectedType = {defaultType};
        var type = RecipeEditorUi.recipeTypeButton(defaultType, choice -> {
            selectedType[0] = choice;
            copied[0] = null;
        });
        type.setId("workbench_recipe_addition_type");
        var status = RecipeEditorUi.label(Component.empty()).textStyle(style -> style.textWrap(TextWrap.WRAP));
        var fromJei = dev.recipecanvas.client.WorkbenchTheme.button("从侧栏选择原配方", () -> {
            editor.browseJeiRecipes(new RecipeEditor.JeiSelection(RecipeOperation.REPLACE, selected -> {
                originalId.setText(selected.toString(), true);
                var minecraft = Minecraft.getInstance();
                if (minecraft.level == null) return;
                var holder = minecraft.level.getRecipeManager().byKey(selected).orElse(null);
                if (holder == null && minecraft.getSingleplayerServer() != null)
                    holder = minecraft.getSingleplayerServer().getRecipeManager().byKey(selected).orElse(null);
                if (holder == null) return;
                var result = RecipeImporter.importHolder(holder, minecraft.level.registryAccess());
                if (result.successful() && result.entry() != null) {
                    copied[0] = result.entry();
                    selectedType[0] = RecipeEditorTypes.require(copied[0].getType());
                    type.setText(RecipeEditorTypes.displayName(copied[0].getType()));
                } else status.setText(result.message());
            }, null));
        }).setId("workbench_recipe_original_jei");
        var oldId = RecipeEditorUi.textField("", ignored -> {});
        oldId.setId("workbench_recipe_deleted_id");
        var chooseOldId = WorkbenchTheme.button("从侧栏选择要删除的配方", () -> editor.browseJeiRecipes(
                new RecipeEditor.JeiSelection(RecipeOperation.REMOVE, selected -> oldId.setText(selected.toString(), true), null)));
        chooseOldId.setDisplay(dev.recipecanvas.RecipeCanvasMod.isJeiLoaded());
        var removeId = RecipeEditorUi.column().layout(layout -> layout.gapAll(3).widthPercent(100));
        removeId.addChildren(RecipeEditorUi.fieldGroup("要删除的配方 ID", oldId), chooseOldId).setDisplay(false);
        var newId = RecipeEditorUi.fieldGroup("新配方 ID", id);
        var inheritedId = RecipeEditorUi.fieldGroup("继承的原配方 ID", originalId);
        var filter = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3)).addChildren(
                RecipeEditorUi.fieldGroup("匹配物品 ID 或 #标签", target), item,
                RecipeEditorUi.label(Component.literal("删除所有匹配的旧配方")).textStyle(style -> style.textWrap(TextWrap.WRAP)));
        java.util.function.Consumer<Creation> update = value -> {
            newId.setDisplay(!value.replaces);
            inheritedId.setDisplay(value.replaces);
            fromJei.setDisplay(value.replaces && dev.recipecanvas.RecipeCanvasMod.isJeiLoaded());
            filter.setDisplay(value.removal != RecipeRemovalMode.ID);
            removeId.setDisplay(value == Creation.ID_ADD);
            status.setText(Component.empty());
        };
        var mode = RecipeEditorUi.selector(List.of(Creation.values()), initial, value -> Component.literal(value.label), update);
        mode.setId("workbench_recipe_creation_mode");
        update.accept(initial);
        dialog.addContent(RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(
                RecipeEditorUi.fieldGroup("操作", mode), newId, inheritedId, fromJei, removeId, filter,
                RecipeEditorUi.fieldGroup("配方类型", type), status));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("创建配方", () -> {
            try {
                var creation = mode.getValue();
                var entry = copied[0] == null ? new RecipeEntry().setType(selectedType[0].id()) : copied[0].copy();
                String entered = (creation.replaces ? originalId : id).getText().strip();
                var location = ResourceLocation.tryParse(entered);
                if (location == null || location.getPath().isEmpty() || !isSingleEntry() && recipeIdExists(location))
                    throw new IllegalArgumentException("请填写有效且未占用的配方 ID");
                if (creation.replaces && !editor.recipeIdInUse(location))
                    throw new IllegalArgumentException("找不到原配方 ID，请检查输入");
                String removal = creation == Creation.ID_ADD ? RecipeRemovalMode.ID.normalize(oldId.getText()) : target.getText();
                if (creation == Creation.ID_ADD && location.toString().equals(removal))
                    throw new IllegalArgumentException("沿用同一 ID 时请选择替换旧配方");
                entry.setRecipeId(location).setImplicitId(false).setOperation(creation.replaces ? RecipeOperation.REPLACE : RecipeOperation.ADD)
                        .setRecipeRemoval(creation.removal, creation == Creation.ADD ? "" : removal);
                if (copied[0] == null) entry.applyDefaultData();
                dialog.close();
                addDraftEntry(entry);
            } catch (IllegalArgumentException invalid) {
                status.setText(Component.literal(invalid.getMessage()));
            }
        }).addClass("primary"));
        dialog.show(getModularUI());
    }

    public void duplicateEntry(RecipeEntry entry) {
        if (entry == null || entry.getOperation() == RecipeOperation.REMOVE) return;
        if (entry == selectedEntry) saveCanvas();
        var editor = project.getEditor();
        if (isSingleEntry()) {
            editor.duplicateRecipeSource(entry);
            return;
        }
        var id = RecipeEntry.nextCopyId(entry.getRecipeId(), candidate -> recipeIdExists(candidate) || editor.recipeIdInUse(candidate));
        var duplicate = entry.copy().setRecipeId(id).setImplicitId(false).setOperation(RecipeOperation.ADD)
                .setRecipeRemoval(RecipeRemovalMode.ID, "");
        var entries = getRecipeFile().getEntries();
        int index = entries.indexOf(entry);
        entries.add(index < 0 ? entries.size() : index + 1, duplicate);
        selectEntry(duplicate);
        editor.notifyStatus("已复制配方 · " + id, false);
    }

    public void editRemoval(@Nullable RecipeEntry entry) {
        boolean attached = entry != null && entry.getOperation() != RecipeOperation.REMOVE;
        boolean replacing = attached && entry.getOperation() == RecipeOperation.REPLACE;
        var dialog = dev.recipecanvas.client.WorkbenchDialogs.form(entry == null ? "新建移除规则" : "修改移除规则");
        dialog.setId("workbench_recipe_removal");
        var initial = entry == null ? RecipeRemovalMode.ID : entry.getRemovalMode();
        var target = RecipeEditorUi.textField(entry == null || attached && initial == RecipeRemovalMode.ID && !entry.hasRemovalFilter()
                ? "" : entry.removalTarget(), ignored -> {});
        target.setId("workbench_recipe_removal_target");
        var hint = RecipeEditorUi.label(Component.empty());
        var status = RecipeEditorUi.label(Component.empty());
        var itemSlot = PropertiesView.createItemStackConfigurator("选择物品",
                () -> RecipeEditorUi.removalItem(target.getText()), stack -> {
                    if (!stack.isEmpty()) target.setText(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), true);
                    else if (!target.getText().startsWith("#")) target.setText("", true);
                });
        itemSlot.setId("workbench_recipe_removal_item");
        var itemTarget = RecipeEditorUi.row().layout(layout -> layout.gapAll(5).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER))
                .addChildren(itemSlot, RecipeEditorUi.label(Component.literal("点击选择物品")));
        var readId = dev.recipecanvas.client.WorkbenchTheme.button("从侧栏读取配方 ID", () -> {
            var editor = project.getEditor();
            if (editor != null) editor.browseJeiRecipes(new RecipeEditor.JeiSelection(
                    RecipeOperation.REMOVE, id -> target.setText(id.toString(), true), null));
        }).setId("workbench_recipe_removal_jei");
        var inheritedId = RecipeEditorUi.label(Component.literal(replacing ? entry.getRecipeId().toString() : ""));
        var scope = RecipeEditorUi.label(Component.literal("重载后移除所有匹配的配方，不删除原文件"))
                .textStyle(style -> style.textWrap(TextWrap.WRAP));
        java.util.function.Consumer<RecipeRemovalMode> update = value -> {
            boolean byId = value == RecipeRemovalMode.ID;
            hint.setText(Component.literal(byId ? "原配方 ID" : "物品 ID 或 #标签"));
            readId.setDisplay(byId && !replacing && dev.recipecanvas.RecipeCanvasMod.isJeiLoaded());
            inheritedId.setDisplay(replacing && byId);
            target.setDisplay(!replacing || !byId);
            itemTarget.setDisplay(!byId);
            scope.setDisplay(!attached || !byId);
            status.setText(Component.empty());
        };
        var mode = RecipeEditorUi.selector(List.of(RecipeRemovalMode.values()), initial,
                value -> Component.literal(attached && !replacing && value == RecipeRemovalMode.ID ? "按 ID 删除（可留空）" : value.label()), update);
        mode.setId("workbench_recipe_removal_mode");
        target.setTextResponder(text -> {
            itemSlot.setItem(RecipeEditorUi.removalItem(text.strip()), false);
            status.setText(Component.empty());
        });
        update.accept(initial);
        dialog.addContent(RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(
                RecipeEditorUi.fieldGroup("匹配方式", mode), itemTarget, hint, inheritedId, target, readId, scope, status));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("确认", () -> {
            try {
                if (attached) {
                    entry.setRecipeRemoval(mode.getValue(), target.getText());
                    dialog.close();
                    refreshPropertiesView();
                    return;
                }
                var removal = new RecipeEntry().setRemoval(mode.getValue(), target.getText());
                if ((entry != null || !isSingleEntry()) && hasConflict(removal, entry)) {
                    throw new IllegalArgumentException("当前脚本已包含此配方 ID 或删除条件");
                }
                dialog.close();
                if (entry != null) {
                    entry.setRemoval(removal.getRemovalMode(), removal.removalTarget());
                    loadCanvas();
                } else addDraftEntry(removal);
            } catch (IllegalArgumentException invalid) {
                status.setText(Component.literal(invalid.getMessage()));
            }
        }).addClass("danger"));
        dialog.show(getModularUI());
    }

    public void addDraftEntry(RecipeEntry entry) {
        var editor = project.getEditor();
        if (editor != null && dev.recipecanvas.RecipeCanvasMod.isResearchType(entry.getType())) {
            editor.notifyStatus("请在研究工作区新建或复制研究", true);
            return;
        }
        if (isSingleEntry() || project.sourcePath != null && entry.getOperation() != RecipeOperation.REMOVE
                && (isReadingFiles() || editor != null && editor.needsDataFor(entry.getType()))) {
            if (editor != null) editor.createRecipeDraft(entry);
            return;
        }
        if (hasConflict(entry, null)) {
            if (editor != null)
                editor.notifyStatus("当前脚本已包含此配方 ID 或删除条件", true);
            return;
        }
        getRecipeFile().getEntries().add(entry);
        selectEntry(entry);
    }

    boolean editsScriptSource() {
        return project.sourcePath != null && project.sourcePath.getFileName().toString().endsWith(".js");
    }

    public RecipeImportResult importRecipe(ResourceLocation key) {
        var client=Minecraft.getInstance();
        if (client.level==null) return RecipeImportResult.failure(Component.literal("尚未进入世界"));
        var server=client.getSingleplayerServer();
        var lookup=server==null ? client.level.getRecipeManager() : server.getRecipeManager();
        var source=lookup.byKey(key);
        if (source.isEmpty()) return RecipeImportResult.failure(Component.literal("未加载配方 "+key));
        var result=RecipeImporter.importHolder(source.get(), client.level.registryAccess());
        if(result.successful()) result.entries().forEach(this::addImportedEntry);
        return result;
    }
    public void removeEntry(RecipeEntry row) {
        var rows=getRecipeFile().getEntries();
        int index=rows.indexOf(row);
        if (index<0) return;
        rows.remove(index);
        selectEntry(rows.isEmpty()?null:rows.get(Math.min(index,rows.size()-1)));
        refresh();
    }
    public void selectEntry(RecipeEntry row) {
        if(row!=null && dev.recipecanvas.RecipeCanvasMod.isResearchType(row.getType())) return;
        if (project.getEditor()!=null) project.captureUndo(); else saveCanvas();
        var before=selectedEntry;
        selectedEntry=row;
        project.noteSelection();
        if (row!=null) RecipeEditorTypes.get(row.getType()).ifPresent(type->selectedCategoryId=type.category());
        slotSelection=recipeSelection;
        fire(LOAD_CANVAS);
        if (isSingleEntry() || row!=null && !displayedEntries.contains(row)) refresh();
        else { updateEntrySelection(before); updateEntrySelection(row); }
        refreshPropertiesView();
    }
    public RecipeEditorType getSelectedRecipeType() {
        return selectedEntry==null?null:RecipeEditorTypes.get(selectedEntry.getType()).orElse(null);
    }
    public boolean isSingleEntry() { return project.isSingleEntry(); }
    private boolean recipeIdExists(ResourceLocation key) {
        return getRecipeFile().getEntries().stream().anyMatch(row->!row.hasIngredientFilter()&&row.getRecipeId().equals(key));
    }
    public void reorderSelectedCategoryEntries(List<RecipeEntry> order) {
        var rows=getRecipeFile().getEntries();
        var pending=new LinkedHashSet<>(order);
        if (pending.size()!=order.size() || !rows.containsAll(order)) return;
        var next=order.iterator();
        for(int n=0;n<rows.size();n++) if(pending.contains(rows.get(n))) rows.set(n,next.next());
        project.commitSlot();
        project.noteSelection();
    }
    private static boolean isEntryInCategory(RecipeEntry row,ResourceLocation id) {
        return RecipeEditorTypes.isInCategory(row.getType(),id);
    }
    boolean renameEntry(RecipeEntry entry, ResourceLocation id) {
        if (entry.getOperation() != RecipeOperation.ADD) return false;
        if (id.equals(entry.getRecipeId())) return true;
        if (recipeIdExists(id)) {
            var editor = project.getEditor();
            if (editor != null) editor.notifyStatus("配方 ID 已在当前文件使用：" + id, true);
            return false;
        }
        float scroll = entryScroller.verticalScroller.getValue();
        entry.setRecipeId(id).setImplicitId(false);
        refresh();
        pendingEntryScroll = scroll;
        return true;
    }

    void convertSmelting(RecipeEntry entry) {
        var editor = project.getEditor();
        if (editor != null) editor.convertSelectedSmelting(entry);
    }

    public void setSelectedRecipeType(RecipeEditorType type) {
        if (selectedEntry == null || selectedEntry.getType().equals(type.id())) {
            return;
        }
        saveCanvas();
        var source = selectedEntry.getData();
        var canvas = project.getWorkbenchView().getCanvas();
        RecipeBody converted = null;
        if (source instanceof ShapedCraftingRecipeData shaped && type.id().equals(RecipeEditorTypes.CRAFTING_SHAPELESS)) {
            if (shaped.getRemainders() != null && shaped.getRemainders().stream().anyMatch(rule -> !rule.isDefault())) {
                project.getEditor().notifyStatus("无序合成无法保留逐格返还规则，请先处理返还设置", true);
                selectRecipe();
                return;
            }
            var ingredients = new ArrayList<RecipeIngredient>();
            for (int slot = 0; slot < 9; slot++) {
                var ingredient = canvas.getVisualIngredient(slot);
                if (!ingredient.isEmpty()) ingredients.add(ingredient.copy());
            }
            converted = new ShapelessCraftingRecipeData().setIngredients(ingredients).setResult(shaped.getResult().copy())
                    .setGroup(shaped.getGroup()).setCategory(shaped.getCategory()).setShowNotification(shaped.getShowNotification());
        } else if (source instanceof ShapelessCraftingRecipeData shapeless && type.id().equals(RecipeEditorTypes.CRAFTING_SHAPED)) {
            var grid = ShapedGridHelper.saveGrid(canvas, 3, 3, 3);
            converted = new ShapedCraftingRecipeData().setPattern(grid.pattern()).setKey(grid.key()).setResult(shapeless.getResult().copy())
                    .setGroup(shapeless.getGroup()).setCategory(shapeless.getCategory()).setShowNotification(shapeless.getShowNotification());
        }
        if (converted == null) {
            try {
                var target = new RecipeEntry().setType(type.id());
                target.applyDefaultData();
                converted = target.getData();
            } catch (RuntimeException unavailable) {
                project.getEditor().notifyStatus("无法创建此类型，请从已有配方导入", true);
                return;
            }
        }
        selectedCategoryId = type.category();
        selectedEntry.setType(type.id()).setData(converted);
        loadCanvas();
        selectRecipe();
    }
    private boolean hasConflict(RecipeEntry candidate, @Nullable RecipeEntry current) {
        return getRecipeFile().getEntries().stream().anyMatch(other -> other != current
                && (candidate.hasIngredientFilter()
                    ? other.hasIngredientFilter() && candidate.getRemovalMode() == other.getRemovalMode()
                        && candidate.removalTarget().equals(other.removalTarget())
                    : !other.hasIngredientFilter() && candidate.getRecipeId().equals(other.getRecipeId())));
    }
    private UIElement createAddRow() {
        var add = WorkbenchTheme.button("＋ 新建配方", this::addEntry);
        add.setId("workbench_recipe_add").layout(layout -> layout.flex(1).minWidth(0).height(20));
        var options = WorkbenchTheme.button("▾", () -> {});
        options.setId("workbench_creation_options").layout(layout -> layout.width(22).height(20).paddingHorizontal(0));
        options.style(style -> style.tooltips(Component.literal("复制、替换与移除规则")));
        options.setOnClick(event -> project.getEditor().openCreationMenu(options, this::copyFromJei,
                () -> addEntry(Creation.REPLACE), () -> editRemoval(null)));
        return RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(1)).addChildren(add, options);
    }
    public void importJeiRecipe(ResourceLocation id) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var server = minecraft.getSingleplayerServer();
        var holder = server == null ? null : server.getRecipeManager().byKey(id).orElse(null);
        if (holder == null && level != null) holder = level.getRecipeManager().byKey(id).orElse(null);
        if (holder == null) {
            Dialog.showNotification("找不到可导入的原生配方：" + id, 5).show(getModularUI());
            return;
        }
        importSelectedRecipe(holder);
    }

    private void importSelectedRecipe(net.minecraft.world.item.crafting.RecipeHolder<?> holder) {
        var derived = RecipeImporter.derivedSource(holder);
        if (derived != null) {
            showDerivedSources(holder, derived);
            return;
        }
        var imported = RecipeImporter.importHolder(holder, Minecraft.getInstance().level.registryAccess());
        if (!imported.successful() || imported.entry() == null) {
            try {
                recordUnsupportedImport(holder.id().toString(), RecipeImporter.recipeTypeName(holder));
                Dialog.showNotification("该配方暂不支持导入：" + imported.message().getString(), 5).show(getModularUI());
            } catch (java.io.IOException error) {
                Dialog.showNotification("配方不受支持；兼容备忘写入失败：" + error.getMessage(), 5).show(getModularUI());
            }
            return;
        }
        var existing = getRecipeFile().getEntries().stream()
                .filter(entry -> !entry.hasIngredientFilter() && holder.id().equals(entry.getRecipeId())).findFirst().orElse(null);
        if (existing == null) addImportedEntry(imported.entry());
        else if (existing.getOperation() == RecipeOperation.REPLACE) selectEntry(existing);
        else Dialog.showNotification("当前脚本已有此 ID 的其他操作：" + holder.id(), 5).show(getModularUI());
    }

    private void showDerivedSources(net.minecraft.world.item.crafting.RecipeHolder<?> holder, String summary) {
        var dialog = dev.recipecanvas.client.WorkbenchDialogs.list("展示来源");
        var content = RecipeEditorUi.column().layout(layout -> layout.width(256).maxWidthPercent(100).gapAll(3));
        content.addChild(RecipeEditorUi.label(Component.literal(summary)).textStyle(style -> style.textWrap(TextWrap.WRAP)));
        var type = net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        if (ResourceLocation.parse("jearchaeology:brush").equals(type)) {
            for (var table : archaeologyTables(holder.id())) content.addChild(RecipeEditorUi.label(Component.literal("战利品表：" + table)));
        } else if (ResourceLocation.parse("almostunified:client_recipe_tracker").equals(type)) {
            var minecraft = Minecraft.getInstance();
            var document = RecipeImporter.encodeHolder(holder, minecraft.level.registryAccess());
            var registry = minecraft.level.getRecipeManager();
            var matches = new ScrollerView();
            matches.layout(layout -> layout.widthPercent(100).height(120));
            matches.horizontalScroller.setDisplay(false);
            var links = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(2));
            for (var entry : document.getAsJsonArray("recipes")) {
                var fields = entry.getAsString().split("\\$", 2);
                if (fields.length != 2) continue;
                var id = ResourceLocation.tryBuild(document.get("namespace").getAsString(), fields[1]);
                if (id == null) continue;
                if (registry.byKey(id).isPresent()) links.addChild(dev.recipecanvas.client.WorkbenchTheme.button(id.toString(), () -> {
                    dialog.close();
                    var editor = project.getEditor();
                    if (editor != null) editor.importJeiRecipe(id, false);
                }));
                else links.addChild(RecipeEditorUi.label(Component.literal(id + "（未生效）")));
            }
            matches.addScrollViewChild(links);
            content.addChild(matches);
        }
        dialog.addContent(content);
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("关闭", dialog::close));
        dialog.show(getModularUI());
    }

    private static List<ResourceLocation> archaeologyTables(ResourceLocation id) {
        try {
            var compat = Class.forName("cy.jdkdigital.jearchaeology.compat.CompatHandler");
            if (!(compat.getMethod("getTables").invoke(null) instanceof Map<?, ?> tables)) return List.of();
            var path = id.getPath();
            return tables.entrySet().stream().filter(entry -> entry.getValue() instanceof com.mojang.datafixers.util.Pair<?, ?> pair
                            && pair.getFirst() instanceof String name && (path.equals(name) || path.startsWith(name + "_")))
                    .map(Map.Entry::getKey).filter(key -> key instanceof net.minecraft.resources.ResourceKey<?>)
                    .map(key -> ((net.minecraft.resources.ResourceKey<?>) key).location()).distinct().sorted().toList();
        } catch (ReflectiveOperationException error) {
            dev.recipecanvas.recipe.RecipeRuntime.LOGGER.debug("Unable to resolve JE Archaeology loot source {}", id, error);
            return List.of();
        }
    }

    private void addImportedEntry(RecipeEntry entry) {
        entry.setOperation(RecipeOperation.REPLACE);
        if (project.sourcePath != null && project.getEditor().needsDataFor(entry.getType())) {
            project.getEditor().createRecipeDraft(entry);
            return;
        }
        var entries = getRecipeFile().getEntries();
        int index = selectedEntry == null ? entries.size() : entries.indexOf(selectedEntry) + 1;
        if (index < 0 || index > entries.size()) index = entries.size();
        entries.add(index, entry);
        selectEntry(entry);
    }

    public static void recordUnsupportedImport(String id, String type) throws java.io.IOException {
        Path todo = Minecraft.getInstance().gameDirectory.toPath().resolve("config/recipe_canvas/recipe-import-compatibility-todo.txt");
        Files.createDirectories(todo.getParent());
        String entry = id + " | " + type + System.lineSeparator();
        String current = Files.exists(todo) ? Files.readString(todo, StandardCharsets.UTF_8) : "";
        if (!current.contains(entry)) Files.writeString(todo, entry, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }


    private void refresh() {
        refreshWorkstationSearch();
        var editor = project.getEditor();
        if (editor == null || entryScroller == null) return;
        float scroll = entryScroller.verticalScroller.getValue();
        entryHeader.clearAllChildren();
        if (project.usesIndexedList()) {
            editor.createIndexedRecipeDirectory(entryHeader, indexedEntries, project.sourcePath);
        } else {
            var query = RecipeEditorUi.textField(editor.recipeSearch(), ignored -> {});
            query.setId("workbench_recipe_current_search");
            query.textFieldStyle(style -> style.placeholder(Component.literal("搜索配方")));
            query.setTextResponder(text -> { editor.setRecipeSearch(text); renderCurrentEntries(); });
            entryHeader.addChild(query);
        }
        renderCurrentEntries();
        pendingEntryScroll = scroll;
    }

    private void renderCurrentEntries() {
        entryList.clearAllChildren();
        entryButtons.clear();
        if (isSingleEntry()) {
            displayedEntries = List.of();
            entryList.addChild(indexedEntries);
            return;
        }
        var editor = project.getEditor();
        var workstation = editor.getRecipeCatalogWorkstation();
        String query = editor.recipeSearch();
        var visibleEntries = getRecipeFile().getEntries().stream().filter(entry -> {
            if (dev.recipecanvas.RecipeCanvasMod.isResearchType(entry.getType())) return false;
            boolean removal = entry.getOperation() == RecipeOperation.REMOVE;
            if (workstation != null && (removal || !isEntryInCategory(entry, workstation))) return false;
            return query.isBlank() || dev.recipecanvas.client.WorkbenchSearch.matchesQuery(entryName(entry).getString() + " "
                    + entry.getRecipeId() + " " + entry.removalTarget() + " " + RecipeEditorTypes.displayName(entry.getType()).getString(), query);
        }).toList();
        displayedEntries = visibleEntries;
        if (visibleEntries.isEmpty()) {
            if (project.usesIndexedList()) entryList.addChild(indexedEntries);
            else showEmptyRecipeEntries();
            return;
        }
        var draggableEntries = RecipeEditorUi.column().layout(box->box.widthPercent(100).gapAll(3));
        int visibleIndex=0;
        for (RecipeEntry entry:visibleEntries) {
            var button = createEntryButton(entry, visibleIndex++);
            var icon = button.getChildren().getFirst().setId("workbench_draft_recipe_icon");
            var row = RecipeEditorUi.recipeRowActions(editor, button, entry.getOperation(), entry.getOperation() == RecipeOperation.REMOVE
                    ? null : () -> duplicateEntry(entry), () -> editor.deleteSavedRecipe(entry));
            icon.style(style -> style.tooltips(Component.translatable("recipe_canvas.editor.drag_reorder")));
            row.addEventListener(UIEvents.DRAG_PERFORM, event -> {
                if (!(event.dragHandler.draggingObject instanceof RecipeEntry dragged) || dragged == entry) return;
                var reordered = new ArrayList<>(visibleEntries);
                int target = reordered.indexOf(entry);
                if (!reordered.remove(dragged)) return;
                reordered.add(target, dragged);
                reorderSelectedCategoryEntries(reordered);
                refresh();
            }, true);
            draggableEntries.addChild(row);
        }
        entryList.addChild(draggableEntries);
        if (project.usesIndexedList()) entryList.addChild(indexedEntries);
    }

    private void showEmptyRecipeEntries() {
        entryList.addChild(RecipeEditorUi.label(Component.literal("暂无配方"))
                .textStyle(style -> style.textColor(WorkbenchTheme.MUTED)));
    }
    private Button createEntryButton(RecipeEntry entry, int index) {
        var result = entryResult(entry);
        boolean removal = entry.getOperation() == RecipeOperation.REMOVE;
        var icon = removal ? RecipeEditorUi.removalIcon(entry) : RecipeEditorUi.productIcon(result, project.getSourceProduct());
        var button = RecipeEditorUi.recipeRow(entryName(entry, result), icon,
                removal ? null : entry.getType(), removal ? Component.literal(entry.getRemovalMode() == RecipeRemovalMode.ID ? "按配方 ID 删除" : entry.getRemovalMode().label() + " · " + entry.removalTarget())
                        : entryLabel(entry, index), () -> selectEntry(entry));
        var handle = button.getChildren().getFirst();
        handle.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            if (event.button != 0) return;
            handle.startDrag(entry, icon == null ? com.lowdragmc.lowdraglib2.gui.texture.Icons.FILE : icon);
            event.stopPropagation();
        });
        handle.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, event -> {
            var scroller = entryScroller.verticalScroller;
            float y = event.y - entryScroller.getPositionY();
            if (y < 14) scroller.setValue(Math.max(scroller.getMinValue(), scroller.getValue() - 6));
            else if (y > entryScroller.getSizeHeight() - 14)
                scroller.setValue(Math.min(scroller.getMaxValue(), scroller.getValue() + 6));
        });
        button.setId("workbench_draft_recipe_entry");
        entryButtons.put(entry, button);
        setEntrySelected(button, entry == selectedEntry);
        return button;
    }

    private void updateEntrySelection(RecipeEntry entry) {
        var button = entryButtons.get(entry);
        if (button == null) return;
        setEntrySelected(button, entry == selectedEntry);
        button.getParent().getChildren().stream().filter(child -> "workbench_recipe_more".equals(child.getId()))
                .forEach(child -> child.setDisplay(entry == selectedEntry));
    }

    private void setEntrySelected(Button button, boolean selected) {
        if (selected) button.addClass("selected");
        else button.removeClass("selected");
    }
    static Component entryLabel(RecipeEntry entry,int position) {
        return Component.literal(entry.displayId()).append(" · ").append(RecipeEditorTypes.displayName(entry.getType()));
    }
}
