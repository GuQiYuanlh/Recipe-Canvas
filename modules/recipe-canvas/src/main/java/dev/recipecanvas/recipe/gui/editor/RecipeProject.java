package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import com.lowdragmc.lowdraglib2.editor.resource.Resources;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeFile;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.WorkBenchView;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.util.*;
import com.lowdragmc.lowdraglib2.Platform;

public final class RecipeProject implements IProject {
    private final Resources resources=Resources.of();
    private RecipeEditor editor;
    private NavigationView navigationView;
    private WorkBenchView workbenchView;
    private RecipeFile recipeFile=new RecipeFile();
    public Resources getResources() { return resources; }
    public RecipeFile getRecipeFile() { return recipeFile; }
    public void setRecipeFile(RecipeFile value) { recipeFile=Objects.requireNonNull(value); }
    public NavigationView getNavigationView() { return navigationView; }
    public WorkBenchView getWorkbenchView() { return workbenchView; }
    public RecipeEditor getEditor() { return editor; }
    @Override public ProjectType getProjectType() { return RecipeProjectType.TYPE; }
    @Override public void initNewProject() { setRecipeFile(new RecipeFile()); }
    public void saveCurrentVisualState() { if (workbenchView!=null) navigationView.saveCanvas(); }
    public java.nio.file.Path sourcePath;
    public String sourceHash = "missing";
    private CompoundTag savedState;
    private long serializations;
    private long serializationNanos;
    private final RecipeEditHistory history = new RecipeEditHistory(() ->
            editState(serializeRuntimeFile(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry())));
    private final java.util.Map<RecipeEntry, String> savedEntryKeys = new java.util.IdentityHashMap<>();
    private final java.util.Map<String, RecipeEntry> savedEntries = new java.util.LinkedHashMap<>();
    java.util.Set<String> savedImplicitIds = java.util.Set.of();
    String indexedEntry;
    int sourceEntryIndex = -1;
    boolean appendOnly;
    ResourceLocation builtInResearchOverride;
    @Getter String sourceProduct="";
    public void refreshViews() {
        refreshViews(recipeFile.getEntries().isEmpty() ? null : recipeFile.getEntries().getFirst());
    }

    private void refreshViews(RecipeEntry entry) {
        if (editor == null) return;
        var owner = editor;
        boolean all = navigationView.isReadingFiles();
        float entries = navigationView.entryScroll(), directory = navigationView.directoryScroll();
        detach();
        attach(owner);
        navigationView.showReadingFiles(all);
        if (entry != null) navigationView.selectEntry(entry);
        navigationView.restoreEntryScroll(entries);
        navigationView.restoreDirectoryScroll(directory);
        navigationView.refreshEntries();
    }

    public boolean isSingleEntry() { return indexedEntry != null; }
    public boolean usesIndexedList() { return sourcePath != null && (isSingleEntry() || appendOnly); }
    boolean isDataSource() { return RecipeProjectType.isDataSource(sourcePath); }

    void rememberSavedState(HolderLookup.Provider provider) {
        savedState = serializeRuntimeFile(provider);
        savedImplicitIds = implicitIds();
        savedEntryKeys.clear(); savedEntries.clear();
        for (var entry : recipeFile.getEntries()) {
            String key = entryKey(entry);
            savedEntryKeys.put(entry, key);
            savedEntries.put(key, entry.copy());
        }
        history.reset(editState(savedState));
    }

    RecipeEntry savedSourceEntry() { return savedEntries.values().iterator().next(); }

    void takePreviewEdit(int index, RecipeEntry edited) {
        var old = recipeFile.getEntries().remove(index);
        var key = savedEntryKeys.remove(old);
        if (edited != null) {
            recipeFile.getEntries().add(index, edited);
            savedEntryKeys.put(edited, key);
        }
        history.select(index);
        captureUndo();
    }

    private RecipeEditHistory.Snapshot editState(CompoundTag data) {
        var entries = recipeFile.getEntries();
        var keys = entries.stream().map(savedEntryKeys::get).toList();
        return new RecipeEditHistory.Snapshot(data, keys, navigationView == null ? -1 : entries.indexOf(navigationView.getSelectedEntry()));
    }

    void input(Object group) { history.input(group, System.nanoTime()); }
    void finishInput() { history.finish(); }
    void observeInput() { history.observe(); }
    public void captureUndo() { history.capture(); }
    long revision() { return history.revision(); }
    public record Metrics(long revision, long serializations, long serializationNanos, int undoDepth) {}
    public Metrics metrics() { return new Metrics(revision(), serializations, serializationNanos, history.size()); }

