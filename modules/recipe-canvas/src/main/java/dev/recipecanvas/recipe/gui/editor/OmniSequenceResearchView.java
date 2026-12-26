package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.client.WorkbenchSearch;
import dev.vfyjxf.taffy.style.FlexWrap;
import dev.vfyjxf.taffy.style.TaffyPosition;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchTheme.Glyph;
import dev.recipecanvas.client.WorkbenchWorkspace;
import dev.recipecanvas.files.RecipeDocuments.SourceCatalog;
import dev.recipecanvas.kubejs.WorkbenchReload;
import dev.recipecanvas.project.ResearchGraph;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;
import static dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.*;

final class OmniSequenceResearchView {
    private static final int CARD_WIDTH = 172;
    private static final int CARD_HEIGHT = 24;
    private static final int COLUMN_STEP = CARD_WIDTH + 46;
    private static final int ROW_STEP = 34;
    private static final int INSET = 18;

    private final RecipeEditor editor;
    final UIElement directory = column().setId("workbench_research_directory");
    final UIElement content = column().setId("workbench_research_graph");
    private final UIElement entries = column().layout(layout -> layout.widthPercent(100).gapAll(3));
    private List<OmniSequenceGeneratedResearch.Generated> generated = List.of();
    private String runtimeMessage = "";
    private final UIElement details = column().layout(layout -> layout.widthPercent(100).gapAll(5));
    private final ScrollerView inspector = WorkbenchWorkspace.list(details);
    private final ResearchTreeViewport viewport = new ResearchTreeViewport(content);
    private final Label empty = line("");
    private final Map<ResearchGraph.Key, Placement> positions = new LinkedHashMap<>();
    private final Map<ResearchGraph.Key, Button> cards = new LinkedHashMap<>();
    private final Map<ResearchGraph.Key, Button> directoryRows = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final boolean writable = RecipeProjectType.mayWriteScripts();
    private List<Node> nodes = List.of();
    private SourceCatalog sources;
    private Button matterTab;
    private Button starTab;
    private TextField search;
    private boolean sourceScanFailed;
    private boolean sourceReadFailed;
    private ResourceLocation type = MATTER;
    private ResourceLocation pendingFocusId;
    private Node selected;
    private String query = "";
    private long runtimeVersion = -1;
    private boolean inspectorExpanded = true;

    private record Placement(Node node, int x, int y) {}
    private record Edge(Placement from, Placement to) {}

    OmniSequenceResearchView(RecipeEditor editor) {
        this.editor = editor;
        build();
    }

    void focus(RecipeEntry entry) {
        if (entry == null) return;
        switchTree(entry.isType(STAR) ? STAR : MATTER);
        if (!query.isBlank()) search.setText("", true);
        pendingFocusId = entry.getRecipeId();
        refresh();
    }

    void focusSearch() { editor.getModularUI().requestFocus(search); }
    boolean hasSelection() { return selected != null; }
    boolean inspectorVisible() { return inspectorExpanded; }
    void toggleInspector() { inspectorExpanded = !inspectorExpanded; inspect(); }

    void tick() {
        refreshRuntime();
        var ready = readySources();
        boolean failed = editor.recipeScanError != null;
        if (ready != sources || failed != sourceScanFailed) refresh();
    }

    private void refreshRuntime() {
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        long version = WorkbenchReload.version();
        if (runtimeVersion == version || WorkbenchReload.current().state().equals("reloading")) return;
        runtimeVersion = version;
        if (server == null) {
            runtimeMessage = "联动目录需要本地单人世界";
            return;
        }
        runtimeMessage = "正在读取联动研究…";
        OmniSequenceGeneratedResearch.request(server).whenComplete((result, error) -> client.execute(() -> {
            if (version != WorkbenchReload.version() || client.getSingleplayerServer() != server) return;
            if (error != null) com.mojang.logging.LogUtils.getLogger().warn("Could not read OmniSequence generated research", error);
            generated = error == null ? result : List.of();
            runtimeMessage = error == null ? "" : "联动研究读取失败";
            refresh();
        }));
    }

    private SourceCatalog readySources() {
        return editor.recipeCatalogReady && editor.recipeScanError == null ? editor.recipeCatalog : null;
    }

    private List<Node> readNodes() {
        return RecipeResearchCatalog.read(editor, editor.researchProject(), generated).stream()
                .sorted(Comparator.comparingInt(Node::order).thenComparing(Node::id)).toList();
    }

