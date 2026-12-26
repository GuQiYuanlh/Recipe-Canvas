package dev.recipecanvas.recipe.gui.editor;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import dev.recipecanvas.recipe.runtime.RecipeAssetPaths;
import dev.recipecanvas.files.FileTransactions;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.files.RecipeSource;
import dev.recipecanvas.kubejs.WorkbenchReload;
import dev.recipecanvas.project.RecipeNumbers;
import net.minecraft.resources.ResourceLocation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;

public class RecipeProjectType extends ProjectType {
    public static final RecipeProjectType TYPE = new RecipeProjectType();

    private RecipeProjectType() {
        super(Icons.FILE, "recipe_canvas.script", ".js", RecipeProject::new);
    }

    @Override
    public File getRootSavePath(IProject project, File projectRoot) {
        var directory = RecipeAssetPaths.recipeDirectory().toAbsolutePath().normalize().toFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("无法创建 KubeJS 配方目录：" + directory);
        return directory;
    }

    @Override
    public RecipeProject loadProjectFromFile(File file) throws IOException {
        byte[] source = RecipeDocuments.store().read(RecipeDocuments.relative(file.toPath()));
        if (source == null) throw new IOException("配方脚本已不存在");
        var project = new RecipeProject();
        try {
            project.setRecipeFile(RecipeDocuments.decode(source, Platform.getFrozenRegistry()));
        } catch (RuntimeException unsupported) {
            RecipeSource.parse(java.nio.file.Path.of(RecipeDocuments.relative(file.toPath())), RecipeDocuments.sourceText(source));
            project.appendOnly = true;
        }
        bindSource(project, file, source);
        return project;
    }

    RecipeProject loadIndexedEntry(File file, String id) throws IOException {
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var source = RecipeSource.read(game, game.relativize(file.toPath().toAbsolutePath().normalize()));
        int match = -1;
        for (int index = 0; index < source.entries().size(); index++) {
            var entry = source.entries().get(index);
            if (!entry.definesRecipe(id)) continue;
            if (match >= 0) throw new IOException("配方无法唯一定位：" + id);
            match = index;
        }
        if (match < 0) throw new IOException("找不到配方：" + id);
        return loadSource(source, match);
    }

    RecipeProject loadSource(RecipeSource source, int index) throws IOException {
        return loadSource(source, index, RecipeDocuments.decodeSource(source, index, Platform.getFrozenRegistry()).getEntries().getFirst());
    }

    RecipeProject loadSource(RecipeSource source, int index, dev.recipecanvas.recipe.data.RecipeEntry decoded) {
        var project = new RecipeProject();
        var entry = source.entries().get(index);
        project.setRecipeFile(new dev.recipecanvas.recipe.data.RecipeFile().setRecipeNamespace(decoded.getRecipeId().getNamespace())
                .setEntries(new java.util.ArrayList<>(java.util.List.of(decoded))));
        project.indexedEntry = decoded.hasIngredientFilter() ? decoded.getRemovalMode().label() + " · " + decoded.removalTarget()
                : decoded.getRecipeId().toString();
        project.sourceEntryIndex = index;
        project.sourceProduct = entry.product();
        bindSource(project, FMLPaths.GAMEDIR.get().resolve(source.path()).toFile(), source.text().getBytes(StandardCharsets.UTF_8));
        return project;
    }

    RecipeProject reloadSource(RecipeProject project) throws IOException {
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var source = RecipeSource.read(game, game.relativize(project.sourcePath));
        var entries = source.entries();
        int index = project.sourceEntryIndex;
        if (index >= entries.size()) throw new IOException("原配方位置已变化，请从目录重新打开");
        if (!source.hash().equals(project.sourceHash) && project.savedSourceEntry().isImplicitId())
            throw new IOException("隐式 ID 不能按旧位置重新定位，请从刷新后的目录重新打开");
        var replacement = loadSource(source, index);
        if (!java.util.Objects.equals(replacement.indexedEntry, project.indexedEntry)) {
            throw new IOException("原配方 ID 已变化，请从目录重新打开");
        }
        return replacement;
    }

    private static void bindSource(RecipeProject project, File file, byte[] source) {
        project.sourcePath = file.toPath().toAbsolutePath().normalize();
        project.sourceHash = FileTransactions.digest(source);
        project.rememberSavedState(Platform.getFrozenRegistry());
    }

