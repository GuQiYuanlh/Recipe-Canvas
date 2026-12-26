package dev.recipecanvas.mmcr.client;

import static dev.recipecanvas.client.WorkbenchDialogs.validId;

import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchWorkspace;
import dev.recipecanvas.files.WorkbenchSavePolicy;

import dev.recipecanvas.client.WorkbenchSavePreview;

import dev.recipecanvas.client.WorkbenchRecipeIO;

import dev.recipecanvas.client.WorkbenchDialogs;

import dev.recipecanvas.client.MachineDataForm;

import cn.howxu.mmcr.api.machine.BlockPredicate;
import cn.howxu.mmcr.api.machine.MachineDefinitions;
import cn.howxu.mmcr.api.machine.MachineRegistration;
import cn.howxu.mmcr.api.machine.MachineRegistry;
import cn.howxu.mmcr.api.machine.level.MachineLevelRegistry;
import cn.howxu.mmcr.client.preview.StructurePreviewPanel;
import cn.howxu.mmcr.registry.ModBlocks;
import com.google.gson.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.mmcr.design.MmcrStructureDocument;
import dev.recipecanvas.mmcr.design.StructureLayoutPlan;
import dev.recipecanvas.mmcr.design.StructureLayoutPlan.Action;
import dev.recipecanvas.mmcr.design.MmcrStructureEditor;
import dev.recipecanvas.mmcr.design.MmcrStructureLimits;
import dev.recipecanvas.mmcr.design.MmcrSourceFiles;
import dev.recipecanvas.mmcr.design.MmcrStartupSource;
import dev.recipecanvas.mmcr.network.MmcrNetwork;
import dev.recipecanvas.mmcr.client.MmcrAppearanceView.PickedBlock;
import dev.vfyjxf.taffy.style.FlexWrap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.function.Consumer;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Uses MMCR's native source services, request IDs and public preview API. */
public final class MmcrEditorView extends RecipeEditor.SectionView {
    private static final Set<String> DUTY_METHODS = Set.of("role", "host", "module", "expandableStructure");
    private enum Duty { EXPANDABLE, HOST, MODULE }
    private final RecipeEditor editor;
    private boolean poolsMode, sharedPools, upgradesMode;
    private static final String SMART_INTERFACES = "智能接口";
    private static final String UPGRADE_BINDINGS = "绑定升级物品";
    private final UIElement directoryPane = column();
    private final TextField search = searchField("", ignored -> {});
    private final Button machinesTab = WorkbenchTheme.button("机器", this::showMachineConfiguration);
    private final Button poolsTab = WorkbenchTheme.button("配方池", () -> showPool(this.poolFilter, true));
    private final Button upgradesTab = WorkbenchTheme.button("升级物品", this::showUpgrades);
    private final Button createEntry = WorkbenchTheme.icon(WorkbenchTheme.Glyph.ADD, "新建机器", () -> {
        if (poolsMode && sharedPools) createPool(false); else createMachine();
    });
    private final UIElement directory = column(), content = column();
    private final UIElement inspector = column(), breadcrumb = row();
    private final UIElement home = column(), dialogPath = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP));
    private final View directoryView;
    private final Label status = label(Component.literal("正在读取机器目录…"));
    private final Label dialogStatus = label(Component.empty());
    private final Button machineHeading = WorkbenchTheme.button("", this::machineSettings);
    private final UIElement recipeContent = column();
    private Dialog editorDialog;
    private Dialog poolRecipeDialog;
    private ScrollerView dialogScroll;
    private final Button dialogUndo = WorkbenchWorkspace.undo(this::confirmRevertDraft);
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private JsonObject catalog = new JsonObject(), opened, preview, creationDraft;
    private String controllerNameDraft;
    private String machineNameDraft;
    private JsonArray originalBindings = new JsonArray();
    private MmcrStructureDocument structure;
    private MmcrAppearanceView.State appearanceState = new MmcrAppearanceView.State();
    private final Map<String, PickedBlock> pickedBlocks = new HashMap<>();
    private final Map<Integer, String> arguments = new LinkedHashMap<>();
    private String machineId = "", renamedMachine = "", section = "机器配置", poolText = "{\"bindings\":{},\"pools\":{},\"recipes\":{}}";
    private String propertyCategory = "identity";
    private Set<String> propertyMethods = Set.of();
    private String poolCategory = "基础设置";
    private int layer = -1, stage, draftY = -1, draftLayerPage;
    private boolean structureHighlights;
    private boolean machineDirty, poolDirty;
    private record PoolEdit(String text, String pool, String recipe, boolean dirty) {}
    private record MachineEdit(String id, String renamed, String name, String controller, JsonObject opened,
            JsonObject creation, JsonObject structure, JsonArray bindings, JsonArray originalBindings,
            Map<Integer, String> arguments, Map<String, PickedBlock> blocks, Map<String, JsonObject> registrations, boolean dirty) {
        MachineEdit modified() {
            return new MachineEdit(id, renamed, name, controller, opened, creation, structure, bindings, originalBindings,
                    arguments, blocks, registrations, true);
        }
    }
    private final ArrayDeque<PoolEdit> poolUndo = new ArrayDeque<>();
    private final ArrayDeque<MachineEdit> machineUndo = new ArrayDeque<>();
    private PoolEdit observedPool;
    private MachineEdit observedMachine, savedMachine;
    private long pending;
    private Consumer<JsonObject> receiver;
    private Runnable afterRequest;
    private String directoryQuery = "";
    private String selectedRecipe = "";
    private String poolFilter = "";
    private JsonArray bindings = new JsonArray();
    private Runnable returnToPool;
    private static final String MODULE_SETTINGS = "模块设置";
    private final MmcrUpgradeEditor upgrades = new MmcrUpgradeEditor();
    private Capability machineModule = Capability.LEVEL;
    private String moduleRecipeContext = "";
    private final Map<String, JsonObject> advancedRegistrations = new LinkedHashMap<>();
    private enum StructureBrush {
        BLOCK("指定方块", "block"), STATE("指定方块状态", "state"), TAG("方块标签", "tag"), AIR("要求空气", "air"), ANY("任意方块", "any"),
        RESOURCE("任意舱室", "ports"), ITEM("物品双向候选", "anyOfItemPorts"), ITEM_IN("物品输入", "anyOfItemInput"), ITEM_OUT("物品输出", "anyOfItemOutput"),
        FLUID("流体双向候选", "anyOfFluidPorts"), FLUID_IN("流体输入", "anyOfFluidInput"), FLUID_OUT("流体输出", "anyOfFluidOutput"),
        ENERGY("FE 双向候选", "anyOfEnergyPorts"), ENERGY_IN("FE 输入", "anyOfEnergyInput"), ENERGY_OUT("FE 输出", "anyOfEnergyOutput"),
        CHEMICAL("化学品接口", "anyOfChemicalPorts"), RADIOACTIVE("放射性化学品接口", "anyOfRadioactiveChemicalPorts"), HEAT("热量接口", "anyOfHeatPorts"),
        MANA("魔力接口", "anyOfManaPorts"), MANA_IN("魔力输入", "anyOfManaInput"), MANA_OUT("魔力输出", "anyOfManaOutput"),
        SOURCE("魔源接口", "anyOfSourcePorts"), SOURCE_IN("魔源输入", "anyOfSourceInput"), SOURCE_OUT("魔源输出", "anyOfSourceOutput"),
        STRESS("应力接口", "anyOfStressPorts"), STRESS_IN("应力输入", "anyOfStressInput"), STRESS_OUT("应力输出", "anyOfStressOutput"),
        SMART("智能接口", "smartInterface"), LEVEL("等级方块", "levelSlot"), UPGRADE("升级总线", "anyOfUpgradeBus"), NETWORK("网络接口", "networkInterface"),
        PARALLEL("并行仓", "parallelControllers"), THREAD("线程仓 / 工厂控制器", "factoryController"),
        STORAGE("数据存储", "dataStorage"), COUPLER("模块耦合器", "coupler"),
        CUSTOM("原有匹配规则", "custom");

        private final String title, predicate;
        StructureBrush(String title, String predicate) { this.title = title; this.predicate = predicate; }

        String dependency() {
            return switch (this) {
                case CHEMICAL, RADIOACTIVE, HEAT -> "mekanism";
                case MANA, MANA_IN, MANA_OUT -> "botania";
                case SOURCE, SOURCE_IN, SOURCE_OUT -> "ars_nouveau";
                case STRESS, STRESS_IN, STRESS_OUT -> "create";
                default -> "";
            };
        }

        boolean available() {
            return dependency().isEmpty() || net.neoforged.fml.ModList.get().isLoaded(dependency());
        }
    }
    private enum Capability {
        POOLS("配方池", "绑定或新建配方池，管理加工配方。"),
        RECIPES("编写配方", "编写当前机器所用的配方。"),
        GEOMETRY("多方块结构", "编辑方块和结构朝向，或导入结构。"),
        EXPANSION("多阶段结构", "为同一机器编写不同规模的完整结构阶段。"),
        LEVEL("等级设计", "定义等级和方块状态，重启后安装并绑定配方。", StructureBrush.LEVEL),
        THREADS("工厂线程", "设置线程上限、启用多线程并布置线程仓。"),
        PARALLEL("并行加工", "允许配方批量并行，设置上限和布置并行仓。"),
        HOST("模块主机", "选择允许接入的模块，并至少布置一个耦合器。"),
        MODULE("附属模块", "布置唯一耦合器，接入允许本机的主机。"),
        APPEARANCE("控制器外观", "编辑基础方块和 原生贴图。"),
        TOOLTIP("控制器提示文本", "编辑控制器物品的悬停提示。"),
        SOUNDS("运行与完成音效", "设置机器运行及加工完成音效。");

        final String title, detail;
        final List<StructureBrush> brushes;

        Capability(String title, String detail, StructureBrush... brushes) {
            this.title = title;
            this.detail = detail;
            this.brushes = List.of(brushes);
        }

        String key() { return name().toLowerCase(Locale.ROOT); }

        boolean hasSwitch() {
            return switch (this) {
                case EXPANSION, PARALLEL, THREADS, HOST, MODULE -> true;
                default -> false;
            };
        }

        String flag() {
            return switch (this) {
                case THREADS -> "allowMultithreading";
                case PARALLEL -> "allowParallelism";
                default -> "";
            };
        }
    }

    private enum CapabilityBranch {
        STRUCTURE("机器结构", Capability.GEOMETRY, Capability.EXPANSION, Capability.LEVEL),
        PROCESS("配方与生产", Capability.POOLS, Capability.RECIPES, Capability.PARALLEL, Capability.THREADS),
        LINK("机器连接", Capability.HOST, Capability.MODULE),
        PRESENTATION("控制器", Capability.APPEARANCE, Capability.TOOLTIP, Capability.SOUNDS);

        final String title;
        final List<Capability> choices;

        CapabilityBranch(String title, Capability... choices) {
            this.title = title;
            this.choices = List.of(choices);
        }
    }
    private static final List<StructureBrush> CHAMBERS = List.of(StructureBrush.ITEM_IN, StructureBrush.ITEM_OUT,
        StructureBrush.FLUID_IN, StructureBrush.FLUID_OUT, StructureBrush.ENERGY_IN, StructureBrush.ENERGY_OUT,
        StructureBrush.CHEMICAL, StructureBrush.RADIOACTIVE, StructureBrush.HEAT, StructureBrush.MANA_IN, StructureBrush.MANA_OUT,
        StructureBrush.SOURCE_IN, StructureBrush.SOURCE_OUT, StructureBrush.STRESS_IN, StructureBrush.STRESS_OUT);

    private static boolean resourceChamber(StructureBrush brush) {
        return CHAMBERS.contains(brush) || switch (brush) {
            case RESOURCE, ITEM, FLUID, ENERGY, MANA, SOURCE, STRESS -> true;
            default -> false;
        };
    }

    private static boolean chamber(StructureBrush brush) {
        return resourceChamber(brush) || switch (brush) {
            case PARALLEL, THREAD, UPGRADE, SMART, NETWORK, STORAGE, COUPLER -> true;
            default -> false;
        };
    }

    private StructureBrush structureEntryBrush = StructureBrush.BLOCK;
    private UIElement structureOrientation;
    private Runnable returnFromStructure;
    private Runnable returnToStructureCell;
    private CellProperties restoredCellForm;
    private BlockPos selectedCell;
    private final LinkedHashSet<BlockPos> selectedCells = new LinkedHashSet<>();
    private Direction selectedFace;
    private boolean selectSameCells;
    private final UIElement cellTools = row().layout(layout -> layout.gapAll(4).flexWrap(FlexWrap.WRAP));
    private final UIElement cellInspector = column();
    private DraftStructurePreview structurePreview;
    private DraftStructurePreview.ViewState viewState;
    public static RecipeEditor.SectionView create(RecipeEditor editor) {
        return new MmcrEditorView(editor);
    }

    private MmcrEditorView(RecipeEditor editor) {
        super("机器"); this.editor = editor;
        directoryView = new View("机器目录");
        search.setId("mmcr_directory_search");
        search.setTextResponder(this::refreshDirectory);
        search.layout(layout -> layout.flex(1).minWidth(0).height(20));
        machinesTab.setId("mmcr_machines_tab"); poolsTab.setId("mmcr_pools_tab");
        upgradesTab.setId("mmcr_upgrades_tab");
        createEntry.setId("mmcr_directory_create");
        directory.layout(layout -> layout.widthPercent(100).gapAll(2));
        var list = WorkbenchWorkspace.list(directory);
        directoryPane.layout(layout -> layout.widthPercent(100).flex(1).minWidth(0).minHeight(0).gapAll(4));
        var filters = row().layout(layout -> layout.widthPercent(100).gapAll(3)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChildren(search, createEntry);
        directoryPane.addChildren(WorkbenchWorkspace.tabs(machinesTab, poolsTab, upgradesTab), filters, list);
        var contentScroll = WorkbenchWorkspace.list(home);
        directoryView.addChild(panelRoot().addChild(directoryPane));
        inspector.layout(layout -> layout.widthPercent(100).gapAll(4).paddingAll(4));
        inspector.setId("mmcr-inspector");
        breadcrumb.setId("mmcr-workspace-path").layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(FlexWrap.WRAP));
        dialogPath.layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(FlexWrap.WRAP));
        var main = column().addChildren(breadcrumb, contentScroll);
        main.layout(layout -> layout.flex(1).minHeight(0).widthPercent(100).gapAll(5));
        home.layout(layout -> layout.widthPercent(100).minWidth(0).gapAll(4).paddingAll(4));
        content.layout(layout -> layout.widthPercent(100).minWidth(0).gapAll(4).paddingAll(4));
        recipeContent.layout(layout -> layout.widthPercent(100).heightPercent(100).minWidth(0).minHeight(0)
                .gapAll(8).paddingAll(4));
        status.layout(layout -> layout.widthPercent(100).height(16).minWidth(0).flexShrink(0));
        status.setOverflowVisible(false);
        addChild(panelRoot().layout(layout -> layout.minHeight(0).minWidth(0)).addChildren(main, status));
    }
    public View directoryView() { return directoryView; }
    @Override public void focusDirectorySearch() { getModularUI().requestFocus(search); }
    public List<String> sourcePaths() {
        if (upgradesMode) return upgrades.sourcePaths(upgradeCatalog());
        var paths = new LinkedHashSet<String>();
        if (!poolsMode && opened != null) for (String key : List.of("startupPath", "path")) if (opened.has(key)) paths.add(opened.get(key).getAsString());
        if (poolsMode && !poolFilter.isBlank()) {
            paths.add(MmcrSourceFiles.POOL_METADATA);
            if (catalog.has("recipes")) for (var value : catalog.getAsJsonObject("recipes").entrySet()) {
                var wrapper = value.getValue().getAsJsonObject();
                if (!poolFilter.equals(wrapper.getAsJsonObject("recipe").get("recipe_pool").getAsString())) continue;
                String path = wrapper.has("source") && wrapper.getAsJsonObject("source").has("path")
                    ? wrapper.getAsJsonObject("source").get("path").getAsString() : dev.recipecanvas.mmcr.design.MmcrSourceFiles.RECIPE_OVERRIDES;
                if (selectedRecipe.equals(value.getKey())) paths.addFirst(path);
                else paths.add(path);
            }
        }
        return List.copyOf(paths);
    }
    public void openPool(String id) {
        showPool(id, true);
    }
    private void showPool(String id, boolean shared) {
        if (pending != 0) { afterRequest = () -> showPool(id, shared); return; }
        upgradesMode = false; poolsMode = true; sharedPools = shared; section = "配方池";
        if (!poolFilter.equals(id)) selectedRecipe = "";
        poolFilter = id; preview = null;
        refreshDirectory(directoryQuery); buildSection();
    }
    private void showUpgrades() {
        if (pending != 0) { afterRequest = this::showUpgrades; return; }
        poolsMode = false;
        upgradesMode = true;
        renderWorkspace();
    }

    public void activate() {
        if (pending == 0 && !catalog.has("machines")) refresh(() -> message("选择一台机器，或创建空白机器"));
    }
    public void refreshFromFiles() {
        if (pending != 0) { message("请等待当前请求完成"); return; }
        if (upgradesMode) {
            Runnable reload = () -> refresh(true, () -> { upgrades.clear(); renderWorkspace(); });
            if (upgrades.dirty()) editor.confirmDraftReplacement("升级物品", () -> saveUpgrades(reload), reload);
            else reload.run();
            return;
        }
        boolean pools = poolsMode;
        Runnable reload = () -> refresh(true, () -> {
            if (pools) {
                poolText = "{\"bindings\":{},\"pools\":{},\"recipes\":{}}";
                poolDirty = false;
                resetPoolUndo();
                renderWorkspace();
            } else if (creationDraft != null || machineId.isBlank() || !containsMachine(machineId)) {
                clearMachine();
                renderWorkspace();
            } else loadMachine(machineId, true);
        });
        if (pools ? poolDirty : machineDirty) editor.confirmDraftReplacement(pools ? "配方池" : "机器",
                () -> save(pools, false, reload), reload);
        else reload.run();
    }
    @Override public boolean canRevertDraft() {
        return pending == 0 && (upgradesMode ? upgrades.canUndo() : !(poolsMode ? poolUndo : machineUndo).isEmpty());
    }

    @Override public void confirmRevertDraft() {
        if (upgradesMode) {
            if (pending == 0 && upgrades.canUndo()) {
                upgrades.undo();
                renderWorkspace();
                message("已撤回上一次升级物品修改");
            }
        } else undoEdit(poolsMode);
    }

    private void undoEdit(boolean pool) {
        if (pending != 0 || (pool ? poolUndo : machineUndo).isEmpty()) return;
        if (pool) {
            var prior = poolUndo.removeLast();
            poolText = prior.text(); poolFilter = prior.pool(); poolDirty = prior.dirty();
            selectedRecipe = poolRecipeDialog == null ? "" : prior.recipe();
            observedPool = prior;
        } else {
            var prior = machineUndo.removeLast();
            machineId = prior.id(); renamedMachine = prior.renamed(); machineNameDraft = prior.name(); controllerNameDraft = prior.controller();
            opened = copy(prior.opened()); creationDraft = copy(prior.creation());
            if (prior.structure() == null) structure = null;
            else if (structure == null) structure = new MmcrStructureDocument(prior.structure());
            else structure.restoreEdit(prior.structure());
            bindings = prior.bindings().deepCopy(); originalBindings = prior.originalBindings().deepCopy();
            arguments.clear(); arguments.putAll(prior.arguments());
            pickedBlocks.clear(); pickedBlocks.putAll(prior.blocks());
            advancedRegistrations.clear(); prior.registrations().forEach((id, value) -> advancedRegistrations.put(id, value.deepCopy()));
            machineDirty = prior.dirty();
            observedMachine = prior;
            reconcileStructureStage();
        }
        preview = null;
        renderWorkspace();
        message("已撤回上一次修改");
    }

    private PoolEdit poolEdit() { return new PoolEdit(poolText, poolFilter, selectedRecipe, poolDirty); }

    private MachineEdit machineEdit() {
        var registrations = new LinkedHashMap<String, JsonObject>();
        advancedRegistrations.forEach((id, value) -> registrations.put(id, value.deepCopy()));
        return new MachineEdit(machineId, renamedMachine, machineNameDraft, controllerNameDraft, copy(opened), copy(creationDraft),
                structure == null ? null : structure.data(), bindings.deepCopy(), originalBindings.deepCopy(), Map.copyOf(arguments),
                Map.copyOf(pickedBlocks), registrations, false);
    }

    private static JsonObject copy(JsonObject value) { return value == null ? null : value.deepCopy(); }

    private void resetPoolUndo() { poolUndo.clear(); observedPool = poolEdit(); }
    private void resetMachineUndo() {
        machineUndo.clear();
        savedMachine = observedMachine = machineEdit();
    }

    private static <T> void pushEdit(ArrayDeque<T> history, T before) {
        if (history.size() == 32) history.removeFirst();
        history.addLast(before);
    }

    public boolean isDirty() { return machineDirty || poolDirty || upgrades.dirty(); }
    public boolean isBusy() { return pending != 0; }
    public List<String> dirtySections() {
        var names = new ArrayList<String>(2);
        if (machineDirty) names.add("机器 · " + machineId);
        if (poolDirty) names.add("配方池");
        if (upgrades.dirty()) names.add("升级物品");
        return names;
    }
    private void confirmDiscard(Runnable continuation) {
        if (!machineDirty) continuation.run();
        else editor.confirmDraftReplacement("机器 · " + machineId,
                () -> save(false, false, continuation), continuation);
    }
    public void open(String id) {
        if (pending != 0) { afterRequest = () -> open(id); return; }
        returnToPool = null;
        if (id.equals(machineId) && opened != null) {
            if (poolsMode || upgradesMode || !section.equals("机器配置")) showMachineConfiguration();
            return;
        }
        confirmDiscard(() -> loadMachine(id, false));
    }
    private void clearMachine() {
        machineId = ""; renamedMachine = ""; creationDraft = null; opened = null;
        machineDirty = false; machineNameDraft = null; controllerNameDraft = null; arguments.clear(); pickedBlocks.clear(); preview = null;
        bindings = new JsonArray(); originalBindings = new JsonArray();
        structure = null; structurePreview = null; viewState = null; clearCellSelection();
        returnToStructureCell = null;
        advancedRegistrations.clear();
        if (!poolsMode && !upgradesMode) section = "机器配置";
        resetMachineUndo();
    }
    private boolean containsMachine(String id) {
        return catalog.getAsJsonArray("machines").asList().stream().anyMatch(entry -> id.equals(entry.getAsJsonObject().get("id").getAsString()));
    }
    private void loadMachine(String id, boolean keepPage) {
        loadMachine(id, keepPage, () -> {});
    }

    private void loadMachine(String id, boolean keepPage, Runnable onOpen) {
        var request = new JsonObject();
        request.addProperty("language", Minecraft.getInstance().getLanguageManager().getSelected());
        request(id, "file-open", request, result -> {
            String previousSection = section;
            int previousStage = keepPage && id.equals(machineId) ? stage : 0;
            if (!keepPage || !id.equals(machineId)) appearanceState = new MmcrAppearanceView.State();
            clearMachine();
            if (!keepPage) { poolsMode = false; upgradesMode = false; }
            section = keepPage ? previousSection : "机器配置";
            machineId = id; opened = result; stage = 0; layer = -1; draftY = -1; draftLayerPage = 0; structureHighlights = false;
            var savedBindings = catalog.getAsJsonObject("bindings").getAsJsonArray(id);
            if (savedBindings != null) bindings = savedBindings.deepCopy();
            originalBindings = bindings.deepCopy();
            JsonObject machine = result.getAsJsonObject("machine");
            if (machine.has("stages") && !machine.has("readOnlyReason")) structure = new MmcrStructureDocument(machine);
            if (structure != null) stage = Math.min(previousStage, structure.stages().size() - 1);
            if (result.has("properties")) for (JsonElement property : result.getAsJsonArray("properties")) {
                var row = property.getAsJsonObject();
                if (row.has("args") && row.get("editable").getAsBoolean()) arguments.put(row.get("index").getAsInt(), row.get("args").toString());
            }
            if (result.has("startupHash")) addEmptyProperties();
            resetMachineUndo();
            renderWorkspace();
            message(machine.has("readOnlyReason") ? "由脚本或模组维护，可查看结构预览" : draftStatus());
            onOpen.run();
        });
    }
    private void changed() {
        if (poolsMode) {
            var current = poolEdit();
            if (observedPool == null) observedPool = new PoolEdit("{\"bindings\":{},\"pools\":{},\"recipes\":{}}", poolFilter, selectedRecipe, false);
            if (!current.text().equals(observedPool.text())) {
                pushEdit(poolUndo, observedPool);
                poolDirty = true;
            }
            observedPool = poolEdit();
        } else markMachineChanged();
        preview = null;
        message(draftStatus());
    }
    private void markMachineChanged() {
        var current = machineEdit();
        boolean dirty = !current.equals(savedMachine);
        if (dirty) current = current.modified();
        if (observedMachine != null && !current.equals(observedMachine)) {
            if (current.equals(machineUndo.peekLast())) machineUndo.removeLast();
            else if (!dirty) machineUndo.clear();
            else pushEdit(machineUndo, observedMachine);
        }
        machineDirty = dirty;
        observedMachine = current;
        preview = null;
    }

    private String draftStatus() {
        if (upgradesMode && upgrades.dirty()) return "升级物品草稿未保存";
        if (machineDirty && poolDirty) return "机器和配方都有未保存改动";
        if (machineDirty) return "机器草稿未保存";
        if (poolDirty) return "配方草稿未保存";
        return "没有未保存改动";
    }
    private void message(String value) {
        status.setText(value.equals(draftStatus()) ? Component.empty() : Component.literal(value));
        dialogStatus.setText(Component.literal(value));
    }
    private void request(String action, JsonObject data, Consumer<JsonObject> callback) {
        request(machineId, action, data, callback);
    }
    private void request(String id, String action, JsonObject data, Consumer<JsonObject> callback) {
        if (pending != 0) { message("请等待当前请求完成"); return; }
        pending = MmcrNetwork.action(id, data.toString(), action); receiver = callback;
        home.setActive(false); content.setActive(false); inspector.setActive(false); directoryPane.setActive(false); breadcrumb.setActive(false);
        if (editorDialog != null) editorDialog.setAutoClose(false).buttonContainer.setActive(false);
        if (poolRecipeDialog != null) poolRecipeDialog.buttonContainer.setActive(false);
        recipeContent.setActive(false);
        message("正在处理机器文件…");
    }
    @Override public void screenTick() {
        super.screenTick();
        if (editorDialog != null) dialogUndo.setActive(canRevertDraft());
    }

    @Override public void pollRequest() {
        if (pending == 0) return;
        var result = MmcrNetwork.take(pending); if (result == null) return;
        pending = 0; home.setActive(true); content.setActive(true); inspector.setActive(true); directoryPane.setActive(true); breadcrumb.setActive(true);
        if (editorDialog != null) editorDialog.buttonContainer.setActive(true);
        if (poolRecipeDialog != null) poolRecipeDialog.buttonContainer.setActive(true);
        recipeContent.setActive(true);
        var callback = receiver;
        receiver = null;
        var requestError = dialogRequestError;
        dialogRequestError = null;
        if (!result.success()) {
            afterRequest = null;
            message(draftStatus());
            if (requestError != null) requestError.accept(result.message());
            else editor.notifyStatus("机器操作失败：" + result.message(), true);
        }
        else try {
            message(draftStatus());
            callback.accept(JsonParser.parseString(result.design()).getAsJsonObject());
        }
        catch (Exception error) {
            afterRequest = null;
            message(draftStatus());
            editor.notifyStatus("无法读取机器操作结果，请检查文件历史：" + error.getMessage(), true);
        }
        if (afterRequest != null && pending == 0) { var next = afterRequest; afterRequest = null; next.run(); }
    }
    private void refresh(Runnable next) {
        refresh(false, next);
    }
    private void refresh(boolean reloadSources, Runnable next) {
        var options = new JsonObject();
        if (reloadSources) options.addProperty("refresh", true);
        request("source-catalog", options, result -> {
            preview = null;
            catalog = result;
            renderWorkspace(); next.run();
        });
    }
    private void renderWorkspace() {
        if (poolsMode && !poolIds().contains(poolFilter)) { poolFilter = ""; selectedRecipe = ""; }
        refreshDirectory(directoryQuery);
        buildSection();
        editor.applyWorkbenchTheme(directoryPane);
    }
    private void refreshDirectory(String query) {
        boolean pools = poolsMode && sharedPools;
        var tab = upgradesMode ? upgradesTab : pools ? poolsTab : machinesTab;
        if (!tab.hasClass("selected")) {
            query = "";
            search.setText("", false);
        }
        for (var button : List.of(machinesTab, poolsTab, upgradesTab)) {
            if (button == tab) button.addClass("selected");
            else button.removeClass("selected");
        }
        search.textFieldStyle(style -> style.placeholder(Component.literal(upgradesMode ? "搜索升级物品…" : pools ? "搜索配方池…" : "搜索机器…")));
        createEntry.setDisplay(!upgradesMode);
        createEntry.style(style -> style.tooltips(Component.literal(pools ? "新建共享池" : "新建空白机器")));
        directoryQuery = query;
        directory.clearAllChildren();
        if (!catalog.has("machines")) return;
        if (upgradesMode) {
            upgrades.directory(directory, upgradeCatalog(), query, this::renderWorkspace);
            editor.applyWorkbenchTheme(directory);
            return;
        }
        if (pools) {
            for (var id : poolIds()) {
                String name = poolName(id);
                if (dev.recipecanvas.client.WorkbenchSearch.matchesQuery(id + " " + name, query))
                    directory.addChild(directoryButton(name, id, id.equals(poolFilter), () -> showPool(id, true)));
            }
            if (directory.getChildren().isEmpty()) directory.addChild(wrapped(query.isBlank() ? "暂无配方池" : "没有匹配的配方池"));
            return;
        }
        var machineNames = machineChoices();
        for (JsonElement entry : catalog.getAsJsonArray("machines")) {
            String id = entry.getAsJsonObject().get("id").getAsString();
            if (dev.recipecanvas.client.WorkbenchSearch.matchesQuery(id + " " + machineNames.getOrDefault(id, ""), query)) {
                directory.addChild(directoryButton(machineNames.getOrDefault(id, id), id, opened != null && id.equals(machineId) && (!poolsMode || !sharedPools), () -> open(id)));
            }
        }
        if (creationDraft != null) directory.addChild(directoryButton(machineTitle() + "（草稿）", machineId,
            !poolsMode || !sharedPools, this::showMachineConfiguration));
        if (directory.getChildren().isEmpty()) directory.addChild(wrapped(query.isBlank() ? "暂无机器" : "没有匹配的机器"));
    }
    private String machineTitle() {
        return machineChoices().getOrDefault(machineId, shortId(effectiveMachineId()));
    }
    private String poolName(String id) {
        var pool = JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("pools").getAsJsonObject(id);
        if (pool != null && pool.has("name") && !pool.get("name").getAsString().isBlank()) return pool.get("name").getAsString();
        var names = catalog.getAsJsonObject("poolNames");
        return names != null && names.has(id) ? names.get(id).getAsString() : id;
    }
    private UIElement directoryButton(String title, String id, boolean selected, Runnable edit) {
        var button = WorkbenchTheme.button(title, edit);
        button.setId((poolsMode && sharedPools ? "mmcr_pool/" : "mmcr_machine/") + id);
        button.addClass("workbench-recipe-row");
        button.textStyle(style -> style.textAlignHorizontal(com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT).adaptiveWidth(false));
        button.text.layout(layout -> layout.flex(1).minWidth(0)); button.text.setOverflowVisible(false);
        button.layout(layout -> layout.widthPercent(100).minWidth(0).height(22)); button.setOverflowVisible(false);
        button.style(style -> style.tooltips(Component.literal(id)));
        if (selected) button.addClass("selected");
        return button;
    }
    private JsonObject machineDraft() {
        return new MachineDraft(opened, creationDraft, renamedMachine, controllerNameDraft, machineNameDraft,
                opened == null ? null : machineNameDeclaration(), arguments, advancedRegistrations,
                bindings, originalBindings, structure == null ? null : structure.data()).encode();
    }

    private void rememberStructureView() {
        if (structurePreview != null) {
            viewState = structurePreview.viewState(); layer = structurePreview.selectedLayer();
            structureHighlights = structurePreview.controls().positionHighlightsEnabled(); structurePreview = null;
        }
    }

    private void selectStructureStage(int index) {
        rememberStructureView();
        stage = index;
        layer = -1;
        draftY = -1;
        draftLayerPage = 0;
        clearCellSelection();
    }

    private void reconcileStructureStage() {
        if (structure != null && stage >= structure.stages().size()) selectStructureStage(structure.stages().size() - 1);
        else clearCellSelection();
    }

    private void buildSection() {
        rememberStructureView();
        inspector.removeSelf();
        content.clearAllChildren(); inspector.clearAllChildren();
        inspector.layout(layout -> layout.widthPercent(100).minWidth(0).flexGrow(0));
        try {
            recipeContent.clearAllChildren();
            if (!poolsMode || upgradesMode || poolFilter.isBlank()) closePoolRecipeDialog();
            if (poolsMode || upgradesMode) {
                closeEditorDialog();
                breadcrumb.clearAllChildren();
                content.removeSelf();
                home.clearAllChildren();
                home.addChild(content);
                if (upgradesMode) upgrades.render(content, upgradeCatalog(), !catalog.has("readOnlyReason"), this::renderWorkspace);
                else if (poolFilter.isBlank()) content.addChildren(sectionTitle("共享配方池"), wrapped("从目录选择配方池，查看绑定机器和池内配方。"));
                else pools();
                editor.applyWorkbenchTheme(home);
                return;
            }
            if (content.getParent() == home) content.removeSelf();
            if (!poolsMode && (opened == null || section.equals("机器配置"))) {
                closeEditorDialog();
                buildBreadcrumb(breadcrumb);
                home.clearAllChildren();
                if (opened == null) home.addChildren(sectionTitle("机器"), wrapped("从目录选择机器，或用搜索框旁的加号新建。"));
                else machineConfiguration();
                editor.applyWorkbenchTheme(home);
                return;
            }
            showEditorDialog();
            buildBreadcrumb(dialogPath);
            if (section.equals(SMART_INTERFACES)) { renderSmartInterfaces(); return; }
            if (section.equals(UPGRADE_BINDINGS)) { renderUpgradeBindings(); return; }
            if (section.equals("属性") && propertyCategory.equals("appearance")) { showAppearance(); return; }
            if (section.equals("绑定配方") || section.equals("选择配方池")) {
                bindingEditor(section.equals("绑定配方"));
                return;
            }
            if (section.equals("多阶段结构")) { stageEditor(content); return; }
            if (section.equals(MODULE_SETTINGS)) { renderMachineModule(content); return; }
            boolean structureSection = section.equals("结构");
            var fields = column(); fields.layout(layout -> layout.widthPercent(100).gapAll(5));
            var groups = new LinkedHashMap<String, UIElement>();
            var duties = duties();
            for (JsonElement property : opened.getAsJsonArray("properties")) {
                var row = property.getAsJsonObject(); int index = row.get("index").getAsInt();
                String method = row.get("method").getAsString();
                if (MmcrStartupSource.isDisplayNameMethod(method)) continue;
                if (!row.get("editable").getAsBoolean() || removed(row)) continue;
                if (MmcrStartupSource.scriptMethod(method)) continue;
                if (DUTY_METHODS.contains(method) || Set.of("allowMultithreading", "allowParallelism").contains(method)) continue;
                String category = switch (method) {
                    case "allowVerticalFacing", "requireVerticalFacing", "fullyRotationallySymmetric" -> "structure";
                    default -> switch (row.get("group").getAsString()) {
                        case "controller" -> "appearance";
                        default -> row.get("group").getAsString();
                    };
                };
                if (structureSection != category.equals("structure")) continue;
                if (!structureSection && (!category.equals(propertyCategory) || !propertyMethods.isEmpty() && !propertyMethods.contains(method))) continue;
                var values = values(row).deepCopy();
                var group = groups.computeIfAbsent(category, ignored -> column().layout(layout -> layout.widthPercent(100).gapAll(4)));
                if (values.size() == 1 && values.get(0).isJsonPrimitive() && values.get(0).getAsJsonPrimitive().isBoolean()) {
                    group.addChild(RecipeCanvas.switchField("recipe_canvas.machine.property." + method,
                            values.get(0).getAsBoolean(), value -> {
                                values.set(0, new JsonPrimitive(value)); arguments.put(index, values.toString()); changed();
                            }));
                } else if (values.isEmpty()) {
                    group.addChild(RecipeCanvas.switchField("recipe_canvas.machine.property." + method,
                            arguments.containsKey(index) && !(row.has("remove") && row.get("remove").getAsBoolean()),
                            enabled -> {
                                if (!enabled && index < 0) arguments.remove(index);
                                else arguments.put(index, new JsonArray().toString());
                                if (index >= 0) row.addProperty("remove", !enabled);
                                changed();
                            }));
                } else {
                    var editor = column().layout(layout -> layout.widthPercent(100).gapAll(3));
                    for (int i = 0; i < values.size(); i++) {
                        int argument = i;
                        if (values.get(argument).isJsonNull()) {
                            editor.addChild(textField("", text -> {
                                if (text.isBlank()) {
                                    values.set(argument, JsonNull.INSTANCE);
                                    arguments.put(index, values.toString()); changed();
                                    return;
                                }
                                try {
                                    values.set(argument, new JsonPrimitive(new java.math.BigDecimal(text)));
                                    arguments.put(index, values.toString()); changed();
                                } catch (NumberFormatException ignored) { }
                            }).setNumbersOnlyDouble(-Double.MAX_VALUE, Double.MAX_VALUE));
                        } else editor.addChild(new MachineDataForm(values.get(argument), next -> {
                            values.set(argument, next); arguments.put(index, values.toString()); changed();
                        }));
                    }
                    group.addChild(fieldGroup("recipe_canvas.machine.property." + method, editor));
                }
            }
            if (structureSection) {
                structure(groups.get("structure"));
                return;
            }
            if (duties.contains(Duty.HOST) || duties.contains(Duty.MODULE)) {
                var modules = groups.computeIfAbsent("modules", ignored -> column().layout(layout -> layout.widthPercent(100).gapAll(4)));
                if (duties.contains(Duty.HOST)) modules.addChild(hostBindingField());
                else modules.addChild(wrapped("用耦合器连接接受此模块的主机；配方可进一步限定主机。"));
                if (structure != null) modules.addChild(row().addChild(WorkbenchTheme.button("布置耦合器",
                    () -> openStructure(StructureBrush.COUPLER, () -> openProperties("modules")))));
            }
            var identity = groups.computeIfAbsent("identity", ignored -> column().layout(layout -> layout.widthPercent(100).gapAll(4)));
            identity.addChildAt(fieldGroup("recipe_canvas.machine.property.machineId", label(Component.literal(effectiveMachineId()))
                    .textStyle(style -> style.textWrap(TextWrap.WRAP)).layout(layout -> layout.widthPercent(100))), 0);
            if (editableMachine()) identity.addChildAt(WorkbenchTheme.button("修改机器 ID", this::renameMachine), 1);
            if (propertyCategory.equals("identity")) identity.addChildren(machineNameField(), controllerNameField());
            if (Set.of("modules", "appearance").contains(propertyCategory))
                fields.addChild(label(Component.translatable("recipe_canvas.machine.help." + propertyCategory))
                    .textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP)).layout(layout -> layout.widthPercent(100)));
            if (propertyCategory.equals("sounds")) fields.addChild(wrapped("填写声音资源 ID，如 minecraft:block.note_block.pling。留空使用默认设置。"));
            fields.addChild(groups.getOrDefault(propertyCategory, wrapped("暂无可编辑的属性。")));
            if (propertyCategory.equals("runtime") && structure != null) {
                boolean threads = propertyMethods.contains("factoryThreads");
                fields.addChild(row().addChild(WorkbenchTheme.button(threads ? "布置线程仓" : "布置并行仓", () ->
                    openStructure(threads ? StructureBrush.THREAD : StructureBrush.PARALLEL,
                        () -> configureCapability(threads ? Capability.THREADS : Capability.PARALLEL)))));
            }
            content.addChild(fields);
            if (propertyCategory.equals("identity")) machineActions();
        } catch (Exception error) { message("无法打开分区：" + error.getMessage()); }
        finally {
            if (!inspector.getChildren().isEmpty() && inspector.getParent() == null) content.addChild(inspector);
            // Input callbacks and network replies can rebuild this subtree after the editor's tick.
            editor.applyWorkbenchTheme(breadcrumb);
            editor.applyWorkbenchTheme(dialogPath);
            editor.applyWorkbenchTheme(content);
            editor.applyWorkbenchTheme(inspector);
        }
    }

    private void showMachineConfiguration() {
        returnToStructureCell = null;
        upgradesMode = false; poolsMode = false; section = "机器配置";
        renderWorkspace();
    }

    private void closeEditorDialog() {
        if (editorDialog == null) return;
        editorDialog.setOnClose(null).close();
        editorDialog = null;
        dialogScroll = null;
        content.removeSelf();
        dialogPath.removeSelf();
        dialogStatus.removeSelf();
    }

    private void showEditorDialog() {
        boolean structurePage = section.equals("结构");

        String title = structurePage ? switch (structureEntryBrush) {
                case LEVEL -> "等级设计";
                case STORAGE -> "数据存储";
                case COUPLER -> duties().contains(Duty.MODULE) ? "附属模块 · 耦合器" : "模块主机 · 耦合器";
                case NETWORK -> "网络接口";
                case PARALLEL -> "并行仓安装位";
                case THREAD -> "线程仓安装位";
                default -> "多方块结构";
            } : section.equals("属性") ? switch (propertyCategory) {
                case "identity" -> "基础机器";
                case "appearance" -> "控制器外观";
                case "sounds" -> "运行与完成音效";
                case "runtime" -> propertyMethods.contains("factoryThreads") ? "工厂线程" : "并行加工";
                case "modules" -> duties().contains(Duty.MODULE) ? "附属模块" : "模块主机";
                default -> "机器属性";
            } : section.equals(MODULE_SETTINGS) ? machineModule.title : section;
        if (editorDialog == null) {
            editorDialog = WorkbenchDialogs.form(title).setAutoClose(false);
            dialogScroll = new ScrollerView();
            dialogScroll.layout(layout -> layout.widthPercent(100).flexShrink(1).minHeight(0));
            dialogScroll.horizontalScroller.setDisplay(false);
            dialogScroll.addScrollViewChild(content);
            dialogStatus.layout(layout -> layout.widthPercent(100).height(14).flexShrink(0));
            dialogStatus.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textColor(WorkbenchTheme.MUTED));
            dialogStatus.setText(status.getText());
            editorDialog.addContent(dialogScroll).addContent(dialogStatus);
            editorDialog.buttonContainer.addChild(dialogPath);
            editor.bindModalActions(editorDialog, this::save, () -> {
                if (section.equals("结构")) undoStructure();
                else confirmRevertDraft();
            });
            editorDialog.setOnClose(this::showMachineConfiguration);
            editorDialog.show(getModularUI());
        }
        editorDialog.setTitle(title);
        editorDialog.setId("mmcr_editor_dialog");
        if (structurePage) WorkbenchDialogs.fitLarge(editorDialog, 1200);
        else if (section.equals("属性") && propertyCategory.equals("appearance")) WorkbenchDialogs.fitContent(editorDialog, 560);
        else WorkbenchDialogs.fitContent(editorDialog, section.equals("多阶段结构") ? 390 : 300);
        dialogScroll.layout(layout -> layout.flexGrow(structurePage ? 1 : 0).flexShrink(1).minHeight(0));
        editor.applyWorkbenchTheme(editorDialog.titleBar);
    }

    private void buildBreadcrumb(UIElement path) {
        path.clearAllChildren();
        if (path == dialogPath && !poolsMode && section.equals("结构") && returnFromStructure != null)
            path.addChild(WorkbenchTheme.button("返回设置", returnFromStructure));
        if (path == dialogPath && !poolsMode && returnToStructureCell != null)
            path.addChild(WorkbenchTheme.button("返回结构格", returnToStructureCell));
        if (path == dialogPath && !poolsMode && returnToPool != null)
            path.addChild(WorkbenchTheme.button("返回配方池", () -> {
                var back = returnToPool; returnToPool = null; back.run();
            }));
        if (path == dialogPath && editableMachine()) {
            if (!section.equals("结构")) path.addChild(dialogUndo.setId("mmcr_dialog_undo"));
            path.addChildren(WorkbenchWorkspace.review(this::review).setId("mmcr_dialog_review"),
                    WorkbenchWorkspace.save(this::save).setId("mmcr_dialog_save"));
        }
        if (path == dialogPath) {
            path.addChild(WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "返回机器配置", () -> editorDialog.close()).setId("mmcr_dialog_back"));
        }
    }

    private void machineConfiguration() {
        var groups = row().setId("mmcr-machine-configuration")
            .layout(layout -> layout.widthPercent(100).gapColumn(10).gapRow(10).flexWrap(FlexWrap.WRAP));
        for (var branch : CapabilityBranch.values()) groups.addChild(configurationGroup(branch));
        machineHeading.text.setText(Component.literal(machineTitle()).withStyle(net.minecraft.ChatFormatting.BOLD));
        machineHeading.setId("mmcr_machine_title");
        machineHeading.style(style -> style.tooltips(Component.literal(effectiveMachineId())));
        home.addChildren(machineHeading,
            row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP)).addChildren(
                WorkbenchTheme.button(SMART_INTERFACES, () -> openMachinePage(SMART_INTERFACES)).setId("mmcr_machine_smart_interfaces"),
                WorkbenchTheme.button(UPGRADE_BINDINGS, () -> openMachinePage(UPGRADE_BINDINGS)).setId("mmcr_machine_bind_upgrades")), groups);
        if (returnToPool != null) home.addChild(WorkbenchTheme.button("返回配方池", () -> {
            var back = returnToPool; returnToPool = null; back.run();
        }));
    }

    private void openMachinePage(String page) {
        section = page;
        buildSection();
    }

    private void renderSmartInterfaces() {
        MmcrSmartInterfaces.render(content, opened, editableMachine(), this::changed, this::buildSection);
        editor.applyWorkbenchTheme(content);
    }

    private JsonArray upgradeCatalog() {
        return catalog.has("upgrades") ? catalog.getAsJsonArray("upgrades") : new JsonArray();
    }

    private static Set<String> declaredUpgradeEffects(JsonObject machine) {
        var effects = new LinkedHashSet<String>();
        if (machine.has("properties")) for (var entry : machine.getAsJsonArray("properties")) {
            var row = entry.getAsJsonObject();
            if (row.get("method").getAsString().equals("allowModifier") && row.get("editable").getAsBoolean()) {
                effects.add(row.getAsJsonArray("args").get(0).getAsString());
            }
        }
        return effects;
    }

    private Set<String> selectedUpgradeEffects() {
        var selected = declaredUpgradeEffects(opened);
        if (opened.has("upgradeAllow")) opened.getAsJsonObject("upgradeAllow").entrySet().forEach(change -> {
            if (change.getValue().getAsBoolean()) selected.add(change.getKey());
            else selected.remove(change.getKey());
        });
        return selected;
    }

    private void renderUpgradeBindings() {
        var available = MmcrUpgradeEditor.available(upgradeCatalog());
        var original = declaredUpgradeEffects(opened);
        var unmapped = new LinkedHashSet<>(original);
        unmapped.removeAll(available.keySet());
        unmapped.forEach(id -> available.put(id, id + "（尚无物品映射）"));
        boolean dynamic = opened.has("properties") && opened.getAsJsonArray("properties").asList().stream()
            .map(JsonElement::getAsJsonObject).anyMatch(row -> row.get("method").getAsString().equals("allowModifier")
                && !row.get("editable").getAsBoolean());
        var changes = opened.has("upgradeAllow") ? opened.getAsJsonObject("upgradeAllow").deepCopy() : new JsonObject();
        var selected = selectedUpgradeEffects();
        var sourceOwned = new LinkedHashSet<String>();
        for (var value : upgradeCatalog()) {
            var row = value.getAsJsonObject();
            if (row.has("structurePath") && row.has("id")) sourceOwned.add(row.get("id").getAsString());
        }
        var choice = WorkbenchDialogs.formChoices(available, selected, id -> {
            if (sourceOwned.contains(id) && selected.contains(id)) {
                message("此效果同时用于结构，由来源脚本维护授权。");
                return;
            }
            if (!selected.add(id)) selected.remove(id);
            if (original.contains(id) == selected.contains(id)) changes.remove(id);
            else changes.addProperty(id, selected.contains(id));
            if (changes.isEmpty()) opened.remove("upgradeAllow");
            else opened.add("upgradeAllow", changes);
            changed();
        }, "mmcr_upgrade_allow_row", available.size() > 5);
        if (dynamic) content.addChild(wrapped("此机器的升级绑定包含动态声明，由启动脚本维护。"));
        if (available.size() == unmapped.size()) content.addChild(wrapped("先在「升级物品」目录登记物品并保存。"));
        if (!available.isEmpty()) content.addChild(wrapped("共用同一效果的物品会一并绑定。"));
        content.addChild(choice.setActive(editableMachine() && !dynamic));
        editor.applyWorkbenchTheme(content);
    }

    private void saveUpgrades(Runnable afterSave) {
        request("source-upgrade-preview", upgrades.draft(), result -> WorkbenchSavePreview.show(
            editor, WorkbenchSavePreview.mmcr(result, catalog), result, () -> {
                request("source-save", MmcrSourceFiles.previewConfirmation(result), response -> {
                    upgrades.clear();
                    editor.clearSaveStatus();
                    refresh(afterSave);
                });
            }));
    }

    private void openMachineModule(Capability tab) {
        machineModule = tab;
        propertyCategory = "identity";
        propertyMethods = Set.of();
        section = MODULE_SETTINGS;
        buildSection();
    }

    private void showRecipeLevels() {
        var recipe = poolRecipes().get(selectedRecipe);
        if (recipe == null) return;
        closePoolRecipeDialog();
        var dialog = WorkbenchDialogs.form("配方等级条件").setAutoClose(false);
        dialog.setId("mmcr_recipe_module_level");
        renderRecipeLevels(WorkbenchDialogs.scrollForm(dialog), dialog);
        dialog.setOnClose(this::buildSection);
        dialog.addButton(WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "返回配方", dialog::close).setId("mmcr_recipe_module_back"));
        editor.applyWorkbenchTheme(dialog);
        dialog.show(getModularUI());
    }

    private void renderMachineModule(UIElement body) {
        if (!moduleRecipeContext.isBlank()) body.addChild(wrapped("配方 · " + moduleRecipeContext));
        String lock = capabilityLock(machineModule);
        if (lock != null) {
            body.addChild(wrapped(lock));
            return;
        }
        switch (machineModule) {
            case LEVEL -> {
                levelTypes(body);
                if (catalog.has("advancedRegistrations")) {
                    var pendingLevels = catalog.getAsJsonArray("advancedRegistrations").asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(row -> row.get("method").getAsString().equals("createLevel"))
                        .anyMatch(row -> MachineLevelRegistry.getLevel(ResourceLocation.parse(row.get("id").getAsString())) == null);
                    if (pendingLevels || !advancedRegistrations.isEmpty()) body.addChild(wrapped("可先布置等级方块，保存后重启应用等级注册。"));
                }
                addPlacement(body, StructureBrush.LEVEL, Capability.LEVEL);
            }
            default -> throw new IllegalStateException(machineModule.name());
        }
    }

    private void renderRecipeLevels(UIElement body, Dialog dialog) {
        var wrapper = poolRecipes().get(selectedRecipe);
        if (wrapper == null) return;
        body.clearAllChildren();
        var recipe = wrapper.getAsJsonObject("recipe");
        var requirements = recipe.has("requirements") ? recipe.getAsJsonArray("requirements").deepCopy() : new JsonArray();
        body.addChild(wrapped(selectedRecipe + " · " + poolName(poolFilter)));
        var owners = poolMachines(poolFilter);
        Runnable rebuild = () -> renderRecipeLevels(body, dialog);
        body.addChild(MachineDataForm.recipeConditionsEditor(requirements, body, next -> updatePoolField("requirements", next),
            "mmcr:level", rebuild, recipeLevelChoices(owners)));
        if (owners.isEmpty()) body.addChild(wrapped("此配方池还未绑定机器。"));
        for (var owner : owners) {
            String summary = recipeLevelSummary(owner, requirements);
            body.addChild(directoryButton(machineChoices().getOrDefault(owner, shortId(owner)) + " · " + summary, owner, false, () -> {
                dialog.setOnClose(null).close(); openRecipeMachineLevels(owner);
            }));
        }
    }

    private String recipeLevelSummary(String owner, JsonArray requirements) {
        if (requirements == null) return "配置等级方块";
        String key = "level_type";
        var needs = requirements.asList().stream().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
            .filter(entry -> entry.has(key)).map(entry -> entry.get(key).getAsString()).distinct().toList();
        if (needs.isEmpty()) return "配置等级方块";
        var actual = machineLevelTypes(owner);
        if (actual == null) return "查看结构槽位";
        var missing = needs.stream().filter(name -> !actual.contains(new JsonPrimitive(name))).toList();
        return missing.isEmpty() ? "等级槽位已就绪" : "缺少 " + String.join("、", missing);
    }

    private JsonArray machineLevelTypes(String owner) {
        if (owner.equals(machineId) && structure != null) return MmcrStructureDocument.levelTypes(structure.data());
        return catalog.getAsJsonArray("machines").asList().stream().map(JsonElement::getAsJsonObject)
            .filter(row -> row.get("id").getAsString().equals(owner)).findFirst()
            .map(row -> row.getAsJsonArray("levelTypes")).orElse(null);
    }

    private Map<String, List<String>> recipeLevelChoices(Set<String> owners) {
        var types = new LinkedHashSet<String>();
        for (String owner : owners) {
            var placed = machineLevelTypes(owner);
            if (placed != null) placed.forEach(type -> types.add(type.getAsString()));
        }
        types.addAll(registrationRows("createLevelType").keySet());
        MachineLevelRegistry.types().forEach(type -> types.add(type.id().toString()));
        var levels = registrationRows("createLevel");
        var result = new LinkedHashMap<String, List<String>>();
        for (String id : types) {
            var priorities = levelPriorities(id, levels);
            if (!priorities.isEmpty()) result.put(id, priorities.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList());
        }
        return result;
    }

    private void openRecipeMachineLevels(String owner) {
        String pool = poolFilter, recipe = selectedRecipe, category = poolCategory;
        boolean shared = sharedPools;
        Runnable open = () -> {
            poolsMode = false;
            moduleRecipeContext = recipe;
            returnToPool = () -> {
                moduleRecipeContext = "";
                poolsMode = true;
                sharedPools = shared;
                section = "配方池";
                poolFilter = pool;
                selectedRecipe = recipe;
                poolCategory = category;
                refreshDirectory(directoryQuery);
                showRecipeLevels();
            };
            openMachineModule(Capability.LEVEL);
        };
        if (owner.equals(machineId) && opened != null) open.run();
        else if (machineDirty) {
            message("当前机器有未保存的草稿。保存后可打开其他机器的配置。");
            showRecipeLevels();
        } else loadMachine(owner, false, open);
    }

    private void addPlacement(UIElement body, StructureBrush brush, Capability capability) {
        String lock = configurationLock(capability);
        body.addChild(WorkbenchTheme.button("布置或定位 · " + brush.title, () -> openStructure(brush, () -> openMachineModule(capability)))
            .setActive(lock == null));
        if (lock != null) body.addChild(wrapped(lock));
    }

    private Map<String, JsonObject> registrationRows(String method) {
        var rows = new TreeMap<String, JsonObject>();
        if (catalog.has("advancedRegistrations")) for (var value : catalog.getAsJsonArray("advancedRegistrations")) {
            var row = value.getAsJsonObject();
            if (row.get("method").getAsString().equals(method)) rows.put(row.get("id").getAsString(), row);
        }
        advancedRegistrations.values().stream().filter(row -> row.get("method").getAsString().equals(method))
            .forEach(row -> rows.put(row.get("id").getAsString(), row));
        return rows;
    }

    private void applyRegistration(JsonObject row) {
        stageRegistration(row);
        changed();
        buildSection();
    }

    private void stageRegistration(JsonObject row) {
        String key = row.get("method").getAsString() + " " + row.get("id").getAsString();
        advancedRegistrations.put(key, row);
    }

    private void levelTypes(UIElement body) {
        var declarations = registrationRows("createLevelType");
        var ids = new TreeSet<>(declarations.keySet());
        MachineLevelRegistry.types().forEach(type -> ids.add(type.id().toString()));
        body.addChild(sectionTitle("等级类型"));
        ids.forEach(id -> {
            var declaration = declarations.get(id);
            String detail = declaration == null ? "运行时注册" : declaration.has("displayName") && !declaration.get("displayName").getAsString().isBlank()
                ? declaration.get("displayName").getAsString() : declaration.has("path") ? declaration.get("path").getAsString() : id;
            body.addChild(directoryButton(id, detail, advancedRegistrations.containsKey("createLevelType " + id), () -> showLevelType(id)));
        });
        body.addChild(WorkbenchTheme.button("添加等级类型", () ->
            MmcrRegistrationEditor.show(body, "createLevelType", null, ids, "", 0, this::applyRegistration)));
    }

    private void showLevelType(String id) {
        var dialog = WorkbenchDialogs.list("等级档位 · " + id);
        dialog.setId("mmcr_level_type");
        var body = WorkbenchDialogs.scrollForm(dialog);
        renderLevelType(body, id);
        dialog.addButton(WorkbenchTheme.button("返回等级设计", dialog::close));
        editor.applyWorkbenchTheme(dialog);
        dialog.show(getModularUI());
    }

    private void renderLevelType(UIElement body, String id) {
        body.clearAllChildren();
        var types = registrationRows("createLevelType");
        var type = types.get(id);
        var levels = registrationRows("createLevel");
        var nativeLevels = MachineLevelRegistry.levelsForType(ResourceLocation.parse(id));
        var used = new TreeSet<>(levels.keySet());
        MachineLevelRegistry.types().forEach(registered -> MachineLevelRegistry.levelsForType(registered.id())
            .forEach(level -> used.add(level.id().toString())));
        Consumer<JsonObject> apply = row -> {
            applyRegistration(row);
            renderLevelType(body, id);
        };
        if (type != null && !type.has("ambiguous")) body.addChild(WorkbenchTheme.button("编辑等级类型", () ->
            MmcrRegistrationEditor.show(body, "createLevelType", type, types.keySet(), "", 0, apply)));
        else body.addChild(wrapped(type == null ? "等级类型由模组或动态来源注册。" : "等级类型来源不唯一。"));
        body.addChild(sectionTitle("等级档位"));
        var ids = new TreeSet<String>();
        nativeLevels.forEach(level -> ids.add(level.id().toString()));
        levels.forEach((levelId, row) -> {
            if (row.has("type") && id.equals(row.get("type").getAsString())) ids.add(levelId);
        });
        if (ids.isEmpty()) body.addChild(wrapped("此类型还没有档位。"));
        ids.forEach(levelId -> {
            var level = levels.get(levelId);
            if (level == null || level.has("ambiguous")) {
                var registered = MachineLevelRegistry.getLevel(ResourceLocation.parse(levelId));
                body.addChild(wrapped(levelId + (registered == null ? "" : " · 优先级 " + registered.priority()) + " · 来源只读"));
            } else body.addChild(directoryButton(levelId, "优先级 " + (level.has("priority") ? level.get("priority").getAsString() : "0"),
                advancedRegistrations.containsKey("createLevel " + levelId), () ->
                    MmcrRegistrationEditor.show(body, "createLevel", level, used, id, 0, apply)));
        });
        body.addChild(WorkbenchTheme.button("添加等级档位", () ->
            MmcrRegistrationEditor.show(body, "createLevel", null, used, id, nextLevelPriority(id), apply)));
        editor.applyWorkbenchTheme(body);
    }

    private int nextLevelPriority(String type) {
        var priorities = levelPriorities(type, registrationRows("createLevel"));
        int highest = priorities.values().stream().mapToInt(Integer::intValue).max().orElse(-1);
        if (highest < Integer.MAX_VALUE) return Math.max(0, highest + 1);
        var used = new HashSet<>(priorities.values());
        int available = 0;
        while (used.contains(available)) available++;
        return available;
    }

    private static Map<String, Integer> levelPriorities(String type, Map<String, JsonObject> declarations) {
        var priorities = new TreeMap<String, Integer>();
        MachineLevelRegistry.levelsForType(ResourceLocation.parse(type)).forEach(level -> priorities.put(level.id().toString(), level.priority()));
        declarations.forEach((id, row) -> {
            if (row.has("ambiguous")) return;
            priorities.remove(id);
            if (row.has("type") && row.get("type").getAsString().equals(type))
                priorities.put(id, row.has("priority") ? row.get("priority").getAsInt() : 0);
        });
        return priorities;
    }

    private Consumer<String> dialogRequestError;

    private void dialogRequest(String action, JsonObject data, Label error, Consumer<JsonObject> success) {
        if (pending != 0) return;
        error.setText(Component.empty());
        dialogRequestError = text -> error.setText(Component.literal(text));
        request(action, data, success);
    }

    private void machineSettings() {
        openProperties("identity");
    }

    private void machineActions() {
        if (!editableMachine()) return;
        var actions = row().layout(layout -> layout.gapAll(4).flexWrap(FlexWrap.WRAP));
        if (creationDraft == null) actions.addChild(WorkbenchTheme.button("复制机器", () -> createMachine(machineId)).setActive(structure != null));
        actions.addChild(WorkbenchTheme.button(creationDraft == null ? "删除机器" : "放弃新机草稿", () -> {
            if (creationDraft == null) deleteMachine(machineId);
            else confirmDiscard(() -> { clearMachine(); renderWorkspace(); message(draftStatus()); });
        }).addClass("danger").setActive(editableMachine()));
        inspector.addChild(actions);
    }

    private UIElement divider() {
        return new UIElement().style(style -> style.backgroundTexture(new ColorRectTexture(0x88000000 | (WorkbenchTheme.DIVIDER & 0xffffff))));
    }

    private UIElement configurationGroup(CapabilityBranch branch) {
        var branchCard = column().setId("mmcr_branch_" + branch.name().toLowerCase(Locale.ROOT))
            .layout(layout -> layout.flexGrow(1).flexShrink(1).paddingAll(8).gapAll(3));
        branchCard.style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(WorkbenchTheme.EDITOR_COLOR)));
        branchCard.addChild(sectionTitle(branch.title).layout(layout -> layout.marginBottom(4)));
        for (var capability : branch.choices) {
            boolean enabled = installed(capability);
            String reason = isIndependentModule(capability) ? null : configurationLock(capability);
            String title = capability.title;
            var node = row().layout(layout -> layout.widthPercent(100).height(24)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));

            var button = WorkbenchTheme.button(title, () -> configureCapability(capability));
            button.setId("mmcr_capability_" + capability.key());
            button.layout(layout -> layout.flex(1).minWidth(0).height(22).paddingHorizontal(6));
            button.text.layout(layout -> layout.widthPercent(100));
            button.text.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).adaptiveWidth(false)
                .textAlignHorizontal(com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT));
            button.style(style -> style.tooltips(Component.literal(reason == null ? capability.detail : reason)));
            button.setActive(reason == null);
            if (enabled && !capability.hasSwitch()) button.addClass("selected");
            node.addChild(button);
            if (capability.hasSwitch()) node.addChild(capabilitySwitch(capability, enabled).layout(layout -> layout.marginLeft(4)));
            branchCard.addChild(node);
        }
        branchCard.layout(layout -> layout.width(206).minWidth(0));
        return branchCard;
    }

    private Switch capabilitySwitch(Capability capability, boolean enabled) {
        String blocked = capabilityLock(capability);
        String setting = capability.title;
        String hint = blocked != null ? blocked : (enabled ? "关闭" : "启用") + setting;
        var toggle = new Switch().setOn(enabled, false);
        toggle.setId("mmcr_switch_" + capability.key());
        toggle.setActive(blocked == null);
        toggle.style(style -> style.tooltips(Component.literal(hint)));
        toggle.setOnSwitchChanged(next -> { toggle.setOn(enabled, false); toggleCapability(capability, next); });
        return toggle;
    }

    private boolean installed(Capability capability) {
        return switch (capability) {
            case GEOMETRY -> true;
            case POOLS, RECIPES -> !bindings.isEmpty();
            case EXPANSION -> duties().contains(Duty.EXPANDABLE);
            case HOST -> duties().contains(Duty.HOST);
            case MODULE -> duties().contains(Duty.MODULE);
            case THREADS, PARALLEL -> configured(capability.flag());
            case TOOLTIP -> controllerTooltip().filter(row -> row.get("editable").getAsBoolean())
                .map(row -> values(row).asList().stream().anyMatch(line -> !line.getAsString().isBlank())).orElse(false);
            case APPEARANCE, SOUNDS -> Arrays.stream(presentationMethods(capability)).anyMatch(this::configured);
            default -> capability.brushes.stream().anyMatch(this::hasBrush);
        };
    }



    private boolean hasBrush(StructureBrush brush) {
        if (structure == null) return false;
        return structure.hasPredicate(brushMatcher(brush));
    }

    private static java.util.function.Predicate<JsonObject> brushMatcher(StructureBrush brush) {
        var predicate = partPredicate(brush);
        BlockPredicate matcher = switch (brush) {
            case LEVEL -> null;
            default -> !brush.available() ? null : MmcrStructureEditor.decode(predicate, 0);
        };
        return cell -> {
            String type = cell.get("type").getAsString();
            if (type.equals(brush.predicate)) return true;
            if (matcher == null || !Set.of("block", "state").contains(type)) return false;
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(cell.get("id").getAsString()));
            return !block.defaultBlockState().isAir() && matcher.matches(block.defaultBlockState());
        };
    }

    private List<JsonObject> propertyRows() {
        return opened.getAsJsonArray("properties").asList().stream().map(JsonElement::getAsJsonObject).toList();
    }

    private boolean configured(String method) {
        return propertyRows().stream().filter(property -> !removed(property) && method.equals(property.get("method").getAsString()))
            .filter(property -> property.get("index").getAsInt() >= 0 || arguments.containsKey(property.get("index").getAsInt()))
            .reduce((first, last) -> last).filter(property -> property.has("args") && !values(property).contains(new JsonPrimitive(false))
                && values(property).asList().stream().noneMatch(value -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().isBlank()))
            .isPresent();
    }

    private String capabilityLock(Capability capability) {
        if (Set.of(Capability.GEOMETRY, Capability.POOLS, Capability.RECIPES).contains(capability)) return null;
        if (!editableMachine() || opened.has("readOnlyReason")) return "该机器的启动声明由脚本或模组维护。";
        if (capability == Capability.HOST && duties().contains(Duty.MODULE)) return "与已添加的「附属模块」互斥。";
        if (capability == Capability.MODULE && duties().contains(Duty.HOST)) return "与已添加的「模块主机」互斥。";
        if (capability == Capability.HOST && !installed(capability) && registeredModules().isEmpty())
            return "请先创建并保存一台附属模块机器。";
        if (capability == Capability.TOOLTIP && propertyRows().stream().anyMatch(row ->
            !removed(row) && row.get("method").getAsString().equals("controllerSpec"))) return "控制器规格由来源脚本设置。";
        if ((switch (capability) { case EXPANSION, HOST, MODULE, LEVEL -> true; default -> false; }) && structure == null)
            return "此设置需要可编辑的机器结构。";
        var controlled = switch (capability) {
            case HOST, MODULE -> Set.of("role", "host", "module");
            case EXPANSION -> Set.of("expandableStructure");
            case THREADS -> Set.of("allowMultithreading", "factoryThreads");
            case PARALLEL -> Set.of("allowParallelism", "maxParallelism", "maxParallelAmount");
            case TOOLTIP -> Set.of("controllerTooltip");
            default -> Set.<String>of();
        };
        if (propertyRows().stream().anyMatch(row -> controlled.contains(row.get("method").getAsString()) && !row.get("editable").getAsBoolean()))
            return "此设置包含动态声明，请在来源文件中编辑。";
        if (!capability.brushes.isEmpty() && capability.brushes.stream().noneMatch(StructureBrush::available))
            return "当前没有可用部件。";
        return null;
    }

    private String configurationLock(Capability capability) {
        String reason = capabilityLock(capability);
        if (reason != null) return reason;
        if (capability == Capability.LEVEL && recipeLevelChoices(Set.of()).isEmpty())
            return "请先添加等级类型和档位。";
        if (capability == Capability.RECIPES && bindings.isEmpty()) return "请先绑定一个配方池。";
        if (capability.hasSwitch() && !installed(capability)) return "请先打开「" + capability.title + "」旁的开关。";
        return null;
    }


    private static boolean isIndependentModule(Capability capability) {
        return capability == Capability.LEVEL;
    }

    private void configureCapability(Capability capability) {
        if (isIndependentModule(capability)) {
            openMachineModule(capability);
            return;
        }
        if (configurationLock(capability) != null) return;
        switch (capability) {
            case POOLS -> showBindings();
            case RECIPES -> {
                if (bindings.size() == 1 && poolIds().contains(bindings.get(0).getAsString())) showPool(bindings.get(0).getAsString(), false);
                else { section = "选择配方池"; buildSection(); }
            }
            case GEOMETRY -> openStructure(StructureBrush.BLOCK);
            case LEVEL -> throw new IllegalStateException(capability.name());
            case APPEARANCE -> openProperties("appearance");
            case TOOLTIP -> editControllerTooltip();
            case SOUNDS -> openProperties("sounds");
            case MODULE, HOST -> openProperties("modules");
            case THREADS -> openProperties("runtime", "factoryThreads");
            case PARALLEL -> openProperties("runtime", "maxParallelAmount", "maxParallelism");
            case EXPANSION -> structureStages();
        }
    }

    private static String[] presentationMethods(Capability capability) {
        return MmcrStartupSource.literalMethods().stream().filter(method -> !method.equals("controllerTooltip")).filter(method -> {
            String group = MmcrStartupSource.group(method);
            return capability == Capability.SOUNDS ? group.equals("sounds") : Set.of("appearance", "controller").contains(group);
        }).toArray(String[]::new);
    }

    private Optional<JsonObject> controllerTooltip() {
        return propertyRows().stream().filter(row -> !removed(row) && row.get("method").getAsString().equals("controllerTooltip"))
            .reduce((first, last) -> last);
    }

    private void editControllerTooltip() {
        var declaration = controllerTooltip();
        String current = declaration.map(row -> String.join("\n", values(row).asList().stream().map(JsonElement::getAsString).toList()))
            .orElse("");
        MmcrTooltipEditor.show(this, current, text -> {
            if (text.equals(current)) return;
            var next = new JsonArray();
            for (String line : text.split("\n", -1)) next.add(line);
            if (declaration.isPresent()) arguments.put(declaration.get().get("index").getAsInt(), next.toString());
            else addDraftProperty("controllerTooltip", next);
            changed();
            buildSection();
        });
    }

    private void toggleCapability(Capability capability, boolean enable) {
        String reason = capabilityLock(capability);
        if (reason != null) { message(reason); return; }
        if (!capability.flag().isEmpty()) {
            setProperty(capability.flag(), literals(enable));
            changed(); buildSection();
            return;
        }
        if (!enable) { removeDuty(capability); return; }
        switch (capability) {
            case EXPANSION -> installDuty("expandableStructure", literals(true));
            case MODULE -> installDuty("module", literals(true));
            case HOST -> {
                var modules = registeredModules();
                WorkbenchDialogs.choose(this, "mmcr_first_module_picker", "启用模块主机", "启用",
                    "选择首个允许接入的模块。", modules, null, id -> {
                        var selected = new JsonArray(); selected.add(id);
                        installDuty("host", selected); buildSection();
                    });
                return;
            }
            default -> throw new IllegalArgumentException(capability.name());
        }
        buildSection();
    }


    private void installDuty(String method, JsonArray args) {
        if (method.equals("host") || method.equals("module")) removeProperties(Set.of("role", "host", "module"));
        setProperty(method, args);
        changed();
    }

    private void removeDuty(Capability capability) {
        String requirement = switch (capability) {
            case EXPANSION -> structure.stages().size() > 1 ? "请先在结构中整理到一个阶段。" : null;
            case HOST, MODULE -> hasBrush(StructureBrush.COUPLER) ? "请先在结构中移除耦合器。" : null;
            default -> throw new IllegalArgumentException(capability.name());
        };
        if (requirement != null) { message(requirement); return; }
        var methods = switch (capability) {
            case EXPANSION -> Set.of("expandableStructure");
            case HOST, MODULE -> Set.of("role", "host", "module");
            default -> throw new IllegalArgumentException(capability.name());
        };
        String detail = "移除该能力及对应启动配置？";
        Dialog.showCheckBox("移除" + capability.title, detail, accepted -> {
            if (accepted) {
                removeProperties(methods);
                changed();
                showMachineConfiguration();
            }
        }).show(getModularUI());
    }

    private void removeProperties(Set<String> methods) {
        var matches = propertyRows().stream().filter(property -> !removed(property) && methods.contains(property.get("method").getAsString())).toList();
        if (matches.stream().anyMatch(property -> !property.get("editable").getAsBoolean()))
            throw new IllegalArgumentException("此设置包含动态脚本声明，请在源文件中编辑。");
        for (var property : matches) {
            int index = property.get("index").getAsInt();
            arguments.remove(index);
            if (index >= 0) property.addProperty("remove", true);
            else opened.getAsJsonArray("properties").remove(property);
        }
    }

    private void setProperty(String method, JsonArray args) {
        var property = propertyRows().stream().filter(row -> !removed(row) && method.equals(row.get("method").getAsString()))
            .reduce((first, last) -> last).orElse(null);
        if (property == null) addDraftProperty(method, args);
        else if (property.get("editable").getAsBoolean()) arguments.put(property.get("index").getAsInt(), args.toString());
        else throw new IllegalArgumentException("该属性由动态脚本声明，请在源文件中编辑。");
    }

    private static JsonArray literals(Object... values) {
        var args = new JsonArray();
        for (var value : values) {
            if (value instanceof Boolean flag) args.add(flag);
            else args.add((Number) value);
        }
        return args;
    }

    private void openProperties(String category, String... methods) {
        propertyCategory = category;
        propertyMethods = Set.of(methods);
        section = "属性";
        buildSection();
    }

    private void openStructure(StructureBrush brush) {
        openStructure(brush, null);
    }

    private void openStructure(StructureBrush brush, Runnable back) {
        structureEntryBrush = brush;
        returnFromStructure = back;
        clearCellSelection();
        section = "结构";
        buildSection();
    }
    private String effectiveMachineId() { return renamedMachine.isBlank() ? machineId : renamedMachine; }

    private void renameMachine() {
        var used = machineChoices().keySet();
        Dialog.stringEditorDialog("修改机器 ID · 已放置方块需迁移", effectiveMachineId(), value -> validId(value)
            && (value.equals(machineId) || !used.contains(value)), id -> {
                renamedMachine = id.equals(machineId) ? "" : id;
                changed(); buildSection();
            }).show(getModularUI());
    }
    private boolean editableMachine() { return opened != null && (creationDraft != null || opened.has("startupHash")); }
    private static boolean removed(JsonObject declaration) { return declaration.has("remove") && declaration.get("remove").getAsBoolean(); }
    private JsonArray values(JsonObject declaration) {
        var edited = arguments.get(declaration.get("index").getAsInt());
        return edited == null ? declaration.getAsJsonArray("args") : JsonParser.parseString(edited).getAsJsonArray();
    }
    private static Label wrapped(String text) {
        var result = label(Component.literal(text));
        result.textStyle(style -> style.textWrap(TextWrap.WRAP));
        result.layout(layout -> layout.widthPercent(100));
        return result;
    }
    private EnumSet<Duty> duties() {
        var result = EnumSet.noneOf(Duty.class);
        if (opened == null || !opened.has("properties")) return result;
        for (var value : opened.getAsJsonArray("properties")) {
            var declaration = value.getAsJsonObject();
            if (removed(declaration) || !declaration.has("args") || !declaration.get("editable").getAsBoolean()) continue;
            int index = declaration.get("index").getAsInt();
            if (index < 0 && !arguments.containsKey(index)) continue;
            var args = values(declaration);
            var first = args.isEmpty() ? JsonNull.INSTANCE : args.get(0);
            switch (declaration.get("method").getAsString()) {
                case "role" -> {
                    if (!first.isJsonNull() && "HOST".equalsIgnoreCase(first.getAsString())) result.add(Duty.HOST);
                    if (!first.isJsonNull() && "MODULE".equalsIgnoreCase(first.getAsString())) result.add(Duty.MODULE);
                }
                case "host" -> { if (!args.isEmpty()) result.add(Duty.HOST); }
                case "module" -> { if (args.isEmpty() || new JsonPrimitive(true).equals(first)) result.add(Duty.MODULE); }
                case "expandableStructure" -> { if (args.isEmpty() || new JsonPrimitive(true).equals(first)) result.add(Duty.EXPANDABLE); }
            }
        }
        return result;
    }
    private JsonObject addDraftProperty(String method, JsonArray args) {
        var properties = opened.getAsJsonArray("properties");
        int index = -1;
        for (var value : properties) index = Math.min(index, value.getAsJsonObject().get("index").getAsInt() - 1);
        var declaration = new JsonObject(); declaration.addProperty("index", index); declaration.addProperty("method", method);
        declaration.addProperty("group", dev.recipecanvas.mmcr.design.MmcrStartupSource.group(method)); declaration.addProperty("editable", true);
        declaration.add("args", new JsonArray()); properties.add(declaration); arguments.put(index, args.toString());
        return declaration;
    }
    private Map<String, String> machineChoices() {
        var choices = new TreeMap<String, String>();
        MachineRegistry.effectiveSnapshot().forEach((id, machine) -> choices.put(id.toString(), machine.displayName().getString()));
        if (catalog.has("machines")) catalog.getAsJsonArray("machines").forEach(value -> {
            var item = value.getAsJsonObject(); String id = item.get("id").getAsString();
            if (item.has("displayNameKey")) choices.put(id, resolveMachineName(id, item.get("displayNameKey").getAsString()));
            else choices.computeIfAbsent(id, ignored -> resolveMachineName(id, ""));
        });
        if (opened != null) {
            var declaration = machineNameDeclaration();
            if (machineNameDraft != null) {
                choices.put(machineId, resolveMachineName(effectiveMachineId(), machineNameDraft));
            } else if (declaration != null && declaration.get("editable").getAsBoolean()) {
                choices.put(machineId, resolveMachineName(effectiveMachineId(), values(declaration).get(0).getAsString()));
            } else {
                choices.putIfAbsent(machineId, resolveMachineName(effectiveMachineId(), ""));
            }
        }
        choices.replaceAll((id, name) -> name.equals(id) ? shortId(id) : name);
        return choices;
    }

    private static String shortId(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private JsonObject machineNameDeclaration() {
        return propertyRows().reversed().stream().filter(row -> !removed(row)
                && MmcrStartupSource.isDisplayNameMethod(row.get("method").getAsString())).findFirst().orElse(null);
    }

    private static String resolveMachineName(String machine, String key) {
        if (!key.isBlank()) return Language.getInstance().getOrDefault(key);
        var id = ResourceLocation.parse(machine);
        var language = Language.getInstance();
        var defaultKey = MachineRegistration.defaultDisplayNameKey(id);
        return language.getOrDefault(defaultKey, shortId(machine));
    }

    private UIElement machineNameField() {
        var declaration = machineNameDeclaration();
        if (!editableMachine() || opened.has("readOnlyReason") || declaration != null && !declaration.get("editable").getAsBoolean()) {
            return fieldGroup("recipe_canvas.machine.property.machineName", wrapped(machineTitle()));
        }
        String initial = declaration == null ? "" : values(declaration).get(0).getAsString();
        var input = textField(machineNameDraft == null ? initial : machineNameDraft, text -> {
            String value = text.strip();
            machineNameDraft = initial.equals(value) ? null : value;
            changed();
            machineHeading.text.setText(Component.literal(machineTitle()).withStyle(net.minecraft.ChatFormatting.BOLD));
            refreshDirectory(directoryQuery);
        });
        input.setId("mmcr_machine_name");
        return fieldGroup("recipe_canvas.machine.property.machineName", input);
    }

    private UIElement controllerNameField() {
        var translation = opened.getAsJsonObject("controllerName");
        if (translation != null && editableMachine() && !opened.has("readOnlyReason")) {
            String keyText = translation.get("key").getAsString();
            String initial = translation.has("text") ? translation.get("text").getAsString()
                    : Language.getInstance().getOrDefault(keyText, registeredControllerName());
            var input = textField(controllerNameDraft == null ? initial : controllerNameDraft, text -> {
                String value = text.strip();
                controllerNameDraft = initial.equals(value) ? null : value;
                changed();
            });
            input.setId("mmcr_controller_name");
            var key = wrapped(keyText);
            key.setId("mmcr_controller_translation_key");
            return fieldGroup("recipe_canvas.machine.property.controllerName", column().layout(layout -> layout.widthPercent(100).gapAll(3))
                    .addChildren(input, key, wrapped(translation.get("path").getAsString())));
        }
        return fieldGroup("recipe_canvas.machine.property.controllerName", wrapped(opened.has("controllerNameError")
                ? opened.get("controllerNameError").getAsString() : registeredControllerName()));
    }

    private String registeredControllerName() {
        var id = ResourceLocation.tryParse(machineId);
        if (id == null || !cn.howxu.mmcr.registry.ModBlocks.hasControllerFor(id)) return "";
        var block = cn.howxu.mmcr.registry.ModBlocks.controllerFor(id);
        if (!block.isBound()) return "";
        var stack = block.get().asItem().getDefaultInstance();
        String name = stack.getHoverName().getString();
        return name.equals(stack.getDescriptionId()) ? machineTitle() + " · 控制器" : name;
    }

    private String materialName(ItemStack stack) {
        String name = stack.getHoverName().getString();
        if (!name.equals(stack.getDescriptionId())) return name;
        var id = ResourceLocation.tryParse(machineId);
        if (id == null || !cn.howxu.mmcr.registry.ModBlocks.hasControllerFor(id)) return name;
        var block = cn.howxu.mmcr.registry.ModBlocks.controllerFor(id);
        if (!block.isBound() || !stack.is(block.get().asItem())) return name;
        if (controllerNameDraft != null && !controllerNameDraft.isBlank()) return controllerNameDraft;
        var translation = opened.getAsJsonObject("controllerName");
        if (translation != null && translation.has("text") && !translation.get("text").getAsString().isBlank())
            return translation.get("text").getAsString();
        return registeredControllerName();
    }
    private UIElement hostBindingField() {
        String method = "host";
        var selected = new JsonArray(); var seen = new HashSet<String>();
        for (var value : opened.getAsJsonArray("properties")) {
            var declaration = value.getAsJsonObject();
            if (!declaration.get("method").getAsString().equals(method) || declaration.has("remove") && declaration.get("remove").getAsBoolean()) continue;
            int index = declaration.get("index").getAsInt();
            var args = arguments.containsKey(index) ? JsonParser.parseString(arguments.get(index)).getAsJsonArray() : declaration.getAsJsonArray("args");
            for (var id : args) if (!id.getAsString().isBlank() && seen.add(id.getAsString())) selected.add(id.deepCopy());
        }
        return WorkbenchDialogs.machines("recipe_canvas.machine.property." + method, selected, registeredModules(), machineId, next -> {
            if (next.isEmpty() || next.asList().stream().anyMatch(value -> !registeredModules().containsKey(value.getAsString()))) {
                message("主机至少需要一个已保存或已注册的附属模块"); return;
            }
            var properties = opened.getAsJsonArray("properties");
            int index = -1;
            for (var value : properties) {
                var declaration = value.getAsJsonObject(); int existing = declaration.get("index").getAsInt();
                index = Math.min(index, existing - 1);
                if (declaration.get("method").getAsString().equals(method)) { declaration.addProperty("remove", true); arguments.remove(existing); }
            }
            properties.asList().removeIf(value -> value.getAsJsonObject().get("method").getAsString().equals(method) && value.getAsJsonObject().get("index").getAsInt() < 0);
            var declaration = new JsonObject(); declaration.addProperty("index", index); declaration.addProperty("method", method);
            declaration.addProperty("group", MmcrStartupSource.group(method)); declaration.addProperty("editable", true);
            var blank = new JsonArray(); blank.add(""); declaration.add("args", blank);
            properties.add(declaration); arguments.put(index, next.toString());
            changed(); buildSection();
        });
    }
    private void showAppearance() {
        var rows = new LinkedHashMap<String, JsonObject>();
        for (var row : propertyRows()) {
            if (!removed(row)) rows.put(row.get("method").getAsString(), row);
        }
        boolean spec = rows.containsKey("controllerSpec");
        var properties = new LinkedHashMap<String, MmcrAppearanceView.Property>();
        for (String method : MmcrAppearanceView.METHODS) {
            if (spec && method.startsWith("controller")) continue;
            var row = rows.get(method);
            if (row == null) continue;
            if (!row.get("editable").getAsBoolean()) {
                properties.put(method, new MmcrAppearanceView.Property("", null));
                continue;
            }
            String stored = values(row).get(0).getAsString();
            properties.put(method, new MmcrAppearanceView.Property(stored, next -> {
                var args = values(row).deepCopy();
                args.set(0, new JsonPrimitive(next));
                arguments.put(row.get("index").getAsInt(), args.toString());
                changed();
                buildSection();
            }));
        }
        content.addChild(new MmcrAppearanceView(ResourceLocation.parse(machineId), spec, appearanceState, pickedBlocks, properties));
    }

    private void structure(UIElement orientation) {
        structureOrientation = orientation;
        if (structure == null) {
            content.addChild(wrapped("此结构由脚本或模组维护，仅提供运行时预览。"));
            if (opened.has("readOnlyReason")) content.addChild(wrapped(opened.get("readOnlyReason").getAsString()));
            addRuntimePreview();
            return;
        }
        stage = Math.min(stage, structure.stages().size() - 1);
        var controls = row().layout(layout -> layout.gapAll(3).flexWrap(FlexWrap.WRAP));
        controls.addChildren(WorkbenchTheme.icon(WorkbenchTheme.Glyph.UNDO, "撤销结构修改 · Ctrl+Z", this::undoStructure).setId("mmcr_structure_undo").setActive(structure.canUndo()),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.REDO, "重做结构修改", () -> { structure.redo(); reconcileStructureStage(); changed(); buildSection(); }).setId("mmcr_structure_redo").setActive(structure.canRedo()),
            WorkbenchTheme.button("调整尺寸", this::structureSize).setId("mmcr_layout_size"),
            WorkbenchTheme.button("旋转与镜像", this::layoutActions).setId("mmcr_layout_actions"),
            WorkbenchTheme.button("导入机器结构", this::importStructure));
        if (duties().contains(Duty.EXPANDABLE)) controls.addChild(WorkbenchTheme.button("管理阶段", this::structureStages));
        content.addChildren(controls, label(Component.literal("左键选中 · Shift＋左键多选 · 左键拖动旋转视角 · 右键拖动平移 · 滚轮缩放 · 右键单击删除")));
        if (structureEntryBrush == StructureBrush.LEVEL) placementLocations(structureEntryBrush);
        int previewLimit = MmcrStructureLimits.previewLimit();
        int syncLimit = catalog.has("structureSyncLimit") ? catalog.get("structureSyncLimit").getAsInt() : MmcrStructureLimits.syncLimit();
        long entries = MmcrStructureLimits.staticEntries(structure.stages());
        long dynamic = opened.has("dynamicSyncEntries") ? opened.get("dynamicSyncEntries").getAsLong() : 0L;
        content.addChild(wrapped("静态匹配条目 " + entries + (dynamic > 0 ? " · 已加载动态模板 " + dynamic : "")
            + " / 服务端同步上限 " + syncLimit + " · 原生预览上限 " + previewLimit));
        boolean sliced = MmcrStructureLimits.entries(structure.stage(stage)) > previewLimit;
        int pageLength = Math.max(1, previewLimit - 1);
        if (sliced) {
            int height = structure.size(stage)[1];
            if (draftY < 0) draftY = structure.anchor(stage)[1];
            draftY = Math.min(draftY, height - 1);
            var targetLayer = intField(draftY + 1, 1, height, ignored -> {});
            var yControls = row().layout(layout -> layout.gapAll(3).alignItems(dev.vfyjxf.taffy.style.AlignItems.END));
            var layerField = fieldGroup("Y 层（1–" + height + "）", targetLayer).layout(layout -> layout.width(95));
            yControls.addChildren(WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "上一层", () -> selectDraftLayer(draftY - 1)).setActive(draftY > 0),
                layerField,
                WorkbenchTheme.button("定位", () -> {
                    try { selectDraftLayer(Integer.parseInt(targetLayer.getText()) - 1); }
                    catch (NumberFormatException invalid) { message("请输入层号。"); }
                }),
                WorkbenchTheme.icon(WorkbenchTheme.Glyph.NEXT, "下一层", () -> selectDraftLayer(draftY + 1)).setActive(draftY + 1 < height));
            content.addChild(yControls);
            int count = MmcrStructureLimits.layerEntries(structure.stage(stage), draftY);
            int pages = Math.max(1, Math.ceilDiv(count, pageLength));
            draftLayerPage = Math.min(draftLayerPage, pages - 1);
            if (pages > 1) {
                var page = row().layout(layout -> layout.gapAll(4));
                page.addChildren(WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "上一段", () -> changeDraftLayerPage(draftLayerPage - 1)).setActive(draftLayerPage > 0),
                    label(Component.literal("本层区段 " + (draftLayerPage + 1) + " / " + pages)),
                    WorkbenchTheme.icon(WorkbenchTheme.Glyph.NEXT, "下一段", () -> changeDraftLayerPage(draftLayerPage + 1)).setActive(draftLayerPage + 1 < pages));
                content.addChild(page);
            }
        }
        var machine = MachineRegistry.getMachine(ResourceLocation.parse(machineId));
        if (machine == null && creationDraft != null && creationDraft.has("template"))
            machine = MachineRegistry.getMachine(ResourceLocation.parse(creationDraft.get("template").getAsString()));
        var isLiteralPart = MmcrStructureEditor.literalParts();
        int canvasStage = stage;
        structurePreview = new DraftStructurePreview(machine, structure, canvasStage, sliced ? draftY : -1,
            draftLayerPage * pageLength, pageLength, (position, face, erase, extend) -> {
            if (canvasStage != stage) return;
            int[] anchor = structure.anchor(canvasStage);
            var target = position.offset(anchor[0], anchor[1], anchor[2]);
            if (erase) {
                var predicate = structure.predicate(canvasStage, target);
                if (predicate != null && cellType(predicate) == StructureBrush.CUSTOM
                        && MmcrStructureEditor.optionalParts(predicate, isLiteralPart) == null) {
                    message("此格匹配规则由原定义维护"); return;
                }
                applyCellEdit(() -> {
                    structure.paint(canvasStage, target.getX(), target.getY(), target.getZ(), null);
                    clearCellSelection();
                });
                return;
            }
            if (!extend) selectedCells.clear();
            else {
                if (!editableBatchCell(target)) { message("该格无法加入批量修改"); return; }
                if (selectedCells.isEmpty() && selectedCell != null && editableBatchCell(selectedCell)) selectedCells.add(selectedCell);
                if (!selectedCells.remove(target)) selectedCells.add(target);
            }
            selectedCell = extend && selectedCells.isEmpty() ? null : extend ? selectedCells.getLast() : target;
            selectedFace = target.equals(selectedCell) ? face : Direction.UP;
            selectSameCells = false;
            refreshCellInspector();
        });
        structurePreview.restoreView(viewState); if (!sliced) structurePreview.restoreLayer(layer);
        if (structureHighlights) structurePreview.controls().togglePositionHighlights();
        var canvas = column().layout(layout -> layout.width(0).flex(1).minWidth(0).gapAll(4));
        fitStructurePreview(structurePreview);
        cellTools.removeSelf();
        canvas.addChildren(previewControls(structurePreview, sliced), cellTools, structurePreview);
        var properties = column().layout(layout -> layout.widthPercent(37).maxWidth(242).flexShrink(0));
        WorkbenchWorkspace.inspectorSurface(properties);
        content.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(8)).addChildren(canvas, properties));
        cellInspector.layout(layout -> layout.widthPercent(100).gapAll(4));
        cellInspector.removeSelf();
        properties.addChild(cellInspector);
        refreshCellInspector();
        controls.addChild(WorkbenchTheme.button("机器结构设置", () -> machineStructureSettings(orientation)));
    }

    private void fitStructurePreview(DraftStructurePreview preview) {
        preview.addEventListener(UIEvents.TICK, event -> {
            if (dialogScroll == null || preview != structurePreview) return;
            float available = dialogScroll.viewPort.getContentHeight();
            if (available <= 0) return;
            float toolbarHeight = preview.getPositionY() - dialogScroll.viewContainer.getPositionY();
            int height = Math.max(110, (int) (available - toolbarHeight - 6));
            if (Math.abs(preview.getSizeHeight() - height) >= 1) preview.layout(layout -> layout.height(height));
        });
    }

    private void undoStructure() {
        if (pending != 0 || structure == null || !structure.canUndo()) return;
        structure.undo();
        reconcileStructureStage();
        changed();
        buildSection();
    }

    private void selectDraftLayer(int y) {
        if (y < 0 || y >= structure.size(stage)[1]) return;
        draftY = y;
        changeDraftLayerPage(0);
    }

    private void changeDraftLayerPage(int page) {
        draftLayerPage = page;
        clearCellSelection();
        buildSection();
    }

    private void placementLocations(StructureBrush brush) {
        var locations = new LinkedHashMap<String, Runnable>();
        var matches = brushMatcher(brush);
        for (int index = 0; index < structure.stages().size(); index++) {
            int sourceStage = index;
            var keys = structure.stage(index).getAsJsonObject("keys");
            var candidates = keys.entrySet().stream()
                .filter(entry -> MmcrStructureDocument.matchesPredicate(entry.getValue().getAsJsonObject(), matches))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
            if (candidates.isEmpty()) continue;
            var size = structure.size(index);
            for (var position : BlockPos.betweenClosed(0, 0, 0, size[0] - 1, size[1] - 1, size[2] - 1)) {
                if (!candidates.contains(structure.symbol(index, position.getX(), position.getY(), position.getZ()))) continue;
                var cell = position.immutable();
                locations.put("阶段 " + (index + 1) + " · " + cell.toShortString(), () -> {
                    selectStructureStage(sourceStage);
                    selectedCell = cell; selectedFace = Direction.UP; draftY = cell.getY();
                    buildSection();
                });
            }
        }
        if (locations.isEmpty()) content.addChild(wrapped("选中目标格，再放置" + brush.title + "。"));
        else content.addChild(WorkbenchTheme.button("定位已有" + brush.title, () -> {
            var names = new LinkedHashMap<String, String>();
            locations.keySet().forEach(location -> names.put(location, location));
            WorkbenchDialogs.choose(this, "mmcr_structure_location_picker", "定位已有" + brush.title, "定位", "",
                names, null, selected -> locations.get(selected).run());
        }));
    }

    private void machineStructureSettings(UIElement orientation) {
        var dialog = WorkbenchDialogs.form("整机结构设置 · " + machineTitle());
        var stateSensitive = new Switch().setOn(structure.stateSensitive(), false);
        stateSensitive.setId("mmcr_structure_state_sensitive");
        stateSensitive.layout(layout -> layout.flexShrink(0));
        stateSensitive.style(style -> style.tooltips(Component.literal("启用后校验指定的方块状态属性，应用到整台机器的所有结构阶段。")));
        stateSensitive.setOnSwitchChanged(enabled -> { structure.setStateSensitive(enabled); changed(); });
        dialog.addContent(
            row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                wrapped("所有阶段均校验指定朝向与方块状态").layout(layout -> layout.width(0).flex(1).minWidth(0)), stateSensitive));
        if (orientation != null) {
            orientation.removeSelf();
            dialog.addContent(fieldGroup("结构朝向", orientation));
        }
        dialog.addButton(WorkbenchTheme.button("完成", dialog::close));
        editor.applyWorkbenchTheme(dialog); dialog.show(getModularUI());
    }

    private void clearCellSelection() {
        selectedCell = null;
        selectedCells.clear();
        selectedFace = null;
        selectSameCells = false;
        restoredCellForm = null;
    }

    private boolean cellTypeAvailable(StructureBrush type) {
        return type.available() && switch (type) {
            case LEVEL -> configurationLock(Capability.LEVEL) == null;
            case SMART -> opened != null && !MmcrSmartInterfaces.parameters(opened).isEmpty();
            case UPGRADE -> opened != null && selectedUpgradeEffects().stream().anyMatch(MmcrUpgradeEditor.available(upgradeCatalog())::containsKey);
            case STORAGE, NETWORK -> false;
            case PARALLEL -> configurationLock(Capability.PARALLEL) == null;
            case THREAD -> configurationLock(Capability.THREADS) == null;
            case COUPLER -> installed(Capability.HOST) || installed(Capability.MODULE);
            default -> true;
        };
    }

    private static StructureBrush cellType(JsonObject predicate) {
        String type = predicate.get("type").getAsString();
        if (smartInterfaceState(predicate)) return StructureBrush.SMART;
        if (type.equals("anyOf")) return StructureBrush.CUSTOM;
        return Arrays.stream(StructureBrush.values()).filter(candidate -> candidate.predicate.equals(type)).findFirst().orElse(StructureBrush.CUSTOM);
    }

    private void refreshCellInspector() {
        var form = restoredCellForm;
        restoredCellForm = null;
        refreshCellInspector(form);
    }

    private void refreshCellInspector(CellProperties previousForm) {
        cellInspector.clearAllChildren();
        cellTools.clearAllChildren();
        cellInspector.addChild(sectionTitle("方块属性"));
        cellInspector.addChild(wrapped(machineTitle() + " · 阶段 " + (stage + 1)));
        updateCellHighlights();
        if (selectedCell == null) {
            cellInspector.addChild(wrapped("左键点击预览中的方块。"));
            editor.applyWorkbenchTheme(cellTools);
            editor.applyWorkbenchTheme(cellInspector);
            return;
        }
        var position = selectedCell;
        var face = selectedFace;
        var current = structure.predicate(stage, position);
        var coordinates = position.getX() + ", " + position.getY() + ", " + position.getZ();
        boolean controller = structure.symbol(stage, position.getX(), position.getY(), position.getZ())
            .equals(structure.stage(stage).get("controller").getAsString());
        var form = previousForm == null ? new CellProperties(current, controller ? StructureBrush.BLOCK : structureEntryBrush) : previousForm;
        if (controller) {
            cellInspector.addChild(wrapped("控制器 · " + coordinates));
            cellInspector.addChild(wrapped("控制器的实际朝向在放置时确定。"));
            cellInspector.addChild(WorkbenchTheme.button("控制器朝向设置", () -> machineStructureSettings(structureOrientation)));
        } else {
            cellInspector.addChild(wrapped(selectedCells.size() > 1 ? "已选择 " + selectedCells.size() + " 格" : coordinates));
            if (form.type == StructureBrush.CUSTOM) {
                cellInspector.addChild(wrapped("原有匹配规则 · 仅预览"));
                editor.applyWorkbenchTheme(cellTools);
                editor.applyWorkbenchTheme(cellInspector);
                return;
            }
            var matching = matchingSelection();
            if (selectedCells.size() <= 1 && matching.size() > 1) cellTools.addChild(WorkbenchTheme.button(selectSameCells ? "取消批量 · 已选 " + matching.size() + " 格" : "选择本阶段相同格子 · " + matching.size() + " 格", () -> {
                selectSameCells = !selectSameCells; refreshCellInspector(form);
            }).setId("mmcr_structure_select_same"));
            var cells = selectedCells.size() > 1 ? List.copyOf(selectedCells) : selectSameCells ? matching : List.of(position);
            var apply = WorkbenchTheme.button(cells.size() > 1 ? "应用到 " + cells.size() + " 格" : "应用方块属性", () -> applyCellEdit(() -> {
                var predicate = form.predicate();
                structure.replaceCells(stage, cells, ignored -> predicate,
                    form.type == StructureBrush.STATE);
            }));
            apply.setId("mmcr_structure_apply_cell");
            cellInspector.addChildren(form.view(), apply);
            if (cells.size() == 1 && structureEntryBrush == StructureBrush.BLOCK) cellTools.addChild(WorkbenchTheme.button("移动控制器到此格", () -> applyCellEdit(() -> structure.controller(stage, position.getX(), position.getY(), position.getZ()))));
        }
        var adjacent = WorkbenchTheme.button("在所选面邻接放置", () -> applyCellEdit(() -> {
            var target = position.relative(face);
            structure.paintAdjacent(stage, target.getX(), target.getY(), target.getZ(), form.predicate(), form.type == StructureBrush.STATE);
            clearCellSelection();
        }));
        if (selectedCells.size() <= 1) cellTools.addChild(adjacent);
        if (controller) cellInspector.addChild(wrapped("邻接放置使用基础机壳。"));
        editor.applyWorkbenchTheme(cellInspector);
        editor.applyWorkbenchTheme(cellTools);
    }

    private void openPartSettings(Capability capability, CellProperties form) {
        var position = selectedCell;
        var face = selectedFace;
        var brush = structureEntryBrush;
        var back = returnFromStructure;
        var camera = structurePreview.viewState();
        int originalStage = stage, originalLayer = structurePreview.selectedLayer(), y = draftY, page = draftLayerPage;
        boolean batch = selectSameCells, highlights = structureHighlights;
        var manualSelection = List.copyOf(selectedCells);
        returnToStructureCell = () -> {
            returnToStructureCell = null;
            structurePreview = null;
            stage = originalStage; layer = originalLayer; draftY = y; draftLayerPage = page;
            viewState = camera; structureHighlights = highlights;
            selectedCell = position; selectedFace = face; selectSameCells = batch;
            selectedCells.clear(); selectedCells.addAll(manualSelection);
            structureEntryBrush = brush; returnFromStructure = back; restoredCellForm = form;
            section = "结构";
            buildSection();
        };
        configureCapability(capability);
    }

    private Capability partSettings(StructureBrush brush) {
        return switch (brush) {
            case PARALLEL -> Capability.PARALLEL;
            case THREAD -> Capability.THREADS;
            case COUPLER -> duties().contains(Duty.MODULE) ? Capability.MODULE : Capability.HOST;
            default -> null;
        };
    }

    private boolean editableBatchCell(BlockPos cell) {
        var controller = structure.stage(stage).get("controller").getAsString();
        if (structure.symbol(stage, cell.getX(), cell.getY(), cell.getZ()).equals(controller)) return false;
        var predicate = structure.predicate(stage, cell);
        return predicate == null || cellType(predicate) != StructureBrush.CUSTOM;
    }

    private List<BlockPos> matchingSelection() {
        var controller = structure.stage(stage).get("controller").getAsString();
        return structure.matchingCells(stage, selectedCell).stream().filter(cell ->
            !structure.symbol(stage, cell.getX(), cell.getY(), cell.getZ()).equals(controller)).toList();
    }

    private void updateCellHighlights() {
        if (structurePreview == null) return;
        var positions = selectedCell == null ? List.<BlockPos>of() : !selectedCells.isEmpty() ? List.copyOf(selectedCells)
                : selectSameCells ? matchingSelection() : List.of(selectedCell);
        int[] anchor = structure.anchor(stage);
        structurePreview.highlight(positions.stream().map(cell -> cell.offset(-anchor[0], -anchor[1], -anchor[2])).toList());
    }

    private final class CellProperties {
        private StructureBrush type;
        private ResourceLocation level;
        private String tag = "minecraft:logs";
        private BlockState state;
        private JsonObject custom;
        private Block block = ModBlocks.BASIC_CASING.get();
        private final List<JsonObject> optionalParts = new ArrayList<>();
        private List<JsonObject> requiredPorts = List.of(partPredicate(StructureBrush.RESOURCE));
        private final java.util.function.Predicate<JsonObject> nativePort = brushMatcher(StructureBrush.RESOURCE);
        private final UIElement settings = column().layout(layout -> layout.widthPercent(100).gapAll(3));

        private CellProperties(JsonObject current, StructureBrush entry) {
            custom = current == null ? blockPredicate(block) : current.deepCopy();
            var replacements = MmcrStructureEditor.optionalParts(current, MmcrStructureEditor.literalParts());
            if (replacements != null) {
                current = replacements.base();
                optionalParts.addAll(replacements.parts());
            }
            type = current == null ? StructureBrush.BLOCK : cellType(current);
            var ports = current == null ? List.<JsonObject>of() : resourcePredicates(current);
            if (!ports.isEmpty()) {
                type = StructureBrush.RESOURCE;
                requiredPorts = ports;
            }
            if (current != null && current.has("id")) {
                String id = current.get("id").getAsString();
                switch (type) {
                    case BLOCK, STATE -> block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                    case LEVEL -> level = ResourceLocation.parse(id);
                    case TAG -> tag = id;
                    default -> { }
                }
            }
            state = current != null && type == StructureBrush.STATE
                ? ((BlockPredicate.OfBlockState) MmcrStructureEditor.decode(current, 0)).state() : block.defaultBlockState();
            if (entry == StructureBrush.BLOCK || !cellTypeAvailable(entry) || type == StructureBrush.CUSTOM) return;
            if (current != null && (type == StructureBrush.BLOCK || type == StructureBrush.STATE) && chamber(entry)) {
                if (entry == StructureBrush.SMART) {
                    var smart = brushMatcher(entry);
                    optionalParts.replaceAll(part -> smart.test(part) ? partPredicate(entry) : part);
                }
                if (!hasOptionalPart(entry)) optionalParts.add(partPredicate(entry));
            } else {
                type = entry;
            }
        }

        private UIElement view() {
            var options = partChoices().stream().filter(brush -> !resourceChamber(brush) || brush == StructureBrush.RESOURCE).toList();
            var selectedPart = options.contains(type) ? type : StructureBrush.RESOURCE;
            var partPicker = selector(options, selectedPart, value -> Component.literal(value == StructureBrush.RESOURCE ? "舱室" : value.title), value -> {
                type = value;
                showSettings();
            });
            partPicker.setId("mmcr_structure_cell_type");
            var partField = column().addChild(fieldGroup("必装部件", partPicker));
            partField.setDisplay(chamber(type));
            var categories = new ArrayList<>(List.of(StructureBrush.BLOCK, StructureBrush.RESOURCE));
            for (var category : List.of(StructureBrush.LEVEL, StructureBrush.TAG, StructureBrush.AIR, StructureBrush.ANY)) {
                if (category == type || cellTypeAvailable(category)) categories.add(category);
            }
            var initial = chamber(type) ? StructureBrush.RESOURCE : type == StructureBrush.STATE ? StructureBrush.BLOCK : type;
            var category = selector(categories, initial, value -> Component.literal(switch (value) {
                case RESOURCE -> "仅允许指定部件";
                case BLOCK -> "普通方块";
                default -> value.title;
            }), value -> {
                type = value == StructureBrush.RESOURCE ? partPicker.getValue()
                    : value == StructureBrush.BLOCK && !state.equals(block.defaultBlockState()) ? StructureBrush.STATE : value;
                partField.setDisplay(chamber(type));
                showSettings();
            });
            category.setId("mmcr_structure_cell_category");
            showSettings();
            return column().layout(layout -> layout.widthPercent(100).gapAll(3)).addChildren(fieldGroup("类别", category), partField, settings);
        }

        private List<StructureBrush> partChoices() {
            return Arrays.stream(StructureBrush.values()).filter(MmcrEditorView::chamber)
                .filter(brush -> brush == type || cellTypeAvailable(brush)).toList();
        }

        private void showOptionalParts() {
            settings.addChild(sectionTitle("可替换为"));
            var ports = optionalParts.stream().filter(this::resourcePredicate).toList();
            if (!ports.isEmpty()) settings.addChild(candidateRow(WorkbenchTheme.button(portSummary(ports), () -> editOptionalPorts(ports)), () -> {
                optionalParts.removeAll(ports);
                showSettings();
            }));
            for (var part : optionalParts) {
                if (resourcePredicate(part)) continue;
                var brush = functionalBrush(part);
                var capability = partSettings(brush);
                var name = candidateName(part, brush);
                var target = capability == null ? wrapped(name) : WorkbenchTheme.button(name, () -> openPartSettings(capability, this))
                    .setActive(isIndependentModule(capability) || configurationLock(capability) == null);
                settings.addChild(candidateRow(target, () -> { optionalParts.remove(part); showSettings(); }));
            }
            var available = partChoices().stream()
                .filter(brush -> cellTypeAvailable(brush) && (resourceChamber(brush) ? brush == StructureBrush.RESOURCE && ports.isEmpty() : !hasOptionalPart(brush))).toList();
            if (available.isEmpty()) return;
            settings.addChild(WorkbenchTheme.button("＋ 新增可替换部件", () -> chooseOptionalPart(available))
                .setId("mmcr_structure_add_optional_part"));
        }

        private UIElement candidateRow(UIElement name, Runnable remove) {
            name.layout(layout -> layout.width(0).minWidth(0).flex(1));
            return row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(name, WorkbenchTheme.button("移除", remove));
        }

        private boolean resourcePredicate(JsonObject predicate) {
            return resourceChamber(cellType(predicate)) || nativePort.test(predicate);
        }

        private List<JsonObject> resourcePredicates(JsonObject predicate) {
            if (resourcePredicate(predicate)) return List.of(predicate);
            if (!"anyOf".equals(predicate.get("type").getAsString())) return List.of();
            var children = predicate.getAsJsonArray("children").asList().stream().map(JsonElement::getAsJsonObject).toList();
            return children.stream().allMatch(this::resourcePredicate) ? children : List.of();
        }

        private StructureBrush functionalBrush(JsonObject predicate) {
            var type = cellType(predicate);
            if (type != StructureBrush.BLOCK && type != StructureBrush.STATE) return type;
            return List.of(StructureBrush.STORAGE, StructureBrush.SMART, StructureBrush.UPGRADE, StructureBrush.NETWORK,
                StructureBrush.PARALLEL, StructureBrush.THREAD, StructureBrush.COUPLER).stream()
                .filter(brush -> brushMatcher(brush).test(predicate)).findFirst().orElse(type);
        }

        private String candidateName(JsonObject candidate, StructureBrush brush) {
            return candidate.has("id") ? candidate.get("id").getAsString() : brush.title;
        }

        private String portSummary(List<JsonObject> ports) {
            String summary = ports.contains(partPredicate(StructureBrush.RESOURCE)) ? "任意舱室"
                : ports.size() == 1 ? candidateName(ports.getFirst(), cellType(ports.getFirst())) : "已限定 " + ports.size() + " 项";
            return "舱室 · " + summary;
        }

        private void editOptionalPorts(List<JsonObject> ports) {
            choosePorts(ports.isEmpty() ? List.of(partPredicate(StructureBrush.RESOURCE)) : ports, next -> {
                optionalParts.removeAll(ports);
                optionalParts.addAll(next);
                showSettings();
            });
        }

        private void choosePorts(List<JsonObject> ports, Consumer<List<JsonObject>> apply) {
            var dialog = WorkbenchDialogs.list("限定舱室");
            dialog.setId("mmcr_structure_port_picker");

            var body = WorkbenchDialogs.scrollForm(dialog);
            var any = partPredicate(StructureBrush.RESOURCE);
            var choices = new LinkedHashMap<JsonObject, String>();
            var selected = new LinkedHashSet<>(ports);
            boolean unrestricted = selected.remove(any);
            Arrays.stream(StructureBrush.values()).filter(StructureBrush::available)
                .filter(brush -> brush != StructureBrush.RESOURCE && resourceChamber(brush))
                .forEach(brush -> choices.put(partPredicate(brush), brush.title));
            selected.forEach(port -> choices.putIfAbsent(port, candidateName(port, cellType(port))));
            var specific = column().layout(layout -> layout.widthPercent(100).gapAll(3));
            var useAny = new Switch().setOn(unrestricted, false);
            useAny.setId("mmcr_structure_port_any");
            var confirm = WorkbenchTheme.button("确定", () -> {
                apply.accept(useAny.isOn() ? List.of(any) : List.copyOf(selected));
                dialog.close();
            }).addClass("primary");
            Runnable render = () -> {
                specific.setDisplay(!useAny.isOn());
                specific.clearAllChildren();
                choices.forEach((predicate, name) -> {
                    var toggle = new Switch().setOn(selected.contains(predicate), false);
                    toggle.setOnSwitchChanged(on -> {
                        if (on) selected.add(predicate); else selected.remove(predicate);
                        confirm.setActive(!selected.isEmpty());
                    });
                    specific.addChild(fieldGroup(name, toggle));
                });
                confirm.setActive(useAny.isOn() || !selected.isEmpty());
                editor.applyWorkbenchTheme(specific);
            };
            useAny.setOnSwitchChanged(on -> render.run());
            body.addChild(fieldGroup("允许任意舱室", useAny));
            body.addChild(specific);
            body.addChild(WorkbenchTheme.button("指定舱室方块…", () ->
                dev.recipecanvas.recipe.gui.editor.MaterialPicker.showItems(getModularUI(), stack ->
                    stack.getItem() instanceof BlockItem item && nativePort.test(blockPredicate(item.getBlock())), stack -> {
                    var predicate = blockPredicate(Block.byItem(stack.getItem()));
                    choices.putIfAbsent(predicate, candidateName(predicate, StructureBrush.RESOURCE));
                    selected.add(predicate);
                    useAny.setOn(false, false);
                    render.run();
                })));
            dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
            dialog.addButton(confirm);
            render.run();
            editor.applyWorkbenchTheme(dialog);
            dialog.show(getModularUI());
        }

        private boolean hasOptionalPart(StructureBrush brush) {
            var predicate = partPredicate(brush);
            return optionalParts.stream().anyMatch(part -> part.equals(predicate) || brush == StructureBrush.SMART && cellType(part) == brush);
        }

        private void chooseOptionalPart(List<StructureBrush> choices) {
            var dialog = WorkbenchDialogs.form("新增可替换部件");
            dialog.setId("mmcr_structure_optional_part_picker");

            var parts = WorkbenchDialogs.scrollForm(dialog);
            for (var brush : choices) {
                parts.addChild(WorkbenchTheme.button(brush == StructureBrush.RESOURCE ? "舱室" : brush.title, () -> {
                    dialog.close();
                    if (brush == StructureBrush.RESOURCE) editOptionalPorts(List.of());
                    else { optionalParts.add(partPredicate(brush)); showSettings(); }
                }).layout(layout -> layout.widthPercent(100)));
            }
            dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
            editor.applyWorkbenchTheme(dialog);
            dialog.show(getModularUI());
        }

        private void showSettings() {
            settings.clearAllChildren();
            switch (type) {
                case BLOCK, STATE -> {
                    settings.addChild(blockPicker("指定方块", block, next -> {
                        block = next;
                        state = block.defaultBlockState();
                        type = StructureBrush.BLOCK;
                    }));
                    for (var property : state.getProperties()) {
                        if (property.getValueClass() == Direction.class || property.getValueClass() == Direction.Axis.class
                            || property.getName().equals("rotation")) settings.addChild(orientation(property));
                    }
                    showOptionalParts();
                }
                case TAG -> settings.addChild(fieldGroup("方块标签 ID", textField(tag, value -> tag = value.strip())));
                case RESOURCE -> settings.addChild(WorkbenchTheme.button(portSummary(requiredPorts), () -> choosePorts(requiredPorts, next -> {
                    requiredPorts = next;
                    showSettings();
                })));
                case LEVEL -> {
                    var types = recipeLevelChoices(Set.of()).keySet().stream().map(ResourceLocation::parse).toList();
                    if (types.isEmpty()) { settings.addChild(wrapped("请先添加等级类型和档位。")); return; }
                    if (level == null || !types.contains(level)) level = types.getFirst();
                    settings.addChild(fieldGroup("等级类型", selector(types, level, id -> Component.literal(id.toString()), id -> level = id)));
                }
                default -> { }
            }
            editor.applyWorkbenchTheme(settings);
        }

        private <T extends Comparable<T>> UIElement orientation(Property<T> property) {
            var orientation = selector(List.copyOf(property.getPossibleValues()), state.getValue(property), value -> {
                String label = switch (property.getName(value)) {
                    case "north" -> "北";
                    case "east" -> "东";
                    case "south" -> "南";
                    case "west" -> "西";
                    case "up" -> "上";
                    case "down" -> "下";
                    default -> property.getName(value);
                };
                return Component.literal(label);
            }, value -> {
                state = state.setValue(property, value);
                type = StructureBrush.STATE;
            });
            orientation.setId("mmcr_structure_orientation_" + property.getName());
            String label = switch (property.getName()) {
                case "facing", "horizontal_facing" -> "朝向";
                case "axis" -> "轴向";
                case "rotation" -> "旋转角度（每格 22.5°）";
                default -> property.getName();
            };
            return fieldGroup(label, orientation);
        }

        private UIElement blockPicker(String title, Block initial, java.util.function.Consumer<Block> selected) {
            var pick = WorkbenchTheme.button(initial.getName(), () ->
                dev.recipecanvas.recipe.gui.editor.MaterialPicker.showBlocks(getModularUI(), stack -> {
                    selected.accept(Block.byItem(stack.getItem()));
                    showSettings();
                }));
            pick.addPreIcon(new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(new ItemStack(initial)));
            return fieldGroup(title, pick);
        }

        private JsonObject predicate() throws CommandSyntaxException {
            if (type == StructureBrush.CUSTOM) return custom.deepCopy();
            if (type == StructureBrush.RESOURCE)
                return MmcrStructureEditor.withOptionalParts(requiredPorts.getFirst(), requiredPorts.subList(1, requiredPorts.size()));
            if (type == StructureBrush.STATE) {
                return MmcrStructureEditor.withOptionalParts(MmcrStructureEditor.encode(new BlockPredicate.OfBlockState(state)), optionalParts);
            }
            var predicate = new JsonObject();
            if (type == StructureBrush.BLOCK) {
                if (!BlockPredicate.machineCoupler().matches(block.defaultBlockState()))
                    return MmcrStructureEditor.withOptionalParts(blockPredicate(block), optionalParts);
                if (!cellTypeAvailable(StructureBrush.COUPLER)) throw new IllegalArgumentException("请先在机器配置中启用模块主机或附属模块");
                predicate.addProperty("type", "coupler");
                return predicate;
            }
            if (type == StructureBrush.SMART) return partPredicate(type);
            predicate.addProperty("type", type.predicate);
            if (type == StructureBrush.LEVEL) predicate.addProperty("id", level.toString());
            else if (type == StructureBrush.TAG) predicate.addProperty("id", ResourceLocation.parse(tag).toString());
            return predicate;
        }
    }
    private static JsonObject partPredicate(StructureBrush brush) {
        var predicate = new JsonObject();
        if (brush == StructureBrush.SMART) {
            // MMCR 0.2.2 scans state predicates for components, including the stateless smart interface block.
            predicate.addProperty("type", "state");
            predicate.addProperty("id", "mmcr:smart_interface");
            predicate.add("properties", new JsonObject());
        } else predicate.addProperty("type", brush.predicate);
        return predicate;
    }
    private static boolean smartInterfaceState(JsonObject predicate) {
        return predicate.get("type").getAsString().equals("state") && predicate.get("id").getAsString().equals("mmcr:smart_interface");
    }
    private static JsonObject blockPredicate(Block block) {
        var predicate = new JsonObject();
        predicate.addProperty("type", "block");
        predicate.addProperty("id", BuiltInRegistries.BLOCK.getKey(block).toString());
        return predicate;
    }
    @FunctionalInterface
    private interface CellEdit { void run() throws CommandSyntaxException; }

    private void applyCellEdit(CellEdit edit) {
        try {
            var before = structure.data();
            edit.run();
            if (!before.equals(structure.data())) {
                selectSameCells = false;
                changed();
                buildSection();
            }
        } catch (Exception error) { message("结构未修改：" + error.getMessage()); }
    }
    private void layoutActions() {
        var dialog = WorkbenchDialogs.form("旋转与镜像");
        dialog.addContent(wrapped("只改变当前阶段的布局。方块朝向与状态保持原值。"));
        for (var action : List.of(Action.RIGHT, Action.LEFT, Action.MIRROR_X, Action.MIRROR_Z)) {
            String title = switch (action) {
                case RIGHT -> "顺时针旋转 90°";
                case LEFT -> "逆时针旋转 90°";
                case MIRROR_X -> "沿 X 轴翻转";
                default -> "沿 Z 轴翻转";
            };
            dialog.addContent(WorkbenchTheme.button(title, () -> {
                try {
                    var plan = StructureLayoutPlan.turn(structure, stage, action);
                    if (!plan.changed()) { dialog.close(); message("布局没有变化"); return; }
                    previewLayout(plan, title, dialog::close);
                } catch (RuntimeException error) { dialog.close(); message(error.getMessage()); }
            }).setId("mmcr_layout_" + action.name().toLowerCase(java.util.Locale.ROOT)));
        }
        dialog.addButton(WorkbenchTheme.button("返回", dialog::close));
        dialog.show(getModularUI());
    }

    private void applyLayout(StructureLayoutPlan plan) {
        plan.apply(structure, stage);
        selectStructureStage(stage);
        changed();
        buildSection();
    }

    private void previewLayout(StructureLayoutPlan plan, String title, Runnable finish) {
        var dialog = WorkbenchDialogs.list(title);
        dialog.setId("mmcr_layout_review");
        var body = WorkbenchDialogs.scrollForm(dialog);
        body.addChild(wrapped("控制器 " + plan.controller() + "  ·  影响 " + plan.count() + " 个格子"));
        if (plan.details().size() < plan.count()) body.addChild(wrapped("以下显示前 64 个移动坐标"));
        var lines = dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.column().layout(style -> style.widthPercent(100)
                .flexShrink(0).gapAll(3));
        body.addChild(lines);
        int[] page = {0};
        int last = Math.max(0, (plan.details().size() - 1) / 12);
        Runnable display = () -> {
            int start = page[0] * 12;
            lines.clearAllChildren();
            if (last > 0) lines.addChild(wrapped((page[0] + 1) + " / " + (last + 1)));
            for (String line : plan.details().subList(start, Math.min(start + 12, plan.details().size())))
                lines.addChild(wrapped(line).layout(style -> style.flexShrink(0).minHeight(13)));
        };
        display.run();
        if (last > 0) body.addChild(row().addChildren(
                WorkbenchTheme.button("上一页", () -> { if (page[0] > 0) { page[0]--; display.run(); } }),
                WorkbenchTheme.button("下一页", () -> { if (page[0] < last) { page[0]++; display.run(); } })));
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("应用", () -> {
            try { applyLayout(plan); dialog.close(); finish.run(); }
            catch (RuntimeException error) { dialog.close(); message(error.getMessage()); }
        }).setId("mmcr_layout_apply"));
        dialog.show(getModularUI());
    }

    private void structureSize() {
        var dialog = WorkbenchDialogs.form("结构尺寸"); int[] size = structure.size(stage);
        int[] dimensions = size.clone();
        for (int i = 0; i < 3; i++) { int axis = i; dialog.addContent(fieldGroup(List.of("宽", "高", "深").get(i), intField(size[i], 1, i == 1 ? MmcrStructureLimits.MAX_VERTICAL_SPAN : Integer.MAX_VALUE, value -> dimensions[axis] = value))); }
        dialog.addContent(WorkbenchTheme.button("应用尺寸", () -> {
            try {
                int w = dimensions[0], h = dimensions[1], d = dimensions[2];
                var plan = StructureLayoutPlan.resize(structure, stage, w, h, d);
                if (!plan.changed()) { dialog.close(); return; }
                if (plan.count() == 0) { applyLayout(plan); dialog.close(); }
                else previewLayout(plan, "裁剪结构", dialog::close);
            } catch (Exception error) { message(error.getMessage()); }
        }));
        dialog.addButton(WorkbenchTheme.button("返回", dialog::close)); dialog.show(getModularUI());
    }
    private void structureStages() {
        if (!duties().contains(Duty.EXPANDABLE)) return;
        section = "多阶段结构";
        buildSection();
    }

    private void stageEditor(UIElement parent) {
        var stages = java.util.stream.IntStream.range(0, structure.stages().size()).boxed().toList();
        stage = Math.min(stage, stages.getLast());
        parent.addChild(fieldGroup("当前结构阶段（共 " + stages.size() + " 个）", selector(stages, stage,
            index -> {
                int[] size = structure.size(index);
                return Component.literal((index == 0 ? "基础阶段" : "扩展阶段 " + index) + " · " + size[0] + " × " + size[1] + " × " + size[2]);
            }, this::selectStructureStage)));
        var actions = row().layout(layout -> layout.gapAll(4).flexWrap(FlexWrap.WRAP));
        actions.addChild(WorkbenchTheme.button("编辑选中阶段的结构", () -> openStructure(StructureBrush.BLOCK, this::structureStages)).addClass("primary"));
        actions.addChild(WorkbenchTheme.icon(WorkbenchTheme.Glyph.COPY, "复制当前阶段", () -> {
            try { structure.addStage(stage, true); selectStructureStage(stage + 1); changed(); buildSection(); }
            catch (RuntimeException error) { message(error.getMessage()); }
        }).setId("mmcr_stage_copy"));
        if (stages.size() > 1) actions.addChild(WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, "删除当前阶段", () ->
            Dialog.showCheckBox("删除结构阶段", "删除当前阶段？可撤销。", accepted -> {
                if (accepted) { structure.removeStage(stage); selectStructureStage(Math.min(stage, structure.stages().size() - 1)); changed(); buildSection(); }
            }).show(getModularUI())).setId("mmcr_stage_delete").addClass("danger"));
        parent.addChild(actions);
    }
    private void addRuntimePreview() {
        var machine = MachineRegistry.getMachine(ResourceLocation.parse(machineId)); if (machine == null) return;
        content.addChild(label(Component.literal("已注册结构 · 拖动旋转 / 平移，滚轮缩放")));
        structurePreview = DraftStructurePreview.registered(machine, Math.min(stage, machine.structureStages().size() - 1));
        fitStructurePreview(structurePreview);
        structurePreview.restoreView(viewState); content.addChildren(previewControls(structurePreview, false), structurePreview);
    }
    private UIElement previewControls(DraftStructurePreview viewport, boolean sliced) {
        var panel = viewport.controls();
        var toolbar = row().layout(layout -> layout.gapAll(3).flexWrap(FlexWrap.WRAP).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
        var current = label(Component.empty());
        Runnable update = () -> {
            int selected = viewport.selectedLayer();
            var schema = panel.schema();
            var text = selected < 0 || schema == null || selected >= schema.layers().size()
                ? Component.translatable("jei.mmcr.structure_preview.all_layers")
                : Component.translatable("jei.mmcr.structure_preview.layer", schema.layers().get(selected), selected + 1, schema.layers().size());
            current.setText(text);
        };
        if (!sliced) toolbar.addChildren(
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.REMOVE, Component.translatable("jei.mmcr.structure_preview.previous_layer"), () -> { panel.selectPreviousLayer(); update.run(); }).setId("mmcr_layer_previous"),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.ADD, Component.translatable("jei.mmcr.structure_preview.next_layer"), () -> { panel.selectNextLayer(); update.run(); }).setId("mmcr_layer_next"),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.LAYERS, Component.translatable("jei.mmcr.structure_preview.all_layers"), () -> { panel.showAllLayers(); update.run(); }).setId("mmcr_layer_all"));
        toolbar.addChildren(
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.RELOAD, Component.translatable("jei.mmcr.structure_preview.reset"), () -> { viewport.resetView(); update.run(); }).setId("mmcr_view_reset"),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.TARGET, Component.translatable("gui.mmcr.structure_preview.highlights.legend"), panel::togglePositionHighlights).setId("mmcr_view_highlights"),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.LIST, "材料清单", () -> showStructureMaterials(panel)).setId("mmcr_view_materials"));
        if (structure != null && structure.stages().size() > 1) {
            int count = structure.stages().size();
            var indicator = Component.literal("阶段 " + (stage + 1) + " / " + count);
            toolbar.addChildren(WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "上一阶段", () -> { selectStructureStage(stage - 1); buildSection(); }).setId("mmcr_stage_previous").setActive(stage > 0),
                label(indicator).layout(layout -> layout.width(Minecraft.getInstance().font.width(indicator) + 4)),
                WorkbenchTheme.icon(WorkbenchTheme.Glyph.NEXT, "下一阶段", () -> { selectStructureStage(stage + 1); buildSection(); }).setId("mmcr_stage_next").setActive(stage + 1 < count));
        } else if (panel.hasMultipleStages()) {
            var runtimeStage = label(Component.literal("阶段 " + panel.stageNumber()));
            toolbar.addChildren(runtimeStage, WorkbenchTheme.icon(WorkbenchTheme.Glyph.NEXT, Component.translatable("jei.mmcr.structure_preview.next_level"), () -> {
                panel.selectNextStage(); runtimeStage.setText(Component.literal("阶段 " + panel.stageNumber())); update.run();
            }));
        }
        update.run();
        return sliced ? toolbar : toolbar.addChild(current);
    }
    private void showStructureMaterials(StructurePreviewPanel panel) {
        if (!panel.isReady()) { message("正在生成结构预览，请稍候"); return; }
        var dialog = WorkbenchDialogs.form("机器结构材料");
        var rows = WorkbenchDialogs.scrollForm(dialog);
        for (var entry : panel.materials().entries()) {
            var stack = entry.stack();
            var icon = new UIElement().layout(layout -> layout.width(16).height(16).flexShrink(0));
            icon.style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(stack.copyWithCount(1)))
                .tooltips(Component.literal(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())));
            rows.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(6).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER))
                .addChildren(icon, wrapped(entry.count() + " × " + materialName(stack)).layout(layout -> layout.flex(1).minWidth(0))));
        }
        dialog.addButton(WorkbenchTheme.icon(WorkbenchTheme.Glyph.CLOSE, "关闭材料清单", dialog::close).setId("mmcr_materials_close"));
        dialog.show(getModularUI());
    }
    private void pools() {
        if (observedPool != null && observedPool.text().equals(poolText)) observedPool = poolEdit();
        var recipes = poolRecipes();
        var selected = recipes.get(selectedRecipe);
        String id = poolFilter;
        var settings = column().setId("mmcr_pool_settings").layout(layout -> layout.widthPercent(100).flexShrink(0));
        settings.addChildren(sectionTitle("配方池属性"), fieldGroup("配方池 ID", wrapped(id)),
            fieldGroup("recipe_canvas.machine.pool.name", textField(poolName(id), value -> {
                var edited = JsonParser.parseString(poolText).getAsJsonObject(); var metadata = new JsonObject(); metadata.addProperty("name", value);
                edited.getAsJsonObject("pools").add(id, metadata); poolText = gson.toJson(edited); changed();
            })), row().layout(layout -> layout.gapAll(4).flexWrap(FlexWrap.WRAP)).addChildren(
                WorkbenchTheme.button("修改池 ID", this::renamePool),
                WorkbenchTheme.button("配方池信息", () -> editRecipeInformation("pools", id)).setId("mmcr_pool_information")
                        .setDisplay(dev.recipecanvas.RecipeCanvasMod.isJeiLoaded()),
                WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, "删除配方池", this::deletePool).addClass("danger")));
        if (Minecraft.getInstance().hasSingleplayerServer() && !MachineRegistry.containsRecipePool(ResourceLocation.parse(id))) {
            settings.addChild(wrapped("此池尚未注册到运行中的游戏。绑定机器并保存注册后重启。"));
        }
        var owners = poolMachines(id);
        settings.addChild(sectionTitle("绑定机器"));
        if (owners.isEmpty()) settings.addChild(wrapped("没有机器绑定此池。"));
        for (String owner : owners) settings.addChild(WorkbenchDialogs.entry(machineChoices().getOrDefault(owner, shortId(owner)), owner,
                () -> openPoolMachine(owner, "", null)));
        var entries = column().setId("mmcr_pool_recipe_list").layout(layout -> layout.widthPercent(100).gapAll(4));
        WorkbenchWorkspace.inspectorSurface(settings);
        content.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "返回配方池列表", () -> showPool("", true)).setId("mmcr_pool_back"),
            sectionTitle(poolName(id)).layout(layout -> layout.flex(1).minWidth(0))));
        content.addChildren(settings, entries);
        var recipeHeader = row().layout(layout -> layout.widthPercent(100).gapAll(6));
        recipeHeader.addChildren(sectionTitle("池内配方").layout(layout -> layout.flex(1).minWidth(0)),
            WorkbenchTheme.icon(WorkbenchTheme.Glyph.ADD, "新建配方", this::createPoolRecipe).setId("mmcr_pool_recipe_add").addClass("primary"));
        entries.addChild(recipeHeader);
        if (recipes.isEmpty()) entries.addChild(wrapped("这个池还没有配方。"));
        for (var entry : recipes.entrySet()) {
            String recipeId = entry.getKey();
            var open = WorkbenchDialogs.entry(recipeName(entry.getValue().getAsJsonObject("recipe"), recipeId), recipeId, () -> {
                selectedRecipe = recipeId; poolCategory = "基础设置";
                if (observedPool != null && observedPool.text().equals(poolText)) observedPool = poolEdit();
                showPoolRecipe(entry.getValue().getAsJsonObject("recipe"));
            }).layout(layout -> layout.width(0).flex(1));
            var copy = WorkbenchTheme.icon(WorkbenchTheme.Glyph.COPY, "复制配方",
                () -> duplicatePoolRecipe(recipeId)).setId("mmcr_pool_recipe_copy/" + recipeId)
                .layout(layout -> layout.width(20).height(20).flexShrink(0));
            entries.addChild(row().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(open, copy));
        }
        if (selected != null) showPoolRecipe(selected.getAsJsonObject("recipe"));
        else {
            selectedRecipe = "";
            closePoolRecipeDialog();
        }
    }

    private void closePoolRecipeDialog() {
        if (poolRecipeDialog == null) return;
        poolRecipeDialog.setOnClose(null).close();
        poolRecipeDialog = null;
        recipeContent.removeSelf();
        editor.setIngredientDialog(null);
    }

    private void showPoolRecipe(JsonObject recipe) {
        recipeContent.clearAllChildren();
        var columns = row().layout(layout -> layout.widthPercent(100).flex(1).minHeight(0).gapAll(8));
        var io = column().layout(layout -> layout.widthPercent(100).minWidth(0));
        var options = column().layout(layout -> layout.widthPercent(100).minWidth(0));
        var materialsScroll = WorkbenchWorkspace.list(io);
        materialsScroll.layout(layout -> layout.width(0).heightPercent(100).flexGrow(7));
        var optionsScroll = WorkbenchWorkspace.list(options);
        optionsScroll.layout(layout -> layout.width(0).heightPercent(100).flexGrow(5));
        var settings = column().layout(layout -> layout.widthPercent(100));
        var slotInspector = column().setId("mmcr_slot_inspector").layout(layout -> layout.widthPercent(100));
        WorkbenchWorkspace.inspectorSurface(slotInspector);
        WorkbenchWorkspace.inspectorSurface(settings);
        options.addChildren(settings, slotInspector);
        recipeContent.addChild(columns.addChildren(materialsScroll, optionsScroll));
        var requirements = recipe.has("requirements") ? recipe.getAsJsonArray("requirements").deepCopy() : new JsonArray();
        var outputs = recipe.has("outputs") ? recipe.getAsJsonArray("outputs").deepCopy() : new JsonArray();
        io.addChild(MachineDataForm.recipeIOEditor(requirements, outputs, recipeContent, settings, slotInspector, (nextRequirements, nextOutputs) -> {
            var draft = JsonParser.parseString(poolText).getAsJsonObject();
            var edited = editSelectedRecipe(draft).getAsJsonObject("recipe");
            if (recipe.has("requirements") || !nextRequirements.isEmpty()) edited.add("requirements", nextRequirements);
            else edited.remove("requirements");
            if (recipe.has("outputs") || !nextOutputs.isEmpty()) edited.add("outputs", nextOutputs);
            else edited.remove("outputs");
            poolText = gson.toJson(draft);
            changed();
        }));
        var modules = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP));
        modules.addChild(WorkbenchTheme.button("等级设计", this::showRecipeLevels).setId("mmcr_recipe_settings_level"));
        modules.addChild(WorkbenchTheme.button("配方信息", () -> editRecipeInformation("recipes", selectedRecipe))
            .setId("mmcr_recipe_information").setDisplay(dev.recipecanvas.RecipeCanvasMod.isJeiLoaded())
            .setActive(catalog.getAsJsonObject("recipes").has(selectedRecipe)));
        settings.addChild(modules);
        recipeSettings(settings, recipe, requirements);
        var owners = poolMachines(poolFilter);
        settings.addChild(recipeUpgradeBindings(owners));
        if (!owners.isEmpty()) {
            settings.addChild(sectionTitle("检查机器与结构"));
            for (String owner : owners) settings.addChild(WorkbenchDialogs.entry(machineChoices().getOrDefault(owner, shortId(owner)), owner,
                    () -> openPoolMachine(owner, selectedRecipe, recipe)));
        }
        String title = recipeName(recipe, selectedRecipe);
        if (poolRecipeDialog == null) {
            var dialog = WorkbenchDialogs.form(title).setAutoClose(false);
            WorkbenchDialogs.fitLarge(dialog, 720);
            dialog.overlay.layout(layout -> layout.heightPercent(76));
            dialog.setId("mmcr_pool_recipe_dialog");
            dialog.addContent(recipeContent);
            dialog.addButton(WorkbenchTheme.button("返回配方池", dialog::close).setId("mmcr_recipe_back"));
            dialog.addButton(WorkbenchTheme.button("保存", this::save).addClass("primary"));
            editor.bindModalActions(dialog, this::save, this::confirmRevertDraft);
            dialog.setOnClose(() -> {
                selectedRecipe = "";
                closePoolRecipeDialog();
                buildSection();
            });
            poolRecipeDialog = dialog;
            dialog.show(getModularUI());
            editor.setIngredientDialog(dialog);
        } else poolRecipeDialog.setTitle(title);
        editor.applyWorkbenchTheme(poolRecipeDialog);
    }

    private void refreshPoolRecipeDialog() {
        var selected = poolRecipes().get(selectedRecipe);
        if (selected != null && poolRecipeDialog != null) showPoolRecipe(selected.getAsJsonObject("recipe"));
    }

    private void editRecipeInformation(String scope, String id) {
        boolean pool = scope.equals("pools");
        var dialog = WorkbenchDialogs.form(pool ? "配方池信息" : "配方信息");
        dialog.setId("mmcr_recipe_information_dialog");
        var body = WorkbenchDialogs.scrollForm(dialog);
        body.addChild(wrapped(id));
        var error = wrapped("");
        body.addChild(error);
        if (catalog.has("recipeInformationError")) {
            error.setText(Component.literal(catalog.get("recipeInformationError").getAsString()));
        } else {
            var information = catalog.getAsJsonObject("recipeInformation");
            var sourceHash = catalog.get("recipeInformationHash");
            var entries = information.getAsJsonObject(scope);
            var saved = entries == null ? null : entries.getAsJsonArray(id);
            String[] initial = saved == null ? new String[]{""} : saved.asList().stream().map(JsonElement::getAsString).toArray(String[]::new);
            boolean editable = !catalog.has("readOnlyReason");
            body.addChild(wrapped(pool ? "每行一条，显示在此池的所有配方上。" : "每行一条，随此配方显示在配方侧栏中。"));
            var input = MmcrTooltipEditor.addFields(dialog, body, initial, false, editable);
            input.setId("mmcr_recipe_information_text");
            Runnable revert = () -> {
                MmcrTooltipEditor.undoTextEdit(input);
                error.setText(Component.empty());
            };
            dialog.addButton(WorkbenchTheme.button("撤回改动", revert).setActive(editable));
            dialog.addButton(WorkbenchTheme.button("预览并保存", () -> {
                var draft = new JsonObject();
                draft.addProperty("id", id);
                draft.addProperty("scope", scope);
                draft.add("hash", sourceHash);
                var lines = new JsonArray();
                for (String line : input.getLines()) lines.add(line);
                draft.add("lines", lines);
                dialogRequest("recipe-information-preview", draft, error, result ->
                    WorkbenchSavePreview.show(editor, WorkbenchSavePreview.mmcr(result, catalog), result, () ->
                        dialogRequest("source-save", MmcrSourceFiles.previewConfirmation(result), error, savedResult -> {
                            dialog.close();
                            refresh(() -> editRecipeInformation(scope, id));
                        }), revert));
            }).addClass("primary").setActive(editable));
        }
        dialog.addButton(WorkbenchTheme.button("返回", dialog::close));
        dialog.show(getModularUI());
    }

    private static String recipeName(JsonObject recipe, String id) {
        for (String key : List.of("requirements", "outputs")) {
            if (!(recipe.get(key) instanceof JsonArray entries)) continue;
            for (var entry : entries) {
                if (key.equals("requirements") && !WorkbenchRecipeIO.output(entry)) continue;
                if (entry instanceof JsonObject output && output.has("stack")) {
                    var item = WorkbenchRecipeIO.outputStack(output.get("stack"));
                    if (!item.isEmpty()) return item.getHoverName().getString();
                }
                var resource = WorkbenchRecipeIO.resourceOwner(entry);
                if (resource != null) return productName(resource.get(WorkbenchRecipeIO.resourceKey(resource)).getAsString()).getString();
            }
        }
        return shortId(id);
    }

    private UIElement recipeUpgradeBindings(Set<String> owners) {
        var body = column().setId("mmcr_recipe_upgrade_bindings").layout(layout -> layout.widthPercent(100).gapAll(3));
        body.addChild(sectionTitle("所属机器与升级物品"));
        if (owners.isEmpty()) body.addChild(wrapped("此配方池尚未绑定机器。"));
        var items = MmcrUpgradeEditor.itemsByEffect(upgradeCatalog());
        var names = machineChoices();
        for (var id : owners) {
            var row = catalog.getAsJsonArray("machines").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(machine -> id.equals(machine.get("id").getAsString())).findFirst().orElseGet(JsonObject::new);
            var effects = new LinkedHashSet<String>();
            if (row.has("upgradeEffects")) row.getAsJsonArray("upgradeEffects").forEach(effect -> effects.add(effect.getAsString()));
            boolean current = opened != null && id.equals(machineId);
            if (current && opened.has("upgradeAllow")) {
                declaredUpgradeEffects(opened).forEach(effects::remove);
                effects.addAll(selectedUpgradeEffects());
            }
            var bound = effects.stream().map(items::get).filter(Objects::nonNull).toList();
            String summary = !bound.isEmpty() ? String.join("、", bound)
                : row.has("upgradeBindingsUnknown") ? "升级绑定由来源维护" : "未绑定升级物品";
            String title = names.getOrDefault(id, shortId(id));
            if (current && opened.has("upgradeAllow")) title += "（绑定草稿）";
            body.addChild(wrapped(title + " · " + summary));
        }
        return body;
    }

    private Set<String> poolMachines(String pool) {
        var owners = new TreeSet<String>();
        var allBindings = catalog.getAsJsonObject("bindings");
        if (allBindings != null) allBindings.entrySet().forEach(entry -> {
            var bound = entry.getValue().getAsJsonArray();
            if (bound.contains(new JsonPrimitive(pool)) || bound.isEmpty() && pool.equals(entry.getKey())) owners.add(entry.getKey());
        });
        if (opened != null) {
            owners.remove(machineId);
            if (bindings.contains(new JsonPrimitive(pool)) || bindings.isEmpty() && pool.equals(effectiveMachineId())) owners.add(machineId);
        }
        return owners;
    }

    private void openPoolMachine(String owner, String recipeId, JsonObject recipe) {
        String pool = poolFilter;
        boolean shared = sharedPools;
        String category = poolCategory;
        Runnable back = () -> {
            showPool(pool, shared);
            selectedRecipe = recipeId; poolCategory = category;
            buildSection();
        };
        Runnable inspect = () -> {
            closePoolRecipeDialog();
            poolsMode = false;
            selectedRecipe = "";
            returnToPool = back;
            if (recipe == null) { showMachineConfiguration(); return; }
            var requirements = recipe.getAsJsonArray("requirements");
            var outputs = recipe.getAsJsonArray("outputs");
            boolean fluidIn = hasFluid(requirements, false);
            boolean fluidOut = hasFluid(requirements, true) || hasFluid(outputs, false);
            var dialog = WorkbenchDialogs.list("结构条件 · " + machineTitle());
            var rows = WorkbenchDialogs.scrollForm(dialog);
            rows.addChild(wrapped(recipeId));
            if (structure == null) rows.addChild(wrapped("运行时确认 · 此结构由脚本或模组维护。"));
            else for (int index = 0; index < structure.stages().size(); index++) {
                int selectedStage = index;
                String info = fluidIn || fluidOut ? "流体舱室需按实际成型确认" : "无流体舱室要求";
                if (fluidIn || fluidOut) {
                    var missing = new ArrayList<String>();
                    if (fluidIn && !hasFluidPort(index, StructureBrush.FLUID_IN)) missing.add("流体输入");
                    if (fluidOut && !hasFluidPort(index, StructureBrush.FLUID_OUT)) missing.add("流体输出");
                    info = missing.isEmpty() ? "已声明流体舱室，成型后确认" : "未声明专用" + String.join("、", missing) + " · 其他匹配规则需运行时确认";
                }
                rows.addChild(directoryButton("阶段 " + (index + 1), info, false, () -> {
                    dialog.setOnClose(null).close();
                    selectStructureStage(selectedStage);
                    openStructure(StructureBrush.BLOCK);
                }));
            }
            dialog.addButton(WorkbenchTheme.button("返回配方", () -> dialog.close()));
            dialog.setOnClose(() -> { if (!section.equals("结构")) { returnToPool = null; back.run(); } });
            section = "机器条件";
            dialog.show(getModularUI());
            editor.prepareDialog(dialog);
        };
        if (opened != null && owner.equals(machineId)) inspect.run();
        else confirmDiscard(() -> loadMachine(owner, false, inspect));
    }

    private static boolean hasFluid(JsonArray entries, boolean output) {
        return entries != null && entries.asList().stream().anyMatch(entry -> entry.isJsonObject()
                && entry.getAsJsonObject().has("type") && entry.getAsJsonObject().get("type").getAsString().equals("mmcr:fluid")
                && WorkbenchRecipeIO.output(entry) == output);
    }

    private boolean hasFluidPort(int stage, StructureBrush direction) {
        return structure.hasPredicate(stage, predicate -> {
            String type = predicate.get("type").getAsString();
            return type.equals(direction.predicate) || type.equals(StructureBrush.FLUID.predicate);
        });
    }

    private void recipeSettings(UIElement settings, JsonObject recipe, JsonArray requirements) {
        var categories = new LinkedHashMap<String, JsonObject>();
        for (String category : List.of("基础设置", "处理条件", "执行控制", "宿主限制", "其他属性")) categories.put(category, new JsonObject());
        for (var entry : recipe.entrySet()) {
            String key = entry.getKey();
            if (Set.of("type", "recipe_pool", "tick_time", "requirements", "outputs", "modifiers").contains(key)) continue;
            String category = poolPropertyCategory(key);
            categories.computeIfAbsent(category, ignored -> new JsonObject()).add(key, entry.getValue().deepCopy());
        }
        var categoryTabs = column().layout(layout -> layout.widthPercent(100).gapAll(3));
        UIElement categoryRow = null;
        int categoryIndex = 0;
        for (String category : categories.keySet()) {
            if (categoryIndex++ % 2 == 0) {
                categoryRow = row().layout(layout -> layout.widthPercent(100).gapAll(3));
                categoryTabs.addChild(categoryRow);
            }
            var tab = WorkbenchTheme.button(Component.translatable(poolCategoryKey(category)), () -> { poolCategory = category; refreshPoolRecipeDialog(); });
            tab.setId("mmcr_pool_category_" + poolCategoryKey(category).substring(poolCategoryKey(category).lastIndexOf('.') + 1));
            tab.layout(layout -> layout.width(0).height(22).flex(1).minWidth(0));
            if (category.equals(poolCategory)) tab.addClass("selected");
            categoryRow.addChild(tab);
        }
        if (categoryIndex % 2 != 0) categoryRow.addChild(new UIElement().layout(layout -> layout.width(0).flex(1).minWidth(0).paddingHorizontal(5)));
        settings.addChildren(sectionTitle("配方设置"), categoryTabs);
        if (poolCategory.equals("处理条件")) {
            settings.addChild(MachineDataForm.recipeConditionsEditor(requirements, recipeContent,
                updated -> updatePoolField("requirements", updated), null, this::refreshPoolRecipeDialog, Map.of()));
        } else if (poolCategory.equals("执行控制")) {
            settings.addChild(optionalPoolNumber(recipe, "priority"));
            if (recipe.has("max_threads")) {
                settings.addChild(fieldGroup(MachineDataForm.caption("max_threads"),
                    label(Component.literal(recipe.get("max_threads") + "（当前版本已忽略）"))));
            }
            settings.addChildren(
                optionalPoolFlag(recipe, "cancelIfPerTickFails"),
                optionalPoolFlag(recipe, "parallelized"),
                optionalPoolFlag(recipe, "allow_partial_outputs"));
        } else if (poolCategory.equals("宿主限制")) {
            settings.addChild(WorkbenchDialogs.machines(MachineDataForm.caption("required_host_ids"),
                recipe.has("required_host_ids") ? recipe.getAsJsonArray("required_host_ids") : new JsonArray(), machineChoices(), "", next -> {
                    if (next.isEmpty()) removePoolField("required_host_ids"); else updatePoolField("required_host_ids", next);
                    refreshPoolRecipeDialog();
                }));
        } else if (poolCategory.equals("基础设置")) {
            var move = WorkbenchDialogs.entry(poolName(poolFilter), poolFilter, () ->
                WorkbenchDialogs.choose(this, "mmcr_recipe_pool_picker", "移动配方到配方池", "移动配方", "",
                    poolChoices(poolIds()), poolFilter, id -> {
                        if (poolFilter.equals(id)) return;
                        updatePoolField("recipe_pool", new JsonPrimitive(id));
                        poolFilter = id; sharedPools = sharedPools || !bindings.contains(new JsonPrimitive(id)); renderWorkspace();
                    }));
            settings.addChildren(fieldGroup(MachineDataForm.caption("tick_time"), intField(recipe.has("tick_time") ? recipe.get("tick_time").getAsInt() : 200,
                1, Integer.MAX_VALUE, value -> updatePoolField("tick_time", new JsonPrimitive(value)))),
                fieldGroup("更换配方池", move), row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP)).addChildren(
                    WorkbenchTheme.button("修改配方 ID", this::renamePoolRecipe),
                    WorkbenchTheme.icon(WorkbenchTheme.Glyph.COPY, "复制配方", () -> duplicatePoolRecipe(selectedRecipe)),
                    WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, "移除配方", this::confirmPoolRecipeDeletion)
                        .setId("mmcr_recipe_delete").addClass("danger")));
        } else {
            settings.addChild(new MachineDataForm(categories.getOrDefault(poolCategory, new JsonObject()), next ->
                next.getAsJsonObject().entrySet().forEach(entry -> updatePoolField(entry.getKey(), entry.getValue()))));
        }
    }
    private static String poolPropertyCategory(String key) {
        if (Set.of("recipe_pool", "tick_time").contains(key)) return "基础设置";
        if (Set.of("priority", "max_threads", "cancelIfPerTickFails", "parallelized", "allow_partial_outputs").contains(key)) return "执行控制";
        if (key.equals("required_host_ids")) return "宿主限制";
        return "其他属性";
    }
    private static String poolCategoryKey(String category) {
        return "recipe_canvas.machine.pool.category." + switch (category) {
            case "基础设置" -> "basic";
            case "处理条件" -> "conditions";
            case "执行控制" -> "execution";
            case "宿主限制" -> "hosts";
            default -> "other";
        };
    }
    private UIElement optionalPoolNumber(JsonObject recipe, String key) {
        var value = recipe.get(key);
        String initial = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsString() : "";
        return fieldGroup(MachineDataForm.caption(key), textField(initial, text -> {
            if (text.isBlank()) { removePoolField(key); return; }
            try { updatePoolField(key, new JsonPrimitive(new java.math.BigDecimal(text))); }
            catch (NumberFormatException ignored) { }
        }).setNumbersOnlyDouble(-Double.MAX_VALUE, Double.MAX_VALUE));
    }
    private UIElement optionalPoolFlag(JsonObject recipe, String key) {
        var title = wrapped(Component.translatable(MachineDataForm.caption(key)).getString());
        title.layout(layout -> layout.width(0).flex(1).minWidth(0));
        var toggle = new Switch().setOn(recipe.has(key) && recipe.get(key).getAsBoolean(), false);
        toggle.setId("mmcr_recipe_flag_" + key);
        toggle.setOnSwitchChanged(enabled -> {
            if (enabled) updatePoolField(key, new JsonPrimitive(true));
            else removePoolField(key);
        });
        return row().layout(layout -> layout.widthPercent(100).gapAll(6)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChildren(title, toggle);
    }
    private void removePoolField(String key) {
        JsonObject draft = JsonParser.parseString(poolText).getAsJsonObject();
        editSelectedRecipe(draft).getAsJsonObject("recipe").remove(key);
        poolText = gson.toJson(draft); changed();
    }
    private Map<String, JsonObject> poolRecipes() {
        var merged = new TreeMap<String, JsonObject>();
        var recipes = catalog.getAsJsonObject("recipes");
        if (recipes != null) recipes.entrySet().forEach(entry -> merged.put(entry.getKey(), entry.getValue().getAsJsonObject()));
        JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("recipes").entrySet().forEach(entry -> merged.put(entry.getKey(), entry.getValue().getAsJsonObject()));
        merged.values().removeIf(wrapper -> wrapper.has("deleted") && wrapper.get("deleted").getAsBoolean()
            || !poolFilter.equals(wrapper.getAsJsonObject("recipe").get("recipe_pool").getAsString()));
        return merged;
    }
    private JsonObject editSelectedRecipe(JsonObject draft) {
        var recipes = draft.getAsJsonObject("recipes");
        if (!recipes.has(selectedRecipe)) {
            var wrapper = catalog.getAsJsonObject("recipes").getAsJsonObject(selectedRecipe).deepCopy();
            if (!wrapper.getAsJsonObject("source").get("layer").getAsString().equals("local")) wrapper.addProperty("override", true);
            recipes.add(selectedRecipe, wrapper);
        }
        return recipes.getAsJsonObject(selectedRecipe);
    }
    public void importRecipe(String id) {
        if (pending != 0) { afterRequest = () -> importRecipe(id); return; }
        try {
            var recipes = JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("recipes");
            var wrapper = recipes.has(id) ? recipes.getAsJsonObject(id) : catalog.getAsJsonObject("recipes").getAsJsonObject(id);
            if (wrapper == null || wrapper.has("deleted") && wrapper.get("deleted").getAsBoolean()) throw new IllegalArgumentException("目录中没有此机器配方：" + id);
            String pool = wrapper.getAsJsonObject("recipe").get("recipe_pool").getAsString();
            Runnable select = () -> {
                if (!poolsMode || !pool.equals(poolFilter)) sharedPools = !bindings.contains(new JsonPrimitive(pool));
                upgradesMode = false; poolsMode = true; section = "配方池"; poolFilter = pool; selectedRecipe = id; poolCategory = "基础设置";
                renderWorkspace();
            };
            if (recipes.has(id) || wrapper.getAsJsonObject("source").get("layer").getAsString().equals("local")) select.run();
            else Dialog.showCheckBox("编辑外部机器配方", "保存改动时会写入同 ID 覆盖。原始来源文件保留。", accepted -> { if (accepted) select.run(); }).show(getModularUI());
        } catch (Exception error) { message(error.getMessage()); }
    }

    @Override public void convertSmelting(ResourceLocation source, net.minecraft.world.item.crafting.SmeltingRecipe smelting, Runnable back) {
        if (pending != 0) { afterRequest = () -> convertSmelting(source, smelting, back); return; }
        if (poolIds().isEmpty()) { back.run(); editor.notifyStatus("请先创建并绑定目标配方池", true); return; }
        var level = Minecraft.getInstance().level;
        if (level == null || smelting.getIngredients().size() != 1 || smelting.getCookingTime() <= 0) {
            back.run(); editor.notifyStatus("无法完整读取熔炉配方", true); return;
        }
        var dialog = WorkbenchDialogs.form("转换到配方池");
        var form = WorkbenchDialogs.scrollForm(dialog);
        var used = new HashSet<String>(catalog.getAsJsonObject("recipes").keySet());
        used.addAll(JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("recipes").keySet());
        var id = textField(nextId(source + "_mmcr", used), ignored -> {});
        var selection = new LinkedHashSet<String>();
        var owners = wrapped("");
        owners.setDisplay(false);
        var error = wrapped("");
        error.setDisplay(false);
        boolean[] accepted = {false};
        var sourceName = label(smelting.getResultItem(level.registryAccess()).getHoverName());
        sourceName.style(style -> style.tooltips(Component.literal(source.toString())));
        form.addChildren(sourceName, fieldGroup("新配方 ID", id));
        dialog.setOnClose(() -> { if (!accepted[0]) back.run(); });
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        var confirm = WorkbenchTheme.button("加入配方池草稿", () -> {
            try {
                var target = id.getText();
                String selected = selection.iterator().next();
                var draft = JsonParser.parseString(poolText).getAsJsonObject();
                var recipes = draft.getAsJsonObject("recipes");
                if (!validId(target) || recipes.has(target) || catalog.getAsJsonObject("recipes").has(target))
                    throw new IllegalArgumentException("配方 ID 不可用");
                if (!poolIds().contains(selected)) throw new IllegalArgumentException("目标池已变化");
                var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, level.registryAccess());
                var requirement = new cn.howxu.mmcr.api.recipe.requirement.ItemRequirement(cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType.INPUT,
                        smelting.getIngredients().getFirst(), 1, ItemStack.EMPTY);
                var requirements = new JsonArray();
                requirements.add(cn.howxu.mmcr.api.recipe.requirement.MachineRequirement.CODEC.encodeStart(ops, requirement).getOrThrow());
                requirements.add(WorkbenchRecipeIO.encodeOutput(ops, new cn.howxu.mmcr.api.recipe.MachineOutput.ItemOutput(smelting.getResultItem(level.registryAccess()).copy(), 1)));
                var recipe = new JsonObject();
                recipe.addProperty("type", "mmcr:machine_recipe"); recipe.addProperty("recipe_pool", selected);
                recipe.addProperty("tick_time", smelting.getCookingTime()); recipe.add("requirements", requirements); recipe.add("outputs", new JsonArray());
                cn.howxu.mmcr.api.recipe.MachineRecipeJson.parse(ResourceLocation.parse(target), recipe, level.registryAccess(), key -> poolIds().contains(key.toString()));
                var wrapper = new JsonObject(); wrapper.addProperty("new", true); wrapper.add("recipe", recipe);
                recipes.add(target, wrapper);
                if (!draft.getAsJsonObject("pools").has(selected)) draft.getAsJsonObject("pools").add(selected, new JsonObject());
                accepted[0] = true;
                dialog.close();
                poolText = gson.toJson(draft);
                showPool(selected, true);
                selectedRecipe = target; poolCategory = "基础设置"; changed(); buildSection();
            } catch (RuntimeException failure) {
                error.setText(Component.literal(String.valueOf(failure.getMessage())));
                error.setDisplay(true);
            }
        }).addClass("primary").setActive(false);
        var names = poolChoices(poolIds());
        var choices = WorkbenchDialogs.choices(names, selection, pool -> {
            selection.clear(); selection.add(pool);
            var machines = poolMachines(pool);
            owners.setText(Component.literal(machines.isEmpty() ? "此池尚未绑定机器" : "绑定机器 · " + String.join("、", machines)));
            owners.setDisplay(true);
            error.setDisplay(false);
            confirm.setActive(true);
        }, "mmcr_conversion_pool_choice", names.size() > 5);
        form.addChildren(fieldGroup("目标池", choices), owners,
            wrapped("沿用 " + smelting.getCookingTime() + " tick 的熔炼耗时，消耗一个原料。来源配方会保留。"), error);
        dialog.addButton(confirm);
        dialog.show(getModularUI());
    }
    private void confirmPoolRecipeDeletion() {
        var wrapper = poolRecipes().get(selectedRecipe);
        if (wrapper == null) return;
        var source = wrapper.getAsJsonObject("source");
        if (source != null && source.has("ambiguous")) {
            message("此配方有多个来源，请先在源文件中确认要删除的声明");
            return;
        }
        boolean local = source == null || source.get("layer").getAsString().equals("local");
        String title = local ? "删除配方" : "屏蔽外部配方";
        String detail = source == null ? "从草稿中移除此配方？"
            : local ? "保存时从原文件删除此配方。\n" + source.get("path").getAsString()
            : "保存时写入按 ID 屏蔽的规则。原始定义保留。";
        Dialog.showCheckBox(title, detail, accepted -> { if (accepted) deletePoolRecipe(); }).show(getModularUI());
    }
    private void deletePoolRecipe() {
        try {
            boolean previewDeletion = !poolDirty;
            JsonObject draft = JsonParser.parseString(poolText).getAsJsonObject(), recipes = draft.getAsJsonObject("recipes");
            JsonObject selected = editSelectedRecipe(draft);
            if (selected.has("new") && selected.get("new").getAsBoolean()) recipes.remove(selectedRecipe);
            else selected.addProperty("deleted", true);
            poolText = gson.toJson(draft); selectedRecipe = ""; changed(); refreshDirectory(directoryQuery); buildSection();
            if (previewDeletion) saveCurrent(true);
        } catch (Exception error) { message(error.getMessage()); }
    }
    private void renamePoolRecipe() {
        var used = new HashSet<>(catalog.getAsJsonObject("recipes").keySet());
        var draft = JsonParser.parseString(poolText).getAsJsonObject();
        var recipes = draft.getAsJsonObject("recipes");
        used.addAll(recipes.keySet());
        Dialog.stringEditorDialog("修改配方 ID", selectedRecipe, id -> validId(id) && !used.contains(id), id -> {
            try {
                editSelectedRecipe(draft);
                MmcrSourceFiles.stageRecipeRename(recipes, selectedRecipe, id);
                poolText = gson.toJson(draft); selectedRecipe = id;
                changed(); refreshDirectory(directoryQuery); buildSection();
            } catch (IllegalArgumentException error) { message(error.getMessage()); }
        }).show(getModularUI());
    }
    private void importStructure() {
        request("structure-exports", new JsonObject(), result -> {
            var files = new LinkedHashMap<String, String>();
            result.getAsJsonArray("files").forEach(file -> files.put(file.getAsString(), file.getAsString()));
            WorkbenchDialogs.choose(this, "mmcr_structure_import_picker", "导入 多方块结构", "导入选中文件",
                "导入会替换所有阶段及其规则。保存前可撤回。", files, null, file -> {
                    var data = new JsonObject(); data.addProperty("file", file);
                    request("structure-import", data, imported -> {
                        var current = structure.data();
                        for (String rule : List.of("stateSensitive", "dynamicPatterns")) {
                            if (current.has(rule)) imported.add(rule, current.get(rule));
                        }
                        imported.addProperty("id", machineId); structure.replace(imported);
                        stage = 0; layer = -1; draftY = -1; draftLayerPage = 0; structurePreview = null; viewState = null; clearCellSelection(); changed(); buildSection();
                    });
                });
        });
    }
    private void bindingEditor(boolean manage) {
        boolean editable = manage && editableMachine();
        if (manage) {
            var actions = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP));
            if (editable) actions.addChildren(WorkbenchTheme.button("绑定共享池", this::chooseSharedPool).addClass("primary"),
                WorkbenchTheme.button("新建并绑定", () -> createPool(true)));
            actions.addChild(WorkbenchTheme.button("共享配方池目录", () -> showPool("", true)));
            content.addChildren(actions, sectionTitle("已绑定的配方池"));
        }
        var visiblePools = poolIds();
        var bound = bindings.asList().stream().filter(pool -> visiblePools.contains(pool.getAsString())).toList();
        if (bound.isEmpty()) content.addChild(wrapped("本机尚未绑定配方池。"));
        for (var pool : bound) {
            String id = pool.getAsString();
            var line = row().layout(layout -> layout.widthPercent(100).gapAll(4).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
            var link = WorkbenchDialogs.entry(poolName(id), id, () -> showPool(id, false));
            link.layout(layout -> layout.width(0).flex(1).minWidth(0));
            line.addChild(link);
            if (editable) line.addChild(WorkbenchTheme.button("解绑", () -> {
                bindings.remove(pool); changed(); renderWorkspace();
            }));
            content.addChild(line);
        }
    }
    private void showBindings() {
        if (opened == null || pending != 0) return;
        poolsMode = false; section = "绑定配方"; selectedRecipe = ""; renderWorkspace();
    }
    private Map<String, String> poolChoices(Collection<String> ids) {
        var choices = new LinkedHashMap<String, String>();
        ids.forEach(id -> choices.put(id, poolName(id)));
        return choices;
    }
    private void chooseSharedPool() {
        if (bindings.size() >= 64) { message("最多绑定 64 个配方池"); return; }
        var choices = poolIds();
        choices.removeIf(id -> bindings.contains(new JsonPrimitive(id)));
        WorkbenchDialogs.choose(this, "mmcr_shared_pool_picker", "绑定共享池", "绑定并打开",
            choices.isEmpty() ? "可返回绑定页新建配方池。" : "", poolChoices(choices), null, id -> {
                if (bindPool(id)) showPool(id, false);
            });
    }
    private boolean bindPool(String id) {
        if (bindings.size() >= 64) { message("最多绑定 64 个配方池"); return false; }
        bindings.add(id); markMachineChanged();
        return true;
    }
    private void updatePoolField(String name, JsonElement value) {
        JsonObject draft = JsonParser.parseString(poolText).getAsJsonObject(); editSelectedRecipe(draft).getAsJsonObject("recipe").add(name, value);
        poolText = gson.toJson(draft); changed();
    }
    private void createPoolRecipe() {
        if (poolFilter.isBlank()) { message("请先选择或新建配方池"); return; }
        var used = new HashSet<String>(catalog.getAsJsonObject("recipes").keySet());
        used.addAll(JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("recipes").keySet());
        Dialog.stringEditorDialog("新建机器配方 ID", nextId("recipe_canvas:recipe", used),
                value -> validId(value) && !used.contains(value), id -> {
            try {
                var draft = JsonParser.parseString(poolText).getAsJsonObject();
                if (draft.getAsJsonObject("recipes").has(id) || catalog.getAsJsonObject("recipes").has(id))
                    throw new IllegalArgumentException("配方 ID 已存在");
                var recipe = new JsonObject();
                recipe.addProperty("type", "mmcr:machine_recipe");
                recipe.addProperty("recipe_pool", poolFilter);
                recipe.addProperty("tick_time", 200);
                recipe.add("requirements", new JsonArray());
                recipe.add("outputs", new JsonArray());
                addPoolRecipe(draft, id, recipe);
            } catch (RuntimeException error) { message(error.getMessage()); }
        }).show(getModularUI());
    }

    private void duplicatePoolRecipe(String sourceId) {
        var selected = poolRecipes().get(sourceId);
        if (selected == null) return;
        var draft = JsonParser.parseString(poolText).getAsJsonObject();
        var recipes = draft.getAsJsonObject("recipes");
        var existing = catalog.getAsJsonObject("recipes");
        var id = dev.recipecanvas.recipe.data.RecipeEntry.nextCopyId(ResourceLocation.parse(sourceId),
                candidate -> recipes.has(candidate.toString()) || existing.has(candidate.toString()));
        var copy = selected.getAsJsonObject("recipe").deepCopy();
        if (copy.has("id")) copy.addProperty("id", id.toString());
        addPoolRecipe(draft, id.toString(), copy);
    }

    private void addPoolRecipe(JsonObject draft, String id, JsonObject recipe) {
        var wrapper = new JsonObject();
        wrapper.addProperty("new", true);
        wrapper.add("recipe", recipe);
        draft.getAsJsonObject("recipes").add(id, wrapper);
        String pool = recipe.get("recipe_pool").getAsString();
        var pools = draft.getAsJsonObject("pools");
        if (!pools.has(pool)) pools.add(pool, new JsonObject());
        poolText = gson.toJson(draft);
        selectedRecipe = id;
        poolCategory = "基础设置";
        changed();
        renderWorkspace();
    }
    public void save() {
        saveCurrent(false);
    }

    @Override public void review() { saveCurrent(true); }

    private void saveCurrent(boolean review) {
        if (pending != 0 || !catalog.has("machines")) { editor.notifyStatus("请等待机器来源读取完成", true); return; }
        if (upgradesMode) {
            if (upgrades.dirty()) saveUpgrades(() -> {
                if (!machineDirty && opened != null && containsMachine(machineId)) loadMachine(machineId, true);
            });
        } else save(poolsMode, review, null);
    }

    public void saveAll(Runnable onSuccess) {
        if (!isDirty()) { onSuccess.run(); return; }
        if (isBusy() || !catalog.has("machines")) {
            editor.notifyStatus("机器来源尚未就绪，请完成读取后再保存", true);
            return;
        }
        save(false, false, () -> save(true, false, () -> {
            if (upgrades.dirty()) saveUpgrades(onSuccess);
            else onSuccess.run();
        }));
    }

    private void save(boolean savingPools, boolean review, Runnable onSuccess) {
        if (!catalog.has("machines")) return;
        if (savingPools && poolsMode) {
            try { dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.validateSlotNumbers(recipeContent); }
            catch (IllegalArgumentException invalid) { editor.notifyStatus(invalid.getMessage(), true); return; }
        }
        if (savingPools ? !poolDirty : !machineDirty) {
            if (onSuccess != null) onSuccess.run();
            return;
        }
        try {
            var draft = savingPools ? JsonParser.parseString(poolText).getAsJsonObject() : machineDraft();
            if (savingPools && machineDirty && (draft.has("poolRenames") || !draft.getAsJsonObject("bindings").isEmpty())) {
                editor.notifyStatus("配方改动会同步机器绑定，请先保存机器，再保存配方", true);
                return;
            }
            request(savingPools ? "source-pool-preview" : creationDraft != null ? "source-create-preview" : "source-machine-preview", draft, result -> {
                var display = result;
                if (!savingPools) {
                    var warnings = new JsonArray();
                    if (structure != null) {
                        Map.of(Capability.PARALLEL, StructureBrush.PARALLEL, Capability.THREADS, StructureBrush.THREAD).forEach((capability, brush) -> {
                            if (!installed(capability) && capabilityLock(capability) == null && hasBrush(brush))
                                warnings.add("结构仍有「" + brush.title + "」，但「" + capability.title + "」已关闭。");
                        });
                    }
                    if (!warnings.isEmpty()) {
                        display = result.deepCopy();
                        if (!display.has("warnings")) display.add("warnings", new JsonArray());
                        display.getAsJsonArray("warnings").addAll(warnings);
                    }
                }
                var changes = WorkbenchSavePreview.mmcr(result, catalog);
                boolean needsReview = review || !WorkbenchSavePolicy.directMachineEdit(display)
                        || changes.stream().anyMatch(change -> change.after().isJsonNull());
                Runnable write = () -> { preview = result; commit(onSuccess); };
                if (needsReview) {
                    WorkbenchSavePreview.show(editor, changes, display, write, () -> undoEdit(savingPools));
                } else write.run();
            });
        } catch (Exception error) {
            preview = null;
            editor.notifyStatus("校验失败：" + error.getMessage(), true);
        }
    }
    private TreeSet<String> poolIds() {
        var ids = new TreeSet<String>();
        if (catalog.has("poolNames")) ids.addAll(catalog.getAsJsonObject("poolNames").keySet());
        if (catalog.has("recipes")) for (var value : catalog.getAsJsonObject("recipes").entrySet()) ids.add(value.getValue().getAsJsonObject().getAsJsonObject("recipe").get("recipe_pool").getAsString());
        if (catalog.has("bindings")) for (var value : catalog.getAsJsonObject("bindings").entrySet()) for (var pool : value.getValue().getAsJsonArray()) ids.add(pool.getAsString());
        bindings.forEach(pool -> ids.add(pool.getAsString()));
        if (catalog.has("deletedPools")) ids.removeAll(catalog.getAsJsonObject("deletedPools").keySet());
        if (!poolText.isBlank()) ids.addAll(JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("pools").keySet());
        if (!poolText.isBlank()) JsonParser.parseString(poolText).getAsJsonObject().getAsJsonObject("pools").entrySet().forEach(entry -> {
            if (entry.getValue().getAsJsonObject().has("deleted")) ids.remove(entry.getKey());
        });
        return ids;
    }
    private void deletePool() {
        if (poolFilter.isBlank()) return;
        if (machineDirty) { message("删除配方池会同步机器绑定，请先保存机器草稿"); return; }
        String id = poolFilter;
        Dialog.showCheckBox("删除配方池", "删除 " + id + " 及其中的本地配方，并解除所有机器绑定？外部配方将按 ID 屏蔽，注册绑定变更仍需重启。", accepted -> {
            if (!accepted) return;
            try {
                var draft = JsonParser.parseString(poolText).getAsJsonObject();
                dev.recipecanvas.mmcr.design.MmcrSourceFiles.stagePoolDeletion(draft, id, catalog);
                poolText = gson.toJson(draft); poolFilter = ""; selectedRecipe = "";
                changed(); renderWorkspace();
            } catch (Exception error) { message("无法删除配方池：" + error.getMessage()); }
        }).show(getModularUI());
    }
    private void renamePool() {
        if (machineDirty) { message("修改池 ID 会同步机器绑定，请先保存机器草稿"); return; }
        var used = poolIds();
        var draft = JsonParser.parseString(poolText).getAsJsonObject();
        used.addAll(draft.getAsJsonObject("pools").keySet());
        Dialog.stringEditorDialog("修改配方池 ID · 同步配方和机器绑定", poolFilter, id -> validId(id) && !used.contains(id), id -> {
            try {
                MmcrSourceFiles.stagePoolRename(draft, poolFilter, id, catalog);
                poolText = gson.toJson(draft); poolFilter = id; selectedRecipe = "";
                changed(); renderWorkspace();
            } catch (IllegalArgumentException error) { message(error.getMessage()); }
        }).show(getModularUI());
    }
    private void createPool(boolean bind) {
        var used = poolIds();
        var dialog = WorkbenchDialogs.form(bind ? "新建并绑定配方池" : "新建共享配方池");

        var idField = textField(nextId(bind ? effectiveMachineId() + "_recipes" : "recipe_canvas:pool", used), ignored -> {});
        var nameField = textField("", ignored -> {});
        var error = wrapped("");
        WorkbenchDialogs.scrollForm(dialog).addChildren(fieldGroup("配方池 ID", idField), fieldGroup("显示名称（可选）", nameField), error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("创建配方池", () -> {
            String id = idField.getText().strip(), name = nameField.getText().strip();
            if (!validId(id) || poolIds().contains(id) || name.length() > 160) {
                error.setText(Component.literal("请填写未使用的池 ID，显示名称最多 160 字符")); return;
            }
            if (bind && !bindPool(id)) { error.setText(Component.literal("最多绑定 64 个配方池")); return; }
            var draft = JsonParser.parseString(poolText).getAsJsonObject();
            var pool = new JsonObject(); pool.addProperty("name", name.isBlank() ? id : name);
            draft.getAsJsonObject("pools").add(id, pool); poolText = gson.toJson(draft);
            dialog.close(); showPool(id, !bind); changed();
        }).addClass("primary"));
        editor.applyWorkbenchTheme(dialog);
        dialog.show(getModularUI());
    }
    private void deleteMachine(String id) {
        if (opened == null || !opened.has("startupHash") || !opened.getAsJsonObject("machine").has("hash")) { message("请先打开有静态来源的机器"); return; }
        Dialog.showCheckBox("删除机器", "删除 " + id + " 的机器定义与结构并放弃此机器草稿？会备份文件，注册变更需重启。", accepted -> {
            if (!accepted) return;
            var draft = new JsonObject(); draft.add("startupHash", opened.get("startupHash")); draft.add("hash", opened.getAsJsonObject("machine").get("hash"));
            request("source-delete-preview", draft, result -> { preview = result; commit(null); });
        }).show(getModularUI());
    }
    private void commit(Runnable onSuccess) {
        if (preview == null) return;
        String kind = preview.get("kind").getAsString();
        boolean savingPools = kind.equals("pools");
        String created = kind.equals("creation") ? preview.getAsJsonObject("draft").get("id").getAsString() : "";
        String renamed = preview.getAsJsonObject("draft").has("newId") ? preview.getAsJsonObject("draft").get("newId").getAsString() : "";
        request("source-save", MmcrSourceFiles.previewConfirmation(preview), result -> {
            preview = null;
            if (savingPools) {
                poolDirty = false; poolText = "{\"bindings\":{},\"pools\":{},\"recipes\":{}}";
                resetPoolUndo();
            } else {
                machineDirty = false; creationDraft = null;
                advancedRegistrations.clear();
                if (kind.equals("delete")) clearMachine();
                if (!created.isBlank()) machineId = created;
                if (!renamed.isBlank()) machineId = renamed;
                resetMachineUndo();
            }
            editor.clearSaveStatus();
            if (onSuccess != null) {
                refresh(onSuccess);
                return;
            }
            refresh(() -> {
                if (!machineId.isBlank() && !machineDirty && containsMachine(machineId)) loadMachine(machineId, true);
                else message(draftStatus());
            });
        });
    }
    private void createMachine() {
        if (pending != 0) { message("请等待当前请求完成"); return; }
        var used = machineChoices().keySet();
        var dialog = WorkbenchDialogs.form("新建空白机器");
        dialog.setId("mmcr_create_blank");

        var id = textField(nextId("recipe_canvas:machine", used), ignored -> {});
        id.setId("mmcr_create_id");
        var name = textField("", ignored -> {});
        name.setId("mmcr_create_name");
        var error = wrapped("");
        WorkbenchDialogs.scrollForm(dialog).addChildren(fieldGroup("机器 ID", id), fieldGroup("显示名称（可选）", name), error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("创建草稿", () -> {
            String requestedId = id.getText().strip(), title = name.getText().strip();
            if (!validId(requestedId) || used.contains(requestedId)) {
                error.setText(Component.literal("请输入未使用的机器 ID（命名空间:路径）")); return;
            }
            if (title.length() > 160) { error.setText(Component.literal("显示名称最长 160 个字符")); return; }
            var draft = new JsonObject();
            draft.addProperty("id", requestedId);
            draft.addProperty("name", title.isBlank() ? requestedId : title);
            draft.addProperty("template", MmcrStructureDocument.STANDARD);
            confirmDiscard(() -> { dialog.close(); previewNewMachine(draft); });
        }).setId("mmcr_create_finish").addClass("primary"));
        editor.applyWorkbenchTheme(dialog);
        dialog.show(getModularUI());
    }
    private Map<String, String> registeredModules() {
        var machines = machineChoices();
        var modules = new TreeMap<String, String>();
        MachineRegistry.effectiveSnapshot().forEach((id, machine) -> {
            if (machine.role() == cn.howxu.mmcr.api.machine.MachineRole.MODULE && !id.toString().equals(machineId) && !id.toString().equals(effectiveMachineId()))
                modules.put(id.toString(), machines.getOrDefault(id.toString(), id.toString()));
        });
        if (catalog.has("machines")) for (var element : catalog.getAsJsonArray("machines")) {
            var row = element.getAsJsonObject();
            String id = row.get("id").getAsString();
            if (!row.has("role")) continue;
            if (row.get("role").getAsString().equals("MODULE") && !id.equals(machineId) && !id.equals(effectiveMachineId()))
                modules.put(id, machines.getOrDefault(id, id));
            else modules.remove(id);
        }
        return modules;
    }
    private void createMachine(String template) {
        var used = machineChoices().keySet();
        Dialog.stringEditorDialog("复制机器 ID", nextId(template + "_copy", used), value -> validId(value) && !used.contains(value), id -> {
            JsonObject draft = new JsonObject(); draft.addProperty("id", id); draft.addProperty("name", id); draft.addProperty("template", template);
            draft.addProperty("pool", nextId(id + "_recipes", poolIds()));
            confirmDiscard(() -> previewNewMachine(draft));
        }).show(getModularUI());
    }
    static String nextId(String base, Set<String> used) {
        if (!used.contains(base)) return base;
        for (int suffix = 2; ; suffix++) if (!used.contains(base + "_" + suffix)) return base + "_" + suffix;
    }
    private void previewNewMachine(JsonObject draft) {
        String id = draft.get("id").getAsString();
        draft.addProperty("nameLanguage", Minecraft.getInstance().getLanguageManager().getSelected());
        request("source-create-preview", draft, result -> {
                if (observedMachine == null) resetMachineUndo();
                appearanceState = new MmcrAppearanceView.State();
                machineId = id; creationDraft = draft; opened = result.getAsJsonObject("view");
                machineNameDraft = null; controllerNameDraft = null; arguments.clear(); pickedBlocks.clear(); renamedMachine = ""; preview = null; structurePreview = null; viewState = null;
                for (var property : opened.getAsJsonArray("properties")) {
                    var declaration = property.getAsJsonObject();
                    if (declaration.get("editable").getAsBoolean()) arguments.put(declaration.get("index").getAsInt(), declaration.get("args").toString());
                }
                addEmptyProperties();
                structure = new MmcrStructureDocument(opened.getAsJsonObject("machine"));
                bindings = draft.has("bindings") ? draft.getAsJsonArray("bindings").deepCopy() : new JsonArray();
                if (draft.has("pool") && !draft.get("pool").getAsString().isBlank()) bindings.add(draft.get("pool"));
                originalBindings = new JsonArray();
                selectStructureStage(0); structureHighlights = false; section = "机器配置"; poolsMode = false;
                markMachineChanged(); renderWorkspace(); message("草稿已创建。选择配置分类编辑机器功能，保存注册后需重启。");
        });
    }
    private void addEmptyProperties() {
        var declarations = opened.getAsJsonArray("properties");
        var methods = new HashSet<String>();
        declarations.forEach(value -> methods.add(value.getAsJsonObject().get("method").getAsString()));
        int index = -declarations.size() - 1;
        for (String method : dev.recipecanvas.mmcr.design.MmcrStartupSource.literalMethods()) {
            if (MmcrStartupSource.isDisplayNameMethod(method)) continue;
            if (methods.contains(method) || DUTY_METHODS.contains(method) || MmcrStartupSource.retiredProperty(method)) continue;
            try {
                var args = dev.recipecanvas.mmcr.design.MmcrStartupSource.newArguments(method);
                if (method.equals("controllerTooltip")) args.add("");
                dev.recipecanvas.mmcr.design.MmcrStartupSource.validateArguments(method, args, true);
                for (int argument = 0; argument < args.size(); argument++)
                    if (args.get(argument).getAsJsonPrimitive().isNumber()) args.set(argument, JsonNull.INSTANCE);
                var declaration = new JsonObject();
                declaration.addProperty("index", index--);
                declaration.addProperty("method", method);
                declaration.addProperty("group", dev.recipecanvas.mmcr.design.MmcrStartupSource.group(method));
                declaration.addProperty("editable", true);
                declaration.add("args", args);
                declarations.add(declaration);
            } catch (IllegalArgumentException ignored) { }
        }
    }
}