    void refresh() {
        sources = readySources();
        sourceScanFailed = editor.recipeScanError != null;
        var key = selected == null ? null : selected.graph().key();
        try {
            nodes = readNodes();
            sourceReadFailed = false;
        } catch (RuntimeException failure) {
            nodes = List.of();
            sourceReadFailed = true;
            com.mojang.logging.LogUtils.getLogger().warn("Could not refresh the research tree", failure);
        }
        selected = nodes.stream().filter(node -> node.graph().key().equals(key)).findFirst().orElse(null);
        boolean center = false;
        if (pendingFocusId != null) {
            var focus = findFocus(pendingFocusId);
            if (focus != null || sources != null) pendingFocusId = null;
            if (focus != null) {
                selected = focus;
                center = true;
            }
        }
        renderTree();
        if (center) centerSelection();
    }

    private Node findFocus(ResourceLocation id) {
        return tree().stream().filter(this::editable).filter(node -> node.id().equals(id)
                || node.generated() != null && id.equals(node.generated().declarationId())).findFirst().orElse(null);
    }

    private void build() {
        matterTab = WorkbenchTheme.button("物质研究", () -> switchTree(MATTER));
        starTab = WorkbenchTheme.button("星算研究", () -> switchTree(STAR));
        matterTab.setId("workbench_research_matter");
        starTab.setId("workbench_research_star");
        selectTab();
        search = textField("", value -> {
            if (query.equals(value)) return;
            query = value;
            pendingFocusId = null;
            viewport.reset();
            renderTree();
        });
        search.setId("workbench_research_search");
        search.textFieldStyle(style -> style.placeholder(Component.literal("搜索研究名称或 ID")));
        search.layout(layout -> layout.widthPercent(100));
        var reset = WorkbenchTheme.icon(Glyph.TARGET, "定位当前节点", this::centerSelection);
        var integrations = WorkbenchTheme.button("联动研究",
                () -> OmniSequenceResearchSources.show(editor, nodes, runtimeMessage, this::locate))
                .setId("workbench_research_integrations");
        directory.layout(layout -> layout.paddingAll(5).gapAll(4));
        directory.addChildren(WorkbenchWorkspace.tabs(matterTab, starTab), search, WorkbenchWorkspace.list(entries));
        if (writable) directory.addChildren(
                WorkbenchTheme.button("新建根研究", () -> create(null)).setId("workbench_research_add_root"),
                WorkbenchTheme.button("新建机器配方联动", () -> create(null, IMPORT)).setId("workbench_research_add_import"));

        viewport.graph.style(style -> style.backgroundTexture(this::paintGraph));
        empty.layout(layout -> layout.positionType(TaffyPosition.ABSOLUTE).left(INSET).top(INSET)
                .widthAuto().right(INSET));
        empty.setAllowHitTest(false);
        viewport.addChild(empty);

        var main = row().layout(layout -> layout.widthPercent(100).flex(1).minHeight(0).gapAll(4));
        inspector.setId("workbench_research_inspector");
        WorkbenchWorkspace.inspectorSurface(inspector);
        inspector.layout(layout -> layout.flexGrow(0).flexShrink(0).widthPercent(29)
                .minWidth(112).maxWidth(184).heightPercent(100));
        main.addChildren(viewport, inspector);
        content.layout(layout -> layout.gapAll(4));
        content.addChildren(row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(FlexWrap.WRAP))
                .addChildren(reset.setId("workbench_research_center"), integrations), main);
    }

    private void selectTab() {
        (type.equals(MATTER) ? matterTab : starTab).addClass("selected");
        (type.equals(MATTER) ? starTab : matterTab).removeClass("selected");
    }

    private void switchTree(ResourceLocation target) {
        if (type.equals(target)) return;
        type = target;
        selectTab();
        pendingFocusId = null;
        selected = null;
        viewport.reset();
        renderTree();
    }

    private void centerSelection() {
        if (selected == null) {
            viewport.reset();
            return;
        }
        var placement = positions.get(selected.graph().key());
        if (placement != null) viewport.center(placement.x() + CARD_WIDTH / 2f, placement.y() + CARD_HEIGHT / 2f);
    }

    private void locate(Node node) {
        if (!editable(node)) return;
        switchTree(MATTER);
        if (!query.isBlank()) search.setText("", true);
        var placement = positions.get(node.graph().key());
        if (placement == null) return;
        select(placement.node());
        centerSelection();
    }

    private List<Node> tree() {
        String family = type.equals(STAR) ? STAR_FAMILY : MATTER_FAMILY;
        return nodes.stream().filter(node -> node.graph().key().family().equals(family)).toList();
    }

    private boolean editable(Node node) {
        return writable && node.canEdit() && (sources != null || node.local() != null && node.generated() == null);
    }

    private static boolean canEditLinks(Node node) {
        return node.local() != null || node.sources().size() <= 1;
    }

    private static ResearchGraph.Node visibleLinks(Node node) {
        var key = node.graph().key();
        var prerequisites = canEditLinks(node) ? node.editableLinks().prerequisites() : Map.<String, String>of();
        return new ResearchGraph.Node(key, prerequisites, List.of());
    }

    private void renderTree() {
        viewport.graph.clearAllChildren();
        entries.clearAllChildren();
        positions.clear();
        cards.clear();
        directoryRows.clear();
        edges.clear();
        var shown = tree().stream().filter(this::editable)
                .filter(node -> query.isBlank() || WorkbenchSearch.matchesQuery(title(node) + " " + node.id(), query)).toList();
        if (!shown.contains(selected)) selected = shown.isEmpty() ? null : shown.getFirst();
        var links = shown.stream().map(OmniSequenceResearchView::visibleLinks).toList();
        var columns = new ResearchGraph(links).columns();
        var nextRow = new LinkedHashMap<Integer, Integer>();
        for (var node : shown) {
            var key = node.graph().key();
            int col = columns.get(key);
            int index = nextRow.merge(col, 1, Integer::sum) - 1;
            var position = new Placement(node, INSET + col * COLUMN_STEP, INSET + index * ROW_STEP);
            positions.put(key, position);
            var card = WorkbenchDialogs.entry(title(node), node.id().toString(), () -> select(node));
            card.setId("workbench_research_node_" + node.id()).layout(layout -> layout.positionType(TaffyPosition.ABSOLUTE)
                    .left(position.x()).top(position.y()).width(CARD_WIDTH).height(CARD_HEIGHT));
            if (node == selected) card.addClass("selected");
            cards.put(key, card);
            viewport.graph.addChild(card);
            var item = WorkbenchDialogs.entry(title(node), node.id().toString(), () -> {
                editor.showResearchTree(null);
                select(node);
                centerSelection();
            });
            item.setId("workbench_research_directory_node_" + node.id());
            if (node == selected) item.addClass("selected");
            directoryRows.put(key, item);
            entries.addChild(item);
        }
        for (var target : links) for (var parent : target.prerequisites().keySet()) {
            var from = positions.get(new ResearchGraph.Key(target.key().family(), parent));
            if (from != null) edges.add(new Edge(from, positions.get(target.key())));
        }
        int rows = nextRow.values().stream().mapToInt(Integer::intValue).max().orElse(1);
        int span = nextRow.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        viewport.resizeGraph(2 * INSET + span * COLUMN_STEP + CARD_WIDTH, 2 * INSET + (rows - 1) * ROW_STEP + CARD_HEIGHT);
        empty.setDisplay(shown.isEmpty());
        if (shown.isEmpty()) empty.setText(Component.literal(emptyMessage()));
        if (shown.isEmpty()) entries.addChild(line(emptyMessage()));
        inspect();
        editor.applyWorkbenchTheme(viewport.graph);
        editor.applyWorkbenchTheme(entries);
    }

    private String emptyMessage() {
        if (!writable) return "进入有写入权限的单人世界后可编辑研究";
        if (sourceReadFailed) return "研究来源读取失败，请重新打开研究树";
        if (sources == null) return editor.recipeScanError == null ? "正在读取配方来源…" : "配方来源读取失败";
        if (!query.isBlank()) return "没有匹配的可编辑研究";
        return runtimeMessage.isEmpty() ? "暂无可编辑研究" : runtimeMessage;
    }

    private void select(Node node) {
        pendingFocusId = null;
        if (selected == node) return;
        if (selected != null && cards.containsKey(selected.graph().key())) cards.get(selected.graph().key()).removeClass("selected");
        if (selected != null && directoryRows.containsKey(selected.graph().key())) directoryRows.get(selected.graph().key()).removeClass("selected");
        selected = node;
        if (cards.containsKey(node.graph().key())) cards.get(node.graph().key()).addClass("selected");
        if (directoryRows.containsKey(node.graph().key())) directoryRows.get(node.graph().key()).addClass("selected");
        inspect();
    }

    private void paintGraph(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float width, float height, float partial) {
        int left = Math.round(x), top = Math.round(y);
        for (var edge : edges) {
            var source = edge.from();
            var target = edge.to();
            int color = source.node() == selected || target.node() == selected ? 0xffb2cf99 : 0xff7a8984;
            int x1 = left + source.x() + CARD_WIDTH, x2 = left + target.x();
            int y1 = top + source.y() + CARD_HEIGHT / 2, y2 = top + target.y() + CARD_HEIGHT / 2;
            if (x1 < x2) {
                int turn = (x1 + x2) / 2;
                horizontal(graphics, x1, turn, y1, color);
                vertical(graphics, turn, y1, y2, color);
                horizontal(graphics, turn, x2, y2, color);
            } else {
                int lane = y1 <= y2 ? y1 + CARD_HEIGHT / 2 + 4 : y1 - CARD_HEIGHT / 2 - 4;
                horizontal(graphics, x1, x1 + 7, y1, color);
                vertical(graphics, x1 + 7, y1, lane, color);
                horizontal(graphics, x2 - 7, x1 + 7, lane, color);
                vertical(graphics, x2 - 7, lane, y2, color);
                horizontal(graphics, x2 - 7, x2, y2, color);
            }
            graphics.fill(x2 - 4, y2 - 2, x2 - 2, y2 + 3, color);
            graphics.fill(x2 - 2, y2 - 1, x2, y2 + 2, color);
        }
    }

    private static void horizontal(GuiGraphics graphics, int x1, int x2, int y, int color) {
        graphics.fill(Math.min(x1, x2), y, Math.max(x1, x2) + 1, y + 1, color);
    }

    private static void vertical(GuiGraphics graphics, int x, int y1, int y2, int color) {
        graphics.fill(x, Math.min(y1, y2), x + 1, Math.max(y1, y2) + 1, color);
    }

    private void inspect() {
        details.clearAllChildren();
        inspector.setDisplay(selected != null && inspectorExpanded);
        if (selected == null) return;
        var node = selected;
        var heading = line(title(node));
        heading.setText(Component.literal(title(node)).withStyle(net.minecraft.ChatFormatting.BOLD));
        heading.textStyle(style -> style.adaptiveWidth(false).adaptiveHeight(true));
        heading.layout(layout -> layout.minHeight(14).flexShrink(0));
        details.addChild(heading);
        String editLabel = node.generated() != null ? "编辑导入声明"
                : node.canOverride() && node.local() == null ? "创建覆盖草稿" : "编辑研究";
        details.addChild(WorkbenchTheme.button(editLabel, () -> editor.editResearchNode(node, false))
                .addClass("primary").setId("workbench_research_edit_node"));
        if (canEditLinks(node)) {
            String linkLabel = node.type().equals(STAR) ? "编辑前置研究" : "编辑前置与解锁";
            details.addChild(WorkbenchTheme.button(linkLabel, () -> editor.editResearchNode(node, true))
                    .setId("workbench_research_edit_links"));
        }
        if (!node.type().equals(IMPORT)) details.addChild(WorkbenchTheme.button("新增后续研究", () -> create(node))
                .setId("workbench_research_add_child"));
        editor.applyWorkbenchTheme(details);
    }

    private void create(Node parent) {
        create(parent, type);
    }

    private void create(Node parent, ResourceLocation draftType) {
        var form = WorkbenchDialogs.form(draftType.equals(IMPORT) ? "新建机器配方联动" : parent == null ? "新建根研究" : "新增后续研究");
        var key = textField("kubejs:research/", ignored -> {});
        key.setId("workbench_research_new_id");
        var status = line("");
        var body = WorkbenchDialogs.scrollForm(form);
        body.addChild(fieldGroup("研究 ID", key));
        if (parent != null) body.addChild(line("前置研究 · " + title(parent)));
        body.addChild(status);
        form.addButton(WorkbenchTheme.button("取消", form::close));
        form.addButton(WorkbenchTheme.button("创建草稿", () -> {
            var id = ResourceLocation.tryParse(key.getText().strip());
            if (!editor.recipeCatalogReady || editor.recipeScanError != null) { status.setText(Component.literal("请等配方来源读取完成")); return; }
            if (id == null || !WorkbenchDialogs.validId(id.toString()) || id.getPath().endsWith("/")
                    || editor.recipeIdInUse(id) || nodes.stream().anyMatch(node -> node.id().equals(id))) {
                status.setText(Component.literal("请填写有效且未占用的研究 ID"));
                return;
            }
            try {
                var draft = RecipeResearchCatalog.create(id, draftType, parent);
                form.close();
                editor.createRecipeDraft(draft);
            } catch (RuntimeException failure) { status.setText(Component.literal(String.valueOf(failure.getMessage()))); }
        }).addClass("primary").setId("workbench_research_create"));
        editor.prepareDialog(form);
        form.show(editor.getModularUI());
    }

    static String title(Node node) { return Component.translatable(node.title()).getString(); }

    static Label line(String text) {
        var label = label(Component.literal(text));
        label.textStyle(style -> style.textWrap(TextWrap.WRAP));
        label.layout(layout -> layout.widthPercent(100).minWidth(0));
        return label;
    }
}