    static boolean isDataSource(Path file) {
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        return file != null && file.startsWith(game) && RecipeSource.dataRecipe(game.relativize(file));
    }

    static List<Path> worldDataRoots(Path game, MinecraftServer server) {
        return RecipeSource.activeDataRoots(game, server);
    }

    private static void requireDataPackActive(Path relative, List<Path> worldData) throws IOException {
        if (RecipeSource.dataRecipe(relative) && !relative.startsWith(RecipeSource.DATA)
                && worldData.stream().noneMatch(relative::startsWith))
            throw new IOException("配方所属数据包已停用或不在当前世界");
    }

    static boolean mayWriteScripts() {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        return minecraft.getSingleplayerServer() != null && minecraft.player != null && minecraft.player.hasPermissions(2);
    }

    static JsonObject draft(RecipeProject project) {
        project.saveCurrentVisualState();
        return RecipeDocuments.toDocument(project.getRecipeFile(), Platform.getFrozenRegistry());
    }

    static RecipeDocuments.Prepared prepare(RecipeProject project, JsonObject draft) throws IOException {
        if (project.sourceEntryIndex >= 0) {
            if (project.getRecipeFile().getEntries().isEmpty() && !project.dirty(false))
                throw new IOException("此定义已删除，请从目录重新选择配方");
            var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            var worldData = worldDataRoots(game, minecraft.getSingleplayerServer());
            var relative = game.relativize(project.sourcePath);
            requireDataPackActive(relative, worldData);
            var source = RecipeSource.read(game, relative);
            if (!source.hash().equals(project.sourceHash)) throw new IOException("源文件已变化，请重新打开");
            var prepared = RecipeDocuments.prepareSource(source, project.sourceEntryIndex, draft, Platform.getFrozenRegistry());
            var server = minecraft.getSingleplayerServer();
            RecipeDocuments.checkSourceRename(game, worldData, source.path(), project.sourceEntryIndex, prepared,
                    id -> server != null && server.getRecipeManager().byKey(id).isPresent());
            return prepared;
        }
        byte[] original = project.sourcePath == null ? null : RecipeDocuments.store().read(RecipeDocuments.relative(project.sourcePath));
        if (!FileTransactions.digest(original).equals(project.sourceHash))
            throw new IOException("源文件已变化，请重新打开");
        if (project.appendOnly) return RecipeDocuments.prepareAppend(java.nio.file.Path.of(RecipeDocuments.relative(project.sourcePath)),
                original, draft, project.implicitIds(), Platform.getFrozenRegistry());
        return RecipeDocuments.prepare(original, draft, Platform.getFrozenRegistry(), project.originalEntryIds());
    }

    private record Context(RecipeProject owner, long revision, Path source, String hash, int index,
                           MinecraftServer server, long reload, List<Path> worldRoots) {
        static Context capture(RecipeProject project) {
            var server = net.minecraft.client.Minecraft.getInstance().getSingleplayerServer();
            var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
            return new Context(project, project.revision(), project.sourcePath, project.sourceHash, project.sourceEntryIndex,
                    server, WorkbenchReload.version(), worldDataRoots(game, server));
        }
    }

    record SavePlan(Path target, String expected, RecipeDocuments.Prepared content, boolean appended,
                    RecipeDocuments.RecipeChangeSet changes, RecipeDocuments.RecipeValidationResult validation,
                    Context context, JsonObject draft, List<String> warnings) {
        public JsonObject draft() { return draft.deepCopy(); }
        boolean direct() {
            return dev.recipecanvas.files.WorkbenchSavePolicy.direct(changes.fileCount(), !warnings.isEmpty(), !validation.confirmations().isEmpty());
        }
        JsonObject preview() {
            var result = changes.preview();
            var messages = new com.google.gson.JsonArray();
            warnings.forEach(messages::add);
            if (!messages.isEmpty()) result.add("warnings", messages);
            return result;
        }
    }

    enum SaveResult { NO_CHANGE, COMMITTED }

    static final class RefreshFailure extends IOException {
        RefreshFailure(Path target, Exception cause) {
            super("文件已保存，工作台刷新失败，请重新打开 " + target + "：" + cause.getMessage(), cause);
        }
    }