    boolean dirty(boolean refresh) {
        if (sourcePath == null) return !recipeFile.getEntries().isEmpty()
                || !recipeFile.getRecipeNamespace().equals(dev.recipecanvas.files.RecipeScriptDocument.DEFAULT_NAMESPACE);
        var current = refresh || history.current() == null
                ? serializeRuntimeFile(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry()) : history.current().data();
        return !current.equals(savedState) || !savedImplicitIds.equals(implicitIds());
    }

    boolean canUndoEdit() { return history.size() > 0; }

    boolean undoLastEdit() {
        var state = history.undo();
        if (state == null) return false;
        // Detach the old canvas before rebuilding so it cannot save back into a restored entry.
        deserializeProject(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry(), state.data());
        var entries = recipeFile.getEntries();
        savedEntryKeys.clear();
        for (int i = 0; i < entries.size(); i++) {
            var key = state.savedKeys().get(i);
            if (key != null) savedEntryKeys.put(entries.get(i), key);
        }
        refreshViews(state.selection() >= 0 && state.selection() < entries.size() ? entries.get(state.selection()) : null);
        return true;
    }

    private static String entryKey(RecipeEntry entry) {
        return entry.hasIngredientFilter() ? entry.getRemovalMode().label() + " · " + entry.removalTarget() : entry.getRecipeId().toString();
    }

    java.util.Map<String, String> originalEntryIds() {
        var result = new java.util.LinkedHashMap<String, String>();
        for (var entry : recipeFile.getEntries()) {
            String original = savedEntryKeys.get(entry);
            if (original != null) result.put(entryKey(entry), original);
        }
        return result;
    }

    java.util.Set<String> implicitIds() {
        return recipeFile.getEntries().stream().filter(RecipeEntry::isImplicitId)
                .map(entry -> entry.getRecipeId().toString()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public ItemStack visibleResult() {
        var canvas = workbenchView == null ? null : workbenchView.getCanvas();
        if (canvas != null) {
            for (var output : canvas.visualOutputSlots) {
                if (output != null && !output.getValue().isEmpty()) return output.getValue();
            }
        }
        return ItemStack.EMPTY;
    }

    public void showWorkbench() {
        if (editor != null) editor.selectSection("配方");
    }

    public dev.recipecanvas.recipe.runtime.importer.RecipeImportResult importRecipe(ResourceLocation id) {
        for (var entry : recipeFile.getEntries()) if (entry.getRecipeId().equals(id)) {
            navigationView.selectEntry(entry);
            return dev.recipecanvas.recipe.runtime.importer.RecipeImportResult.success(entry, Component.literal("已选择现有草稿"));
        }
        return navigationView.importRecipe(id);
    }

    void selectEntry(RecipeEntry target) {
        if (navigationView!=null && recipeFile.getEntries().contains(target)) navigationView.selectEntry(target);
    }
    public void noteSelection() {
        if (navigationView != null) history.select(recipeFile.getEntries().indexOf(navigationView.getSelectedEntry()));
    }
    public void commitSlot() { history.slot(); }
    @Override public CompoundTag serializeProject(HolderLookup.Provider lookup) { return serializeRuntimeFile(lookup); }
    public CompoundTag serializeRuntimeFile(HolderLookup.Provider lookup) {
        long since=System.nanoTime();
        try {
            saveCurrentVisualState();
            return getRecipeFile().serializeNBT(lookup);
        } finally {
            serializationNanos+=System.nanoTime()-since;
            serializations++;
        }
    }
    @Override public void deserializeProject(HolderLookup.Provider lookup,CompoundTag state) {
        RecipeFile candidate=new RecipeFile();
        candidate.deserializeNBT(lookup,state);
        setRecipeFile(candidate);
    }
    public void attach(RecipeEditor session) {
        editor=Objects.requireNonNull(session);
        var sidebar = new NavigationView(this);
        navigationView=sidebar;
        workbenchView=new WorkBenchView(sidebar);
        if (isSingleEntry() && !recipeFile.getEntries().isEmpty()) sidebar.selectEntry(recipeFile.getEntries().getFirst());
        session.refreshSidebarViews();
        if (history.current() == null) captureUndo();
    }
    public void detach() {
        if (editor==null) return;
        editor=null;
        var left=navigationView;
        var main=workbenchView;
        navigationView=null; workbenchView=null;
        if (left!=null) left.removeSelf();
        if (main!=null) main.removeSelf();
    }
}
