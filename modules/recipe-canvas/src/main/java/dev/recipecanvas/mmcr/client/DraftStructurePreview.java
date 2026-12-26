package dev.recipecanvas.mmcr.client;

import cn.howxu.mmcr.api.machine.*;
import cn.howxu.mmcr.client.preview.StructurePreviewPanel;
import cn.howxu.mmcr.client.preview.StructurePreviewSchema;
import cn.howxu.mmcr.client.preview.PreviewCamera;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import dev.recipecanvas.mmcr.design.MmcrStructureDocument;
import dev.recipecanvas.mmcr.design.MmcrStructureEditor;
import dev.recipecanvas.mmcr.design.MmcrStructureFiles;
import dev.recipecanvas.mmcr.design.MmcrStructureLimits;
import dev.recipecanvas.mmcr.mixin.StructurePreviewPanelAccessor;
import dev.recipecanvas.mmcr.mixin.StructurePreviewSchemaAccessor;
import dev.recipecanvas.mmcr.mixin.StructurePreviewWidgetAccessor;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** The native MMCR renderer sees only the draft; it never changes the registered machine. */
public final class DraftStructurePreview extends UIElement {
    @FunctionalInterface public interface Edit { void accept(BlockPos position, Direction face, boolean erase, boolean extend); }
    private final StructurePreviewPanel panel;
    public record ViewState(org.joml.Vector3f target, float distance, float yaw, float pitch) {}
    private ViewState restore;
    private int restoreLayer = -1;
    private double downX, downY, lastX, lastY;
    private int pressedButton;
    private java.util.List<BlockPos> highlighted = java.util.List.of();
    private java.util.Map<BlockPos, Integer> nativeHighlights;
    private boolean updateHighlights;
    private boolean pressed, moved;

    public static void addStages(UIElement body, JsonObject data) {
        var document = new MmcrStructureDocument(data);
        var stages = new ArrayList<Integer>(); for (int i = 0; i < document.stages().size(); i++) stages.add(i);
        var preview = column().layout(layout -> layout.widthPercent(100));
        Consumer<Integer> select = stage -> {
            preview.clearAllChildren();
            int limit = MmcrStructureLimits.previewLimit();
            int y = MmcrStructureLimits.entries(document.stage(stage)) > limit ? document.anchor(stage)[1] : -1;
            preview.addChild(new DraftStructurePreview(null, document, stage, y, 0, Math.max(1, limit - 1), null));
        };
        body.addChild(selector(stages, 0, stage -> Component.literal("阶段 " + (stage + 1) + " / " + stages.size()), select)
            .setId("mmcr_preview_stage"));
        body.addChild(preview); select.accept(0);
    }

    public DraftStructurePreview(Machine original, MmcrStructureDocument document, int stage, int onlyY, Edit edit) {
        this(original, document, stage, onlyY, 0, Integer.MAX_VALUE, edit);
    }
    public DraftStructurePreview(Machine original, MmcrStructureDocument document, int stage, int onlyY, int offset, int length, Edit edit) {
        this(draft(original, document, onlyY, offset, length), stage, edit);
    }
    private static Machine draft(Machine original, MmcrStructureDocument document, int onlyY, int offset, int length) {
        var data = document.data();
        var id = ResourceLocation.parse(data.get("id").getAsString());
        var stages = MachineStructureFamily.of(MmcrStructureFiles.definition(id.toString(), data, onlyY, offset, length)).stages();
        var bases = new ArrayList<Map<Character, BlockState>>();
        var isLiteralPart = MmcrStructureEditor.literalParts();
        for (var stage : data.getAsJsonArray("stages")) {
            var states = new LinkedHashMap<Character, BlockState>();
            stage.getAsJsonObject().getAsJsonObject("keys").entrySet().forEach(entry -> {
                var parts = MmcrStructureEditor.optionalParts(entry.getValue().getAsJsonObject(), isLiteralPart);
                if (parts != null) states.put(entry.getKey().charAt(0),
                    MmcrStructureEditor.explicitState(MmcrStructureEditor.decode(parts.base(), 0)));
            });
            bases.add(Map.copyOf(states));
        }
        var controller = original == null ? MachineControllerSpec.defaultsFor(id) : original.controller();
        return new DraftMachine(id, controller, stages, List.copyOf(bases));
    }

    public static DraftStructurePreview registered(Machine machine, int stage) {
        return new DraftStructurePreview(new DraftMachine(machine.registryName(), machine.controller(), machine.structureStages(), List.of()), stage, null);
    }

    public record DraftMachine(ResourceLocation registryName, MachineControllerSpec controller,
                               List<MachineStructureStage> structureStages,
                               List<Map<Character, BlockState>> bases) implements Machine {
        @Override public BlockArray pattern() { return structureStages.getFirst().pattern(); }

        public void applyBaseStates(StructurePreviewSchema schema, int stage) {
            var pattern = structureStages.get(stage).pattern();
            var overrides = new LinkedHashMap<BlockPos, BlockState>();
            if (bases.isEmpty()) {
                var isPart = MmcrStructureEditor.functionalParts();
                var seen = new IdentityHashMap<BlockPredicate, Optional<BlockState>>();
                for (var position : schema.states().keySet()) {
                    if (position.equals(BlockPos.ZERO) || schema.levelSlots().containsKey(position)) continue;
                    var predicate = pattern.get(position);
                    if (!(predicate instanceof BlockPredicate.AnyOf)) continue;
                    var base = seen.computeIfAbsent(predicate, candidate -> Optional.ofNullable(MmcrStructureEditor.registeredBase(candidate, isPart)));
                    base.ifPresent(state -> overrides.put(position, state));
                }
            } else {
                var preferred = bases.get(stage);
                if (preferred.isEmpty()) return;
                pattern.forSymbols(preferred::containsKey, (position, symbol) -> {
                    if (!position.equals(BlockPos.ZERO) && schema.states().containsKey(position)) overrides.put(position, preferred.get(symbol));
                });
            }
            if (overrides.isEmpty()) return;
            var states = new LinkedHashMap<>(schema.states());
            states.putAll(overrides);
            ((StructurePreviewSchemaAccessor) (Object) schema).workbenchStates(Collections.unmodifiableMap(states));
        }
    }