    record Conversion(Context context, RecipeDocuments.ConversionPreview expressions) {}

    private static RecipeSource conversionSource(RecipeProject project) throws IOException {
        if (!project.isSingleEntry() || project.isDataSource() || project.sourceEntryIndex < 0
                || project.getRecipeFile().getEntries().size() != 1)
            throw new IOException("请先从目录单独打开静态 KubeJS 简写配方");
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var source = RecipeSource.read(game, game.relativize(project.sourcePath));
        if (!source.hash().equals(project.sourceHash)) throw new IOException("源文件已变化，请重新打开");
        return source;
    }

    static Conversion previewCustom(RecipeProject project) throws IOException {
        var context = freeze(project);
        var source = conversionSource(project);
        var provider = Platform.getFrozenRegistry();
        var draft = RecipeDocuments.toDocument(project.getRecipeFile(), provider);
        return new Conversion(context, RecipeDocuments.previewCustomEdit(source, context.index(), draft, context.server(), provider));
    }

    static SaveResult confirmCustom(RecipeProject project, Conversion confirmed) throws IOException {
        var context = freeze(project);
        if (!context.equals(confirmed.context())) throw new IOException("草稿或环境已变化，请重新预览转换");
        var source = conversionSource(project);
        var provider = Platform.getFrozenRegistry();
        var draft = RecipeDocuments.toDocument(project.getRecipeFile(), provider);
        var prepared = RecipeDocuments.confirmCustomEdit(source, context.index(), draft, confirmed.expressions(), context.server(), provider);
        return save(project, planned(project, context.source(), context.hash(), prepared, false, draft, context));
    }

    record Recovery(Context context, FileTransactions.RecoveryPlan plan) {}

    static Recovery previewRecovery(RecipeProject project, String id) throws IOException {
        var context = freeze(project);
        if (project.dirty(false)) throw new IOException("请先处理当前配方草稿");
        var plan = RecipeDocuments.store().previewRecovery(id);
        for (String name : plan.current().keySet()) {
            var path = Path.of(name);
            if (RecipeSource.dataRecipe(path)) requireDataPackActive(path, context.worldRoots());
            else if (!(path.startsWith(RecipeSource.SCRIPTS) && name.endsWith(".js"))
                    && !(path.startsWith("kubejs/startup_scripts") && name.endsWith(".js"))
                    && !name.equals(dev.recipecanvas.mmcr.design.MmcrRecipeInformation.PATH)
                    && !(path.startsWith("kubejs/assets") && name.endsWith(".json"))
                    && !name.equals(dev.recipecanvas.mmcr.design.MmcrSourceFiles.POOL_METADATA))
                throw new IOException("无法在当前工作台恢复：" + name);
        }
        return new Recovery(context, plan);
    }

    static void applyRecovery(RecipeProject project, Recovery recovery) throws IOException {
        var context = freeze(project);
        if (!context.equals(recovery.context()) || project.dirty(false)) throw new IOException("草稿或环境已变化，请重新预览");
        synchronized (FileTransactions.class) {
            WorkbenchReload.requireIdle();
            if (!context.equals(Context.capture(project))) throw new IOException("游戏环境已变化，请重新预览");
            var plan = recovery.plan();
            var transaction = RecipeDocuments.store().applyRecovery(plan);
            var changed = plan.transaction().changes().stream()
                    .filter(change -> !plan.current().get(change.path()).equals(change.before()))
                    .map(FileTransactions.Change::path).toList();
            if (!changed.isEmpty()) dev.recipecanvas.files.WorkbenchRuntimeStatus.savedSources("历史恢复", transaction, changed, false);
        }
        if (project.getEditor() != null) project.getEditor().startRecipeScan(false);
    }

    record MovePlan(RecipeDocuments.Move move, RecipeDocuments.Prepared prepared, JsonObject draft, Context context) {
        MovePlan { draft = draft.deepCopy(); }
        public JsonObject draft() { return draft.deepCopy(); }
    }

    static MovePlan planMove(RecipeProject project, String id, Path target) throws IOException {
        var context = freeze(project);
        var draft = RecipeDocuments.toDocument(project.getRecipeFile(), Platform.getFrozenRegistry());
        var prepared = prepare(project, draft);
        var move = RecipeDocuments.prepareMove(project.sourcePath, target, id, prepared);
        return new MovePlan(move, prepared, draft, context);
    }

    static void saveMove(RecipeProject project, MovePlan plan) throws IOException {
        var context = freeze(project);
        if (!context.equals(plan.context()) || !RecipeNumbers.same(plan.draft(), RecipeDocuments.toDocument(project.getRecipeFile(), Platform.getFrozenRegistry())))
            throw new IOException("草稿、来源或游戏环境已变化，请重新预览");
        synchronized (FileTransactions.class) {
            if (!context.equals(Context.capture(project))) throw new IOException("游戏环境已变化，请重新预览");
            RecipeDocuments.saveMove(plan.move());
        }
    }

    private static SavePlan planned(RecipeProject project, Path target, String expected, RecipeDocuments.Prepared content,
                                    boolean appended, JsonObject draft, Context context) throws IOException {
        var relative = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize().relativize(target);
        boolean sourceEntry = project.sourceEntryIndex >= 0;
        if (!sourceEntry && !RecipeSource.dataRecipe(relative))
            RecipeDocuments.checkNewScriptIds(FMLPaths.GAMEDIR.get(), context.worldRoots(), content,
                    id -> context.server().getRecipeManager().byKey(id).isPresent());
        var changes = content.changes(relative, sourceEntry);
        var entries = project.getRecipeFile().getEntries();
        var validation = content.validatePlan(changes, draft, sourceEntry, appended, !project.savedImplicitIds.isEmpty(),
                entries.stream().anyMatch(dev.recipecanvas.recipe.data.RecipeEntry::isRaw));
        var warnings = changes.empty() ? List.<String>of() : warnings(project, content, context);
        return new SavePlan(target, expected, content, appended, changes, validation, context, draft.deepCopy(), warnings);
    }

    private static List<String> warnings(RecipeProject project, RecipeDocuments.Prepared content, Context context) throws IOException {
        boolean research = dev.recipecanvas.RecipeCanvasMod.isResearchLoaded();
        var removed = dev.recipecanvas.files.RecipeReferences.removed(content);
        if (!research && removed.isEmpty()) return List.of();
        var warnings = new java.util.ArrayList<String>();
        var editor = project.getEditor();
        var previous = new java.util.HashMap<Path, RecipeSource>();
        if (editor != null && editor.recipeCatalogReady && editor.recipeScanError == null)
            editor.recipeSources.forEach(source -> previous.put(source.path(), source));
        var sources = removed.isEmpty() ? null : RecipeSource.scan(FMLPaths.GAMEDIR.get(), context.worldRoots(), previous);
        if (sources != null) warnings.addAll(dev.recipecanvas.files.RecipeReferences.inspect(sources, removed, research));
        if (research) warnings.addAll(RecipeResearchChecks.inspect(project, content, context.server(), context.worldRoots(), sources));
        return List.copyOf(warnings);
    }

    private static Context freeze(RecipeProject project) throws IOException {
        if (!mayWriteScripts()) throw new IOException("文件写入仅限有权限的本地单人世界");
        project.captureUndo();
        synchronized (FileTransactions.class) {
            WorkbenchReload.requireIdle();
            return Context.capture(project);
        }
    }

    static SavePlan plan(RecipeProject project, File file, boolean append) throws IOException {
        var context = freeze(project);
        var draft = RecipeDocuments.toDocument(project.getRecipeFile(), Platform.getFrozenRegistry());
        var server = context.server();
        var target = file.toPath().toAbsolutePath().normalize();
        if (target.equals(project.sourcePath)) {
            var prepared = prepare(project, draft);
            if (!project.isDataSource()) RecipeDocuments.validateScriptChanges(prepared, server, Platform.getFrozenRegistry());
            return planned(project, target, project.sourceHash, prepared, project.appendOnly, draft, context);
        }
        if (project.isSingleEntry()) throw new IOException("来源配方应保存回原定义");
        if (isDataSource(target)) {
            if (!project.implicitIds().isEmpty()) throw new IOException("隐式 ID 不能直接转为数据包定义");
            var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
            var relative = game.relativize(target);
            requireDataPackActive(relative, worldDataRoots(game, server));
            var prepared = RecipeDocuments.prepareNewData(relative, draft, Platform.getFrozenRegistry());
            requireNewDataTarget(relative, draft, server);
            return planned(project, target, "missing", prepared, false, draft, context);
        }
        String relative = RecipeDocuments.relative(target);
        var original = RecipeDocuments.store().read(relative);
        if (append && original == null) throw new IOException("目标脚本已不存在，请重新选择");
        if (!append && original != null) throw new IOException("文件已存在，请另选新文件名");
        var registry = Platform.getFrozenRegistry();
        var prepared = append ? RecipeDocuments.prepareAppend(java.nio.file.Path.of(relative), original, draft, project.implicitIds(), registry)
                : RecipeDocuments.prepareNew(draft, project.implicitIds(), registry);
        RecipeDocuments.validateScriptChanges(prepared, server, Platform.getFrozenRegistry());
        return planned(project, target, FileTransactions.digest(original), prepared, append, draft, context);
    }