    public DraftStructurePreview(Machine machine, int stage, Edit edit) {
        int stageNumber = machine.structureStages().get(stage).number();
        panel = new StructurePreviewPanel(machine, stageNumber);
        setId("mmcr-structure-preview");
        layout(layout -> layout.height(140).minHeight(100).flexShrink(0).widthPercent(100));
        style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0xff333333)));
        addEventListener(UIEvents.MOUSE_DOWN, event -> {
            var p = previewMouse(event.x, event.y); downX = lastX = p.x; downY = lastY = p.y; moved = false; pressedButton = event.button;
            pressed = panel.mouseClicked(p.x, p.y, event.button);
            event.stopPropagation();
        });
        addEventListener(UIEvents.MOUSE_MOVE, event -> {
            if (!pressed) return;
            var p = previewMouse(event.x, event.y);
            moved |= Math.abs(p.x - downX) + Math.abs(p.y - downY) > 4;
            // LDLib mouseMove carries coordinates only, not a button or movement delta.
            if (moved) panel.mouseDragged(p.x, p.y, pressedButton, p.x - lastX, p.y - lastY);
            lastX = p.x; lastY = p.y;
            event.stopPropagation();
        });
        addEventListener(UIEvents.MOUSE_UP, event -> {
            var p = previewMouse(event.x, event.y);
            boolean click = pressed && !moved && event.button == pressedButton;
            pressed = false;
            boolean releasedInside = panel.mouseReleased(p.x, p.y, event.button);
            var widget = ((StructurePreviewPanelAccessor)(Object)panel).workbenchWidget();
            if (click && releasedInside && edit != null && event.button <= 1 && widget != null && widget.hoverHit() instanceof BlockHitResult block)
                edit.accept(block.getBlockPos(), block.getDirection(), event.button == 1,
                        net.minecraft.client.gui.screens.Screen.hasShiftDown() || (event.modifiers & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) != 0);
            event.stopPropagation();
        });
        addEventListener(UIEvents.MOUSE_WHEEL, event -> { var p = previewMouse(event.x, event.y); panel.mouseScrolled(p.x, p.y, event.deltaY); event.stopPropagation(); });
    }
    private org.joml.Vector2f previewMouse(float x, float y) {
        // LDLib's local pose retains layout coordinates; MMCR's viewport starts at (0, 0).
        return getLocalMouse(x, y).sub(getPositionX(), getPositionY());
    }
    private PreviewCamera camera() {
        var widget = ((StructurePreviewPanelAccessor)(Object)panel).workbenchWidget();
        return widget == null ? null : ((StructurePreviewWidgetAccessor)(Object)widget).workbenchCamera();
    }
    public ViewState viewState() {
        var camera = camera();
        return camera == null ? restore : new ViewState(new org.joml.Vector3f(camera.lookAt()), camera.distance(), camera.yaw(), camera.pitch());
    }
    public void restoreView(ViewState state) { restore = state; }
    public void resetView() { restore = null; panel.reset(); }
    public StructurePreviewPanel controls() { return panel; }
    public int selectedLayer() { return panel.isReady() ? panel.selectedLayer() : restoreLayer; }
    public void restoreLayer(int layer) { restoreLayer = layer; }
    void highlight(java.util.List<BlockPos> positions) {
        highlighted = positions;
        updateHighlights = true;
    }
    public cn.howxu.mmcr.client.preview.StructurePreviewSchema previewSchema() {
        return panel.schema();
    }
    @Override public void drawBackgroundAdditional(GUIContext context) {
        context.pose.pushPose();
        try {
            context.pose.translate(getPositionX(), getPositionY(), 0);
            var pose = context.pose.last().pose(); int x = Math.round(pose.m30()), y = Math.round(pose.m31());
            if (updateHighlights && panel.isReady()) {
                var schema = panel.schema();
                if (nativeHighlights == null) nativeHighlights = schema.highlights();
                var colors = new java.util.LinkedHashMap<>(nativeHighlights);
                highlighted.forEach(position -> colors.put(position, cn.howxu.mmcr.client.preview.PreviewHighlights.MODIFIER));
                ((StructurePreviewSchemaAccessor) (Object) schema).workbenchHighlights(java.util.Map.copyOf(colors));
                if (!highlighted.isEmpty() && !panel.positionHighlightsEnabled()) panel.togglePositionHighlights();
                updateHighlights = false;
            }
            panel.render(context.graphics, (int)getSizeWidth(), (int)getSizeHeight(), context.partialTick, x, y, context.mouseX, context.mouseY, x, y);
            if (restoreLayer >= 0 && panel.isReady()) {
                int layer = Math.min(restoreLayer, panel.schema().layers().size() - 1);
                for (int index = 0; index <= layer; index++) panel.selectNextLayer();
                restoreLayer = -1;
            }
            if (restore != null && panel.isReady() && camera() != null) {
                camera().reset(new org.joml.Vector3f(restore.target()), restore.distance(), restore.yaw(), restore.pitch());
                restore = null;
            }
        } finally { context.pose.popPose(); }
    }
    @Override protected void onRemoved() { panel.close(); super.onRemoved(); }
}