    private static void requireNewDataTarget(Path relative, JsonObject draft, MinecraftServer server) throws IOException {
        var row = draft.getAsJsonArray("entries").get(0).getAsJsonObject();
        var id = ResourceLocation.parse(row.get("id").getAsString());
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        if (RecipeDocuments.store().read(relative.toString()) != null) throw new IOException("配方 JSON 已存在，请打开原文件");
        for (var source : RecipeSource.scan(game, worldDataRoots(game, server))) {
            if (source.entries().stream().anyMatch(entry -> entry.definesRecipe(id.toString())))
                throw new IOException("已找到该 ID 的来源，请在本地定义中编辑原定义：" + source.path());
        }
        if ("ADD".equals(row.get("operation").getAsString()) && server.getRecipeManager().byKey(id).isPresent())
            throw new IOException("配方 ID 已注册，请更改 ID 或选择替换已有配方");
    }

    @Override public void saveProjectToFile(IProject source, File file) throws Exception {
        if (!(source instanceof RecipeProject draft)) throw new IOException("无法保存此文件类型");
        var pending = plan(draft, file, false);
        if (pending.changes().empty()) return;
        if (!pending.direct()) throw new IOException("请先在画布中确认修改");
        save(draft, pending);
    }

    static SaveResult save(RecipeProject recipeProject, SavePlan plan) throws IOException {
        if (!mayWriteScripts()) throw new IOException("文件写入仅限有权限的本地单人世界");
        recipeProject.captureUndo();
        if (!RecipeNumbers.same(plan.draft, RecipeDocuments.toDocument(recipeProject.getRecipeFile(), Platform.getFrozenRegistry())))
            throw new IOException("草稿已变化，请重新预览");
        var target = plan.target();
        var expected = plan.expected();
        var prepared = plan.content();
        boolean createData = recipeProject.sourceEntryIndex < 0 && isDataSource(target);
        synchronized (FileTransactions.class) {
            WorkbenchReload.requireIdle();
            if (!plan.context().equals(Context.capture(recipeProject))) throw new IOException("草稿、来源或游戏环境已变化，请重新预览");
            var root = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
            var relative = root.relativize(target);
            var server = plan.context().server();
            var store = RecipeDocuments.store();
            if (!store.hash(plan.changes().original()).equals(expected)) throw new IOException("源文件已变化，请重新打开");
            requireDataPackActive(relative, plan.context().worldRoots());
            if (plan.changes().empty()) {
                if (recipeProject.dirty(false)) recipeProject.rememberSavedState(Platform.getFrozenRegistry());
                return SaveResult.NO_CHANGE;
            }
            if (!plan.warnings().equals(warnings(recipeProject, prepared, plan.context())))
                throw new IOException("引用校验结果已变化，请重新预览");
            if (createData) {
                requireNewDataTarget(relative, plan.draft(), server);
                var source = RecipeSource.parse(relative, new String(prepared.after(), StandardCharsets.UTF_8));
                plan.changes().commit(store, "data-source-recipe", expected);
                recipeProject.sourceEntryIndex = 0;
                recipeProject.sourceProduct = source.entries().getFirst().product();
                var entry = recipeProject.getRecipeFile().getEntries().getFirst();
                entry.setOperation(dev.recipecanvas.recipe.data.RecipeOperation.ADD).setImplicitId(false);
            } else if (recipeProject.sourceEntryIndex >= 0) {
                RecipeDocuments.checkSourceRename(root, plan.context().worldRoots(), relative, recipeProject.sourceEntryIndex,
                        prepared, id -> server.getRecipeManager().byKey(id).isPresent());
                plan.changes().commit(store, RecipeSource.dataRecipe(relative) ? "data-source-recipe" : "kubejs-source-recipe", expected);
                target = root.resolve(RecipeDocuments.sourceTarget(relative, prepared));
            } else {
                RecipeDocuments.checkNewScriptIds(root, plan.context().worldRoots(), prepared,
                        id -> server.getRecipeManager().byKey(id).isPresent());
                RecipeDocuments.commitScript(store, root, plan.changes(), prepared, expected);
            }
        }
        try {
            refreshSavedProject(recipeProject, plan, target, createData);
        } catch (IOException | RuntimeException failure) {
            throw new RefreshFailure(target, failure);
        }
        return SaveResult.COMMITTED;
    }

    private static void refreshSavedProject(RecipeProject recipeProject, SavePlan plan, Path target, boolean createData) throws IOException {
        var prepared = plan.content();
        recipeProject.sourcePath = target;
        recipeProject.sourceHash = FileTransactions.digest(prepared.after());
        var written = prepared.written().getAsJsonArray("entries");
        if (recipeProject.sourceEntryIndex >= 0 && !written.isEmpty())
            recipeProject.indexedEntry = dev.recipecanvas.files.RecipeScriptDocument.rowKey(written.get(0).getAsJsonObject());
        var entries = recipeProject.getRecipeFile().getEntries();
        boolean changedIds = false;
        for (int index = 0; index < entries.size(); index++) {
            var row = written.get(index).getAsJsonObject();
            if (!row.has("id")) continue;
            var id = ResourceLocation.parse(row.get("id").getAsString());
            if (!id.equals(entries.get(index).getRecipeId())) {
                entries.get(index).setRecipeId(id);
                changedIds = true;
            }
        }
        boolean reconnectResearch = plan.appended() || recipeProject.getEditor() == null && recipeProject.sourceEntryIndex < 0;
        boolean reconnected = reconnectResearch && dev.recipecanvas.RecipeCanvasMod.isResearchLoaded()
                && rebindSavedResearch(recipeProject, target, prepared.after());
        if (plan.appended() && !reconnected) {
            try {
                recipeProject.setRecipeFile(RecipeDocuments.decode(prepared.after(), Platform.getFrozenRegistry()));
                recipeProject.appendOnly = false;
            } catch (RuntimeException unsupported) {
                recipeProject.setRecipeFile(new dev.recipecanvas.recipe.data.RecipeFile());
                recipeProject.appendOnly = true;
            }
        } else recipeProject.appendOnly = false;
        if (changedIds || plan.appended() || createData) recipeProject.refreshViews();
        recipeProject.rememberSavedState(Platform.getFrozenRegistry());
        var editor = recipeProject.getEditor();
        if (editor != null) {
            if (recipeProject.sourceEntryIndex >= 0) editor.rebindRecipeFile(target.toFile());
            editor.startRecipeScan(false);
        }
    }

    private static boolean rebindSavedResearch(RecipeProject project, Path target, byte[] written) throws IOException {
        var drafts = project.getRecipeFile().getEntries();
        if (drafts.size() != 1 || !drafts.getFirst().supportsResearch() || drafts.getFirst().isImplicitId()) return false;
        var id = drafts.getFirst().getRecipeId().toString();
        var game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        var source = RecipeSource.parse(game.relativize(target), new String(written, StandardCharsets.UTF_8));
        int match = -1;
        for (int index = 0; index < source.entries().size(); index++) {
            if (!source.entries().get(index).definesRecipe(id)) continue;
            if (match >= 0) throw new IOException("研究定义无法唯一定位：" + id);
            match = index;
        }
        if (match < 0) throw new IOException("找不到已保存的研究定义：" + id);
        project.sourceEntryIndex = match;
        project.indexedEntry = id;
        project.sourceProduct = source.entries().get(match).product();
        return true;
    }

    @Override public boolean isProjectDirty(IProject source, File file) throws Exception {
        return source instanceof RecipeProject draft ? draft.dirty(true) : super.isProjectDirty(source,file);
    }
}
